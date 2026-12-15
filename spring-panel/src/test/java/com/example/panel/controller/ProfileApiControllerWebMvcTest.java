package com.example.panel.controller;

import com.example.panel.service.UiPreferenceService;
import com.example.panel.security.PanelUserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProfileApiController.class)
@AutoConfigureMockMvc
class ProfileApiControllerWebMvcTest {

    private static final PanelUserPrincipal ACTOR = new PanelUserPrincipal(42L, "operator", "fixture", true, List.of());

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    @Qualifier("usersJdbcTemplate")
    private JdbcTemplate usersJdbcTemplate;

    @MockitoBean
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private UiPreferenceService uiPreferenceService;

    @Test
    void loadUiPreferencesReturnsServerBackedPayload() throws Exception {
        when(uiPreferenceService.loadForUser(org.mockito.ArgumentMatchers.any(org.springframework.security.core.Authentication.class)))
                .thenReturn(Map.of("theme", "dark", "themePalette", "catppuccin"));

        mockMvc.perform(get("/profile/ui-preferences")
                        .with(user(ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.preferences.theme").value("dark"))
                .andExpect(jsonPath("$.preferences.themePalette").value("catppuccin"));
    }

    @Test
    void loadUiPreferencesReturnsUnauthorizedWhenPrincipalIsMissing() throws Exception {
        mockMvc.perform(get("/profile/ui-preferences"))
                .andExpect(status().isUnauthorized());

        verify(uiPreferenceService, never()).loadForUser(org.mockito.ArgumentMatchers.any(org.springframework.security.core.Authentication.class));
    }

    @Test
    void updateUiPreferencesPersistsNormalizedPayload() throws Exception {
        when(uiPreferenceService.saveForUser(org.mockito.ArgumentMatchers.any(org.springframework.security.core.Authentication.class), anyMap()))
                .thenReturn(Map.of(
                        "theme", "dark",
                        "themePalette", "amber-minimal",
                        "sidebarNavOrder", List.of("dialogs", "settings")
                ));

        mockMvc.perform(put("/profile/ui-preferences")
                        .with(user(ACTOR))
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "theme": "dark",
                                  "themePalette": "amber-minimal",
                                  "sidebarNavOrder": ["dialogs", "settings"]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.preferences.themePalette").value("amber-minimal"))
                .andExpect(jsonPath("$.preferences.sidebarNavOrder[0]").value("dialogs"));
    }

    @Test
    void updateUiPreferencesReturnsUnauthorizedWhenPrincipalIsMissing() throws Exception {
        mockMvc.perform(put("/profile/ui-preferences")
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "theme": "dark"
                                }
                                """))
                .andExpect(status().isUnauthorized());

        verify(uiPreferenceService, never()).saveForUser(org.mockito.ArgumentMatchers.any(org.springframework.security.core.Authentication.class), anyMap());
    }

    @Test
    void updatePasswordReturnsUnauthorizedWhenPrincipalIsMissing() throws Exception {
        mockMvc.perform(post("/profile/password")
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "current_password": "old",
                                  "new_password": "fixture-next-password-1234",
                                  "confirm_password": "fixture-next-password-1234"
                                }
                                """))
                .andExpect(status().isUnauthorized());

        verify(usersJdbcTemplate, never()).queryForList(anyString(), anyString());
    }

    @Test
    void updatePasswordRejectsMissingCurrentPassword() throws Exception {
        mockMvc.perform(post("/profile/password")
                        .with(user(ACTOR))
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "current_password": "",
                                  "new_password": "fixture-next-password-1234",
                                  "confirm_password": "fixture-next-password-1234"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error").value("Укажите текущий пароль."));
    }

    @Test
    void updatePasswordRejectsMissingNewPassword() throws Exception {
        mockMvc.perform(post("/profile/password")
                        .with(user(ACTOR))
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "current_password": "old",
                                  "new_password": "",
                                  "confirm_password": ""
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error").value("Новый пароль не может быть пустым."));
    }

    @Test
    void updatePasswordRejectsMismatchedConfirmation() throws Exception {
        mockMvc.perform(post("/profile/password")
                        .with(user(ACTOR))
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "current_password": "old",
                                  "new_password": "fixture-next-password-1234",
                                  "confirm_password": "wrong"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error").value("Новый пароль и подтверждение не совпадают."));
    }

    @Test
    void updatePasswordReturnsNotFoundWhenUserDoesNotExist() throws Exception {
        when(usersJdbcTemplate.queryForList(eq("SELECT * FROM users WHERE id = ?"), eq(42L))).thenReturn(List.of());

        mockMvc.perform(post("/profile/password")
                        .with(user(ACTOR))
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "current_password": "old",
                                  "new_password": "fixture-next-password-1234",
                                  "confirm_password": "fixture-next-password-1234"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error").value("Пользователь не найден."));
    }

    @Test
    void updatePasswordRejectsInvalidCurrentPassword() throws Exception {
        when(usersJdbcTemplate.queryForList(eq("SELECT * FROM users WHERE id = ?"), eq(42L)))
                .thenReturn(List.of(Map.of("id", 42L, "username", "operator", "password", "stored-hash")));
        when(passwordEncoder.matches("old", "stored-hash")).thenReturn(false);

        mockMvc.perform(post("/profile/password")
                        .with(user(ACTOR))
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "current_password": "old",
                                  "new_password": "fixture-next-password-1234",
                                  "confirm_password": "fixture-next-password-1234"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error").value("Текущий пароль введён неверно."));
    }

    @Test
    void updatePasswordPersistsHashedPasswordWithoutPasswordHashColumn() throws Exception {
        when(usersJdbcTemplate.queryForList(eq("SELECT * FROM users WHERE id = ?"), eq(42L)))
                .thenReturn(List.of(Map.of("id", 42L, "username", "operator", "password", "stored-hash")));
        when(passwordEncoder.matches("old", "stored-hash")).thenReturn(true);
        when(passwordEncoder.encode("fixture-next-password-1234")).thenReturn("hashed-next");
        when(usersJdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);

        mockMvc.perform(post("/profile/password")
                        .with(user(ACTOR))
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "current_password": "old",
                                  "new_password": "fixture-next-password-1234",
                                  "confirm_password": "fixture-next-password-1234"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Пароль успешно обновлён."));

        verify(usersJdbcTemplate).update(
                eq("UPDATE users SET password = ? WHERE id = ? AND username = ? AND password IS NOT DISTINCT FROM ?"),
                eq("hashed-next"),
                eq(42L),
                eq("operator"),
                eq("stored-hash")
        );
    }

    @Test
    void updatePasswordPersistsPasswordHashWhenColumnExists() throws Exception {
        when(usersJdbcTemplate.queryForList(eq("SELECT * FROM users WHERE id = ?"), eq(42L)))
                .thenReturn(List.of(Map.of("id", 42L, "username", "operator", "password", "stored-hash", "password_hash", "previous-fallback")));
        when(passwordEncoder.matches("old", "stored-hash")).thenReturn(true);
        when(passwordEncoder.encode("fixture-next-password-1234")).thenReturn("hashed-next");
        when(usersJdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);

        mockMvc.perform(post("/profile/password")
                        .with(user(ACTOR))
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "current_password": "old",
                                  "new_password": "fixture-next-password-1234",
                                  "confirm_password": "fixture-next-password-1234"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(usersJdbcTemplate).update(
                eq("UPDATE users SET password = ?, password_hash = ? WHERE id = ? AND username = ? AND password IS NOT DISTINCT FROM ? AND password_hash IS NOT DISTINCT FROM ?"),
                eq("hashed-next"),
                eq("hashed-next"),
                eq(42L),
                eq("operator"),
                eq("stored-hash"),
                eq("previous-fallback")
        );
    }
}
