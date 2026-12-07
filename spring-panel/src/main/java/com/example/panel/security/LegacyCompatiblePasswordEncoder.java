package com.example.panel.security;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.util.StringUtils;

/**
 * Supports the current panel data shape where legacy rows may still keep a
 * plain-text password in users.password, while new writes store bcrypt hashes.
 */
public class LegacyCompatiblePasswordEncoder implements PasswordEncoder {

    private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();
    private static final String LONG_LEGACY_PREFIX = "{pbkdf2@SpringSecurity_v5_8}";
    private final Pbkdf2PasswordEncoder longLegacy = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    private final String timingHash = bcrypt.encode("legacy-authentication-timing");

    @Override
    public String encode(CharSequence rawPassword) {
        // New writes are limited to 72 UTF-8 bytes by CredentialPasswordPolicy.
        // Older, longer credentials must be upgraded without bcrypt truncation.
        if (rawPassword.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            return LONG_LEGACY_PREFIX + longLegacy.encode(rawPassword);
        }
        return bcrypt.encode(rawPassword);
    }

    @Override
    public boolean matches(CharSequence rawPassword, String storedPassword) {
        if (!StringUtils.hasText(storedPassword)) {
            return false;
        }
        String raw = rawPassword == null ? "" : rawPassword.toString();
        String stored = storedPassword.trim();

        if (stored.startsWith(LONG_LEGACY_PREFIX)) {
            try { return longLegacy.matches(raw, stored.substring(LONG_LEGACY_PREFIX.length())); }
            catch (IllegalArgumentException invalidHash) { return false; }
        }

        if (looksLikeBcrypt(stored)) {
            if (raw.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) return false;
            return bcrypt.matches(raw, stored);
        }
        // A stored hash must never become a usable password via the legacy path.
        bcrypt.matches("legacy-authentication-timing-check", timingHash);
        return java.security.MessageDigest.isEqual(stored.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @Override
    public boolean upgradeEncoding(String encodedPassword) {
        if (encodedPassword != null && encodedPassword.startsWith(LONG_LEGACY_PREFIX)) return false;
        return !looksLikeBcrypt(encodedPassword);
    }

    private boolean looksLikeBcrypt(String value) {
        return value != null && value.matches("^\\$2[aby]\\$.{56}$");
    }
}
