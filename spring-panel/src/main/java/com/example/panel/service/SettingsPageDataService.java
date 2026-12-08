package com.example.panel.service;

import com.example.panel.passports.infrastructure.NetBoxObjectPassportSyncService;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class SettingsPageDataService {

    private final SharedConfigService sharedConfigService;
    private final BotSettingsPayloadNormalizer botSettingsPayloadNormalizer;
    private final LocationsIikoServerSourceSettingsService locationsIikoServerSourceSettingsService;
    private final LocationsIikoSyncSettingsService locationsIikoSyncSettingsService;
    private final NetBoxSyncSettingsService netBoxSyncSettingsService;
    private final NetBoxObjectPassportSyncService netBoxObjectPassportSyncService;
    private final IikoDepartmentLocationCatalogService locationCatalogService;
    private final SettingsCatalogService settingsCatalogService;
    private final ChannelAssignmentRoutingService channelAssignmentRoutingService;
    private final com.example.panel.repository.ChannelRepository channels;

    public SettingsPageDataService(SharedConfigService sharedConfigService,
                                   BotSettingsPayloadNormalizer botSettingsPayloadNormalizer,
                                   LocationsIikoServerSourceSettingsService locationsIikoServerSourceSettingsService,
                                   LocationsIikoSyncSettingsService locationsIikoSyncSettingsService,
                                   NetBoxSyncSettingsService netBoxSyncSettingsService,
                                   NetBoxObjectPassportSyncService netBoxObjectPassportSyncService,
                                   IikoDepartmentLocationCatalogService locationCatalogService,
                                   SettingsCatalogService settingsCatalogService,
                                   ChannelAssignmentRoutingService channelAssignmentRoutingService) {
        this(sharedConfigService, botSettingsPayloadNormalizer, locationsIikoServerSourceSettingsService,
                locationsIikoSyncSettingsService, netBoxSyncSettingsService, netBoxObjectPassportSyncService,
                locationCatalogService, settingsCatalogService, channelAssignmentRoutingService, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public SettingsPageDataService(SharedConfigService sharedConfigService,
                                   BotSettingsPayloadNormalizer botSettingsPayloadNormalizer,
                                   LocationsIikoServerSourceSettingsService locationsIikoServerSourceSettingsService,
                                   LocationsIikoSyncSettingsService locationsIikoSyncSettingsService,
                                   NetBoxSyncSettingsService netBoxSyncSettingsService,
                                   NetBoxObjectPassportSyncService netBoxObjectPassportSyncService,
                                   IikoDepartmentLocationCatalogService locationCatalogService,
                                   SettingsCatalogService settingsCatalogService,
                                   ChannelAssignmentRoutingService channelAssignmentRoutingService,
                                   com.example.panel.repository.ChannelRepository channels) {
        this.sharedConfigService = sharedConfigService;
        this.botSettingsPayloadNormalizer = botSettingsPayloadNormalizer;
        this.locationsIikoServerSourceSettingsService = locationsIikoServerSourceSettingsService;
        this.locationsIikoSyncSettingsService = locationsIikoSyncSettingsService;
        this.netBoxSyncSettingsService = netBoxSyncSettingsService;
        this.netBoxObjectPassportSyncService = netBoxObjectPassportSyncService;
        this.locationCatalogService = locationCatalogService;
        this.settingsCatalogService = settingsCatalogService;
        this.channelAssignmentRoutingService = channelAssignmentRoutingService;
        this.channels = channels;
    }

    public Map<String, Object> loadSection(String sectionName) {
        String normalizedSection = normalizeSectionName(sectionName);
        Map<String, Object> settings = sharedConfigService.loadSettings();
        return switch (normalizedSection) {
            case "admin" -> Map.of(
                    "reportingConfig", settings.getOrDefault("reporting_config", Map.of()),
                    "notificationChannels", channels == null ? List.of() : channels.findAll().stream()
                            .filter(channel -> channel.getId() != null)
                            .map(channel -> Map.of("id", channel.getId().toString(), "channel_name",
                                    java.util.Objects.requireNonNullElse(channel.getChannelName(), "Канал"),
                                    "platform",java.util.Objects.requireNonNullElse(channel.getPlatform(),"telegram"),
                                    "active",Boolean.TRUE.equals(channel.getActive()))).toList(),
                    "managerLocationBindings", settings.getOrDefault("manager_location_bindings", List.of())
            );
            case "channels" -> {
                IikoDepartmentLocationCatalogService.LocationCatalogSnapshot catalog = locationCatalogService.loadCatalog();
                Map<String, Object> effectiveLocationsPayload = locationCatalogService.buildEffectiveLocationsPayload(catalog);
                Map<String, Object> effectiveLocationTree = toObjectMap(effectiveLocationsPayload.get("tree"));
                Map<String, Object> effectiveLocationStatuses = toObjectMap(effectiveLocationsPayload.get("statuses"));
                yield Map.of(
                        "botSettings", botSettingsPayloadNormalizer.normalize(settings.get("bot_settings")),
                        "integrationNetwork", settings.getOrDefault("integration_network", Map.of()),
                        "integrationNetworkProfiles", settings.getOrDefault("integration_network_profiles", List.of()),
                        "assignmentRoutingCatalog", channelAssignmentRoutingService.loadCatalogPayload(),
                        "botPresetDefinitions",
                        settingsCatalogService.buildLocationPresets(effectiveLocationTree, effectiveLocationStatuses)
                );
            }
            case "locations" -> Map.of(
                    "tree", locationCatalogService.buildEffectiveLocationsPayload(locationCatalogService.loadCatalog()),
                    "iikoServerSources", locationsIikoServerSourceSettingsService.loadForClient(settings),
                    "iikoSyncSettings", locationsIikoSyncSettingsService.loadForClient(settings),
                    "netBoxSyncSettings", netBoxSyncSettingsService.loadForClient(settings),
                    "netBoxSyncStatus", netBoxObjectPassportSyncService.getStatus()
            );
            case "parameters" -> Map.of(
                    "networkProfiles", settings.getOrDefault("network_profiles", List.of())
            );
            default -> throw new IllegalArgumentException("Unsupported settings page data section: " + sectionName);
        };
    }

    private String normalizeSectionName(String sectionName) {
        return sectionName == null ? "" : sectionName.trim().toLowerCase();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> toObjectMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }
}
