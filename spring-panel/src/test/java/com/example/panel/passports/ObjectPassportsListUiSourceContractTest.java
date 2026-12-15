package com.example.panel.passports;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class ObjectPassportsListUiSourceContractTest {

    private String read(String relative) throws IOException {
        return Files.readString(Path.of(relative), StandardCharsets.UTF_8);
    }

    @Test
    void listTemplateKeepsCompactActionsPhotoPreviewAndSoftDeleteVisibilityContract() throws IOException {
        String html = read("src/main/resources/templates/passports/list.html");
        assertTrue(html.contains("passport-icon-action"));
        assertTrue(html.contains("data-ui-tooltip=\"Фильтры\""));
        assertTrue(html.contains("aria-label=\"Создать паспорт\""));
        assertTrue(html.contains("data-passport-title-photo"));
        assertTrue(html.contains("passportPhotoPreview"));
        assertTrue(html.contains("}, 500);"));
        assertTrue(html.contains("thumb.addEventListener('mouseleave', schedulePhotoPreviewHide)"));
        assertTrue(html.contains("photoPreview.addEventListener('mouseenter', cancelPhotoPreviewHide)"));
        assertTrue(html.contains("photoPreview.addEventListener('mouseleave', hidePhotoPreview)"));
        assertTrue(html.contains("}, 300);"));
        assertTrue(html.contains("showDeletedFilter"));
        assertTrue(html.contains("data-deleted"));
        assertTrue(html.contains("visibilityRows.length"));
        assertTrue(html.contains("passportsTableTopScroll"));
        assertTrue(html.contains("bindTableHorizontalScroll"));
        assertTrue(html.contains("@{/css/app.css(v='20261211-verified-381')}"));
        assertTrue(html.contains("new ResizeObserver(updateTableHorizontalScroll)"));
        assertTrue(html.contains("tableShell.scrollLeft = tableTopScroll.scrollLeft"));
    }

    @Test
    void scssKeepsReadableAppealBadgeThumbnailPreviewAndDeletedRowContract() throws IOException {
        String scss = read("src/main/resources/scss/app/passports/_shared.scss")
                + "\n" + read("src/main/resources/scss/app/passports/_list.scss")
                + "\n" + read("src/main/resources/scss/app/passports/_list-polish.scss")
                + "\n" + read("src/main/resources/scss/app/passports/_responsive.scss");
        assertTrue(scss.contains("passport-title-thumb"));
        assertTrue(scss.contains("passport-photo-preview"));
        assertTrue(scss.contains("/* Catalogue polish — 01-258 */"));
        assertTrue(scss.matches("(?s).*passport-title-thumb\\s*\\{.*?width:\\s*42px;.*?height:\\s*32px;.*?\\}.*"));
        assertTrue(scss.matches("(?s).*passport-photo-preview\\s*\\{.*?width:\\s*320px;.*?height:\\s*220px;.*?\\}.*"));
        assertTrue(scss.contains("pointer-events: auto"));
        assertTrue(scss.matches("(?s).*passport-count-badge.*?font-size:\\s*[^;]+;.*"));
        assertTrue(scss.contains("max-width: none"));
        assertTrue(scss.contains("passport-table-scrollbar-top"));
        assertTrue(scss.contains("font-weight: 800"));
        assertTrue(scss.contains("font-variant-numeric: tabular-nums"));
        assertTrue(scss.contains("passport-row--deleted"));
    }

    @Test
    void backendExposesDeletedAndTitlePhotoFieldsAndDeletedStatusOption() throws IOException {
        String listQuery = read("src/main/java/com/example/panel/passports/ObjectPassportListQuery.java");
        String payloadModel = read("src/main/java/com/example/panel/passports/ObjectPassportPayloadModel.java");
        String pageModel = read("src/main/java/com/example/panel/passports/api/ObjectPassportPageModelAssembler.java");
        assertTrue(listQuery.contains("item.put(\"title_photo_url\""));
        assertTrue(listQuery.contains("item.put(\"deleted\""));
        assertTrue(payloadModel.contains("\"удален\".equals(status) || \"deleted\".equals(status)"));
        assertTrue(pageModel.contains("\"Удалён\""));
    }
}
