package com.example.panel.security;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class PanelSecurityRuntimeGuard {

    private static final String DEFAULT_INTERNAL_BOT_API_TOKEN = "iguana-internal-bot-token";
    private static final String DEFAULT_REMEMBER_ME_KEY = "iguana-panel-remember-me";

    private static final java.util.Set<String> PLACEHOLDERS = java.util.Set.of(
        "change-me", "changeme", "change_me", "replace-me", "replace_me", "secret", "password",
        "iguana-internal-bot-token", "iguana-panel-remember-me"
    );
    private static final int MIN_SECRET_BYTES = 32;

    private final PanelSecurityProperties securityProperties;
    private final String internalBotApiToken;

    public PanelSecurityRuntimeGuard(
        PanelSecurityProperties securityProperties,
        @Value("${app.bots.internal-api.token:}") String internalBotApiToken
    ) {
        this.securityProperties = securityProperties;
        this.internalBotApiToken = internalBotApiToken;
    }

    // 01-211 lifecycle: process-local security validation; safe on every backend role.
    @PostConstruct
    public void validate() {
        requireNonDefaultSecret(
            "APP_INTERNAL_BOT_API_TOKEN",
            internalBotApiToken,
            DEFAULT_INTERNAL_BOT_API_TOKEN
        );
        requireNonDefaultSecret(
            "APP_SECURITY_REMEMBER_ME_KEY",
            securityProperties.getRememberMeKey(),
            DEFAULT_REMEMBER_ME_KEY
        );
    }

    private void requireNonDefaultSecret(String envKey, String value, String defaultValue) {
        if (!StringUtils.hasText(value)
                || defaultValue.equals(value.trim())
                || PLACEHOLDERS.contains(value.trim().toLowerCase(java.util.Locale.ROOT))
                || value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                "Во внешнем production-like режиме необходимо явно задать безопасное значение "
                    + envKey + " длиной не менее 32 байт вместо пустого, короткого или шаблонного значения."
            );
        }
    }
}
