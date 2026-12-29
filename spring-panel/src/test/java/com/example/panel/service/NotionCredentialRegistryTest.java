package com.example.panel.service;

import com.example.panel.entity.CredentialRotationRegistryEntry;
import com.example.panel.repository.*;
import com.example.panel.security.PanelSecurityProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotionCredentialRegistryTest {
    private static final String KEY = "settings.notion.token";
    @TempDir Path directory;

    private class Fixture {
        final SharedConfigService shared = new SharedConfigService(new ObjectMapper(), directory.toString());
        final NotionTokenService tokens;
        final IncidentService incidents = mock(IncidentService.class);
        final IncidentMonitoringPolicyService policy = mock(IncidentMonitoringPolicyService.class);
        final Map<String,CredentialRotationRegistryEntry> stored = new LinkedHashMap<>();
        final CredentialRotationRegistryService registry;
        Fixture(String external, boolean enabled) {
            shared.saveSettings(Map.of("knowledge_base_config", Map.of("enabled", enabled)));
            var crypto = new MonitoringCredentialsCryptoService(shared,"test-master-key-with-no-real-credentials","unused.key");
            crypto.init(); tokens = spy(new NotionTokenService(shared,crypto,external,null));
            var repository = mock(CredentialRotationRegistryRepository.class);
            when(repository.findAllByOrderByDisplayNameAscIdAsc()).thenAnswer(call -> new ArrayList<>(stored.values()));
            when(repository.save(any())).thenAnswer(call -> {
                CredentialRotationRegistryEntry row = call.getArgument(0);
                if (row.getId()==null) row.setId((long) stored.size()+1);
                stored.put(row.getEntryKey(),row); return row;
            });
            var imported = mock(CredentialRotationExternalMetadataImportService.class);
            when(imported.loadImportedMetadata(anyMap())).thenReturn(Map.of());
            var netBox = mock(NetBoxSyncSettingsService.class);
            when(netBox.load(anyMap())).thenReturn(new NetBoxSyncSettingsService.NetBoxSyncSettings("","",false,60,false,List.of()));
            registry = new CredentialRotationRegistryService(repository,mock(MonitoringCheckHistoryRepository.class),shared,
                    mock(ChannelRepository.class),mock(IikoApiMonitorRepository.class),mock(LocationsIikoServerSourceSettingsService.class),
                    netBox,mock(JdbcTemplate.class),new PanelSecurityProperties(),new ObjectMapper(),
                    imported,incidents,mock(Environment.class),Clock.fixed(Instant.parse("2026-12-29T12:00:00Z"),ZoneOffset.UTC));
            // Same mandatory type-based field injection as Spring, also works against the original class.
            var beans = new DefaultListableBeanFactory(); beans.registerSingleton("notionTokenService",tokens);
            beans.registerSingleton("incidentMonitoringPolicy",policy);
            var injection = new AutowiredAnnotationBeanPostProcessor(); injection.setBeanFactory(beans); injection.processInjection(registry);
        }
        CredentialRotationRegistryEntry entry() {
            return registry.buildSnapshot().items().stream().filter(r -> KEY.equals(r.getEntryKey())).findFirst().orElseThrow();
        }
    }

    @Test void savedEncryptedTokenClosesMissingSecretIncident() {
        var f = new Fixture("",true); f.tokens.update("ntn_fixture_marker_406",false);
        when(f.incidents.listIncidentSummariesForSignalType("credential_rotation"))
                .thenReturn(List.of(Map.of("signal_key",KEY,"status","open")));
        var row = f.entry();
        assertThat(row.getSecretPresent()).isTrue();
        assertThat(row.getLastStatus()).isEqualTo(CredentialRotationRegistryService.STATUS_TRACKING_MISSING);
        assertThat(row.getSourceType()).isEqualTo("shared_config");
        assertThat(row.getSourceRef()).isEqualTo("notion-credentials.json#token");
        verify(f.incidents).resolveSignalIncident(eq("credential_rotation"),eq(KEY),anyString(),anyMap(),eq("system"));
        verify(f.incidents,never()).openOrRefreshSignalIncident(any(),eq(KEY),any(),any(),any(),any(),any(),anyMap(),any());
        verify(f.tokens,never()).load();
        assertThat(f.shared.loadSettings().toString()).doesNotContain("ntn_fixture_marker_406", "enc:v1:");
    }

    @Test void externalTokenIsDiscoveredWithoutLegacyConfiguration() {
        var f = new Fixture("ntn_external_fixture_406",false);
        var row = f.entry(); assertThat(row.getSecretPresent()).isTrue();
        assertThat(row.getSourceType()).isEqualTo("environment"); assertThat(row.getSourceRef()).isEqualTo("NOTION_TOKEN");
        assertThat(row.getLastStatus()).isEqualTo(CredentialRotationRegistryService.STATUS_TRACKING_MISSING);
        verify(f.tokens,never()).load();
    }

    @Test void clearedTokenStillRaisesMissingSecret() {
        var f = new Fixture("",true); f.tokens.update("ntn_fixture_marker_406",false);
        assertThat(f.entry().getSecretPresent()).isTrue(); clearInvocations(f.incidents);
        f.tokens.update("",true);
        assertThat(f.entry().getLastStatus()).isEqualTo(CredentialRotationRegistryService.STATUS_MISSING_SECRET);
        verify(f.incidents).openOrRefreshSignalIncident(any(),eq(KEY),any(),any(),any(),any(),any(),anyMap(),any());
    }

    @Test void tokenPresenceDoesNotHideExpiredMetadata() {
        var f = new Fixture("",true); f.tokens.update("ntn_fixture_marker_406",false);
        var old = new CredentialRotationRegistryEntry(); old.setId(5L); old.setEntryKey(KEY);
        old.setExpiresAt(OffsetDateTime.parse("2026-12-01T00:00:00Z")); f.stored.put(KEY,old);
        var row = f.entry(); assertThat(row.getSecretPresent()).isTrue();
        assertThat(row.getLastStatus()).isEqualTo(CredentialRotationRegistryService.STATUS_EXPIRED);
        verify(f.incidents,never()).resolveSignalIncident(any(),eq(KEY),any(),anyMap(),any());
    }

    @Test void pausedMonitoringDoesNotInspectCredentials() {
        var f = new Fixture("",true); when(f.policy.isSuppressed("credential_rotation")).thenReturn(true);
        assertThatThrownBy(f.registry::buildSnapshot).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        verify(f.tokens,never()).hasStoredToken();
    }

    @Test void legacyPlaceholderIsNotAUsableCanonicalSecret() {
        var f = new Fixture("",true);
        f.shared.saveSettings(Map.of("knowledge_base_config",Map.of("enabled",true,"token","********")));
        assertThat(f.entry().getLastStatus()).isEqualTo(CredentialRotationRegistryService.STATUS_MISSING_SECRET);
    }
}
