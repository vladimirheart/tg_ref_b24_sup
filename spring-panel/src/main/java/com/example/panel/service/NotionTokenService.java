package com.example.panel.service;

import com.example.panel.runtime.RuntimeRole;
import com.example.panel.runtime.RuntimeRoleProperties;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** Dedicated encrypted credential, shared by web and workers; master key is deployment-owned. */
@Service
public class NotionTokenService {
    private static final String CONFIG = "knowledge_base_config";
    private static final String FILE = "notion-credentials.json";
    private final SharedConfigService shared;
    private final MonitoringCredentialsCryptoService crypto;
    private final String externalToken;
    private final RuntimeRole role;

    public NotionTokenService(SharedConfigService shared, MonitoringCredentialsCryptoService crypto,
            @Value("${NOTION_TOKEN:}") String externalToken, RuntimeRoleProperties roles) {
        this.shared = shared; this.crypto = crypto;
        this.externalToken = externalToken == null ? "" : externalToken.trim();
        this.role = roles == null ? RuntimeRole.ALL : roles.resolvedRole();
    }

    public boolean externallyManaged() { return !externalToken.isBlank(); }

    public boolean hasStoredToken() {
        return externallyManaged() || shared.loadRuntimeStatus(FILE).get("token") instanceof String value && !value.isBlank();
    }

    public String load() {
        if (externallyManaged()) return externalToken;
        Object stored = shared.loadRuntimeStatus(FILE).get("token");
        if (!(stored instanceof String value) || value.isBlank()) return "";
        if (!crypto.isEncrypted(value)) throw new IllegalStateException("Небезопасный формат токена Notion. Сохраните токен заново.");
        return crypto.decryptIfNeeded(value);
    }

    public synchronized void update(String token, boolean clear) {
        if (externallyManaged()) {
            if (StringUtils.hasText(token) || clear)
                throw new IllegalStateException("Токен Notion задан через NOTION_TOKEN и меняется на сервере.");
            return;
        }
        if (StringUtils.hasText(token)) writeEncrypted(token.trim());
        else if (clear) {
            try { Files.deleteIfExists(shared.resolvePath(FILE)); }
            catch (IOException ex) { throw new IllegalStateException("Не удалось удалить токен Notion.", ex); }
        }
    }

    @PostConstruct
    void migrateLegacyToken() {
        // Workers mount shared configuration read-only. Web performs the one-time migration.
        if (role != RuntimeRole.ALL && role != RuntimeRole.WEB) return;
        Map<String, Object> settings = new LinkedHashMap<>(shared.loadSettings());
        if (!(settings.get(CONFIG) instanceof Map<?, ?> original) || !original.containsKey("token")) return;
        Object legacy = original.get("token");
        if (legacy instanceof String value && !value.isBlank() && !externallyManaged()
                && !StringUtils.hasText(load())) writeEncrypted(crypto.decryptIfNeeded(value));
        Map<String, Object> cleaned = new LinkedHashMap<>();
        original.forEach((key, value) -> { if (!"token".equals(key)) cleaned.put(String.valueOf(key), value); });
        settings.put(CONFIG, cleaned);
        shared.saveSettings(settings);
    }

    private void writeEncrypted(String value) {
        if (crypto.isEncrypted(value)) throw new IllegalStateException("Введите исходный токен Notion, а не зашифрованное значение.");
        if (!crypto.hasConfiguredMasterKey()) throw new IllegalStateException(
                "Для сохранения токена Notion задайте MONITORING_CREDENTIALS_MASTER_KEY на сервере отдельно от общих настроек.");
        String encrypted = crypto.encryptIfNeeded(value);
        Path target = shared.resolvePath(FILE);
        Path temporary = null;
        try {
            Files.createDirectories(target.getParent());
            temporary = Files.createTempFile(target.getParent(), ".notion-credentials-", ".tmp");
            String json = "{\"token\":\"" + encrypted + "\"}\n";
            Files.writeString(temporary, json, StandardCharsets.UTF_8);
            try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (java.nio.file.AtomicMoveNotSupportedException ex) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
        } catch (IOException ex) { throw new IllegalStateException("Не удалось сохранить зашифрованный токен Notion.", ex); }
        finally {
            if (temporary != null) try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
        }
    }
}
