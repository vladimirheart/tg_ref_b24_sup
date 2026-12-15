package com.example.panel.service;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import org.springframework.stereotype.Service;

/** No credentials, private-network requests, automatic redirects or unbounded attachment bodies. */
@Service
public class NotionAttachmentDownloader {
    static final long MAX_BYTES = 25L * 1024 * 1024;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    public record Download(HttpHeaders headers, InputStream body) implements AutoCloseable {
        @Override public void close() throws IOException { body.close(); }
    }

    public Download download(String raw) throws IOException, InterruptedException {
        URI uri = URI.create(raw);
        for (int redirect = 0; redirect <= 5; redirect++) {
            validate(uri);
            com.example.panel.service.RuntimeLeaseGuard.check();
            HttpResponse<InputStream> response = http.send(HttpRequest.newBuilder(uri).GET()
                    .timeout(Duration.ofSeconds(45)).build(), HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                response.body().close();
                uri = uri.resolve(response.headers().firstValue("Location")
                        .orElseThrow(()->new IOException("В перенаправлении вложения отсутствует адрес.")));
                continue;
            }
            if (status < 200 || status >= 300) {
                response.body().close();
                throw new IOException("Не удалось загрузить вложение Notion: HTTP " + status);
            }
            if (response.headers().firstValueAsLong("Content-Length").orElse(0) > MAX_BYTES) {
                response.body().close();
                throw new IOException("Вложение Notion превышает 25 МиБ.");
            }
            // Finish the bounded download before replacing an existing stored attachment.
            try (InputStream body = limited(response.body(), MAX_BYTES)) {
                return new Download(response.headers(), new java.io.ByteArrayInputStream(body.readAllBytes()));
            }
        }
        throw new IOException("Слишком много перенаправлений вложения Notion.");
    }

    static void validate(URI uri) throws IOException {
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        boolean trusted = host.equals("notion.so") || host.endsWith(".notion.so")
                || host.equals("notion.com") || host.endsWith(".notion.com")
                || host.endsWith(".notion-static.com") || host.equals("s3.amazonaws.com")
                || host.matches("[a-z0-9.-]+\\.s3(?:[.-][a-z0-9-]+)?\\.amazonaws\\.com");
        if (!"https".equalsIgnoreCase(uri.getScheme()) || !trusted || uri.getRawUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443))
            throw new IOException("Автозагрузка разрешена только с HTTPS-хранилищ Notion. Внешняя ссылка сохранена в тексте статьи.");
        for (InetAddress address : InetAddress.getAllByName(host)) {
            byte[] bytes = address.getAddress();
            if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                    || address.isSiteLocalAddress() || address.isMulticastAddress()
                    || (bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc)
                    || (bytes.length == 4 && ((bytes[0] & 255) == 0
                    || ((bytes[0] & 255) == 100 && (bytes[1] & 255) >= 64 && (bytes[1] & 255) <= 127))))
                throw new IOException("Внутренний адрес вложения Notion запрещён.");
        }
    }

    static InputStream limited(InputStream input, long maximum) {
        return new FilterInputStream(input) {
            private long count;
            @Override public int read() throws IOException {
                int value = super.read();
                if (value >= 0 && ++count > maximum) throw new IOException("Вложение Notion превышает лимит размера.");
                return value;
            }
            @Override public int read(byte[] buffer, int offset, int length) throws IOException {
                int read = in.read(buffer, offset, (int) Math.min(length, Math.max(1, maximum - count + 1)));
                if (read > 0 && (count += read) > maximum) throw new IOException("Вложение Notion превышает лимит размера.");
                return read;
            }
        };
    }
}
