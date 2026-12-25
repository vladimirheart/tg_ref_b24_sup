package com.example.panel.controller;

import com.example.panel.entity.ClientStatus;
import com.example.panel.repository.*;
import com.example.panel.security.SecurityConfig;
import com.example.panel.service.NotificationService;
import com.example.panel.service.PanelUserPhotoService;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ClientProfileApiController.class)
@Import(SecurityConfig.class)
class ClientProfileStatusWebMvcTest {
    @Autowired MockMvc mvc;
    @MockitoBean(name="jdbcTemplate") JdbcTemplate jdbc;
    @MockitoBean(name="usersJdbcTemplate") JdbcTemplate users;
    @MockitoBean ClientStatusRepository statuses;
    @MockitoBean ClientPhoneRepository phones;
    @MockitoBean ChannelRepository channels;
    @MockitoBean NotificationService notifications;
    @MockitoBean PanelUserPhotoService photos;
    static final String URL="/api/clients/42/status";

    @Test void pagePermissionAndCsrfRemainRequired() throws Exception {
        mvc.perform(post(URL).with(csrf()).with(user("other").authorities(()->"PAGE_SETTINGS"))
                .contentType("application/json").content("{\"client_status\":\"VIP\"}")) .andExpect(status().isForbidden());
        mvc.perform(post(URL).with(user("operator").authorities(()->"PAGE_CLIENTS"))
                .contentType("application/json").content("{\"client_status\":\"VIP\"}")) .andExpect(status().isForbidden());
        verifyNoInteractions(statuses, notifications);
    }
    @Test void clearingStatusProducesSuccessfulJsonWithAnExplicitNull() throws Exception {
        when(statuses.findById(42L)).thenReturn(Optional.empty());
        when(statuses.save(any(ClientStatus.class))).thenAnswer(invocation->invocation.getArgument(0));
        mvc.perform(post(URL).with(csrf()).with(user("operator").authorities(()->"PAGE_CLIENTS"))
                .contentType("application/json").content("{\"client_status\":null}"))
                .andExpect(status().isOk()).andExpect(content().json("{\"ok\":true,\"client_status\":null}"));
        verify(statuses).save(argThat(value->value.getUserId()==42L && value.getStatus()==null
                && value.getUpdatedAt()!=null && "operator".equals(value.getUpdatedBy())));
    }
}
