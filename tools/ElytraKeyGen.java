import java.io.Console;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/**
 * Owner-side EF2 license generator.
 *
 * Creates licenses through the authoritative Cloudflare Worker.
 * The ADMIN_SECRET is read from the ELYTRAFINDER_ADMIN_SECRET environment
 * variable or a hidden console prompt. It is never embedded in this source.
 *
 * Run with Java 21:
 *   java tools/ElytraKeyGen.java day
 *   java tools/ElytraKeyGen.java week 5
 *   java tools/ElytraKeyGen.java month
 */
public final class ElytraKeyGen {
    private static final String API_BASE =
            "https://elytrafinder-license.g7404601.workers.dev";

    private ElytraKeyGen() {}

    public static void main(String[] args) {
        try {
            run(args);
        } catch (Exception exception) {
            System.err.println("Key generation failed: " + safeMessage(exception));
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        if (args.length < 1 || args.length > 2) {
            usage();
            System.exit(2);
        }

        int durationDays = switch (args[0].toLowerCase(Locale.ROOT)) {
            case "day", "1d", "1" -> 1;
            case "week", "7d", "7" -> 7;
            case "month", "30d", "30" -> 30;
            default -> throw new IllegalArgumentException(
                    "Duration must be day, week, or month.");
        };

        int count = args.length == 2 ? Integer.parseInt(args[1]) : 1;
        if (count < 1 || count > 25) {
            throw new IllegalArgumentException("Count must be between 1 and 25.");
        }

        String adminSecret = readAdminSecret();
        if (adminSecret.isBlank()) {
            throw new IllegalArgumentException("ADMIN_SECRET cannot be empty.");
        }

        String body = "{\"durationDays\":" + durationDays
                + ",\"count\":" + count + "}";

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(API_BASE + "/admin/create"))
                .timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bearer " + adminSecret)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        System.out.println("Contacting ElytraFinder license server...");
        HttpResponse<String> response = client.send(
                request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        String responseBody = response.body() == null ? "" : response.body().trim();
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("Server returned HTTP " + response.statusCode()
                    + (responseBody.isEmpty() ? "." : ": " + responseBody));
        }

        System.out.println();
        System.out.println("Server response (copy the EF2 key or keys):");
        System.out.println(responseBody);
        System.out.println();
        System.out.println("Requested: " + count + " license(s), "
                + durationDays + " day(s) each.");
        System.out.println("The server starts each license duration on first activation.");
        System.out.println("Keep your ADMIN_SECRET private.");
    }

    private static String readAdminSecret() throws Exception {
        String fromEnvironment = System.getenv("ELYTRAFINDER_ADMIN_SECRET");
        if (fromEnvironment != null && !fromEnvironment.isBlank()) {
            return fromEnvironment.trim();
        }

        Console console = System.console();
        if (console == null) {
            throw new IllegalStateException(
                    "Set ELYTRAFINDER_ADMIN_SECRET or run this from a terminal "
                    + "that supports hidden password input.");
        }

        char[] entered = console.readPassword("Cloudflare Worker ADMIN_SECRET: ");
        if (entered == null) return "";
        try {
            return new String(entered).trim();
        } finally {
            java.util.Arrays.fill(entered, '\0');
        }
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank()
                ? exception.getClass().getSimpleName()
                : message;
    }

    private static void usage() {
        System.out.println("Usage: java tools/ElytraKeyGen.java <day|week|month> [count]");
        System.out.println("Examples:");
        System.out.println("  java tools/ElytraKeyGen.java day");
        System.out.println("  java tools/ElytraKeyGen.java week 5");
        System.out.println("  java tools/ElytraKeyGen.java month");
        System.out.println("Set ELYTRAFINDER_ADMIN_SECRET or enter it at the hidden prompt.");
    }
}
