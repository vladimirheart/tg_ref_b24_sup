package com.example.panel.security;

import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

/** Models the atomic PostgreSQL rate counter; the real guard/filter stay enabled. */
final class PublicAuthRateLimitJdbcFixture {
    static void install(JdbcTemplate jdbc) {
        Map<String, Integer> hits = new HashMap<>();
        when(jdbc.queryForObject(contains("public_auth_rate_limits"), eq(Integer.class), anyString(), anyString(), anyLong()))
                .thenAnswer(call -> hits.merge(call.getArgument(2) + ":" + call.getArgument(3) + ":" + call.getArgument(4), 1, Integer::sum));
    }
    private PublicAuthRateLimitJdbcFixture() {}
}
