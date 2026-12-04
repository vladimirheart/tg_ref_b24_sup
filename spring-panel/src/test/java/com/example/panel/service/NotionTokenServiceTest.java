package com.example.panel.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.*;

class NotionTokenServiceTest {
    @TempDir Path directory;
    private NotionTokenService service(String external) {
        var shared = new SharedConfigService(new ObjectMapper(), directory.toString());
        var crypto = new MonitoringCredentialsCryptoService(shared,"test-master-key-with-no-real-credentials","unused.key");
        crypto.init();
        return new NotionTokenService(shared,crypto,external,null);
    }

    @Test
    void migratesPlaintextWithoutReturningOrPersistingItInGeneralSettings() throws Exception {
        var shared = new SharedConfigService(new ObjectMapper(),directory.toString());
        shared.saveSettings(Map.of("other",42,"knowledge_base_config",Map.of("token","ntn_test_secret","enabled",true)));
        var tokens=service("");
        tokens.migrateLegacyToken();
        assertThat(tokens.load()).isEqualTo("ntn_test_secret");
        assertThat(Files.readString(directory.resolve("settings.json"))).doesNotContain("ntn_test_secret", "\"token\"");
        assertThat(Files.readString(directory.resolve("notion-credentials.json"))).contains("enc:v1:").doesNotContain("ntn_test_secret");
        assertThat(shared.loadSettings()).containsEntry("other",42);
        tokens.migrateLegacyToken();
        tokens.update("",false);
        assertThat(tokens.load()).isEqualTo("ntn_test_secret");
        tokens.update("",true);
        assertThat(tokens.load()).isEmpty();
    }

    @Test
    void externalTokenWinsAndCannotBeChangedFromUi() {
        var tokens=service("ntn_external");
        assertThat(tokens.load()).isEqualTo("ntn_external");
        assertThatThrownBy(()->tokens.update("replacement",false)).hasMessageContaining("NOTION_TOKEN");
        assertThatThrownBy(()->tokens.update("",true)).hasMessageContaining("NOTION_TOKEN");
        assertThat(directory.resolve("notion-credentials.json")).doesNotExist();
    }

    @Test
    void rejectsUnencryptedSecretFile() throws Exception {
        Files.writeString(directory.resolve("notion-credentials.json"),"{\"token\":\"unprotected\"}");
        assertThatThrownBy(()->service("").load()).hasMessageContaining("Небезопасный формат");
    }

    @Test void refusesSecretStorageWithKeyInTheSameBackupDirectory() {
        var shared=new SharedConfigService(new ObjectMapper(),directory.toString());
        var crypto=new MonitoringCredentialsCryptoService(shared,"","compatibility.key");
        crypto.init();
        var tokens=new NotionTokenService(shared,crypto,"",null);
        assertThatThrownBy(()->tokens.update("ntn_test_secret",false)).hasMessageContaining("MONITORING_CREDENTIALS_MASTER_KEY");
        assertThat(directory.resolve("notion-credentials.json")).doesNotExist();
    }
}
