package com.elytrafinder.license;

import com.elytrafinder.config.ElytraConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.net.ssl.SSLException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Online license client. The server is authoritative for activation, expiry,
 * device binding and revocation. Licensed features fail closed when a check
 * fails or the latest successful verification becomes stale.
 */
public final class LicenseManager {
    private static final String API_BASE = "https://elytrafinder-license.g7404601.workers.dev";
    private static final long VERIFY_INTERVAL_NANOS = Duration.ofSeconds(15).toNanos();
    // Allows the in-flight HTTPS check to finish; a failed/expired request still revokes access immediately.
    private static final long MAX_VERIFICATION_AGE_NANOS = Duration.ofSeconds(24).toNanos();
    private static final long REQUEST_TIMEOUT_SECONDS = 8L;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final ExecutorService NETWORK = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "ElytraFinder-License");
        thread.setDaemon(true);
        return thread;
    });
    private static final AtomicBoolean REQUEST_IN_FLIGHT = new AtomicBoolean(false);

    private static volatile boolean licensed;
    private static volatile String status = "Checking license with server...";
    private static volatile long lastVerifiedNanos;
    private static volatile long nextAttemptNanos;

    private LicenseManager() {}

    /** Call once per client tick. Network requests are always performed off-thread. */
    public static void tick() {
        String key = getStoredKey();
        if (key.isBlank()) {
            licensed = false;
            status = "License required — enter a key below.";
            lastVerifiedNanos = 0L;
            return;
        }

        long now = System.nanoTime();
        if (now < nextAttemptNanos) return;
        if (licensed && lastVerifiedNanos != 0L
                && now - lastVerifiedNanos < VERIFY_INTERVAL_NANOS) {
            return;
        }

        if (REQUEST_IN_FLIGHT.compareAndSet(false, true)) {
            // Keep the last confirmed state while this bounded request is in flight.
            // A timeout, network error, expiry, or server rejection calls reject() and disables access.
            status = "Verifying license online...";
            NETWORK.execute(() -> {
                try {
                    verifyOnline(key);
                } finally {
                    REQUEST_IN_FLIGHT.set(false);
                }
            });
        }
    }

    public static boolean isLicensed() {
        if (!licensed) return false;
        long verified = lastVerifiedNanos;
        if (verified == 0L || System.nanoTime() - verified >= MAX_VERIFICATION_AGE_NANOS) {
            licensed = false;
            return false;
        }
        return true;
    }

    public static String getStatus() {
        return status;
    }

    public static String getStoredKey() {
        String key = ElytraConfig.get().licenseKey;
        return key == null ? "" : key.trim();
    }

    /** Starts online activation; the UI reads getStatus() for the result. */
    public static String activate(String rawKey) {
        String key = rawKey == null ? "" : rawKey.trim();
        if (key.isBlank()) {
            licensed = false;
            status = "Enter a license key.";
            return status;
        }
        if (!REQUEST_IN_FLIGHT.compareAndSet(false, true)) {
            return "A license request is already running.";
        }

        licensed = false;
        lastVerifiedNanos = 0L;
        status = "Contacting license server...";
        NETWORK.execute(() -> {
            try {
                JsonObject body = new JsonObject();
                body.addProperty("key", key);
                body.addProperty("deviceId", getDeviceId());
                JsonObject response = post("/activate", body);
                acceptServerResponse(response, key, "Activation");
            } catch (Exception exception) {
                reject(describeFailure("Activation", exception));
            } finally {
                REQUEST_IN_FLIGHT.set(false);
            }
        });
        return "Activation request sent. Waiting for server...";
    }

    private static void verifyOnline(String key) {
        try {
            JsonObject body = new JsonObject();
            body.addProperty("key", key);
            body.addProperty("deviceId", getDeviceId());
            JsonObject response = post("/verify", body);
            acceptServerResponse(response, key, "License");
        } catch (Exception exception) {
            reject(describeFailure("License check", exception));
        }
    }

    /**
     * Reports a useful, non-sensitive failure category. Never include request bodies,
     * license keys, device identifiers, or arbitrary server response text here.
     */
    private static String describeFailure(String operation, Exception exception) {
        Throwable cause = exception;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }

        String type = cause.getClass().getSimpleName();
        if (cause instanceof UnknownHostException) {
            return operation + " failed: DNS lookup failed. Check your internet/DNS connection.";
        }
        if (cause instanceof HttpTimeoutException) {
            return operation + " failed: request timed out. The license API did not respond in time.";
        }
        if (cause instanceof ConnectException) {
            return operation + " failed: connection refused or unavailable.";
        }
        if (cause instanceof SSLException) {
            return operation + " failed: secure connection (TLS) error.";
        }
        if (cause instanceof IOException) {
            return operation + " failed: network I/O error (" + type + ").";
        }
        if (exception instanceof IllegalStateException
                && exception.getMessage() != null
                && exception.getMessage().matches("License server returned HTTP [0-9]{3}")) {
            return operation + " failed: " + exception.getMessage() + ".";
        }
        return operation + " failed: " + type + ". Check the connection and try again.";
    }

    private static JsonObject post(String path, JsonObject body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(API_BASE + path))
                .timeout(Duration.ofSeconds(REQUEST_TIMEOUT_SECONDS))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = HTTP.send(
                request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("License server returned HTTP " + response.statusCode());
        }
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private static void acceptServerResponse(JsonObject response, String key, String label) {
        boolean accepted = readBoolean(response, "valid")
                || readBoolean(response, "ok")
                || readBoolean(response, "success");
        if (!accepted) {
            String message = response.has("error") && !response.get("error").isJsonNull()
                    ? response.get("error").getAsString()
                    : response.has("message") && !response.get("message").isJsonNull()
                    ? response.get("message").getAsString()
                    : "License was rejected by the server.";
            reject(message);
            return;
        }

        long expiry = readLong(response, "expiresAt");
        if (expiry <= 0L) expiry = readLong(response, "expires_at");
        if (expiry <= 0L) {
            reject("Server response did not include a valid expiration time.");
            return;
        }

        ElytraConfig cfg = ElytraConfig.get();
        cfg.licenseKey = key;
        cfg.save();

        lastVerifiedNanos = System.nanoTime();
        nextAttemptNanos = lastVerifiedNanos + VERIFY_INTERVAL_NANOS;
        licensed = Instant.now().getEpochSecond() < expiry;
        status = licensed
                ? label + " active until " + formatExpiry(expiry) + "."
                : "License expired on " + formatExpiry(expiry) + ".";
        if (!licensed) lastVerifiedNanos = 0L;
    }

    private static boolean readBoolean(JsonObject json, String name) {
        return json.has(name) && !json.get(name).isJsonNull()
                && json.get(name).isJsonPrimitive()
                && json.get(name).getAsJsonPrimitive().isBoolean()
                && json.get(name).getAsBoolean();
    }

    private static long readLong(JsonObject json, String name) {
        try {
            if (json.has(name) && !json.get(name).isJsonNull()) {
                return json.get(name).getAsLong();
            }
        } catch (RuntimeException ignored) {}
        return 0L;
    }

    private static void reject(String message) {
        licensed = false;
        lastVerifiedNanos = 0L;
        nextAttemptNanos = System.nanoTime() + VERIFY_INTERVAL_NANOS;
        status = message == null || message.isBlank()
                ? "License rejected by server."
                : message;
    }

    private static String getDeviceId() {
        try {
            String fingerprint = String.join("|",
                    System.getProperty("os.name", ""),
                    System.getProperty("os.arch", ""),
                    System.getProperty("user.home", ""),
                    System.getProperty("user.name", ""),
                    Integer.toString(Runtime.getRuntime().availableProcessors()));
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(fingerprint.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not create device identifier.", exception);
        }
    }

    private static String formatExpiry(long expiresAt) {
        return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochSecond(expiresAt));
    }
}
