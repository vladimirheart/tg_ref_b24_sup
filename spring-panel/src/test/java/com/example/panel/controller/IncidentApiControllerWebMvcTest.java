package com.example.panel.controller;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.panel.service.IncidentOpsEscalationService;
import com.example.panel.service.IncidentOpsMetricsService;
import com.example.panel.service.IncidentRouteDeliveryDiagnosticsService;
import com.example.panel.service.IncidentService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(IncidentApiController.class)
@AutoConfigureMockMvc
@org.springframework.context.annotation.Import(IncidentApiControllerWebMvcTest.MethodSecurity.class)
class IncidentApiControllerWebMvcTest {
    @org.springframework.boot.test.context.TestConfiguration
    @org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
    static class MethodSecurity {}
    // Routing slices mock only account eligibility; the PostgreSQL/HTTP suite uses the real guard.
    @MockitoBean(name="sharedSystemAccessService") com.example.panel.service.SharedSystemAccessService sharedSystemAccessService;
    @org.junit.jupiter.api.BeforeEach void currentAccount() {
        org.mockito.Mockito.when(sharedSystemAccessService.canAccess(org.mockito.ArgumentMatchers.nullable(org.springframework.security.core.Authentication.class))).thenReturn(true);
    }


    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private IncidentService incidentService;

    @MockitoBean
    private IncidentOpsMetricsService incidentOpsMetricsService;

    @MockitoBean
    private IncidentOpsEscalationService incidentOpsEscalationService;

    @MockitoBean
    private IncidentRouteDeliveryDiagnosticsService incidentRouteDeliveryDiagnosticsService;

    @Test
    void listReturnsIncidentSummaries() throws Exception {
        when(incidentService.listIncidents("open", null, "ticket", "T-1", null, null, 20, null, null))
                .thenReturn(Map.of(
                        "success", true,
                        "items", List.of(Map.of("incident_key", "INC-1", "status", "open")),
                        "total", 1
                ));

        mockMvc.perform(get("/api/incidents")
                        .param("status", "open")
                        .param("relation_type", "ticket")
                        .param("relation_key", "T-1")
                        .param("limit", "20")
                        .with(user("operator").authorities(() -> "PAGE_DIALOGS")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.items[0].incident_key").value("INC-1"));
    }

    @Test
    void createDelegatesToIncidentService() throws Exception {
        when(incidentService.createIncident(anyMap(), eq("operator")))
                .thenReturn(Map.of(
                        "success", true,
                        "incident", Map.of("incident_key", "INC-77", "status", "open")
                ));

        mockMvc.perform(post("/api/incidents")
                        .with(user("operator").authorities(() -> "PAGE_DIALOGS"))
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "title": "Checkout degradation",
                                  "ticket_id": "T-77"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incident.incident_key").value("INC-77"));
    }

    @Test
    void pageParametersAreForwardedAndAccountGuardStillApplies() throws Exception {
        when(incidentService.listIncidents(null,null,null,null,"%_",null,null,3,20))
                .thenReturn(Map.of("success",true,"items",List.of(),"total",51,"pagination",Map.of("page",3,"page_size",20)));
        mockMvc.perform(get("/api/incidents").param("page","3").param("page_size","20").param("query","%_")
                        .with(user("operator").authorities(()->"PAGE_DIALOGS")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pagination.page").value(3));
        org.mockito.Mockito.verify(incidentService).listIncidents(null,null,null,null,"%_",null,null,3,20);
        org.mockito.Mockito.clearInvocations(incidentService);
        when(sharedSystemAccessService.canAccess(org.mockito.ArgumentMatchers.nullable(org.springframework.security.core.Authentication.class))).thenReturn(false);
        mockMvc.perform(get("/api/incidents").param("page","2").with(user("operator")))
                .andExpect(status().isForbidden());
        org.mockito.Mockito.verifyNoInteractions(incidentService);
    }

    @Test
    void updateDelegatesToIncidentService() throws Exception {
        when(incidentService.updateIncident(eq(77L), anyMap(), eq("operator")))
                .thenReturn(Map.of(
                        "success", true,
                        "incident", Map.of("incident_key", "INC-77", "status", "resolved")
                ));

        mockMvc.perform(patch("/api/incidents/77")
                        .with(user("operator").authorities(() -> "PAGE_TASKS"))
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "status": "resolved"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incident.status").value("resolved"));
    }
}
