package com.example.panel.ui;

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
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import static org.assertj.core.api.Assertions.assertThat;

/** Изолированный render настоящих паспортов для browser QA, без рабочей БД. */
class WideWorkspaceRenderTest {
    @Test void renderPassportListAndDetailWithSharedNavigation() throws Exception {
        var resolver=new FileTemplateResolver();
        resolver.setPrefix(Path.of("src/main/resources/templates").toAbsolutePath()+"/");
        resolver.setSuffix(".html");resolver.setCharacterEncoding("UTF-8");
        var engine=new SpringTemplateEngine();engine.setTemplateResolver(resolver);
        for(String page:List.of("list","detail")) {
            var servlet=new MockServletContext();
            var request=new MockHttpServletRequest(servlet);request.setRequestURI("/object-passports"+(page.equals("detail")?"/42":""));
            var exchange=JakartaServletWebApplication.buildApplication(servlet).buildExchange(request,new MockHttpServletResponse());
            Map<String,Object> model=new HashMap<>();
            model.put("sidebarUserDisplayName","Анна Смирнова");model.put("sidebarUserUsername","anna");
            model.put("uiPreferencesBootstrap",Map.of());model.put("uiPreferencesSyncEnabled",false);
            model.put("_csrf",new DefaultCsrfToken("X-CSRF-TOKEN","_csrf","fixture"));
            model.put("itEquipmentCatalog",List.of());model.put("statuses",List.of("Активен","Удалён"));
            model.put("parameterValues",Map.of());model.put("passportEditMode",false);model.put("passportCreateMode",false);
            for(String flag:List.of("canViewDialogs","canManageTasks","canViewClients","canViewDashboard","canViewSettings","canViewIncidents","canEditKnowledgeBase","canViewAiOps","canViewPassports","canViewScopedAiSources"))model.put(flag,true);
            model.put("items",List.of(
                passport(42,"Центральная","Москва","Активен",false),
                passport(43,"Южная","Адлер","Активен",false),
                passport(44,"Архивная","Москва","Удалён",true)));
            String html=engine.process("passports/"+page,new WebContext(exchange,Locale.forLanguageTag("ru"),model));
            assertThat(html).doesNotContain("th:replace","th:each").contains("data-ui-page=\"passports\"","notification-sounds.js?v=20261210-polish-366","data-ui-tooltip");
            var output=Path.of("target/wide-ui-rendered/passports/"+page+".html");
            Files.createDirectories(output.getParent());Files.writeString(output,html);
        }
    }
    private Map<String,Object> passport(int id,String name,String city,String status,boolean deleted) {
        Map<String,Object> row=new HashMap<>();
        row.put("id",id);row.put("department",name);row.put("city",city);row.put("business","БлинБери");
        row.put("status",status);row.put("location_address","улица Центральная, 15");
        row.put("appeals_count",12);row.put("deleted",deleted);row.put("title_photo_url",null);
        return row;
    }
}
