import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class BalanceGuard {
    private static final String BASE_URL = "https://api.infrai.cc";
    private final InfraiClient infrai;

    public BalanceGuard(InfraiClient infrai) { this.infrai = infrai; }

    public static Decision shouldRecharge(double balance, double trigger) {
        return balance < trigger ? Decision.RECHARGE_REQUIRED : Decision.NO_ACTION;
    }

    public void run(String recipient, double trigger, double amount, String eventId) throws Exception {
        infrai.put("/v1/account/autorecharge/configure", "{\"trigger_balance\":" + trigger + ",\"recharge_amount\":" + amount + "}", eventId + "-configure");
        String balanceResponse = infrai.get("/v1/account/balance");
        double balance = infrai.number(balanceResponse, "balance");
        Decision decision = shouldRecharge(balance, trigger);
        System.out.println("event=" + eventId + " balance=" + balance + " decision=" + decision);
        if (decision == Decision.RECHARGE_REQUIRED) {
            infrai.post("/v1/account/topup", "{\"amount\":" + amount + ",\"idempotency_key\":\"" + eventId + "\"}", eventId);
            String email = infrai.post("/v1/email/send", "{\"to\":\"" + recipient + "\",\"subject\":\"Auto-recharge completed\",\"body\":\"Payment event " + eventId + " triggered a balance recharge.\"}", eventId + "-email");
            System.out.println("notification_message_id=" + infrai.text(email, "message_id"));
        }
    }

    public enum Decision { RECHARGE_REQUIRED, NO_ACTION }

    public static void main(String[] args) throws Exception {
        String key = System.getenv("INFRAI_API_KEY");
        if (key == null || key.isBlank()) throw new IllegalStateException("INFRAI_API_KEY is required");
        if (args.length != 1 || args[0].isBlank()) throw new IllegalArgumentException("Usage: java -cp out BalanceGuard <recipient>");
        new BalanceGuard(new InfraiClient(key, BASE_URL)).run(args[0], 5.00, 20.00, "payment-event-001");
    }

    public static final class InfraiClient {
        private final String key;
        private final String baseUrl;
        private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        InfraiClient(String key, String baseUrl) { this.key = key; this.baseUrl = baseUrl; }
        String get(String path) throws Exception { return send("GET", path, "", null); }
        String put(String path, String body, String idempotencyKey) throws Exception { return send("PUT", path, body, idempotencyKey); }
        String post(String path, String body, String idempotencyKey) throws Exception { return send("POST", path, body, idempotencyKey); }
        private String send(String method, String path, String body, String idempotencyKey) throws Exception {
            for (int attempt = 0; attempt < 4; attempt++) {
                HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Bearer " + key).header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
                if (idempotencyKey != null) builder.header("Idempotency-Key", idempotencyKey);
                HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
                String envelope = response.body();
                if (envelope.contains("\"ok\":false")) throw new IllegalStateException("Infrai request rejected: " + error(envelope));
                if (response.statusCode() == 429 && attempt < 3) { Thread.sleep(retryMillis(response, attempt)); continue; }
                if (response.statusCode() >= 500) throw new IOException("Transport response " + response.statusCode());
                return envelope;
            }
            throw new IOException("Request retry limit reached");
        }
        private long retryMillis(HttpResponse<String> response, int attempt) { return response.headers().firstValue("Retry-After").map(Long::parseLong).map(v -> v * 1000).orElse(250L * (1L << attempt)); }
        double number(String json, String field) { Matcher m = Pattern.compile("\\\"" + field + "\\\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)").matcher(json); if (!m.find()) throw new IllegalStateException("Missing " + field); return Double.parseDouble(m.group(1)); }
        String text(String json, String field) { Matcher m = Pattern.compile("\\\"" + field + "\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"").matcher(json); if (!m.find()) throw new IllegalStateException("Missing " + field); return m.group(1); }
        private String error(String json) { return json.length() > 240 ? json.substring(0, 240) : json; }
    }
}
