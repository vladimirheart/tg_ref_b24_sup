package com.example.supportbot.telegram;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.util.EntityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.telegram.telegrambots.facilities.TelegramHttpClientBuilder;
import org.telegram.telegrambots.meta.api.methods.updates.GetUpdates;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;

/** One polling cursor across endpoints; retry reads only, never message writes. */
final class TelegramPollingClient implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(TelegramPollingClient.class);
    private final TelegramEndpointOptions options;
    private final String token;
    private final CloseableHttpClient http;
    private final ObjectMapper json = new ObjectMapper();
    private int offset;
    private volatile boolean closed;
    private volatile Thread pollingThread;
    private long retryAfter;
    private long nextWarning;

    TelegramPollingClient(TelegramEndpointOptions options, String token) {
        this.options = options;
        this.token = token;
        this.http = TelegramHttpClientBuilder.build(options);
    }
    List<Update> getUpdates() {
        if (closed || System.currentTimeMillis() < retryAfter) return new ArrayList<>();
        pollingThread = Thread.currentThread();
        String base = options.pollingBase();
        try {
            try { return poll(base); }
            catch (Retryable failure) {
                if (!options.failed(base)) throw failure;
                warn("Telegram-прокси недоступен; получение обновлений переключено на официальный API");
                return poll(options.fallback());
            }
        } catch (TelegramApiRequestException failure) {
            if (Integer.valueOf(429).equals(failure.getErrorCode())) {
                Integer seconds = failure.getParameters() == null ? null : failure.getParameters().getRetryAfter();
                retryAfter = System.currentTimeMillis() + Math.max(1, seconds == null ? 30 : seconds) * 1000L;
            } else retryAfter = System.currentTimeMillis() + 3000;
            warn("Получение обновлений: Telegram API HTTP " + failure.getErrorCode());
        } catch (Exception failure) {
            retryAfter = System.currentTimeMillis() + 3000;
            warn("Получение обновлений: Telegram API/прокси недоступен (" + failure.getClass().getSimpleName() + "); повтор через 3 секунды");
        } finally { pollingThread = null; }
        return new ArrayList<>();
    }
    private List<Update> poll(String base) throws Exception {
        boolean probe = options.pollingProbe(base);
        GetUpdates method = new GetUpdates(offset, options.getGetUpdatesLimit(),
                probe ? 0 : Math.min(20, Math.max(1, options.getGetUpdatesTimeout())), options.getAllowedUpdates());
        HttpPost request = new HttpPost(base + token + "/getUpdates");
        request.setConfig(RequestConfig.custom().setConnectTimeout(probe ? 500 : 5000).setConnectionRequestTimeout(probe ? 500 : 5000)
                .setSocketTimeout(probe ? 1000 : 30000).build());
        request.setEntity(new StringEntity(json.writeValueAsString(method), ContentType.APPLICATION_JSON));
        try (var response = http.execute(request)) {
            int code = response.getStatusLine().getStatusCode();
            if (code >= 500) throw new Retryable();
            String body = response.getEntity() == null ? "" : EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
            // Parse API errors before marking a route healthy; never log raw bodies or token-bearing URLs.
            ArrayList<Update> updates = method.deserializeResponse(body);
            if (code >= 400) throw new IOException("Telegram polling rejected");
            updates.removeIf(u -> u.getUpdateId() == null || u.getUpdateId() < offset);
            if (!updates.isEmpty()) offset = updates.stream().mapToInt(Update::getUpdateId).max().orElseThrow() + 1;
            options.succeeded(base);
            return updates;
        } catch (IOException ex) { throw new Retryable(); }
        finally { request.releaseConnection(); }
    }
    private void warn(String message) {
        long now = System.currentTimeMillis();
        if (!closed && now >= nextWarning) { log.warn(message); nextWarning = now + 30000; }
    }
    @Override public void close() {
        closed = true;
        Thread active = pollingThread;
        if (active != null) active.interrupt();
        try { http.close(); } catch (IOException ignored) { }
    }
    private static final class Retryable extends Exception { }
}
