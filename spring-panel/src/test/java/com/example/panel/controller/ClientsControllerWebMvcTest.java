package com.example.panel.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import com.example.panel.config.MultibusinessFeatureFlags;
import com.example.panel.model.clients.*;
import com.example.panel.repository.PanelUserRepository;
import com.example.panel.service.ClientsService;
import com.example.panel.service.NavigationService;
import com.example.panel.service.PanelUserPhotoService;
import com.example.panel.service.PermissionService;
import com.example.panel.service.SharedConfigService;
import com.example.panel.service.UnblockRequestService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ClientsController.class)
@AutoConfigureMockMvc
@Import({NavigationService.class,ClientsControllerWebMvcTest.MethodSecurity.class})
class ClientsControllerWebMvcTest {
    @org.springframework.boot.test.context.TestConfiguration
    @org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
    static class MethodSecurity {}


    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ClientsService clientsService;

    @MockitoBean
    private SharedConfigService sharedConfigService;

    @MockitoBean
    private PermissionService permissionService;

    @MockitoBean
    private PanelUserRepository panelUserRepository;

    @MockitoBean
    private UnblockRequestService unblockRequestService;

    @MockitoBean
    private PanelUserPhotoService panelUserPhotoService;

    @MockitoBean
    private MultibusinessFeatureFlags multibusinessFlags;

    @Test
    void clientsPageIncludesUiHeadBootstrapAndExplicitPagePreset() throws Exception {
        when(clientsService.loadClientPage(null, null)).thenReturn(new ClientsService.ClientListPage(List.of(), 0, 0));
        when(sharedConfigService.loadSettings()).thenReturn(Map.of());
        when(permissionService.hasAuthority(any(), any())).thenReturn(false);
        when(panelUserRepository.findByUsernameIgnoreCase("operator")).thenReturn(Optional.empty());
        when(panelUserPhotoService.resolveUrl(any(), any())).thenReturn("/avatar_default.svg");

        mockMvc.perform(get("/clients").with(user("operator").authorities(() -> "PAGE_CLIENTS")))
            .andExpect(status().isOk())
            .andExpect(view().name("clients/index"))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("/js/ui-preferences.js")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("/js/theme.js")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("/js/ui-config.js")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("data-ui-page=\"clients\"")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("/unblock-requests")));
    }

    @Test
    void filteredClientsKeepGlobalCountsAndRenderTwoLineDates() throws Exception {
        var client = new ClientListItem(55L, "client55", "Владимир", "Telegram", 2L, 10,
            "10 мин", "07.12.2026 09:05", "07.12.2026 10:30", "vip", "CL-55", true, false);
        when(clientsService.loadClientPage("1", "vip")).thenReturn(new ClientsService.ClientListPage(List.of(client), 9, 3));
        when(sharedConfigService.loadSettings()).thenReturn(Map.of());
        when(permissionService.hasAuthority(any(), any())).thenReturn(false);
        when(panelUserRepository.findByUsernameIgnoreCase("operator")).thenReturn(Optional.empty());
        when(panelUserPhotoService.resolveUrl(any(), any())).thenReturn("/avatar_default.svg");
        String html = mockMvc.perform(get("/clients").param("blacklist", "1").param("client_status", "vip")
                .with(user("operator").authorities(() -> "PAGE_CLIENTS")))
            .andExpect(status().isOk()).andExpect(view().name("clients/index"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.model().attribute("totalClients", 9L))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.model().attribute("blacklistedClients", 3L))
            .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(html).contains("class=\"client-contact-date__day\">07.12.2026</span>",
            "class=\"client-contact-date__time\">09:05</span>", "has-active-filter", "clientsSearchToggle");
    }

    @Test
    void boundedDirectoryRendersGlobalNavigationAndLoadingState() throws Exception {
        var rows=java.util.stream.LongStream.rangeClosed(1,20).mapToObj(id->new ClientListItem(id,"user"+id,"Клиент "+id,"Telegram",1,60,"1 ч",
            "10.12.2026 10:00","10.12.2026 11:00",null,"CL-"+id,false,false)).toList();
        when(clientsService.loadClientPage(null,null)).thenReturn(new ClientsService.ClientListPage(rows,41,2,41,1,20,3));
        when(sharedConfigService.loadSettings()).thenReturn(Map.of());when(permissionService.hasAuthority(any(),any())).thenReturn(false);
        when(panelUserRepository.findByUsernameIgnoreCase("operator")).thenReturn(Optional.empty());
        when(panelUserPhotoService.resolveUrl(any(),any())).thenReturn("/avatar_default.svg");
        var html=mockMvc.perform(get("/clients").with(user("operator").authorities(()->"PAGE_CLIENTS")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(html).contains("clients-directory.js","clientDirectoryBusy","page=2","Страница 1 из 3");
        Files.writeString(Path.of("target/audit-377-rendered-clients.html"),html);
    }

    @Test void analyticsUsesFullPopulationAndRequiresTheClientPagePermission() throws Exception {
        when(clientsService.loadClientAnalytics(55,null,null,"")).thenReturn(Map.of("total",41,"closed",1,"active",0));
        mockMvc.perform(get("/api/clients/55/analytics").with(user("operator").authorities(()->"PAGE_CLIENTS")))
            .andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.total").value(41));
        mockMvc.perform(get("/api/clients/55/analytics").with(user("other").authorities(()->"PAGE_DIALOGS"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/clients/55/analytics").param("from","2026-12-03").param("to","2026-12-02")
            .with(user("operator").authorities(()->"PAGE_CLIENTS"))).andExpect(status().isBadRequest());
    }

    @Test
    void profileRendersDirectNormalAndGeneralLinksWithoutInventingOrphanLinks() throws Exception {
        when(sharedConfigService.loadSettings()).thenReturn(Map.of());
        when(permissionService.hasAuthority(any(), any())).thenReturn(false);
        when(panelUserRepository.findByUsernameIgnoreCase("operator")).thenReturn(Optional.empty());
        when(panelUserPhotoService.resolveUrl(any(), any())).thenReturn("/avatar_default.svg");
        when(clientsService.loadKnownClientStatuses()).thenReturn(List.of());
        String normal = "/dialogs?ticketId=normal%26id&channelId=7";
        String general = "/general-dialog-work/" + "a".repeat(32);
        var profile = new ClientProfile(
            new ClientProfileHeader(55L,"employee","Сотрудник",7L,"Telegram","telegram","telegram","Telegram","ID","ID"),
            new ClientProfileStats(3,0,3,0,"0 мин"),
            List.of(profileTicket("normal&id","42",normal),profileTicket("general","43",general),profileTicket("orphan","44",null)),
            new ClientBlacklistInfo(false,false,null,null,null,null),null,List.of(),0,"",List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),List.of());
        when(clientsService.loadClientProfile(55)).thenReturn(Optional.of(profile));
        String html = mockMvc.perform(get("/client/55").with(user("operator").authorities(() -> "PAGE_CLIENTS")))
            .andExpect(status().isOk()).andExpect(view().name("clients/profile"))
            .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(html).contains("href=\"/dialogs?ticketId=normal%26id&amp;channelId=7\"", "href=\""+general+"\"");
        assertThat(html.split("data-client-ticket-open",-1)).hasSize(3);
        assertThat(html).contains("data-dialog-url=\"/dialogs?ticketId=normal%26id&amp;channelId=7\"")
            .doesNotContain("data-ticket-id=\"general\"", "data-ticket-id=\"orphan\"", "ticketId=orphan");
        Path capture = Path.of("target/298-rendered-profile.html");
        Files.createDirectories(capture.getParent());
        Files.writeString(capture,html);
        var reopened=mockMvc.perform(get("/client/55").param("ticket_page","1").with(user("operator").authorities(()->"PAGE_CLIENTS")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(reopened).contains("id=\"clientTicketsCollapse\" class=\"collapse show\"").contains("#clientTicketsCollapse");
    }

    private ClientProfileTicket profileTicket(String id,String number,String url) {
        return new ClientProfileTicket(id,number,"Бизнес","Москва","Магазин","Локация","Проблема",null,"pending",null,"Тема",null,"Telegram",7L,url);
    }
}
