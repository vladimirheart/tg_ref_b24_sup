package com.example.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SettingsPageDataServiceTest {

    @Mock
    private SharedConfigService sharedConfigService;

    @Spy
    private BotSettingsPayloadNormalizer botSettingsPayloadNormalizer;

    @Mock
    private LocationsIikoServerSourceSettingsService locationsIikoServerSourceSettingsService;

    @Mock
    private LocationsIikoSyncSettingsService locationsIikoSyncSettingsService;

    @Mock
    private IikoDepartmentLocationCatalogService locationCatalogService;

    @Mock
    private SettingsCatalogService settingsCatalogService;

    @Mock
    private ChannelAssignmentRoutingService channelAssignmentRoutingService;

    @Mock
    private com.example.panel.repository.ChannelRepository channels;

    @InjectMocks
    private SettingsPageDataService settingsPageDataService;

    @Test
    void reportingOptionsExposeOnlyPublicChannelDeliveryMetadataAndAnExactStringId() {
        var channel = new com.example.panel.entity.Channel();
        channel.setId(9007199254740993L);
        channel.setChannelName("Reporting reference");
        channel.setToken("must-not-expose");
        when(channels.findAll()).thenReturn(List.of(channel));
        when(sharedConfigService.loadSettings()).thenReturn(Map.of());
        assertThat(settingsPageDataService.loadSection("admin").get("notificationChannels"))
                .isEqualTo(List.of(Map.of("id","9007199254740993","channel_name","Reporting reference","platform","telegram","active",false)));
    }

    @Test
    void loadChannelsSectionIncludesDynamicBotPresetDefinitions() {
        Map<String, Object> settings = Map.of(
                "bot_settings", Map.of(
                        "question_templates", List.of(
                                Map.of(
                                        "id", "template-default",
                                        "name", "Базовый шаблон вопросов",
                                        "question_flow", List.of(
                                                Map.of("id", "business", "type", "preset", "preset", Map.of("group", "locations", "field", "business"))
                                        )
                                )
                        ),
                        "active_template_id", "template-default"
                ),
                "integration_network", Map.of("enabled", true),
                "integration_network_profiles", List.of(Map.of("id", "corp"))
        );
        IikoDepartmentLocationCatalogService.LocationCatalogSnapshot catalog =
                new IikoDepartmentLocationCatalogService.LocationCatalogSnapshot(
                        Map.of("БлинБери", Map.of("Корпоративная сеть", Map.of("Смоленск", List.of("Ленина 1")))),
                        Map.of("location::БлинБери::Корпоративная сеть::Смоленск::Ленина 1", "Активен"),
                        "iiko_api",
                        false,
                        List.of()
                );
        Map<String, Object> effectiveLocationsPayload = Map.of(
                "tree", catalog.tree(),
                "statuses", catalog.statuses(),
                "city_meta", Map.of(),
                "location_meta", Map.of()
        );
        Map<String, Object> presetDefinitions = Map.of(
                "locations", Map.of(
                        "label", "Структура локаций",
                        "fields", Map.of("business", Map.of("label", "Бизнес", "options", List.of("БлинБери")))
                )
        );

        when(sharedConfigService.loadSettings()).thenReturn(settings);
        when(locationCatalogService.loadCatalog()).thenReturn(catalog);
        when(locationCatalogService.buildEffectiveLocationsPayload(catalog)).thenReturn(effectiveLocationsPayload);
        when(settingsCatalogService.buildLocationPresets(catalog.tree(), catalog.statuses())).thenReturn(presetDefinitions);
        when(channelAssignmentRoutingService.loadCatalogPayload()).thenReturn(Map.of(
                "operators", List.of(Map.of("username", "alice")),
                "departments", List.of("Support"),
                "orgStructure", Map.of("nodes", List.of())
        ));

        Map<String, Object> section = settingsPageDataService.loadSection("channels");

        assertThat(section)
                .containsEntry("botSettings", botSettingsPayloadNormalizer.normalize(settings.get("bot_settings")))
                .containsEntry("integrationNetwork", settings.get("integration_network"))
                .containsEntry("integrationNetworkProfiles", settings.get("integration_network_profiles"))
                .containsEntry("assignmentRoutingCatalog", channelAssignmentRoutingService.loadCatalogPayload())
                .containsEntry("botPresetDefinitions", presetDefinitions);
        verify(settingsCatalogService).buildLocationPresets(catalog.tree(), catalog.statuses());
    }
}
