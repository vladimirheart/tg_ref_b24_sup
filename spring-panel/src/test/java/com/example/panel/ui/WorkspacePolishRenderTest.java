package com.example.panel.ui;

import com.example.panel.model.clients.*;
import com.example.panel.service.KnowledgeNoteService;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import static org.assertj.core.api.Assertions.assertThat;

class WorkspacePolishRenderTest {
    @Test void renderRealMonitoringClientAndNoteScreens() throws Exception {
        var resolver=new FileTemplateResolver();resolver.setPrefix(Path.of("src/main/resources/templates").toAbsolutePath()+"/");
        resolver.setSuffix(".html");resolver.setCharacterEncoding("UTF-8");var engine=new SpringTemplateEngine();engine.setTemplateResolver(resolver);
        for(String page:List.of("analytics/certificates","analytics/rms-control","clients/profile","knowledge/note-editor","knowledge/embedded-note-editor")) {
            var servlet=new MockServletContext();var request=new MockHttpServletRequest(servlet);request.setRequestURI("/fixture");
            var exchange=JakartaServletWebApplication.buildApplication(servlet).buildExchange(request,new MockHttpServletResponse());
            Map<String,Object> vars=new HashMap<>();
            vars.put("sidebarUserDisplayName","Анна Смирнова");vars.put("sidebarUserUsername","anna");vars.put("uiPreferencesBootstrap",Map.of());vars.put("uiPreferencesSyncEnabled",false);
            vars.put("_csrf",new DefaultCsrfToken("X-CSRF-TOKEN","_csrf","fixture"));
            for(String flag:List.of("canViewDialogs","canManageTasks","canViewClients","canViewDashboard","canViewSettings","canViewIncidents","canEditKnowledgeBase","canViewAiOps","canViewPassports","canViewScopedAiSources","canLinkPassports"))vars.put(flag,true);
            vars.put("profile",new ClientProfile(new ClientProfileHeader(55L,"employee","Клиент",7L,"Telegram","telegram","telegram","Telegram","ID","ID"),new ClientProfileStats(3,2,1,90,"1 ч 30 мин"),
                List.of(ticket("1","2026-12-01T22:30:00Z","2026-12-01T23:30:00Z","resolved","Касса"),ticket("2","2026-12-09T08:00:00+03:00",null,"pending","Сеть"),ticket("3",null,null,"pending","<img src=x onerror=alert(1)>")),
                new ClientBlacklistInfo(false,false,null,null,null,null),null,List.of(),0,"VIP",List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),List.of()));
            vars.put("clientStatuses",List.of("VIP", "Обычный"));vars.put("clientStatusColors",Map.of("VIP", "#16a085", "Обычный", "#d35400"));
            vars.put("note",new KnowledgeNoteService.NoteDetails(42L,"Тестовая заметка","Текст заметки\n[Инструкция.pdf](/api/attachments/knowledge-base/a.pdf)\n![Фото](/api/attachments/knowledge-base/a.png)",Map.of("Номер","15"),Set.of(),Set.of(),"anna","anna",null,null));
            vars.put("embeddedNoteEditor",page.contains("embedded"));vars.put("noteEditorContext","a".repeat(32));vars.put("articles",List.of());vars.put("passports",List.of());vars.put("locationOptions",List.of());vars.put("selectedLocationNames",Set.of());
            String html=engine.process(page.contains("embedded")?"knowledge/note-editor":page,new WebContext(exchange,Locale.forLanguageTag("ru"),vars));
            assertThat(html).doesNotContain("th:replace","th:each").contains("data-ui-tooltip");
            var output=Path.of("target/polish-366-rendered/"+page+".html");Files.createDirectories(output.getParent());Files.writeString(output,html);
        }
    }
    private ClientProfileTicket ticket(String id,String created,String resolved,String status,String category) {
        return new ClientProfileTicket(id,id,"Бизнес","Москва","Магазин","Центральная","Описание",created,status,resolved,category,null,"Telegram",7L,"/dialogs?ticketId="+id+"&channelId=7");
    }
}
