package com.example.panel.controller;

import com.example.panel.support.PostgresqlIntegrationTestSupport;
import com.example.panel.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NotificationApiIntegrationTest extends PostgresqlIntegrationTestSupport {

    private static Path dbFile;
    private static Path sharedConfigDir;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private NotificationService notificationService;
    @Autowired @org.springframework.beans.factory.annotation.Qualifier("userDetailsService")
    private org.springframework.security.core.userdetails.UserDetailsService fixtureIdentities;

    @BeforeEach
    void clean() {
        for(String name:java.util.List.of("operator.main","other.user","watcher_peer","watcher_owner","watcher_active"," watcher_peer ","operator")) {
            jdbcTemplate.update("INSERT INTO users(username,password,enabled,is_blocked) SELECT ?,'fixture',TRUE,FALSE WHERE NOT EXISTS(SELECT 1 FROM users WHERE lower(username)=lower(?))",name,name);
        }
        jdbcTemplate.update("DELETE FROM notifications");
        jdbcTemplate.update("DELETE FROM ticket_active");
        jdbcTemplate.update("DELETE FROM ticket_responsibles");
    }

    @Test
    void notificationsApiReflectsUnreadLifecycleForAuthenticatedIdentity() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO notifications (user_identity, text, url, is_read, created_at) VALUES (?,?,?,?,CAST(? AS TIMESTAMPTZ))",
                "operator.main", "Первое уведомление", "/dialogs?ticketId=T-100", false, "2026-05-20 07:00:00.000"
        );
        jdbcTemplate.update(
                "INSERT INTO notifications (user_identity, text, url, is_read, created_at) VALUES (?,?,?,?,CAST(? AS TIMESTAMPTZ))",
                "operator.main", "Уже прочитано", "/dialogs?ticketId=T-101", true, "2026-05-20 07:01:00.000"
        );
        jdbcTemplate.update(
                "INSERT INTO notifications (user_identity, text, url, is_read, created_at) VALUES (?,?,?,?,CAST(? AS TIMESTAMPTZ))",
                "other.user", "Чужое уведомление", "/dialogs?ticketId=T-999", false, "2026-05-20 07:02:00.000"
        );
        Long unreadId = jdbcTemplate.queryForObject(
                "SELECT id FROM notifications WHERE user_identity = ? AND is_read = FALSE ORDER BY id DESC LIMIT 1",
                Long.class,
                "operator.main"
        );

        mockMvc.perform(get("/api/notifications").with(user(boundPrincipal("Operator.Main"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].text").value("Уже прочитано"))
                .andExpect(jsonPath("$.items[0].read").value(true))
                .andExpect(jsonPath("$.items[1].text").value("Первое уведомление"))
                .andExpect(jsonPath("$.items[1].read").value(false));

        mockMvc.perform(get("/api/notifications/unread_count").with(user(boundPrincipal("Operator.Main"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.unread").value(1));

        mockMvc.perform(post("/api/notifications/" + unreadId + "/read").with(csrf()).with(user(boundPrincipal("Operator.Main"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        mockMvc.perform(get("/api/notifications/unread_count").with(user(boundPrincipal("Operator.Main"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unread").value(0));

        Boolean readFlag = jdbcTemplate.queryForObject(
                "SELECT is_read FROM notifications WHERE id = ?",
                Boolean.class,
                unreadId
        );
        assertThat(readFlag).isTrue();
    }

    @Test
    void markAsReadDoesNotTouchNotificationOfAnotherIdentity() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO notifications (user_identity, text, url, is_read, created_at) VALUES (?,?,?,?,CURRENT_TIMESTAMP)",
                "watcher_peer", "Уведомление для peer", "/dialogs?ticketId=T-201", false
        );
        Long peerNotificationId = jdbcTemplate.queryForObject(
                "SELECT id FROM notifications WHERE user_identity = ? ORDER BY id DESC LIMIT 1",
                Long.class,
                "watcher_peer"
        );

        mockMvc.perform(post("/api/notifications/" + peerNotificationId + "/read").with(csrf())
                        .with(user(boundPrincipal("watcher_owner"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        mockMvc.perform(get("/api/notifications/unread_count").with(user(boundPrincipal("watcher_peer"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unread").value(1));

        Boolean readFlag = jdbcTemplate.queryForObject(
                "SELECT is_read FROM notifications WHERE id = ?",
                Boolean.class,
                peerNotificationId
        );
        assertThat(readFlag).isFalse();
    }

    @Test
    void markAllAsReadTouchesOnlyCurrentIdentityAndReturnsUpdatedCount() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO notifications (user_identity, text, url, is_read, created_at) VALUES (?,?,?,?,CAST(? AS TIMESTAMPTZ))",
                "watcher_peer", "Первое peer уведомление", "/dialogs?ticketId=T-301", false, "2026-05-21 08:00:00.000"
        );
        jdbcTemplate.update(
                "INSERT INTO notifications (user_identity, text, url, is_read, created_at) VALUES (?,?,?,?,CAST(? AS TIMESTAMPTZ))",
                "watcher_peer", "Второе peer уведомление", "/dialogs?ticketId=T-302", false, "2026-05-21 08:01:00.000"
        );
        jdbcTemplate.update(
                "INSERT INTO notifications (user_identity, text, url, is_read, created_at) VALUES (?,?,?,?,CAST(? AS TIMESTAMPTZ))",
                "watcher_peer", "Уже прочитано", "/dialogs?ticketId=T-303", true, "2026-05-21 08:02:00.000"
        );
        jdbcTemplate.update(
                "INSERT INTO notifications (user_identity, text, url, is_read, created_at) VALUES (?,?,?,?,CAST(? AS TIMESTAMPTZ))",
                "watcher_owner", "Чужое уведомление", "/dialogs?ticketId=T-399", false, "2026-05-21 08:03:00.000"
        );

        mockMvc.perform(post("/api/notifications/read-all").with(csrf())
                        .with(user(boundPrincipal("watcher_peer"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.updated").value(2));

        mockMvc.perform(get("/api/notifications/unread_count").with(user(boundPrincipal("watcher_peer"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unread").value(0));

        mockMvc.perform(get("/api/notifications/unread_count").with(user(boundPrincipal("watcher_owner"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unread").value(1));

        Boolean ownerReadFlag = jdbcTemplate.queryForObject(
                "SELECT is_read FROM notifications WHERE user_identity = ?",
                Boolean.class,
                "watcher_owner"
        );
        assertThat(ownerReadFlag).isFalse();
    }

    @Test
    void markAllAsReadDoesNotPreventNextNotificationRearmForSameIdentity() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO notifications (user_identity, text, url, is_read, created_at) VALUES (?,?,?,?,CAST(? AS TIMESTAMPTZ))",
                "watcher_peer", "Старое unread уведомление", "/dialogs?ticketId=T-311", false, "2026-05-21 09:00:00.000"
        );

        mockMvc.perform(post("/api/notifications/read-all").with(csrf())
                        .with(user(boundPrincipal("watcher_peer"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.updated").value(1));

        mockMvc.perform(get("/api/notifications/unread_count").with(user(boundPrincipal("watcher_peer"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unread").value(0));

        notificationService.notifyUsersExcluding(
                java.util.Set.of("watcher_peer"),
                null,
                "Новый follow-up после read-all",
                "/dialogs?ticketId=T-312"
        );

        mockMvc.perform(get("/api/notifications").with(user(boundPrincipal("watcher_peer"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].text").value("Новый follow-up после read-all"))
                .andExpect(jsonPath("$.items[0].read").value(false))
                .andExpect(jsonPath("$.items[1].text").value("Старое unread уведомление"))
                .andExpect(jsonPath("$.items[1].read").value(true));

        mockMvc.perform(get("/api/notifications/unread_count").with(user(boundPrincipal("watcher_peer"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unread").value(1));
    }

    @Test
    void anonymousRequestsCannotReadOrMutateAnyNotifications() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO notifications (user_identity, text, url, is_read, created_at) VALUES (?,?,?,?,CURRENT_TIMESTAMP)",
                "all", "Общее уведомление", "/dialogs?ticketId=T-ALL", false
        );
        jdbcTemplate.update(
                "INSERT INTO notifications (user_identity, text, url, is_read, created_at) VALUES (?,?,?,?,CURRENT_TIMESTAMP)",
                "operator", "Личное уведомление", "/dialogs?ticketId=T-PRIVATE", false
        );
        Long allNotificationId = jdbcTemplate.queryForObject(
                "SELECT id FROM notifications WHERE user_identity = ? ORDER BY id DESC LIMIT 1",
                Long.class,
                "all"
        );

        var before=jdbcTemplate.queryForList("SELECT * FROM notifications ORDER BY id");
        mockMvc.perform(get("/api/notifications")).andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/api/notifications/unread_count")).andExpect(status().is3xxRedirection());
        mockMvc.perform(post("/api/notifications/"+allNotificationId+"/read").with(csrf())).andExpect(status().is3xxRedirection());
        mockMvc.perform(post("/api/notifications/read-all").with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(jdbcTemplate.queryForList("SELECT * FROM notifications ORDER BY id")).isEqualTo(before);
    }

    @Test
    void notifyUsersExcludingBridgesRuntimeNotificationsToApiWithDedupAndExclusion() throws Exception {
        notificationService.notifyUsersExcluding(
                java.util.Set.of(" watcher_peer ", "watcher_active", "WATCHER_owner", "watcher_peer", "WATCHER_PEER"),
                "WATCHER_owner",
                "  Новый ответ в обращении T-NOTIFY-500  ",
                " /dialogs?ticketId=T-NOTIFY-500 "
        );

        mockMvc.perform(get("/api/notifications").with(user(boundPrincipal("watcher_peer"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].text").value("Новый ответ в обращении без присвоенного номера"))
                .andExpect(jsonPath("$.items[0].url").value("/dialogs?ticketId=T-NOTIFY-500"))
                .andExpect(jsonPath("$.items[0].read").value(false));

        mockMvc.perform(get("/api/notifications").with(user(boundPrincipal("watcher_active"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].text").value("Новый ответ в обращении без присвоенного номера"));

        mockMvc.perform(get("/api/notifications").with(user(boundPrincipal("watcher_owner"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());

        Long spacedId = jdbcTemplate.queryForObject("SELECT id FROM notifications WHERE user_identity=' watcher_peer '", Long.class);
        Long plainId = jdbcTemplate.queryForObject("SELECT id FROM notifications WHERE user_identity='watcher_peer'", Long.class);
        assertThat(spacedId).isNotEqualTo(plainId);
        assertThat(jdbcTemplate.queryForList("SELECT user_identity FROM notifications", String.class))
                .containsExactlyInAnyOrder(" watcher_peer ", "watcher_peer", "watcher_active");
        mockMvc.perform(get("/api/notifications").with(user(boundPrincipal(" watcher_peer "))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(spacedId));
    }

    private com.example.panel.security.PanelUserPrincipal boundPrincipal(String username) {
        return com.example.panel.support.BoundPanelActorFixture.principal(fixtureIdentities, username);
    }
}
