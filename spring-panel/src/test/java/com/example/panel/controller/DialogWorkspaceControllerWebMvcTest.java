package com.example.panel.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.panel.service.DialogWorkspaceService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(DialogWorkspaceController.class)
@AutoConfigureMockMvc
class DialogWorkspaceControllerWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DialogWorkspaceService dialogWorkspaceService;

    @Test
    void workspaceDelegatesRequestEnvelopeToService() throws Exception {
        doReturn(ResponseEntity.ok(Map.of(
                "success", true,
                "ticketId", "T-300",
                "workspace", Map.of("permissions", Map.of("can_reply", true))
        )))
            .when(dialogWorkspaceService)
            .workspace(
                eq("T-300"),
                eq(44L),
                eq("messages,sla"),
                eq(25),
                eq("cursor-1"),
                any());

        mockMvc.perform(get("/api/dialogs/T-300/workspace")
                .param("channelId", "44")
                .param("include", "messages,sla")
                .param("limit", "25")
                .param("cursor", "cursor-1")
                .with(user("operator")))
            .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.ticketId").value("T-300"))
                .andExpect(jsonPath("$.workspace.permissions.can_reply").value(true));
    }

    @Test
    void workspaceDefaultsOptionalEnvelopeParamsToNull() throws Exception {
        doReturn(ResponseEntity.ok(Map.of(
                "success", true,
                "ticketId", "T-301",
                "meta", Map.of("limit", 50)
        )))
            .when(dialogWorkspaceService)
            .workspace(
                eq("T-301"),
                eq(null),
                eq(null),
                eq(null),
                eq(null),
                any());

        mockMvc.perform(get("/api/dialogs/T-301/workspace")
                .with(user("watcher_owner")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.ticketId").value("T-301"))
            .andExpect(jsonPath("$.meta.limit").value(50));

    }

    @Test
    void queryWorkspacePreservesExactTicketAndEnvelope() throws Exception {
        String ticketId = " T/100?&%# Ю ";
        doReturn(ResponseEntity.ok(Map.of("ticketId", ticketId, "success", true)))
                .when(dialogWorkspaceService)
                .workspace(eq(ticketId), eq(81L), eq("messages,sla"), eq(25), eq("cursor/next &?"), any());

        mockMvc.perform(get("/api/dialog-ticket/workspace")
                        .param("ticketId", ticketId)
                        .param("channelId", "81")
                        .param("include", "messages,sla")
                        .param("limit", "25")
                        .param("cursor", "cursor/next &?")
                        .with(user("operator")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketId").value(ticketId));

        verify(dialogWorkspaceService).workspace(eq(ticketId), eq(81L), eq("messages,sla"),
                eq(25), eq("cursor/next &?"), argThat(auth -> "operator".equals(auth.getName())));
    }

    @Test
    void queryWorkspaceDefaultsOptionalParamsAndPropagatesNotFound() throws Exception {
        doReturn(ResponseEntity.status(404).body(Map.of("success", false)))
                .when(dialogWorkspaceService)
                .workspace(eq(" null "), eq(null), eq(null), eq(null), eq(null), any());

        mockMvc.perform(get("/api/dialog-ticket/workspace")
                        .param("ticketId", " null ")
                        .with(user("operator")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));

        verify(dialogWorkspaceService).workspace(eq(" null "), eq(null), eq(null), eq(null),
                eq(null), argThat(auth -> "operator".equals(auth.getName())));
    }

    @Test
    void queryWorkspaceRequiresTicketId() throws Exception {
        mockMvc.perform(get("/api/dialog-ticket/workspace").with(user("operator")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(dialogWorkspaceService);
    }
}
