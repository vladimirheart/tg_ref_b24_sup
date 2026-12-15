package com.example.panel.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Read-only Notion transport. Pagination cursors are opaque; credentials never follow redirects. */
@Service
public class NotionApiClient {
    static final String VERSION = "2026-03-11";
    private final ObjectMapper json;
    private final HttpClient http;

    @org.springframework.beans.factory.annotation.Autowired
    public NotionApiClient(ObjectMapper json) {
        this(json, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER).build());
    }

    NotionApiClient(ObjectMapper json, HttpClient http) { this.json = json; this.http = http; }

    public JsonNode get(String token, String path) { return request(token, path, null); }

    public JsonNode list(String token, String path, Map<String, Object> initialBody) {
        ObjectNode result = json.createObjectNode();
        var items = result.putArray("results");
        Set<String> cursors = new HashSet<>();
        String cursor = null;
        do {
            Map<String, Object> body = initialBody == null ? null : new LinkedHashMap<>(initialBody);
            String pagedPath = path;
            if (body != null) {
                body.put("page_size", 100);
                if (cursor != null) body.put("start_cursor", cursor);
            } else {
                pagedPath += (path.contains("?") ? "&" : "?") + "page_size=100";
                if (cursor != null) pagedPath += "&start_cursor=" + URLEncoder.encode(cursor, StandardCharsets.UTF_8);
            }
            JsonNode page = request(token, pagedPath, body);
            page.path("results").forEach(items::add);
            if (!page.path("has_more").asBoolean()) break;
            cursor = page.path("next_cursor").asText("");
            if (cursor.isBlank() || !cursors.add(cursor))
                throw new IllegalStateException("Notion вернул некорректную пагинацию; неполный результат не сохранён.");
        } while (true);
        return result;
    }

    private JsonNode request(String token, String path, Map<String, Object> body) {
        if (!path.startsWith("/") || path.startsWith("//") || path.contains("://"))
            throw new IllegalArgumentException("Invalid Notion API path");
        try {
            for (int attempt = 0; ; attempt++) {
                var builder = HttpRequest.newBuilder(URI.create("https://api.notion.com/v1" + path))
                        .header("Authorization", "Bearer " + token).header("Notion-Version", VERSION)
                        .timeout(Duration.ofSeconds(45));
                if (body == null) builder.GET();
                else builder.header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
                com.example.panel.service.RuntimeLeaseGuard.check();
                HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                JsonNode payload;
                try { payload = json.readTree(response.body()); }
                catch (IOException malformed) { payload = json.createObjectNode(); }
                if (payload == null) payload = json.createObjectNode();
                String code = payload.path("code").asText("");
                boolean retry = (status == 429 && !"public_api_request_blocked".equals(
                        payload.path("additional_data").path("rate_limit_reason").asText()))
                        || status == 529 || status == 500 || status == 502 || status == 503 || status == 504;
                if (retry && attempt < 5) {
                    long delay = response.headers().firstValue("Retry-After").map(NotionApiClient::retrySeconds)
                            .orElse(1L << attempt);
                    pause(Math.max(delay * 1000, 100L) + java.util.concurrent.ThreadLocalRandom.current().nextLong(250));
                    continue;
                }
                if (status < 200 || status >= 300) throw new ApiException(status, code);
                if (payload == null || !payload.isObject()) throw new IllegalStateException("Notion вернул некорректный ответ.");
                return payload;
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Не удалось прочитать ответ Notion. Проверьте подключение.", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Запрос к Notion прерван.", ex);
        }
    }

    private static long retrySeconds(String raw) {
        try { return Math.max(0, Long.parseLong(raw)); }
        catch (NumberFormatException ex) { return 1; }
    }
    void pause(long milliseconds) throws InterruptedException { Thread.sleep(milliseconds); }

    public static final class ApiException extends IllegalStateException {
        private final int status;
        ApiException(int status, String code) {
            super("Notion: HTTP " + status + (code.isBlank() ? "" : " (" + code + ")")
                    + (status == 403 || status == 404 ? ". Проверьте Read content и Add connections для исходной страницы/базы." : "."));
            this.status = status;
        }
        public int status() { return status; }
    }
}
