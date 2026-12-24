package com.example.panel.service;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.springframework.stereotype.Service;

/** Credential-free trusted downloads, staged on disk before replacing an attachment. */
@Service
public class NotionAttachmentDownloader {
    private final HttpClient http;
    private final java.nio.file.Path temporaryDirectory;

    @org.springframework.beans.factory.annotation.Autowired
    public NotionAttachmentDownloader() {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER).build(), null);
    }

    NotionAttachmentDownloader(HttpClient http, java.nio.file.Path temporaryDirectory) {
        this.http = http;
        this.temporaryDirectory = temporaryDirectory;
    }
    public record Download(HttpHeaders headers, InputStream body, Path file) implements AutoCloseable {
        @Override public void close() throws IOException {
            try { body.close(); } finally { Files.deleteIfExists(file); }
        }
    }

    public Download download(String raw) throws IOException, InterruptedException {
        URI uri = URI.create(raw);
        for (int redirect = 0; redirect <= 5; redirect++) {
            validateTarget(uri);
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
            return stage(response.headers(), response.body());
        }
        throw new IOException("Слишком много перенаправлений вложения Notion.");
    }

    void validateTarget(URI uri) throws IOException { validate(uri); }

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

    private Download stage(HttpHeaders headers, InputStream input) throws IOException {
        Path staged = null;
        try {
            try (InputStream source = input) {
                staged = temporaryDirectory == null
                        ? Files.createTempFile("notion-attachment-", ".part")
                        : Files.createTempFile(temporaryDirectory, "notion-attachment-", ".part");
                try (var output = Files.newOutputStream(staged)) {
                    byte[] buffer = new byte[64 * 1024];
                    while (true) {
                        RuntimeLeaseGuard.check();
                        int read = source.read(buffer);
                        if (read < 0) break;
                        output.write(buffer, 0, read);
                    }
                }
            }
            RuntimeLeaseGuard.check();
            return new Download(headers, Files.newInputStream(staged), staged);
        } catch (IOException | RuntimeException | Error failure) {
            if (staged != null) {
                try { Files.deleteIfExists(staged); }
                catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            }
            throw failure;
        }
    }
}
