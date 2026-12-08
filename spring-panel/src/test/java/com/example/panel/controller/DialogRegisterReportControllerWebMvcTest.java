package com.example.panel.controller;
import com.example.panel.service.*;
import com.example.panel.security.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(DialogRegisterReportController.class)
@Import(SecurityConfig.class)
class DialogRegisterReportControllerWebMvcTest {
    @Autowired MockMvc mvc;
    @MockitoBean DialogRegisterReportService reports;
    @MockitoBean DialogRegisterDeliveryService delivery;
    @MockitoBean(name="usersJdbcTemplate") org.springframework.jdbc.core.JdbcTemplate users;
    @MockitoBean SharedConfigService shared;
    @MockitoBean PanelUserPhotoService photos;
    static final String REQUEST="{\"periodDays\":7,\"businessId\":null,\"status\":null}";
    @Test void reportingAndDialogPermissionsPermitPreviewAndCsvDownload() throws Exception {
        var date=LocalDate.of(2026,12,8);
        when(reports.load(any(),any(),anyBoolean())).thenReturn(new DialogRegisterReportService.Register(List.of(),0,date,date,1000));
        mvc.perform(post("/api/settings/report-register/preview").with(user("reporter").authorities(()->"PAGE_SETTINGS",()->"PAGE_DIALOGS",()->"EDIT_SETTINGS_REPORTING"))
                .with(csrf()).contentType("application/json").content(REQUEST)).andExpect(status().isOk()).andExpect(jsonPath("$.maximumRows").value(1000)).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(post("/api/settings/report-register/export").with(user("reporter").authorities(()->"PAGE_SETTINGS",()->"PAGE_DIALOGS",()->"EDIT_SETTINGS_REPORTING"))
                .with(csrf()).contentType("application/json").content(REQUEST)).andExpect(status().isOk()).andExpect(content().contentType("text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition","attachment; filename=appeals-2026-12-08-2026-12-08.csv"));
    }
    @Test void missingReportingGrantDeniesReadAndExport() throws Exception {
        mvc.perform(get("/api/settings/report-register/status").with(user("reporter").authorities(()->"PAGE_SETTINGS",()->"PAGE_DIALOGS"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/settings/report-register/export").with(user("reporter").authorities(()->"PAGE_SETTINGS",()->"PAGE_DIALOGS"))
                .with(csrf()).contentType("application/json").content(REQUEST)).andExpect(status().isForbidden());
        verifyNoInteractions(reports,delivery);
    }
    @Test void settingsRightNeverSubstitutesForDialogPageRight() throws Exception {
        mvc.perform(post("/api/settings/report-register/export").with(user("reporter").authorities(()->"PAGE_SETTINGS",()->"EDIT_SETTINGS_REPORTING"))
                .with(csrf()).contentType("application/json").content(REQUEST)).andExpect(status().isForbidden());verifyNoInteractions(reports);
    }
    @Test void csrfIsRequiredAndInvalidDatesNeverReachService() throws Exception {
        mvc.perform(post("/api/settings/report-register/preview").with(user("reporter").authorities(()->"PAGE_SETTINGS",()->"PAGE_DIALOGS",()->"EDIT_SETTINGS_REPORTING"))
                .contentType("application/json").content(REQUEST)).andExpect(status().isForbidden());
        mvc.perform(post("/api/settings/report-register/preview").with(user("reporter").authorities(()->"PAGE_SETTINGS",()->"PAGE_DIALOGS",()->"EDIT_SETTINGS_REPORTING"))
                .with(csrf()).contentType("application/json").content(REQUEST.replace(":7",":0"))).andExpect(status().isBadRequest());verifyNoInteractions(reports);
    }
}
