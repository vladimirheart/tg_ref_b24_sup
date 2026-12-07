package com.example.panel.security;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsPasswordService;
import org.springframework.security.core.userdetails.UserDetailsService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LegacyCredentialUpgradeTest {
    private final LegacyCompatiblePasswordEncoder encoder = new LegacyCompatiblePasswordEncoder();
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final UserRepositoryUserDetailsService users = new UserRepositoryUserDetailsService(jdbc, encoder);

    private PanelUserPrincipal principal(String password) {
        return new PanelUserPrincipal(31L, " operator ", password, true,
                List.of(new SimpleGrantedAuthority("ROLE_USER")), 2L);
    }

    private Map<String, Object> row() {
        return new LinkedHashMap<>(Map.of("id", 31L, "username", " operator ", "password", "legacy secret",
                "password_hash", "old-fallback", "enabled", true, "is_blocked", false, "session_version", 2L));
    }

    @Test void upgradesBothCredentialColumnsInOneConditionalUpdate() {
        when(jdbc.queryForList("SELECT * FROM users WHERE id = ?", 31L)).thenReturn(List.of(row()));
        String encoded = encoder.encode("legacy secret");
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        var updated = (PanelUserPrincipal) users.updatePassword(principal("legacy secret"), encoded);
        assertThat(updated.getUserId()).isEqualTo(31L);
        assertThat(updated.getUsername()).isEqualTo(" operator ");
        assertThat(updated.getSessionVersion()).isEqualTo(2L);
        assertThat(encoder.matches("legacy secret", updated.getPassword())).isTrue();
        verify(jdbc).update(argThat(sql -> sql.startsWith("UPDATE users SET password = ?, password_hash = ?")
                && sql.contains("WHERE id = ? AND username = ?")
                && sql.contains("password IS NOT DISTINCT FROM ?")
                && sql.contains("session_version IS NOT DISTINCT FROM ?")),
                eq(new Object[]{encoded, encoded, 31L, " operator ", "legacy secret", "old-fallback", true, false, 2L}));
    }

    @ParameterizedTest
    @ValueSource(strings = {"rename", "disable", "block", "password", "version", "missing", "ambiguous"})
    void changedIdentityOrCredentialNeverGetsOverwritten(String change) {
        Map<String, Object> row = row();
        switch (change) {
            case "rename" -> row.put("username", "operator");
            case "disable" -> row.put("enabled", false);
            case "block" -> row.put("is_blocked", true);
            case "password" -> row.put("password", "changed credential");
            case "version" -> row.put("session_version", 3L);
        }
        when(jdbc.queryForList("SELECT * FROM users WHERE id = ?", 31L)).thenReturn(
                change.equals("missing") ? List.of() : change.equals("ambiguous") ? List.of(row, row) : List.of(row));
        assertThatThrownBy(() -> users.updatePassword(principal("legacy secret"), encoder.encode("legacy secret")))
                .isInstanceOf(CredentialsExpiredException.class);
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test void aConcurrentChangeAbortsAuthentication() {
        when(jdbc.queryForList("SELECT * FROM users WHERE id = ?", 31L)).thenReturn(List.of(row()));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);
        assertThatThrownBy(() -> users.updatePassword(principal("legacy secret"), encoder.encode("legacy secret")))
                .isInstanceOf(CredentialsExpiredException.class);
    }

    @Test void successfulLoginUpgradesOldShortAndLongPasswordsWithoutTruncation() {
        for (String password : List.of("x", "L".repeat(73))) {
            var store = new Store(password);
            var provider = new UniformAuthenticationProvider(store, encoder);
            assertThat(provider.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(" operator ", password)).isAuthenticated()).isTrue();
            assertThat(store.credential.get()).isNotEqualTo(password);
            assertThat(encoder.matches(password, store.credential.get())).isTrue();
            assertThat(encoder.matches(password + "wrong", store.credential.get())).isFalse();
            assertThat(encoder.upgradeEncoding(store.credential.get())).isFalse();
        }
    }

    @Test void failedOrBlockedAuthenticationDoesNotUpgradeAnyCredential() {
        var store = new Store("legacy secret");
        var provider = new UniformAuthenticationProvider(store, encoder);
        assertThatThrownBy(() -> provider.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(" operator ", "wrong")));
        assertThat(store.credential.get()).isEqualTo("legacy secret");
        store.enabled = false;
        assertThatThrownBy(() -> provider.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(" operator ", "legacy secret")));
        assertThat(store.credential.get()).isEqualTo("legacy secret");
    }

    private final class Store implements UserDetailsService, UserDetailsPasswordService {
        private final AtomicReference<String> credential;
        private boolean enabled = true;
        private Store(String password) { credential = new AtomicReference<>(password); }
        @Override public UserDetails loadUserByUsername(String username) {
            return new PanelUserPrincipal(31L, " operator ", credential.get(), enabled,
                    List.of(new SimpleGrantedAuthority("ROLE_USER")), 2L);
        }
        @Override public UserDetails updatePassword(UserDetails user, String password) {
            assertThat(credential.compareAndSet(user.getPassword(), password)).isTrue();
            return loadUserByUsername(user.getUsername());
        }
    }
}
