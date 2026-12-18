package com.elytrafinder.license;

import com.elytrafinder.config.ElytraConfig;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;

/**
 * Offline Ed25519 license verifier with periodic signature checks and
 * wall-clock rollback detection. Offline client-side licensing cannot be
 * made unpatchable; server time is required for strong expiry enforcement.
 */
public final class LicenseManager {
    private static final String PUBLIC_KEY_DER =
            "MCowBQYDK2VwAyEAvV/+/MeT1wV1H/fDLkRcM0YpHVVlobnf7kMBGm7uHrY=";

    private static final long CLOCK_SKEW_MS = 5L * 60L * 1000L;
    private static final long SIGNATURE_RECHECK_MS = 60_000L;
    private static final long PERSIST_INTERVAL_MS = 60_000L;

    private static String cachedToken;
    private static long lastSignatureCheckNanos;
    private static long lastPersistNanos;
    private static long lastWallClockMillis;
    private static long monotonicAnchorNanos;
    private static long trustedNowMillis;
    private static Result cachedResult;
    private static boolean clockBlocked;

    private record Result(boolean valid, String message, long expiresAt) {}

    private LicenseManager() {}

    public static boolean isLicensed() {
        return check().valid();
    }

    public static String getStatus() {
        return check().message();
    }

    public static String getStoredKey() {
        String key = ElytraConfig.get().licenseKey;
        return key == null ? "" : key;
    }

    public static synchronized String activate(String rawKey) {
        String token = rawKey == null ? "" : rawKey.trim();
        long now = System.currentTimeMillis();
        Result result = verifySignatureAndPayload(token, now);
        if (!result.valid()) {
            invalidateRuntimeState();
            return result.message();
        }

        ElytraConfig cfg = ElytraConfig.get();
        cfg.licenseKey = token;
        cfg.licenseLastSeenMillis = now;
        cfg.save();
        initializeClock(now);
        cachedToken = token;
        cachedResult = result;
        lastSignatureCheckNanos = System.nanoTime();
        lastPersistNanos = lastSignatureCheckNanos;
        return result.message();
    }

    private static synchronized Result check() {
        ElytraConfig cfg = ElytraConfig.get();
        String token = cfg.licenseKey == null ? "" : cfg.licenseKey.trim();
        if (token.isEmpty()) {
            invalidateRuntimeState();
            return new Result(false, "License required — enter a key below.", 0L);
        }

        long wallNow = System.currentTimeMillis();
        long nanoNow = System.nanoTime();

        if (!token.equals(cachedToken) || monotonicAnchorNanos == 0L) {
            initializeClock(wallNow);
            cachedToken = token;
            cachedResult = null;
            lastSignatureCheckNanos = 0L;
            lastPersistNanos = nanoNow;
        }

        // Compare wall time with elapsed monotonic time. This catches clock
        // rollback during this run, even if the clock is later moved forward.
        long elapsedNanos = Math.max(0L, nanoNow - monotonicAnchorNanos);
        long monotonicExpectedNow = trustedNowMillis + elapsedNanos / 1_000_000L;
        if (wallNow + CLOCK_SKEW_MS < monotonicExpectedNow
                || (cfg.licenseLastSeenMillis > 0L
                    && wallNow + CLOCK_SKEW_MS < cfg.licenseLastSeenMillis)) {
            clockBlocked = true;
        }

        if (clockBlocked) {
            return new Result(false,
                    "License blocked: system clock moved backwards. Correct your clock and reactivate the license.",
                    0L);
        }

        long effectiveNow = Math.max(wallNow, monotonicExpectedNow);
        if (effectiveNow < lastWallClockMillis - CLOCK_SKEW_MS) {
            clockBlocked = true;
            return new Result(false, "License blocked: system clock moved backwards.", 0L);
        }
        lastWallClockMillis = Math.max(lastWallClockMillis, effectiveNow);

        // Re-verify the Ed25519 signature and signed payload every 60 seconds.
        if (cachedResult == null
                || nanoNow - lastSignatureCheckNanos >= SIGNATURE_RECHECK_MS * 1_000_000L) {
            cachedResult = verifySignatureAndPayload(token, effectiveNow);
            lastSignatureCheckNanos = nanoNow;
        }

        if (!cachedResult.valid()) return cachedResult;

        // Expiry is checked on every call using monotonic-advanced time,
        // not only when the signature is periodically rechecked.
        if (effectiveNow / 1000L >= cachedResult.expiresAt()) {
            return new Result(false, expiryMessage(cachedResult.expiresAt()), cachedResult.expiresAt());
        }

        if (nanoNow - lastPersistNanos >= PERSIST_INTERVAL_MS * 1_000_000L) {
            cfg.licenseLastSeenMillis = effectiveNow;
            cfg.save();
            lastPersistNanos = nanoNow;
            trustedNowMillis = effectiveNow;
            monotonicAnchorNanos = nanoNow;
        }

        return cachedResult;
    }

    private static Result verifySignatureAndPayload(String token, long nowMillis) {
        if (token == null || token.isBlank()) {
            return new Result(false, "License required — enter a key below.", 0L);
        }

        try {
            String[] pieces = token.split("\\.", -1);
            if (pieces.length != 3 || !"EF1".equals(pieces[0])) {
                return new Result(false, "Invalid license format.", 0L);
            }

            Base64.Decoder decoder = Base64.getUrlDecoder();
            byte[] payloadBytes = decoder.decode(pieces[1]);
            byte[] signatureBytes = decoder.decode(pieces[2]);
            String payload = new String(payloadBytes, StandardCharsets.UTF_8);

            byte[] publicKeyBytes = Base64.getDecoder().decode(PUBLIC_KEY_DER);
            var publicKey = KeyFactory.getInstance("Ed25519")
                    .generatePublic(new X509EncodedKeySpec(publicKeyBytes));
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(publicKey);
            verifier.update(payloadBytes);
            if (!verifier.verify(signatureBytes)) {
                return new Result(false, "License signature is not valid.", 0L);
            }

            String[] fields = payload.split("\\|", -1);
            if (fields.length != 5 || !"ELYTRAFINDER".equals(fields[0])
                    || !"1".equals(fields[1])) {
                return new Result(false, "License is for a different product or version.", 0L);
            }

            long issuedAt = Long.parseLong(fields[2]);
            long expiresAt = Long.parseLong(fields[3]);
            if (fields[4].length() < 16 || fields[4].length() > 64) {
                return new Result(false, "License ID is malformed.", 0L);
            }

            long duration = expiresAt - issuedAt;
            if (duration != 86_400L && duration != 604_800L && duration != 2_592_000L) {
                return new Result(false, "Unsupported license duration.", 0L);
            }

            long nowSeconds = nowMillis / 1000L;
            if (issuedAt > nowSeconds + CLOCK_SKEW_MS / 1000L) {
                return new Result(false, "System clock is earlier than the key issue time.", 0L);
            }
            if (nowSeconds >= expiresAt) {
                return new Result(false, expiryMessage(expiresAt), expiresAt);
            }

            return new Result(true, "License active until " + formatExpiry(expiresAt) + ".", expiresAt);
        } catch (Exception exception) {
            return new Result(false, "Could not verify license key.", 0L);
        }
    }

    private static String expiryMessage(long expiresAt) {
        return "License expired on " + formatExpiry(expiresAt) + ".";
    }

    private static String formatExpiry(long expiresAt) {
        return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochSecond(expiresAt));
    }

    private static void initializeClock(long nowMillis) {
        trustedNowMillis = Math.max(nowMillis, ElytraConfig.get().licenseLastSeenMillis);
        lastWallClockMillis = trustedNowMillis;
        monotonicAnchorNanos = System.nanoTime();
        clockBlocked = nowMillis + CLOCK_SKEW_MS < ElytraConfig.get().licenseLastSeenMillis;
    }

    private static void invalidateRuntimeState() {
        cachedToken = null;
        cachedResult = null;
        lastSignatureCheckNanos = 0L;
        lastPersistNanos = 0L;
        lastWallClockMillis = 0L;
        monotonicAnchorNanos = 0L;
        trustedNowMillis = 0L;
        clockBlocked = false;
    }
}
