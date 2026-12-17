import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

enum JobKind { PLAYER_ASSET, LIVE_EVENT, MODERATION }

record GameJob(String eventId, JobKind kind, long publishedAt) {}

enum RateDecisionResult { PROCESS, WAIT }

final class RateDecision {
    private RateDecision() {}

    static RateDecisionResult decide(GameJob job, long nowMillis, long intervalMillis) {
        return nowMillis - job.publishedAt() >= intervalMillis
                ? RateDecisionResult.PROCESS : RateDecisionResult.WAIT;
    }
}

final class InfraiQueueClient {
    private static final String BASE_URL = "https://api.infrai.cc";
    private final HttpClient http;
    private final String key;

    InfraiQueueClient(String key) {
        this.key = key;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    String createQueue(String name) throws IOException, InterruptedException {
        return post("/v1/queue/create", "{\"name\":\"" + json(name) + "\"}");
    }

    String publish(String queue, String payload) throws IOException, InterruptedException {
        return post("/v1/queue/publish", "{\"queue\":\"" + json(queue)
                + "\",\"payload\":" + payload + "}");
    }

    String consume(String queue) throws IOException, InterruptedException {
        return post("/v1/queue/consume", "{\"queue\":\"" + json(queue)
                + "\",\"max_messages\":1,\"visibility_timeout\":30}");
    }

    String ack(String queue, String messageId) throws IOException, InterruptedException {
        return post("/v1/queue/ack", "{\"queue\":\"" + json(queue)
                + "\",\"message_id\":\"" + json(messageId) + "\"}");
    }

    private String post(String path, String body) throws IOException, InterruptedException {
        for (int attempt = 0; attempt < 4; attempt++) {
            HttpRequest request = HttpRequest.newBuilder(URI.create(BASE_URL + path))
                    .timeout(Duration.ofSeconds(30))
                    .header("Authorization", "Bearer " + key)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            String envelope = response.body();
            if (!isOk(envelope)) {
                String error = extractError(envelope);
                if (response.statusCode() == 429 && attempt < 3) {
                    long delay = retryDelay(response, attempt);
                    Thread.sleep(delay);
                    continue;
                }
                throw new IOException("Infrai queue request rejected: " + error);
            }
            if (response.statusCode() >= 500) {
                throw new IOException("Infrai queue transport response: " + response.statusCode());
            }
            return envelope;
        }
        throw new IOException("Infrai queue request retry limit reached");
    }

    private static boolean isOk(String envelope) {
        return Pattern.compile("\\\"ok\\\"\\s*:\\s*true").matcher(envelope).find();
    }

    private static String extractError(String envelope) {
        Matcher matcher = Pattern.compile("\\\"error\\\"\\s*:\\s*(\\{.*?\\}|null)").matcher(envelope);
        return matcher.find() ? matcher.group(1) : "request rejected";
    }

    private static long retryDelay(HttpResponse<String> response, int attempt) {
        OptionalHeader header = new OptionalHeader(response.headers().firstValue("Retry-After").orElse(null));
        return header.millis > 0 ? header.millis : 250L * (1L << attempt);
    }

    private static String json(String value) { return value.replace("\\", "\\\\").replace("\"", "\\\""); }

    private static final class OptionalHeader {
        final long millis;
        OptionalHeader(String value) {
            long parsed = 0;
            if (value != null) try { parsed = Long.parseLong(value) * 1000L; } catch (NumberFormatException ignored) { }
            millis = parsed;
        }
    }
}

class QueueWorker {
    private static final String QUEUE = "game-backend-jobs";

    static String playerAssetPayload(GameJob job) {
        return "{\"event_id\":\"" + job.eventId() + "\",\"kind\":\""
                + job.kind() + "\",\"published_at\":" + job.publishedAt() + "}";
    }

    public static void main(String[] args) throws Exception {
        String key = System.getenv("INFRAI_API_KEY");
        if (key == null || key.isBlank()) throw new IllegalStateException("Set INFRAI_API_KEY");
        InfraiQueueClient infrai = new InfraiQueueClient(key);
        // The queue setup maps to the documented infrai.queue.create capability.
        GameJob job = new GameJob("asset-lesson-001", JobKind.PLAYER_ASSET, System.currentTimeMillis());
        infrai.createQueue(QUEUE);
        infrai.publish(QUEUE, playerAssetPayload(job));
        String consumed = infrai.consume(QUEUE);
        System.out.println("consumed: " + consumed);
        String messageId = extractMessageId(consumed);
        if (messageId != null) System.out.println("acknowledged: " + infrai.ack(QUEUE, messageId));
    }

    private static String extractMessageId(String envelope) {
        Matcher matcher = Pattern.compile("\\\"message_id\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"").matcher(envelope);
        return matcher.find() ? matcher.group(1) : null;
    }
}
