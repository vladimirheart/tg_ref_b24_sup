package com.example.panel.service;

import java.io.ByteArrayInputStream;
import java.net.URI;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class NotionAttachmentDownloaderTest {
    @Test void refusesInternalAndUntrustedLinksBeforeAnyRequest() {
        for (String url : new String[]{"http://127.0.0.1/manual.pdf", "https://localhost/a.pdf",
                "https://169.254.169.254/a.pdf", "https://notion.so.attacker.test/a.pdf",
                "https://user:password@notion.so/a.pdf", "https://notion.so:8443/a.pdf"})
            assertThatThrownBy(()->NotionAttachmentDownloader.validate(URI.create(url))).isInstanceOf(java.io.IOException.class);
    }
    @Test void enforcesActualStreamLimitEvenWithoutContentLength() throws Exception {
        try (var body = NotionAttachmentDownloader.limited(new ByteArrayInputStream(new byte[11]),10)) {
            assertThatThrownBy(body::readAllBytes).isInstanceOf(java.io.IOException.class);
        }
        try (var body = NotionAttachmentDownloader.limited(new ByteArrayInputStream(new byte[10]),10)) {
            assertThat(body.readAllBytes()).hasSize(10);
        }
    }
}
