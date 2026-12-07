package com.example.panel.security;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

class UserRepositoryUserDetailsService implements UserDetailsService, org.springframework.security.core.userdetails.UserDetailsPasswordService {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() { };

    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;

    UserRepositoryUserDetailsService(JdbcTemplate jdbcTemplate, PasswordEncoder passwordEncoder) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
    }

    JdbcTemplate getJdbcTemplate() {
        return jdbcTemplate;
    }

    javax.sql.DataSource getDataSource() {
        return jdbcTemplate != null ? jdbcTemplate.getDataSource() : null;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        if (jdbcTemplate == null || jdbcTemplate.getDataSource() == null) {
            throw new UsernameNotFoundException("User store is not configured");
        }
        try {
            List<Map<String, Object>> matches = jdbcTemplate.queryForList(
                    "SELECT * FROM users WHERE lower(username) = lower(?) LIMIT 2",
                    username
            );
            if (matches.size() != 1) {
                throw new UsernameNotFoundException("User not found");
            }
            return buildPrincipal(matches.get(0), false);
        } catch (EmptyResultDataAccessException ex) {
            throw new UsernameNotFoundException("User not found", ex);
        }
    }

    PanelUserPrincipal loadCurrentUser(long userId) {
        try {
            return buildPrincipal(jdbcTemplate.queryForMap("SELECT * FROM users WHERE id = ?", userId), true);
        } catch (EmptyResultDataAccessException ex) {
            throw new UsernameNotFoundException("User not found", ex);
        }
    }

    @Override
    public UserDetails updatePassword(UserDetails user, String encodedPassword) {
        if (!(user instanceof PanelUserPrincipal principal) || principal.getUserId() <= 0) {
            throw credentialChanged();
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT * FROM users WHERE id = ?", principal.getUserId());
        if (rows.size() != 1) throw credentialChanged();
        Map<String, Object> row = rows.get(0);
        if (!principal.getUsername().equals(row.get("username")) || !resolveEnabled(row)
                || !java.util.Objects.equals(principal.getPassword(), resolveStoredCredential(row))
                || principal.getSessionVersion() != sessionVersion(row)) throw credentialChanged();
        var fields = java.util.stream.Stream.of("password", "password_hash").filter(row::containsKey).toList();
        if (fields.isEmpty()) throw credentialChanged();
        var values = new java.util.ArrayList<Object>();
        var assignments = new java.util.ArrayList<String>();
        for (String field : fields) { assignments.add(field + " = ?"); values.add(encodedPassword); }
        StringBuilder where = new StringBuilder(" WHERE id = ? AND username = ?");
        values.add(principal.getUserId()); values.add(principal.getUsername());
        for (String field : List.of("password", "password_hash", "enabled", "is_blocked", "session_version")) {
            if (row.containsKey(field)) { where.append(" AND ").append(field).append(" IS NOT DISTINCT FROM ?"); values.add(row.get(field)); }
        }
        int updated = jdbcTemplate.update("UPDATE users SET " + String.join(", ", assignments) + where, values.toArray());
        if (updated != 1) throw credentialChanged();
        return new PanelUserPrincipal(principal.getUserId(), principal.getUsername(), encodedPassword,
                principal.isEnabled(), principal.getAuthorities(), principal.getSessionVersion());
    }

    private static org.springframework.security.authentication.CredentialsExpiredException credentialChanged() {
        return new org.springframework.security.authentication.CredentialsExpiredException("Account credentials changed; sign in again");
    }

    private PanelUserPrincipal buildPrincipal(Map<String, Object> userRow, boolean strict) {
        if (!(userRow.get("id") instanceof Number id) || id.longValue() <= 0
                || !(userRow.get("username") instanceof String username)
                || !org.springframework.util.StringUtils.hasText(username)) {
            throw new UsernameNotFoundException("User identity is not configured");
        }
        String storedCredential = resolveStoredCredential(userRow);
        if (!org.springframework.util.StringUtils.hasText(storedCredential)) {
            throw new UsernameNotFoundException("User credentials are not configured");
        }
        return new PanelUserPrincipal(id.longValue(), username, storedCredential, resolveEnabled(userRow),
            loadAuthorities(id.longValue(), strict), sessionVersion(userRow));
    }

    private long sessionVersion(Map<String, Object> row) {
        // Version zero also describes principals serialized before V100.
        if (!row.containsKey("session_version")) return 0L;
        if (!(row.get("session_version") instanceof Number version) || version.longValue() < 0) {
            throw new UsernameNotFoundException("Invalid account session version");
        }
        return version.longValue();
    }

    private List<GrantedAuthority> loadAuthorities(Long userId, boolean strict) {
        Set<String> authorityNames = PanelAccessPolicy.effective(
                loadRoleAuthorities(userId, strict), loadDirectAuthorities(userId, strict));

        if (authorityNames.isEmpty()) {
            authorityNames.add("ROLE_USER");
        }
        return authorityNames.stream()
                .map(authority -> (GrantedAuthority) new SimpleGrantedAuthority(authority))
                .toList();
    }

    private Set<String> loadDirectAuthorities(Long userId, boolean strict) {
        try {
            return new LinkedHashSet<>(jdbcTemplate.query(
                    "SELECT authority FROM user_authorities WHERE user_id = ?",
                    (rs, rowNum) -> rs.getString("authority"),
                    userId
            ));
        } catch (DataAccessException ex) {
            if (strict) throw ex;
            return Set.of();
        }
    }

    private Set<String> loadRoleAuthorities(Long userId, boolean strict) {
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT r.name AS role_name, r.permissions AS permissions " +
                            "FROM users u LEFT JOIN roles r ON r.id = u.role_id WHERE u.id = ? LIMIT 1",
                    userId
            );
            if (rows.isEmpty()) {
                return Set.of();
            }
            Map<String, Object> row = rows.get(0);
            Set<String> result = new LinkedHashSet<>(mapPagePermissionsToAuthorities(extractPagePermissions(row.get("permissions"))));
            result.addAll(PanelAccessPolicy.roleAuthorities(row.get("permissions")));
            String roleName = stringValue(row.get("role_name"));
            if ("admin".equalsIgnoreCase(roleName)) {
                result.add("ROLE_ADMIN");
            }
            if (isPortalAdminRole(roleName)) {
                result.add("ROLE_PORTAL_ADMIN");
            }
            return result;
        } catch (DataAccessException ex) {
            if (strict) throw ex;
            return Set.of();
        }
    }

    private boolean isPortalAdminRole(String roleName) {
        if (roleName == null) {
            return false;
        }
        String normalized = roleName.trim().toLowerCase();
        return normalized.equals("portal_admin")
                || normalized.equals("portal admin")
                || normalized.equals("администратор портала");
    }

    static Set<String> mapPagePermissionsToAuthorities(List<String> pages) {
        if (pages == null || pages.isEmpty()) {
            return Set.of();
        }
        return PanelAccessPolicy.pageAuthorities(pages);
    }

    static List<String> extractPagePermissions(Object rawPermissions) {
        if (rawPermissions == null) {
            return List.of();
        }
        String json = rawPermissions.toString().trim();
        if (json.isEmpty()) {
            return List.of();
        }
        try {
            Map<String, Object> permissions = OBJECT_MAPPER.readValue(json, MAP_TYPE);
            Object pagesObj = permissions.get("pages");
            if (!(pagesObj instanceof List<?> pages)) {
                return List.of();
            }
            return pages.stream()
                    .filter(value -> value != null && !value.toString().trim().isEmpty())
                    .map(Object::toString)
                    .toList();
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String stringValue(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private boolean resolveEnabled(Map<String, Object> userRow) {
        boolean enabled = parseBoolean(userRow.get("enabled"), true);
        boolean blocked = parseBoolean(userRow.get("is_blocked"), false);
        return enabled && !blocked;
    }

    private String resolveStoredCredential(Map<String, Object> userRow) {
        String password = stringValue(userRow.get("password"));
        if (!password.isEmpty()) {
            return password;
        }
        return stringValue(userRow.get("password_hash"));
    }

    private boolean parseBoolean(Object value, boolean defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Boolean booleanValue) {
            return booleanValue;
        }
        if (value instanceof Number number) {
            return number.intValue() != 0;
        }
        String text = value.toString().trim();
        if (text.isEmpty()) {
            return defaultValue;
        }
        return "1".equals(text) || "true".equalsIgnoreCase(text);
    }

    void ensureDefaultAdmin(String username, String rawPassword) {
        if (jdbcTemplate == null || jdbcTemplate.getDataSource() == null) {
            return;
        }
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM users", Integer.class);
        if (count != null && count > 0) {
            return;
        }

        String hashed = passwordEncoder.encode(rawPassword);
        try {
            jdbcTemplate.update(
                    "INSERT INTO users(username, password, enabled) VALUES (?, ?, ?)",
                    username, hashed, true
            );
        } catch (DataAccessException ex) {
            jdbcTemplate.update(
                    "INSERT INTO users(username, password) VALUES (?, ?)",
                    username, hashed
            );
        }

        // Тут тоже аккуратно читаем id как Number
        Number idNumber = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?",
                Number.class,
                username
        );

        if (idNumber != null) {
            Long userId = idNumber.longValue();
            jdbcTemplate.update("INSERT INTO user_authorities(user_id, authority) VALUES (?, ?)", userId, "ROLE_ADMIN");
            jdbcTemplate.update("INSERT INTO user_authorities(user_id, authority) VALUES (?, ?)", userId, "PAGE_DIALOGS");
            jdbcTemplate.update("INSERT INTO user_authorities(user_id, authority) VALUES (?, ?)", userId, "PAGE_AI_OPS");
            jdbcTemplate.update("INSERT INTO user_authorities(user_id, authority) VALUES (?, ?)", userId, "PAGE_ANALYTICS");
            jdbcTemplate.update("INSERT INTO user_authorities(user_id, authority) VALUES (?, ?)", userId, "PAGE_DASHBOARD");
            jdbcTemplate.update("INSERT INTO user_authorities(user_id, authority) VALUES (?, ?)", userId, "PAGE_KNOWLEDGE_BASE");
            jdbcTemplate.update("INSERT INTO user_authorities(user_id, authority) VALUES (?, ?)", userId, "PAGE_CLIENTS");
            jdbcTemplate.update("INSERT INTO user_authorities(user_id, authority) VALUES (?, ?)", userId, "PAGE_TASKS");
            jdbcTemplate.update("INSERT INTO user_authorities(user_id, authority) VALUES (?, ?)", userId, "PAGE_CHANNELS");
            jdbcTemplate.update("INSERT INTO user_authorities(user_id, authority) VALUES (?, ?)", userId, "PAGE_USERS");
            jdbcTemplate.update("INSERT INTO user_authorities(user_id, authority) VALUES (?, ?)", userId, "PAGE_SETTINGS");
            jdbcTemplate.update("INSERT INTO user_authorities(user_id, authority) VALUES (?, ?)", userId, "PAGE_OBJECT_PASSPORTS");
        }
    }
}
