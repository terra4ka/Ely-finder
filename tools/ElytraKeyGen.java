import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Owner-side ElytraFinder license signer.
 *
 * Run with Java 21:
 *   java tools/ElytraKeyGen.java path/to/private.pem day
 *   java tools/ElytraKeyGen.java path/to/private.pem week
 *   java tools/ElytraKeyGen.java path/to/private.pem month
 *
 * Keep the private key offline. Never put it in the mod JAR or Git repository.
 */
public final class ElytraKeyGen {
    private ElytraKeyGen() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("Usage: java ElytraKeyGen.java <private-key.pem> <day|week|month>");
            System.exit(2);
        }

        long durationSeconds = switch (args[1].toLowerCase()) {
            case "day", "1d" -> 86_400L;
            case "week", "7d" -> 604_800L;
            case "month", "30d" -> 2_592_000L;
            default -> throw new IllegalArgumentException("Duration must be day, week, or month.");
        };

        String pem = Files.readString(Path.of(args[0]), StandardCharsets.US_ASCII);
        String encoded = pem
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        byte[] keyBytes = Base64.getDecoder().decode(encoded);
        PrivateKey privateKey = KeyFactory.getInstance("Ed25519")
                .generatePrivate(new PKCS8EncodedKeySpec(keyBytes));

        long issuedAt = Instant.now().getEpochSecond();
        long expiresAt = Math.addExact(issuedAt, durationSeconds);
        String payload = "ELYTRAFINDER|1|" + issuedAt + "|" + expiresAt + "|" + UUID.randomUUID();

        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(privateKey);
        signer.update(payload.getBytes(StandardCharsets.UTF_8));
        byte[] signature = signer.sign();

        Base64.Encoder url = Base64.getUrlEncoder().withoutPadding();
        String license = "EF1." + url.encodeToString(payload.getBytes(StandardCharsets.UTF_8))
                + "." + url.encodeToString(signature);

        System.out.println();
        System.out.println("ElytraFinder " + args[1] + " license:");
        System.out.println(license);
        System.out.println();
        System.out.println("Expires: " + Instant.ofEpochSecond(expiresAt));
        System.out.println("The duration starts when this key is generated.");
    }
}
