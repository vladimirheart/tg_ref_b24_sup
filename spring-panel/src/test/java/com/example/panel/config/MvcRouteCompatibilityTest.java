package com.example.panel.config;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = MvcRouteCompatibilityTest.Endpoint.class, excludeFilters =
        @org.springframework.context.annotation.ComponentScan.Filter(type = org.springframework.context.annotation.FilterType.ASSIGNABLE_TYPE,
                classes = RestExceptionHandler.class))
@Import({MvcConfig.class, MvcRouteCompatibilityTest.Endpoint.class})
@AutoConfigureMockMvc(addFilters = false)
class MvcRouteCompatibilityTest {
    @Autowired MockMvc mvc;
    @RestController static class Endpoint {
        @GetMapping("/upgrade-route") String read(HttpServletRequest request) { return request.getRequestURI(); }
        @PostMapping("/upgrade-route") Map<String, String> write(@RequestBody Map<String, String> body) { return body; }
    }
    @Test void trailingSlashAliasesKeepTheOriginalUri() throws Exception {
        for (String uri : new String[]{"/upgrade-route", "/upgrade-route/"}) {
            mvc.perform(get(uri)).andExpect(status().isOk()).andExpect(content().string(uri));
            mvc.perform(post(uri).contentType("application/json").content("{\"text\":\"unchanged\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.text").value("unchanged"));
        }
    }
    @Test void requiredBodyAndHttpMethodsRemainEnforced() throws Exception {
        mvc.perform(post("/upgrade-route/").contentType("application/json")).andExpect(status().isBadRequest());
        mvc.perform(delete("/upgrade-route/")).andExpect(status().isMethodNotAllowed());
    }
}
