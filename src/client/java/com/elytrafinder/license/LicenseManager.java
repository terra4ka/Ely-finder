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
 * Offline Ed25519 license verifier.
 * Only the public verification key is embedded in the client.
 */
public final class LicenseManager {
    private static final String PUBLIC_KEY_DER =
            "MCowBQYDK2VwAyEAvV/+/MeT1wV1H/fDLkRcM0YpHVVlobnf7kMBGm7uHrY=";
    private static final long CLOCK_SKEW_SECONDS = 300L;
    private static final long CLOCK_CHECK_INTERVAL_MS = 60_000L;

    private static String cachedToken;
    private static long cachedAtMillis;
    private static Result cachedResult;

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

    /**
     * Verifies and saves a key. A failed key is not stored.
     */
    public static synchronized String activate(String rawKey) {
        String token = rawKey == null ? "" : rawKey.trim();
        Result result = verify(token, System.currentTimeMillis(), 0L);
        if (!result.valid()) {
            invalidateCache();
            return result.message();
        }

        ElytraConfig cfg = ElytraConfig.get();
        cfg.licenseKey = token;
        cfg.licenseLastSeenMillis = System.currentTimeMillis();
        cfg.save();
        invalidateCache();
        return verifyAndCache(token, cfg.licenseLastSeenMillis, 0L).message();
    }

    private static synchronized Result check() {
        ElytraConfig cfg = ElytraConfig.get();
        String token = cfg.licenseKey == null ? "" : cfg.licenseKey.trim();
        long now = System.currentTimeMillis();

        if (token.isEmpty()) {
            cache(token, now, new Result(false, "License required — enter a key below.", 0L));
            return cachedResult;
        }

        if (token.equals(cachedToken) && cachedResult != null
                && now - cachedAtMillis < 1000L) {
            return cachedResult;
        }

        Result result = verify(token, now, cfg.licenseLastSeenMillis);
        if (result.valid() && now - cfg.licenseLastSeenMillis >= CLOCK_CHECK_INTERVAL_MS) {
            cfg.licenseLastSeenMillis = now;
            cfg.save();
        }
        cache(token, now, result);
        return result;
    }

    private static Result verifyAndCache(String token, long now, long lastSeen) {
        Result result = verify(token, now, lastSeen);
        cache(token, now, result);
        return result;
    }

    private static Result verify(String token, long nowMillis, long lastSeenMillis) {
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
            if (issuedAt > nowSeconds + CLOCK_SKEW_SECONDS) {
                return new Result(false, "System clock is earlier than the key issue time.", 0L);
            }
            if (lastSeenMillis > 0L
                    && nowMillis + CLOCK_SKEW_SECONDS * 1000L < lastSeenMillis) {
                return new Result(false, "System clock moved backwards. Correct your device clock.", 0L);
            }
            if (nowSeconds >= expiresAt) {
                String expiry = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                        .withZone(ZoneId.systemDefault())
                        .format(Instant.ofEpochSecond(expiresAt));
                return new Result(false, "License expired on " + expiry + ".", expiresAt);
            }

            String expiry = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                    .withZone(ZoneId.systemDefault())
                    .format(Instant.ofEpochSecond(expiresAt));
            return new Result(true, "License active until " + expiry + ".", expiresAt);
        } catch (Exception exception) {
            return new Result(false, "Could not verify license key.", 0L);
        }
    }

    private static void cache(String token, long now, Result result) {
        cachedToken = token;
        cachedAtMillis = now;
        cachedResult = result;
    }

    private static void invalidateCache() {
        cachedToken = null;
        cachedAtMillis = 0L;
        cachedResult = null;
    }
}
