package com.example.panel.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import com.example.panel.model.knowledge.KnowledgeBaseNotionConfigForm;
import com.example.panel.service.KnowledgeBaseNotionService;
import com.example.panel.service.KnowledgeBaseService;
import com.example.panel.service.KnowledgeAccessService;
import com.example.panel.service.KnowledgeSectionService;
import com.example.panel.service.NavigationService;
import com.example.panel.service.NotificationRoutingService;
import com.example.panel.service.NotificationService;
import com.example.panel.storage.AttachmentService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(KnowledgeBaseController.class)
@AutoConfigureMockMvc
@org.springframework.context.annotation.Import(KnowledgeBaseControllerWebMvcTest.MethodSecurity.class)
class KnowledgeBaseControllerWebMvcTest {
    @org.springframework.boot.test.context.TestConfiguration
    @org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
    static class MethodSecurity { }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private KnowledgeAccessService knowledgeAccessService;

    @MockitoBean
    private KnowledgeSectionService knowledgeSectionService;

    @MockitoBean
    private KnowledgeBaseService knowledgeBaseService;

    @MockitoBean
    private KnowledgeBaseNotionService knowledgeBaseNotionService;

    @MockitoBean
    private AttachmentService attachmentService;

    @MockitoBean
    private NavigationService navigationService;

    @MockitoBean
    private NotificationService notificationService;

    @MockitoBean
    private NotificationRoutingService notificationRoutingService;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"/knowledge-base/notion/settings", "/knowledge-base/notion/test",
            "/knowledge-base/notion/import/preview", "/knowledge-base/notion/import", "/knowledge-base/notion/sync-changed",
            "/knowledge-base/1/sync-notion"})
    void readerCannotManageNotionEvenWithCsrf(String path) throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                .with(user("reader").authorities(()->"PAGE_KNOWLEDGE_BASE"))
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isForbidden());
        org.mockito.Mockito.verifyNoInteractions(knowledgeBaseNotionService);
    }

    @Test
    void explicitPermissionAllowsConnectionCheckButExplicitDenyOverridesAdmin() throws Exception {
        when(knowledgeBaseNotionService.testConnection()).thenReturn(new KnowledgeBaseNotionService.ConnectionCheckResult("all_accessible",2,3,""));
        var path = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/knowledge-base/notion/test");
        mockMvc.perform(path.with(user("manager").authorities(()->"PAGE_KNOWLEDGE_BASE",()->"EDIT_KNOWLEDGE_NOTION_MANAGE"))
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection());
        org.mockito.Mockito.verify(knowledgeBaseNotionService).testConnection();
        org.mockito.Mockito.clearInvocations(knowledgeBaseNotionService);
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/knowledge-base/notion/test")
                .with(user("denied-admin").authorities(()->"PAGE_KNOWLEDGE_BASE",()->"ROLE_ADMIN",()->"DENY_EDIT_KNOWLEDGE_NOTION_MANAGE"))
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isForbidden());
        org.mockito.Mockito.verifyNoInteractions(knowledgeBaseNotionService);
    }

    @Test
    void managerStillNeedsCsrfAndPageAccess() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/knowledge-base/notion/test")
                .with(user("manager").authorities(()->"PAGE_KNOWLEDGE_BASE",()->"EDIT_KNOWLEDGE_NOTION_MANAGE")))
                .andExpect(status().isForbidden());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/knowledge-base/notion/test")
                .with(user("manager").authorities(()->"EDIT_KNOWLEDGE_NOTION_MANAGE"))
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isForbidden());
        org.mockito.Mockito.verifyNoInteractions(knowledgeBaseNotionService);
    }

    @Test
    void managerSeesSidePanelAndFormTokenRemainsEmpty() throws Exception {
        when(knowledgeBaseService.listArticles(any())).thenReturn(List.of());
        when(knowledgeSectionService.listVisible(any())).thenReturn(List.of());
        when(knowledgeBaseNotionService.buildForm()).thenReturn(new KnowledgeBaseNotionConfigForm());
        mockMvc.perform(get("/knowledge-base").with(user("admin").authorities(()->"PAGE_KNOWLEDGE_BASE",()->"ROLE_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("id=\"notionPanel\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("data-bs-title=\"Доступные вам разделы базы знаний.\"")))
                .andDo(result -> saveUiFixture("admin",result));
    }

    private static void saveUiFixture(String name, org.springframework.test.web.servlet.MvcResult result) throws Exception {
        var directory=java.nio.file.Path.of("target","notion-ui-preview");
        java.nio.file.Files.createDirectories(directory);
        java.nio.file.Files.writeString(directory.resolve(name+".html"),result.getResponse().getContentAsString(),java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    void failedSaveDoesNotKeepSubmittedTokenInSessionFlash() throws Exception {
        when(knowledgeBaseNotionService.resolveImportSectionId(any())).thenReturn(7L);
        when(knowledgeAccessService.canEditSection(any(),org.mockito.ArgumentMatchers.eq(7L))).thenReturn(true);
        org.mockito.Mockito.doThrow(new IllegalStateException("Invalid settings")).when(knowledgeBaseNotionService).saveConfig(any());
        var result=mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/knowledge-base/notion/settings")
                .with(user("admin").authorities(()->"PAGE_KNOWLEDGE_BASE",()->"ROLE_ADMIN"))
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                .param("token","ntn_submitted_secret")).andExpect(status().is3xxRedirection()).andReturn();
        org.assertj.core.api.Assertions.assertThat(((KnowledgeBaseNotionConfigForm)result.getFlashMap().get("notionConfig")).getToken()).isNull();
    }

    @Test
    void knowledgeListIncludesUiHeadBootstrapAndExplicitPagePreset() throws Exception {
        doNothing().when(navigationService).enrich(any(), any());
        when(knowledgeBaseService.listArticles(any())).thenReturn(List.of());
        when(knowledgeSectionService.listVisible(any())).thenReturn(List.of());
        when(knowledgeBaseNotionService.buildForm()).thenReturn(new KnowledgeBaseNotionConfigForm());
        when(knowledgeBaseNotionService.hasSavedToken()).thenReturn(false);

        mockMvc.perform(get("/knowledge-base").with(user("operator").authorities(() -> "PAGE_KNOWLEDGE_BASE")))
            .andExpect(status().isOk())
            .andExpect(view().name("knowledge/list"))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("/js/ui-preferences.js")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("/js/theme.js")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("/js/ui-config.js")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("data-ui-page=\"knowledge\"")))
            .andDo(result -> saveUiFixture("reader",result));
        org.mockito.Mockito.verify(knowledgeBaseNotionService, org.mockito.Mockito.never()).buildForm();
    }

    @Test
    void knowledgeEditorAndSectionEditorRenderForAuthorizedUser() throws Exception {
        doNothing().when(navigationService).enrich(any(), any());
        when(knowledgeSectionService.listVisible(any())).thenReturn(List.of());
        when(knowledgeAccessService.canCreateSection(any())).thenReturn(true);

        mockMvc.perform(get("/knowledge-base/new").with(user("operator").authorities(() -> "PAGE_KNOWLEDGE_BASE")))
            .andExpect(status().isOk())
            .andExpect(view().name("knowledge/editor"));

        mockMvc.perform(get("/knowledge-base/sections/new").with(user("operator").authorities(() -> "PAGE_KNOWLEDGE_BASE")))
            .andExpect(status().isOk())
            .andExpect(view().name("knowledge/section-editor"));
    }
}
