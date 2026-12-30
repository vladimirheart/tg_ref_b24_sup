package com.example.panel.controller;

import com.example.panel.model.clients.ClientListItem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import static org.assertj.core.api.Assertions.assertThat;

/** Real templates and fragments for isolated browser checks; no production API calls. */
class QuietScreensRenderTest {
    @Test void renderClientsIncidentsAndReportsWithProductionFragments() throws Exception {
        var resolver = new FileTemplateResolver();
        resolver.setPrefix(Path.of("src/main/resources/templates").toAbsolutePath() + "/");
        resolver.setSuffix(".html"); resolver.setCharacterEncoding("UTF-8");
        var engine = new SpringTemplateEngine(); engine.setTemplateResolver(resolver);
        for (String page : List.of("clients", "incidents", "dashboard")) {
            var servlet = new MockServletContext();
            var request = new MockHttpServletRequest(servlet); request.setRequestURI("/" + page);
            var exchange = JakartaServletWebApplication.buildApplication(servlet).buildExchange(request, new MockHttpServletResponse());
            Map<String, Object> model = new HashMap<>(Map.of(
                "sidebarUserDisplayName", "Анна Смирнова", "sidebarUserUsername", "anna",
                "uiPreferencesBootstrap", Map.of(), "uiPreferencesSyncEnabled", false,
                "activePage", page, "canViewAnalytics", true, "_csrf",
                new org.springframework.security.web.csrf.DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "fixture")));
            model.put("restaurants", List.of("Москва, Центральная", "Адлер, Голубые дали"));
            for (String flag : List.of("canViewDialogs", "canManageTasks", "canViewClients", "canViewDashboard", "canViewSettings", "canViewIncidents", "canEditKnowledgeBase", "canViewAiOps", "canViewPassports", "canViewScopedAiSources")) model.put(flag, true);
            model.put("clients", List.of(
                client(55, "Владимир", "02.12.2026 10:30", "07.12.2026 09:05", false),
                client(56, "Анна", "25.11.2026 08:15", "06.12.2026 18:25", true),
                client(57, "Ильнур", null, null, false)));
            model.put("totalClients", 3L); model.put("blacklistedClients", 1L);
            model.put("pendingUnblockRequests", 1); model.put("blacklistFilter", "");
            model.put("statusColors", Map.of("VIP", "#16a085", "Обычный", "#d35400"));
            String html = engine.process(page + "/index", new WebContext(exchange, Locale.forLanguageTag("ru"), model));
            assertThat(html).doesNotContain("th:replace", "th:each").contains("data-ui-page=\"" + page + "\"", "data-ui-tooltip");
            Path output = Path.of("target/quiet-screens-rendered/" + page + ".html");
            Files.createDirectories(output.getParent()); Files.writeString(output, html);
        }
    }
    private ClientListItem client(long id, String name, String first, String last, boolean blocked) {
        return new ClientListItem(id, "client" + id, name, "Telegram", 4, 125, "2 ч 5 мин", first, last,
            "VIP", "CL-" + id, blocked, false);
    }
}
