package com.example.panel.service;

import com.example.panel.entity.Channel;
import com.example.panel.entity.CredentialRotationRegistryEntry;
import com.example.panel.entity.IikoApiMonitor;
import com.example.panel.model.channel.BotCredential;
import com.example.panel.repository.ChannelRepository;
import com.example.panel.repository.CredentialRotationRegistryRepository;
import com.example.panel.repository.IikoApiMonitorRepository;
import com.example.panel.repository.MonitoringCheckHistoryRepository;
import com.example.panel.security.PanelSecurityProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Service
public class CredentialRotationRegistryService {
    @org.springframework.beans.factory.annotation.Autowired
    private IncidentMonitoringPolicyService incidentMonitoringPolicy;
    @Autowired
    private NotionTokenService notionTokenService;

    public boolean isMonitoringPaused() {
        return incidentMonitoringPolicy != null && incidentMonitoringPolicy.isSuppressed("credential_rotation");
    }

    private void requireMonitoringEnabled() {
        if (incidentMonitoringPolicy != null && incidentMonitoringPolicy.isSuppressed("credential_rotation")) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT, "Проверки направления приостановлены в настройках мониторинга инцидентов.");
        }
    }

    public static final String MONITOR_KIND = "credential_rotation";
    public static final String CHECK_KIND = "rotation_registry";

    public static final String STATUS_HEALTHY = "healthy";
    public static final String STATUS_TRACKING_MISSING = "tracking_missing";
    public static final String STATUS_EXPIRES_SOON = "expires_soon";
    public static final String STATUS_EXPIRED = "expired";
    public static final String STATUS_ROTATION_DUE_SOON = "rotation_due_soon";
    public static final String STATUS_ROTATION_OVERDUE = "rotation_overdue";
    public static final String STATUS_MISSING_SECRET = "missing_secret";
    public static final String STATUS_NOT_REQUIRED = "not_required";
    public static final String STATUS_SOURCE_REMOVED = "source_removed";

    public static final String LEVEL_OK = "ok";
    public static final String LEVEL_WARNING = "warning";
    public static final String LEVEL_CRITICAL = "critical";
    public static final String INCIDENT_SIGNAL_TYPE = "credential_rotation";

    private static final int MAX_SUMMARY_LENGTH = 320;
    private static final int MAX_DETAILS_LENGTH = 1_500;
    private static final int[] WARNING_HORIZONS_DAYS = {30, 14, 7};
    private static final String DEFAULT_INTERNAL_BOT_API_TOKEN = "iguana-internal-bot-token";
    private static final String DEFAULT_REMEMBER_ME_KEY = "iguana-panel-remember-me";
    private static final String AUTOMATION_PARAM_TYPE = EmployeeDiscountAutomationCredentialService.PARAM_TYPE;
    private static final String INCIDENT_SOURCE = "credential_rotation_registry";
    private static final String INCIDENT_ACTOR = "system";
    private static final int INCIDENT_CONTEXT_VERSION = 1;

    private final CredentialRotationRegistryRepository repository;
    private final MonitoringCheckHistoryRepository historyRepository;
    private final SharedConfigService sharedConfigService;
    private final ChannelRepository channelRepository;
    private final IikoApiMonitorRepository iikoApiMonitorRepository;
    private final LocationsIikoServerSourceSettingsService locationsIikoServerSourceSettingsService;
    private final NetBoxSyncSettingsService netBoxSyncSettingsService;
    private final JdbcTemplate jdbcTemplate;
    private final PanelSecurityProperties panelSecurityProperties;
    private final ObjectMapper objectMapper;
    private final CredentialRotationExternalMetadataImportService externalMetadataImportService;
    private final Environment environment;
    private final IncidentService incidentService;
    private final Clock clock;

    @Autowired
    public CredentialRotationRegistryService(CredentialRotationRegistryRepository repository,
                                             MonitoringCheckHistoryRepository historyRepository,
                                             SharedConfigService sharedConfigService,
                                             ChannelRepository channelRepository,
                                             IikoApiMonitorRepository iikoApiMonitorRepository,
                                             LocationsIikoServerSourceSettingsService locationsIikoServerSourceSettingsService,
                                             NetBoxSyncSettingsService netBoxSyncSettingsService,
                                             JdbcTemplate jdbcTemplate,
                                             PanelSecurityProperties panelSecurityProperties,
                                             ObjectMapper objectMapper,
                                             CredentialRotationExternalMetadataImportService externalMetadataImportService,
                                             IncidentService incidentService,
                                             Environment environment) {
        this(
            repository,
            historyRepository,
            sharedConfigService,
            channelRepository,
            iikoApiMonitorRepository,
            locationsIikoServerSourceSettingsService,
            netBoxSyncSettingsService,
            jdbcTemplate,
            panelSecurityProperties,
            objectMapper,
            externalMetadataImportService,
            incidentService,
            environment,
            Clock.systemUTC()
        );
    }

    CredentialRotationRegistryService(CredentialRotationRegistryRepository repository,
                                      MonitoringCheckHistoryRepository historyRepository,
                                      SharedConfigService sharedConfigService,
                                      ChannelRepository channelRepository,
                                      IikoApiMonitorRepository iikoApiMonitorRepository,
                                      LocationsIikoServerSourceSettingsService locationsIikoServerSourceSettingsService,
                                      NetBoxSyncSettingsService netBoxSyncSettingsService,
                                      JdbcTemplate jdbcTemplate,
                                      PanelSecurityProperties panelSecurityProperties,
                                      ObjectMapper objectMapper,
                                      CredentialRotationExternalMetadataImportService externalMetadataImportService,
                                      IncidentService incidentService,
                                      Environment environment,
                                      Clock clock) {
        this.repository = repository;
        this.historyRepository = historyRepository;
        this.sharedConfigService = sharedConfigService;
        this.channelRepository = channelRepository;
        this.iikoApiMonitorRepository = iikoApiMonitorRepository;
        this.locationsIikoServerSourceSettingsService = locationsIikoServerSourceSettingsService;
        this.netBoxSyncSettingsService = netBoxSyncSettingsService;
        this.jdbcTemplate = jdbcTemplate;
        this.panelSecurityProperties = panelSecurityProperties;
        this.objectMapper = objectMapper;
        this.externalMetadataImportService = externalMetadataImportService;
        this.incidentService = incidentService;
        this.environment = environment;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public RegistrySnapshot buildSnapshot() {
        requireMonitoringEnabled();
        return syncRegistry(false);
    }

    public RegistrySnapshot refreshAll() {
        requireMonitoringEnabled();
        return syncRegistry(true);
    }

    public CredentialRotationRegistryEntry updateMetadata(long entryId, MetadataPatch patch) {
        CredentialRotationRegistryEntry existing = repository.findById(entryId)
            .orElseThrow(() -> new IllegalArgumentException("Registry entry not found"));
        AlertState previousAlertState = captureAlertState(existing);
        OffsetDateTime now = OffsetDateTime.now(clock);
        long startedAtNs = System.nanoTime();

        existing.setOwnerName(normalizeOptional(patch.ownerName()));
        existing.setNote(normalizeOptional(patch.note()));
        existing.setExpiresAt(parseTimestamp(patch.expiresAt(), "expires_at"));
        existing.setRotatedAt(parseTimestamp(patch.rotatedAt(), "rotated_at"));
        existing.setRotationIntervalDays(normalizeRotationIntervalDays(patch.rotationIntervalDays()));
        existing.setLastCheckedAt(now);
        existing.setUpdatedAt(now);

        applyStatus(existing, now);
        repository.save(existing);
        recordHistory(existing, elapsedMillis(startedAtNs), now);
        syncAlertIncidents(List.of(existing), previousStatesFor(existing, previousAlertState));
        return existing;
    }

    public List<MonitoringCheckHistoryRepository.HistoryEntry> loadHistory(long entryId, int limit) {
        if (!repository.existsById(entryId)) {
            throw new IllegalArgumentException("Registry entry not found");
        }
        return historyRepository.findRecent(MONITOR_KIND, entryId, limit);
    }

    private RegistrySnapshot syncRegistry(boolean recordHistory) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        List<CredentialRotationRegistryEntry> existing = repository.findAllByOrderByDisplayNameAscIdAsc();
        Map<String, CredentialRotationRegistryEntry> existingByKey = new LinkedHashMap<>();
        Map<String, AlertState> previousAlertStates = new LinkedHashMap<>();
        for (CredentialRotationRegistryEntry item : existing) {
            if (StringUtils.hasText(item.getEntryKey())) {
                existingByKey.put(item.getEntryKey(), item);
                previousAlertStates.put(item.getEntryKey(), captureAlertState(item));
            }
        }

        Map<String, DiscoveredCredential> discoveredByKey = discoverCredentials();
        Map<String, CredentialRotationExternalMetadataImportService.ImportedMetadata> importedMetadataByEntryKey =
            externalMetadataImportService.loadImportedMetadata(sharedConfigService.loadSettings());
        List<CredentialRotationRegistryEntry> refreshed = new ArrayList<>();

        for (DiscoveredCredential discovered : discoveredByKey.values()) {
            long startedAtNs = System.nanoTime();
            CredentialRotationRegistryEntry item = existingByKey.remove(discovered.entryKey());
            // Empty form placeholders are not credentials. Keep previously tracked rows/history.
            if (item == null && !discovered.required()) {
                continue;
            }
            if (item == null) {
                item = new CredentialRotationRegistryEntry();
                item.setCreatedAt(now);
                item.setOwnerName(null);
                item.setNote(null);
                item.setExpiresAt(null);
                item.setRotatedAt(null);
                item.setRotationIntervalDays(null);
            }
            applyDiscovery(item, discovered, now);
            applyImportedMetadata(item, importedMetadataByEntryKey.get(discovered.entryKey()));
            applyStatus(item, now, discovered.required());
            repository.save(item);
            if (recordHistory) {
                recordHistory(item, elapsedMillis(startedAtNs), now);
            }
            refreshed.add(item);
        }

        for (CredentialRotationRegistryEntry stale : existingByKey.values()) {
            long startedAtNs = System.nanoTime();
            stale.setSourcePresent(false);
            stale.setSecretPresent(false);
            stale.setLastSeenAt(stale.getLastSeenAt() != null ? stale.getLastSeenAt() : now);
            stale.setLastCheckedAt(now);
            stale.setUpdatedAt(now);
            applyStatus(stale, now);
            repository.save(stale);
            if (recordHistory) {
                recordHistory(stale, elapsedMillis(startedAtNs), now);
            }
            refreshed.add(stale);
        }

        List<CredentialRotationRegistryEntry> sorted = sortEntries(refreshed);
        syncAlertIncidents(sorted, previousAlertStates);
        return new RegistrySnapshot(now, buildOverview(sorted), sorted);
    }

    private void applyDiscovery(CredentialRotationRegistryEntry item,
                                DiscoveredCredential discovered,
                                OffsetDateTime now) {
        item.setEntryKey(discovered.entryKey());
        item.setIntegrationKind(discovered.integrationKind());
        item.setCredentialKind(discovered.credentialKind());
        item.setDisplayName(discovered.displayName());
        item.setSourceType(discovered.sourceType());
        item.setSourceRef(discovered.sourceRef());
        item.setSourcePresent(true);
        item.setSecretPresent(discovered.secretPresent());
        item.setLastSeenAt(now);
        item.setLastCheckedAt(now);
        if (item.getCreatedAt() == null) {
            item.setCreatedAt(now);
        }
        item.setUpdatedAt(now);
    }

    private Map<String, DiscoveredCredential> discoverCredentials() {
        Map<String, DiscoveredCredential> discovered = new LinkedHashMap<>();
        Map<String, Object> settings = sharedConfigService.loadSettings();
        List<Channel> channels = channelRepository.findAll();

        addSharedBotCredentials(discovered, sharedConfigService.loadBotCredentials());
        addLegacyChannelTokens(discovered, channels);
        addChannelWebhookSecrets(discovered, channels);
        addSettingsSecrets(discovered, settings);
        addSettingsNetworkRouteSecrets(discovered, settings);
        addChannelNetworkRouteSecrets(discovered, channels);
        addLocationsIikoServerSources(discovered, settings);
        addIikoApiMonitorSecrets(discovered);
        addAutomationCredentials(discovered);
        addRuntimeSecrets(discovered);

        return discovered;
    }

    private void addSharedBotCredentials(Map<String, DiscoveredCredential> target, List<BotCredential> credentials) {
        if (credentials == null) {
            return;
        }
        for (BotCredential credential : credentials) {
            if (credential == null) {
                continue;
            }
            String platform = normalizeKey(credential.platform(), "telegram");
            String name = normalizeOptional(credential.name());
            String keyPart = credential.id() != null
                ? String.valueOf(credential.id())
                : slug(name + "-" + platform);
            if (!StringUtils.hasText(keyPart)) {
                continue;
            }
            register(target, new DiscoveredCredential(
                "shared.bot-credential." + keyPart,
                platform,
                "bot_token",
                "Bot credential · " + defaultIfBlank(name, platform.toUpperCase(Locale.ROOT)),
                "shared_config",
                "bot_credentials.json#" + keyPart,
                StringUtils.hasText(credential.token())
            ));
        }
    }

    private void addLegacyChannelTokens(Map<String, DiscoveredCredential> target, List<Channel> channels) {
        if (channels == null) {
            return;
        }
        for (Channel channel : channels) {
            if (channel == null || channel.getId() == null) {
                continue;
            }
            boolean shouldTrack = StringUtils.hasText(channel.getToken()) || channel.getCredentialId() == null;
            if (!shouldTrack) {
                continue;
            }
            register(target, new DiscoveredCredential(
                "channel." + channel.getId() + ".token",
                normalizePlatform(channel),
                "bot_token",
                "Channel token · " + defaultIfBlank(channel.getChannelName(), "channel #" + channel.getId()),
                "channel",
                "channels#" + channel.getId() + ".token",
                StringUtils.hasText(channel.getToken())
            ));
        }
    }

    private void addChannelWebhookSecrets(Map<String, DiscoveredCredential> target, List<Channel> channels) {
        if (channels == null) {
            return;
        }
        for (Channel channel : channels) {
            if (channel == null || channel.getId() == null) {
                continue;
            }
            String platform = normalizePlatform(channel);
            Map<String, Object> platformConfig = parseJsonMap(channel.getPlatformConfig());
            String displayName = defaultIfBlank(channel.getChannelName(), "channel #" + channel.getId());
            if ("vk".equals(platform)) {
                Integer groupId = readInteger(platformConfig, "group_id", "groupId");
                boolean webhookExpected = groupId != null && groupId > 0;
                String confirmationToken = readString(platformConfig, "confirmation_token", "confirmationToken");
                String secret = readString(platformConfig, "secret", "callback_secret", "callbackSecret");
                if (webhookExpected || StringUtils.hasText(confirmationToken)) {
                    register(target, new DiscoveredCredential(
                        "channel." + channel.getId() + ".vk.confirmation_token",
                        "vk",
                        "webhook_confirmation_token",
                        "VK confirmation token · " + displayName,
                        "channel_config",
                        "channels#" + channel.getId() + ".platformConfig.confirmation_token",
                        StringUtils.hasText(confirmationToken)
                    ));
                }
                if (webhookExpected || StringUtils.hasText(secret)) {
                    register(target, new DiscoveredCredential(
                        "channel." + channel.getId() + ".vk.webhook_secret",
                        "vk",
                        "webhook_secret",
                        "VK webhook secret · " + displayName,
                        "channel_config",
                        "channels#" + channel.getId() + ".platformConfig.secret",
                        StringUtils.hasText(secret)
                    ));
                }
            }
            if ("max".equals(platform)) {
                String secret = readString(platformConfig, "secret", "webhook_secret", "webhookSecret");
                if (StringUtils.hasText(secret)) {
                    register(target, new DiscoveredCredential(
                        "channel." + channel.getId() + ".max.webhook_secret",
                        "max",
                        "webhook_secret",
                        "MAX webhook secret · " + displayName,
                        "channel_config",
                        "channels#" + channel.getId() + ".platformConfig.webhook_secret",
                        true
                    ));
                }
            }
        }
    }

    private void addSettingsSecrets(Map<String, DiscoveredCredential> target, Map<String, Object> settings) {
        if (settings == null || settings.isEmpty()) {
            return;
        }

        NetBoxSyncSettingsService.NetBoxSyncSettings netBox = netBoxSyncSettingsService.load(settings);
        if (netBox.enabled() || StringUtils.hasText(netBox.baseUrl()) || StringUtils.hasText(netBox.apiToken())) {
            register(target, new DiscoveredCredential(
                "settings.netbox.api_token",
                "netbox",
                "api_token",
                "NetBox sync API token",
                "settings_json",
                "settings.json#netbox_sync.api_token",
                StringUtils.hasText(netBox.apiToken())
            ));
        }

        Map<String, Object> notion = mapValue(settings.get("knowledge_base_config"));
        // Use the importer's credential source; settings.json no longer stores this secret.
        boolean notionTokenPresent = notionTokenService != null && notionTokenService.hasStoredToken();
        boolean notionExternal = notionTokenService != null && notionTokenService.externallyManaged();
        boolean notionConfigured = parseBoolean(notion.get("enabled"))
            || StringUtils.hasText(readString(notion, "source_url", "sourceUrl"))
            || notionTokenPresent;
        if (notionConfigured) {
            register(target, new DiscoveredCredential(
                "settings.notion.token",
                "notion",
                "integration_token",
                "Notion knowledge base token",
                notionExternal ? "environment" : "shared_config",
                notionExternal ? "NOTION_TOKEN" : "notion-credentials.json#token",
                notionTokenPresent
            ));
        }

        Map<String, Object> dialogConfig = mapValue(settings.get("dialog_config"));
        String macroExternalUrl = readString(dialogConfig, "macro_variable_catalog_external_url");
        String macroExternalToken = readString(dialogConfig, "macro_variable_catalog_external_auth_token");
        if (StringUtils.hasText(macroExternalUrl) || StringUtils.hasText(macroExternalToken)) {
            register(target, new DiscoveredCredential(
                "settings.dialog.macro_external_auth_token",
                "dialog",
                "external_auth_token",
                "Dialog macro external catalog auth token",
                "settings_json",
                "settings.json#dialog_config.macro_variable_catalog_external_auth_token",
                StringUtils.hasText(macroExternalToken)
            ));
        }

        String workspaceExternalUrl = readString(dialogConfig, "workspace_client_external_profile_url");
        String workspaceExternalToken = readString(dialogConfig, "workspace_client_external_profile_auth_token");
        if (StringUtils.hasText(workspaceExternalUrl) || StringUtils.hasText(workspaceExternalToken)) {
            register(target, new DiscoveredCredential(
                "settings.dialog.workspace_external_profile_auth_token",
                "dialog",
                "external_auth_token",
                "Workspace external profile auth token",
                "settings_json",
                "settings.json#dialog_config.workspace_client_external_profile_auth_token",
                StringUtils.hasText(workspaceExternalToken)
            ));
        }
    }

    private void addLocationsIikoServerSources(Map<String, DiscoveredCredential> target, Map<String, Object> settings) {
        List<LocationsIikoServerSourceSettingsService.LocationIikoServerSource> sources =
            locationsIikoServerSourceSettingsService.loadForRuntime(settings);
        for (LocationsIikoServerSourceSettingsService.LocationIikoServerSource source : sources) {
            if (source == null || !StringUtils.hasText(source.id())) {
                continue;
            }
            register(target, new DiscoveredCredential(
                "settings.locations_iiko_server_sources." + source.id(),
                "iiko_server",
                "api_secret",
                "iikoServer source secret · " + defaultIfBlank(source.name(), source.baseUrl()),
                "settings_json",
                "settings.json#locations_iiko_server_sources[" + source.id() + "].api_secret",
                StringUtils.hasText(source.apiSecret())
            ));
        }
    }

    private void addIikoApiMonitorSecrets(Map<String, DiscoveredCredential> target) {
        List<IikoApiMonitor> monitors = iikoApiMonitorRepository.findAllByOrderByMonitorNameAscIdAsc();
        for (IikoApiMonitor monitor : monitors) {
            if (monitor == null || monitor.getId() == null) {
                continue;
            }
            register(target, new DiscoveredCredential(
                "monitoring.iiko_api_monitors." + monitor.getId(),
                "iiko",
                "api_login",
                "iiko API monitor key · " + defaultIfBlank(monitor.getMonitorName(), "monitor #" + monitor.getId()),
                "monitoring_db",
                "iiko_api_monitors#" + monitor.getId() + ".api_login",
                StringUtils.hasText(monitor.getApiLogin())
            ));
        }
    }

    private void addAutomationCredentials(Map<String, DiscoveredCredential> target) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
            SELECT value, extra_json
              FROM settings_parameters
             WHERE param_type = ?
               AND is_deleted = FALSE
            """,
            AUTOMATION_PARAM_TYPE
        );
        Map<String,Long> counts = rows.stream().collect(java.util.stream.Collectors.groupingBy(
                row -> Objects.toString(row.get("value"), ""), java.util.stream.Collectors.counting()));
        for (Map<String, Object> row : rows) {
            String accountId = Objects.toString(row.get("value"), "");
            if (!canonicalAccountId(accountId) || counts.get(accountId) != 1L) continue;
            Map<String, Object> payload = parseJsonMap(Objects.toString(row.get("extra_json"), ""));
            if (payload == null || payload.isEmpty()) {
                continue;
            }

            Map<String, Object> bitrix24 = mapValue(payload.get("bitrix24"));
            String portalUrl = readString(bitrix24, "portal_url", "portalUrl");
            String webhookUrl = readString(bitrix24, "webhook_url", "webhookUrl");
            if (StringUtils.hasText(portalUrl) || StringUtils.hasText(webhookUrl)) {
                register(target, new DiscoveredCredential(
                    "employee-discount.account-" + accountId + ".bitrix24.webhook_url",
                    "bitrix24",
                    "webhook_url",
                    "Bitrix24 webhook · account #" + accountId,
                    "settings_parameters",
                    "settings_parameters." + AUTOMATION_PARAM_TYPE + "[" + accountId + "].bitrix24.webhook_url",
                    StringUtils.hasText(webhookUrl)
                ));
            }

            Map<String, Object> iikoProfiles = mapValue(payload.get("iiko_profiles"));
            for (Map.Entry<String, Object> profileEntry : iikoProfiles.entrySet()) {
                Map<String, Object> profile = mapValue(profileEntry.getValue());
                String baseUrl = readString(profile, "base_url", "baseUrl");
                String apiSecret = readString(profile, "api_secret", "apiSecret", "password");
                String profileKey = automationProfileKey(profileEntry.getKey());
                if (!StringUtils.hasText(baseUrl) && !StringUtils.hasText(apiSecret)) {
                    continue;
                }
                register(target, new DiscoveredCredential(
                    "employee-discount.account-" + accountId + ".iiko." + profileKey + ".api_secret",
                    "iiko",
                    "api_secret",
                    "iiko profile secret · account #" + accountId + " · " + defaultIfBlank(baseUrl, profileEntry.getKey()),
                    "settings_parameters",
                    "settings_parameters." + AUTOMATION_PARAM_TYPE + "[" + accountId + "].iiko_profiles[" + profileEntry.getKey() + "].api_secret",
                    StringUtils.hasText(apiSecret)
                ));
            }
        }
    }

    private boolean canonicalAccountId(String value) {
        try {
            long id = Long.parseLong(value);
            return id > 0 && Long.toString(id).equals(value);
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private String automationProfileKey(String value) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private void addRuntimeSecrets(Map<String, DiscoveredCredential> target) {
        String internalApiToken = environment.getProperty("app.bots.internal-api.token", DEFAULT_INTERNAL_BOT_API_TOKEN);
        register(target, new DiscoveredCredential(
            "env.app_internal_bot_api_token",
            "internal_api",
            "shared_secret",
            "Panel internal bot API token",
            "environment",
            "app.bots.internal-api.token",
            StringUtils.hasText(internalApiToken)
        ));

        String signatureSecret = environment.getProperty("app.bots.internal-api.signature-secret", "");
        if (StringUtils.hasText(signatureSecret)) {
            register(target, new DiscoveredCredential(
                "env.app_internal_bot_api_signature_secret",
                "internal_api",
                "signature_secret",
                "Panel internal bot API signature secret",
                "environment",
                "app.bots.internal-api.signature-secret",
                true
            ));
        }

        String rememberMeKey = panelSecurityProperties.getRememberMeKey();
        if (!StringUtils.hasText(rememberMeKey)) {
            rememberMeKey = DEFAULT_REMEMBER_ME_KEY;
        }
        register(target, new DiscoveredCredential(
            "env.app_security_remember_me_key",
            "panel_security",
            "remember_me_key",
            "Panel remember-me key",
            "environment",
            "app.security.remember-me-key",
            StringUtils.hasText(rememberMeKey)
        ));
    }

    private void applyStatus(CredentialRotationRegistryEntry item, OffsetDateTime now) {
        applyStatus(item, now, !STATUS_NOT_REQUIRED.equals(item.getLastStatus()));
    }

    private void applyStatus(CredentialRotationRegistryEntry item, OffsetDateTime now, boolean required) {
        if (!required) {
            item.setLastStatus(STATUS_NOT_REQUIRED);
            item.setStatusLevel(LEVEL_OK);
            item.setStatusReason("Эти учётные данные не требуются выбранному сетевому маршруту. Пустое поле не означает отказ подключения.");
            item.setNextRotationDueAt(null);
            return;
        }
        StatusAssessment assessment = assessStatus(item, now);
        item.setLastStatus(assessment.statusCode());
        item.setStatusLevel(assessment.statusLevel());
        item.setStatusReason(assessment.reason());
        item.setNextRotationDueAt(assessment.nextRotationDueAt());
    }

    private StatusAssessment assessStatus(CredentialRotationRegistryEntry item, OffsetDateTime now) {
        if (!Boolean.TRUE.equals(item.getSourcePresent())) {
            return new StatusAssessment(
                STATUS_SOURCE_REMOVED,
                LEVEL_CRITICAL,
                "Источник секрета больше не обнаружен. Проверьте cleanup или перенастройку интеграции.",
                computeNextRotationDueAt(item.getRotatedAt(), item.getRotationIntervalDays())
            );
        }
        if (!Boolean.TRUE.equals(item.getSecretPresent())) {
            return new StatusAssessment(
                STATUS_MISSING_SECRET,
                LEVEL_CRITICAL,
                "Источник найден, но значение секрета сейчас пустое или не сохранено.",
                computeNextRotationDueAt(item.getRotatedAt(), item.getRotationIntervalDays())
            );
        }

        OffsetDateTime nextRotationDueAt = computeNextRotationDueAt(item.getRotatedAt(), item.getRotationIntervalDays());
        List<StatusCandidate> candidates = new ArrayList<>();

        addExpiryCandidate(candidates, item.getExpiresAt(), now);
        addRotationCandidate(candidates, nextRotationDueAt, now);

        if (candidates.isEmpty()) {
            return new StatusAssessment(
                STATUS_TRACKING_MISSING,
                LEVEL_WARNING,
                "Заполните expires_at или rotated_at + rotation_interval_days, чтобы отслеживать expiry/rotation окна.",
                nextRotationDueAt
            );
        }

        candidates.sort(Comparator
            .comparingInt((StatusCandidate itemCandidate) -> severityRank(itemCandidate.statusLevel()))
            .thenComparing(itemCandidate -> itemCandidate.dueAt() == null ? OffsetDateTime.MAX : itemCandidate.dueAt()));

        StatusCandidate top = candidates.get(0);
        if (severityRank(top.statusLevel()) > severityRank(LEVEL_WARNING)) {
            return new StatusAssessment(STATUS_HEALTHY, LEVEL_OK, "Rotation metadata заполнена; ближайшие окна вне warning horizon.", nextRotationDueAt);
        }
        return new StatusAssessment(top.statusCode(), top.statusLevel(), top.reason(), nextRotationDueAt);
    }

    private void addExpiryCandidate(List<StatusCandidate> candidates, OffsetDateTime expiresAt, OffsetDateTime now) {
        if (expiresAt == null) {
            return;
        }
        long days = ChronoUnit.DAYS.between(now.toLocalDate(), expiresAt.toLocalDate());
        if (expiresAt.isBefore(now)) {
            candidates.add(new StatusCandidate(
                STATUS_EXPIRED,
                LEVEL_CRITICAL,
                "Секрет истёк " + formatWhen(expiresAt) + ".",
                expiresAt
            ));
            return;
        }
        if (days <= 7) {
            candidates.add(new StatusCandidate(
                STATUS_EXPIRES_SOON,
                LEVEL_CRITICAL,
                "Секрет истекает " + formatWhen(expiresAt) + " (через " + Math.max(days, 0) + " дн.).",
                expiresAt
            ));
            return;
        }
        if (days <= 14 || days <= 30) {
            candidates.add(new StatusCandidate(
                STATUS_EXPIRES_SOON,
                LEVEL_WARNING,
                "Секрет истекает " + formatWhen(expiresAt) + " (через " + Math.max(days, 0) + " дн.).",
                expiresAt
            ));
            return;
        }
        candidates.add(new StatusCandidate(
            STATUS_HEALTHY,
            LEVEL_OK,
            "Expiry за пределами warning horizon: " + formatWhen(expiresAt) + ".",
            expiresAt
        ));
    }

    private void addRotationCandidate(List<StatusCandidate> candidates, OffsetDateTime nextRotationDueAt, OffsetDateTime now) {
        if (nextRotationDueAt == null) {
            return;
        }
        long days = ChronoUnit.DAYS.between(now.toLocalDate(), nextRotationDueAt.toLocalDate());
        if (nextRotationDueAt.isBefore(now)) {
            candidates.add(new StatusCandidate(
                STATUS_ROTATION_OVERDUE,
                LEVEL_CRITICAL,
                "Плановая ротация просрочена с " + formatWhen(nextRotationDueAt) + ".",
                nextRotationDueAt
            ));
            return;
        }
        if (days <= 7) {
            candidates.add(new StatusCandidate(
                STATUS_ROTATION_DUE_SOON,
                LEVEL_CRITICAL,
                "Плановая ротация требуется до " + formatWhen(nextRotationDueAt) + " (через " + Math.max(days, 0) + " дн.).",
                nextRotationDueAt
            ));
            return;
        }
        if (days <= 14 || days <= 30) {
            candidates.add(new StatusCandidate(
                STATUS_ROTATION_DUE_SOON,
                LEVEL_WARNING,
                "Плановая ротация требуется до " + formatWhen(nextRotationDueAt) + " (через " + Math.max(days, 0) + " дн.).",
                nextRotationDueAt
            ));
            return;
        }
        candidates.add(new StatusCandidate(
            STATUS_HEALTHY,
            LEVEL_OK,
            "Следующее окно ротации: " + formatWhen(nextRotationDueAt) + ".",
            nextRotationDueAt
        ));
    }

    private OffsetDateTime computeNextRotationDueAt(OffsetDateTime rotatedAt, Integer rotationIntervalDays) {
        if (rotatedAt == null || rotationIntervalDays == null || rotationIntervalDays <= 0) {
            return null;
        }
        return rotatedAt.plusDays(rotationIntervalDays.longValue());
    }

    private RegistryOverview buildOverview(List<CredentialRotationRegistryEntry> items) {
        int total = 0;
        int ok = 0;
        int warning = 0;
        int critical = 0;
        int trackingMissing = 0;
        int missingSecret = 0;
        int sourceRemoved = 0;
        for (CredentialRotationRegistryEntry item : items) {
            total++;
            String level = normalizeKey(item.getStatusLevel(), LEVEL_CRITICAL);
            if (LEVEL_OK.equals(level)) {
                ok++;
            } else if (LEVEL_WARNING.equals(level)) {
                warning++;
            } else {
                critical++;
            }
            String status = normalizeKey(item.getLastStatus(), "");
            if (STATUS_TRACKING_MISSING.equals(status)) {
                trackingMissing++;
            } else if (STATUS_MISSING_SECRET.equals(status)) {
                missingSecret++;
            } else if (STATUS_SOURCE_REMOVED.equals(status)) {
                sourceRemoved++;
            }
        }
        return new RegistryOverview(total, ok, warning, critical, trackingMissing, missingSecret, sourceRemoved);
    }

    private void recordHistory(CredentialRotationRegistryEntry item, long durationMs, OffsetDateTime createdAt) {
        if (item.getId() == null) {
            return;
        }
        historyRepository.record(
            MONITOR_KIND,
            item.getId(),
            CHECK_KIND,
            item.getLastStatus(),
            trim(buildSummary(item), MAX_SUMMARY_LENGTH),
            trim(buildDetails(item), MAX_DETAILS_LENGTH),
            null,
            durationMs,
            createdAt
        );
    }

    private void applyImportedMetadata(CredentialRotationRegistryEntry item,
                                       CredentialRotationExternalMetadataImportService.ImportedMetadata importedMetadata) {
        if (item == null || importedMetadata == null) {
            return;
        }
        boolean override = importedMetadata.overrideManualMetadata();
        if (importedMetadata.expiresAt() != null && (override || item.getExpiresAt() == null)) {
            item.setExpiresAt(importedMetadata.expiresAt());
        }
        if (importedMetadata.rotatedAt() != null && (override || item.getRotatedAt() == null)) {
            item.setRotatedAt(importedMetadata.rotatedAt());
        }
        Integer intervalDays = normalizeImportedRotationIntervalDays(importedMetadata.rotationIntervalDays());
        if (intervalDays != null && (override || item.getRotationIntervalDays() == null)) {
            item.setRotationIntervalDays(intervalDays);
        }
        if (StringUtils.hasText(importedMetadata.ownerName()) && (override || !StringUtils.hasText(item.getOwnerName()))) {
            item.setOwnerName(importedMetadata.ownerName().trim());
        }
        if (StringUtils.hasText(importedMetadata.note()) && (override || !StringUtils.hasText(item.getNote()))) {
            item.setNote(importedMetadata.note().trim());
        }
    }

    private Integer normalizeImportedRotationIntervalDays(Integer value) {
        if (value == null || value < 1 || value > 3650) {
            return null;
        }
        return value;
    }

    private void syncAlertIncidents(List<CredentialRotationRegistryEntry> items,
                                    Map<String, AlertState> previousAlertStates) {
        if (items == null || items.isEmpty()) {
            return;
        }
        Map<String, IncidentWorkbenchState> activeIncidentByKey = loadActiveIncidentStates();
        for (CredentialRotationRegistryEntry item : items) {
            syncAlertIncident(item, previousAlertStates, activeIncidentByKey);
        }
    }

    private void addSettingsNetworkRouteSecrets(Map<String, DiscoveredCredential> target, Map<String, Object> settings) {
        Map<String, Object> integrationNetwork = mapValue(settings.get("integration_network"));
        addRouteProxySecrets(
            target,
            mapValue(integrationNetwork.get("project")),
            "network.project",
            "Project network route",
            "settings_json",
            "settings.json#integration_network.project"
        );
        addRouteProxySecrets(
            target,
            mapValue(integrationNetwork.get("bots")),
            "network.bots",
            "Bots network route",
            "settings_json",
            "settings.json#integration_network.bots"
        );

        Object rawProfiles = settings.get("integration_network_profiles");
        if (!(rawProfiles instanceof List<?> profiles)) {
            return;
        }
        for (Object rawProfile : profiles) {
            Map<String, Object> profile = mapValue(rawProfile);
            String profileId = normalizeOptional(profile.get("id"));
            if (!StringUtils.hasText(profileId)) {
                continue;
            }
            String profileName = readString(profile, "name");
            addRouteProxySecrets(
                target,
                profile,
                "network.profile." + slug(profileId),
                "Network profile · " + defaultIfBlank(profileName, profileId),
                "settings_json",
                "settings.json#integration_network_profiles[" + profileId + "]"
            );
        }
    }

    private void addChannelNetworkRouteSecrets(Map<String, DiscoveredCredential> target, List<Channel> channels) {
        if (channels == null) {
            return;
        }
        for (Channel channel : channels) {
            if (channel == null || channel.getId() == null) {
                continue;
            }
            Map<String, Object> deliverySettings = parseJsonMap(channel.getDeliverySettings());
            Map<String, Object> route = mapValue(deliverySettings.get("network_route"));
            addRouteProxySecrets(
                target,
                route,
                "channel." + channel.getId() + ".network_route",
                "Channel network route · " + defaultIfBlank(channel.getChannelName(), "channel #" + channel.getId()),
                "channel_delivery_settings",
                "channels#" + channel.getId() + ".deliverySettings.network_route"
            );
        }
    }

    private void addRouteProxySecrets(Map<String, DiscoveredCredential> target,
                                      Map<String, Object> route,
                                      String entryPrefix,
                                      String displayPrefix,
                                      String sourceType,
                                      String sourceRefBase) {
        if (!StringUtils.hasText(entryPrefix)) {
            return;
        }
        route = route == null ? Map.of() : route;
        Map<String, Object> proxy = mapValue(route.get("proxy"));
        String scheme = readString(proxy, "scheme");
        String username = readString(proxy, "username");
        String password = readString(proxy, "password");
        String token = readString(proxy, "token");

        boolean proxySelected = "proxy".equalsIgnoreCase(readString(route, "mode"));
        boolean passwordExpected = proxySelected && !"vless".equalsIgnoreCase(scheme) && StringUtils.hasText(username);
            register(target, new DiscoveredCredential(
                entryPrefix + ".proxy.password",
                "network_route",
                "proxy_password",
                displayPrefix + " proxy password",
                sourceType,
                sourceRefBase + ".proxy.password",
                StringUtils.hasText(password),
                passwordExpected
            ));

        boolean tokenExpected = proxySelected && "vless".equalsIgnoreCase(scheme);
            register(target, new DiscoveredCredential(
                entryPrefix + ".proxy.token",
                "network_route",
                "proxy_token",
                displayPrefix + " proxy token",
                sourceType,
                sourceRefBase + ".proxy.token",
                StringUtils.hasText(token),
                tokenExpected
            ));
    }

    private void syncAlertIncident(CredentialRotationRegistryEntry item,
                                   Map<String, AlertState> previousAlertStates,
                                   Map<String, IncidentWorkbenchState> activeIncidentByKey) {
        String entryKey = normalizeOptional(item.getEntryKey());
        if (!StringUtils.hasText(entryKey)) {
            return;
        }

        AlertState current = captureAlertState(item);
        AlertState previous = previousAlertStates.get(entryKey);
        IncidentWorkbenchState activeIncidentState = activeIncidentByKey.get(entryKey);
        boolean hasActiveIncident = activeIncidentState != null && activeIncidentState.active();
        boolean incidentContextCurrent = activeIncidentState != null
            && activeIncidentState.contextVersion() >= INCIDENT_CONTEXT_VERSION;

        if (current.critical()) {
            boolean changed = previous == null
                || !previous.critical()
                || !Objects.equals(previous.fingerprint(), current.fingerprint());

            if (changed || !hasActiveIncident || !incidentContextCurrent) {
                incidentService.openOrRefreshSignalIncident(
                    INCIDENT_SIGNAL_TYPE,
                    entryKey,
                    buildIncidentTitle(item),
                    buildIncidentSummary(item),
                    buildIncidentDescription(item),
                    LEVEL_CRITICAL,
                    INCIDENT_SOURCE,
                    buildIncidentPayload(item),
                    INCIDENT_ACTOR
                );
            }
            return;
        }

        if ((previous != null && previous.critical()) || hasActiveIncident) {
            incidentService.resolveSignalIncident(
                INCIDENT_SIGNAL_TYPE,
                entryKey,
                buildIncidentResolvedText(item),
                buildIncidentPayload(item),
                INCIDENT_ACTOR
            );
        }
    }

    private Map<String, IncidentWorkbenchState> loadActiveIncidentStates() {
        Map<String, IncidentWorkbenchState> activeByKey = new LinkedHashMap<>();
        for (Map<String, Object> incident : incidentService.listIncidentSummariesForSignalType(INCIDENT_SIGNAL_TYPE)) {
            String signalKey = normalizeOptional(incident.get("signal_key"));
            if (!StringUtils.hasText(signalKey)) {
                continue;
            }
            IncidentWorkbenchState candidate = new IncidentWorkbenchState(
                isIncidentActive(incident),
                readIncidentContextVersion(incident)
            );
            IncidentWorkbenchState existing = activeByKey.get(signalKey);
            if (existing == null || (!existing.active() && candidate.active())) {
                activeByKey.put(signalKey, candidate);
            }
        }
        return activeByKey;
    }

    private int readIncidentContextVersion(Map<String, Object> incident) {
        if (incident == null) {
            return 0;
        }
        Object rawContext = incident.get("signal_context");
        if (!(rawContext instanceof Map<?, ?> context)) {
            return 0;
        }
        Object rawVersion = context.get("context_version");
        if (rawVersion instanceof Number number) {
            return Math.max(0, number.intValue());
        }
        String normalized = normalizeOptional(rawVersion);
        if (!StringUtils.hasText(normalized)) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(normalized));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private boolean isIncidentActive(Map<String, Object> incident) {
        String status = normalizeKey(normalizeOptional(incident.get("status")), "");
        return !"resolved".equals(status) && !"closed".equals(status);
    }

    private AlertState captureAlertState(CredentialRotationRegistryEntry item) {
        if (item == null) {
            return new AlertState(false, "");
        }
        boolean critical = LEVEL_CRITICAL.equals(normalizeKey(item.getStatusLevel(), LEVEL_CRITICAL));
        return new AlertState(critical, buildAlertFingerprint(item));
    }

    private String buildAlertFingerprint(CredentialRotationRegistryEntry item) {
        List<String> parts = new ArrayList<>();
        parts.add(defaultIfBlank(item.getDisplayName(), ""));
        parts.add(defaultIfBlank(item.getIntegrationKind(), ""));
        parts.add(defaultIfBlank(item.getCredentialKind(), ""));
        parts.add(defaultIfBlank(item.getSourceRef(), ""));
        parts.add(defaultIfBlank(item.getLastStatus(), ""));
        parts.add(defaultIfBlank(item.getStatusLevel(), ""));
        parts.add(defaultIfBlank(item.getStatusReason(), ""));
        parts.add(String.valueOf(Boolean.TRUE.equals(item.getSourcePresent())));
        parts.add(String.valueOf(Boolean.TRUE.equals(item.getSecretPresent())));
        parts.add(stringifyTimestamp(item.getExpiresAt()));
        parts.add(stringifyTimestamp(item.getRotatedAt()));
        parts.add(stringifyTimestamp(item.getNextRotationDueAt()));
        parts.add(item.getRotationIntervalDays() == null ? "" : String.valueOf(item.getRotationIntervalDays()));
        parts.add(defaultIfBlank(item.getOwnerName(), ""));
        parts.add(defaultIfBlank(item.getNote(), ""));
        return String.join("|", parts);
    }

    private String buildIncidentTitle(CredentialRotationRegistryEntry item) {
        return "Критичный риск по секрету: "
            + defaultIfBlank(item.getDisplayName(), defaultIfBlank(item.getEntryKey(), "секрет"));
    }

    private String buildIncidentSummary(CredentialRotationRegistryEntry item) {
        String reason = defaultIfBlank(item.getStatusReason(), "").trim();
        if (StringUtils.hasText(reason)) {
            return reason;
        }
        return buildIncidentStatusLabel(item);
    }

    private String buildIncidentDescription(CredentialRotationRegistryEntry item) {
        return """
            Диагноз: %s
            Почему критично: %s
            Что сделать: %s
            """.formatted(
            buildIncidentSummary(item),
            buildIncidentSeverityExplanation(item),
            buildIncidentNextAction(item)
        ).trim();
    }

    private String buildIncidentResolvedText(CredentialRotationRegistryEntry item) {
        return "Секрет вернулся в некритичное состояние: "
            + defaultIfBlank(item.getDisplayName(), defaultIfBlank(item.getEntryKey(), "секрет"));
    }

    private Map<String, Object> buildIncidentPayload(CredentialRotationRegistryEntry item) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("entry_id", item.getId());
        payload.put("entry_key", defaultIfBlank(item.getEntryKey(), ""));
        payload.put("display_name", defaultIfBlank(item.getDisplayName(), ""));
        payload.put("integration_kind", defaultIfBlank(item.getIntegrationKind(), ""));
        payload.put("credential_kind", defaultIfBlank(item.getCredentialKind(), ""));
        payload.put("source_type", defaultIfBlank(item.getSourceType(), ""));
        payload.put("source_ref", defaultIfBlank(item.getSourceRef(), ""));
        payload.put("source_present", Boolean.TRUE.equals(item.getSourcePresent()));
        payload.put("secret_present", Boolean.TRUE.equals(item.getSecretPresent()));
        payload.put("status_level", defaultIfBlank(item.getStatusLevel(), ""));
        payload.put("last_status", defaultIfBlank(item.getLastStatus(), ""));
        payload.put("status_reason", defaultIfBlank(item.getStatusReason(), ""));
        payload.put("expires_at", stringifyTimestamp(item.getExpiresAt()));
        payload.put("rotated_at", stringifyTimestamp(item.getRotatedAt()));
        payload.put("next_rotation_due_at", stringifyTimestamp(item.getNextRotationDueAt()));
        payload.put("rotation_interval_days", item.getRotationIntervalDays());
        payload.put("owner_name", defaultIfBlank(item.getOwnerName(), ""));
        payload.put("note", defaultIfBlank(item.getNote(), ""));
        payload.put("last_checked_at", stringifyTimestamp(item.getLastCheckedAt()));
        payload.put("last_seen_at", stringifyTimestamp(item.getLastSeenAt()));
        payload.put("signal_family", "credential_rotation");
        payload.put("incident_context_version", INCIDENT_CONTEXT_VERSION);
        payload.put("incident_reason", buildIncidentSummary(item));
        payload.put("incident_status_label", buildIncidentStatusLabel(item));
        payload.put("incident_severity_policy", buildIncidentSeverityPolicy());
        payload.put("incident_severity_reason", buildIncidentSeverityExplanation(item));
        payload.put("incident_next_action", buildIncidentNextAction(item));
        payload.put("incident_warning_handling", "Предупреждения остаются на странице аналитики ротации секретов и не создают инцидент в рабочей панели.");
        payload.put("incident_escalates_to_workbench", LEVEL_CRITICAL.equals(item.getStatusLevel()));
        return payload;
    }

    private String buildIncidentStatusLabel(CredentialRotationRegistryEntry item) {
        String status = normalizeKey(item.getLastStatus(), "");
        return switch (status) {
            case STATUS_NOT_REQUIRED -> "Учётные данные не требуются выбранному сетевому маршруту.";
            case STATUS_SOURCE_REMOVED -> "Источник секрета больше не найден в рабочей конфигурации.";
            case STATUS_MISSING_SECRET -> "Источник найден, но секрет пустой, не сохранён или недоступен для runtime.";
            case STATUS_EXPIRED -> "Срок действия секрета уже истёк.";
            case STATUS_EXPIRES_SOON -> "Секрет находится в критическом окне до истечения срока действия.";
            case STATUS_ROTATION_OVERDUE -> "Плановая ротация секрета уже просрочена.";
            case STATUS_ROTATION_DUE_SOON -> "Плановая ротация секрета вошла в критическое окно.";
            default -> defaultIfBlank(item.getStatusReason(), "Обнаружено критичное состояние контроля ротации секрета.");
        };
    }

    private String buildIncidentSeverityPolicy() {
        return "Инцидент по ротации секрета создаётся только при критичном состоянии. "
            + "Предупреждения остаются на странице аналитики ротации секретов и не создают инцидент в рабочей панели.";
    }

    private String buildIncidentSeverityExplanation(CredentialRotationRegistryEntry item) {
        String status = normalizeKey(item.getLastStatus(), "");
        if (STATUS_NOT_REQUIRED.equals(status)) {
            return "Критичного состояния нет: локальный прокси не выбран или этот способ авторизации не требуется.";
        }
        String trigger = switch (status) {
            case STATUS_SOURCE_REMOVED -> "источник секрета исчез из рабочей конфигурации";
            case STATUS_MISSING_SECRET -> "источник найден, но значение секрета пустое или не сохранено";
            case STATUS_EXPIRED -> "срок действия секрета уже истёк";
            case STATUS_EXPIRES_SOON -> "до истечения секрета осталось 7 дней или меньше";
            case STATUS_ROTATION_OVERDUE -> "плановая ротация уже просрочена";
            case STATUS_ROTATION_DUE_SOON -> "до плановой ротации осталось 7 дней или меньше";
            default -> "реестр пометил запись как critical";
        };
        return buildIncidentSeverityPolicy() + " Текущий инцидент открыт, потому что " + trigger + ".";
    }

    private String buildIncidentNextAction(CredentialRotationRegistryEntry item) {
        String status = normalizeKey(item.getLastStatus(), "");
        return switch (status) {
            case STATUS_NOT_REQUIRED -> "Не заполняйте неиспользуемые поля. При необходимости проверьте выбранный профиль сетевого маршрута.";
            case STATUS_SOURCE_REMOVED -> "Проверьте, не была ли удалена или переименована интеграция либо настройка, из которой читается секрет, и восстановите источник.";
            case STATUS_MISSING_SECRET -> "Откройте настройку, где хранится секрет, заново сохраните секрет и убедитесь, что приложение видит непустое значение.";
            case STATUS_EXPIRED -> "Немедленно перевыпустите секрет, сохраните новое значение в источнике и проверьте работу интеграции.";
            case STATUS_EXPIRES_SOON -> "Запланируйте перевыпуск прямо сейчас: секрет уже в критическом окне до истечения.";
            case STATUS_ROTATION_OVERDUE -> "Проведите ротацию немедленно и зафиксируйте новую дату ротации.";
            case STATUS_ROTATION_DUE_SOON -> "Подтвердите владельца и выполните плановую ротацию до срока, пока она не стала просроченной.";
            default -> "Откройте аналитику ротации секретов, проверьте владельца, срок действия и параметры ротации, затем восстановите корректное состояние секрета.";
        };
    }

    private String stringifyTimestamp(OffsetDateTime value) {
        return value == null ? "" : value.toString();
    }

    private Map<String, AlertState> previousStatesFor(CredentialRotationRegistryEntry item, AlertState state) {
        Map<String, AlertState> states = new LinkedHashMap<>();
        String entryKey = normalizeOptional(item.getEntryKey());
        if (StringUtils.hasText(entryKey)) {
            states.put(entryKey, state);
        }
        return states;
    }

    private String buildSummary(CredentialRotationRegistryEntry item) {
        return item.getDisplayName() + ": " + defaultIfBlank(item.getStatusReason(), defaultIfBlank(item.getLastStatus(), "status updated"));
    }

    private String buildDetails(CredentialRotationRegistryEntry item) {
        List<String> parts = new ArrayList<>();
        parts.add("integration=" + defaultIfBlank(item.getIntegrationKind(), "unknown"));
        parts.add("credential=" + defaultIfBlank(item.getCredentialKind(), "unknown"));
        parts.add("source=" + defaultIfBlank(item.getSourceRef(), "unknown"));
        parts.add("source_present=" + Boolean.TRUE.equals(item.getSourcePresent()));
        parts.add("secret_present=" + Boolean.TRUE.equals(item.getSecretPresent()));
        if (item.getExpiresAt() != null) {
            parts.add("expires_at=" + item.getExpiresAt());
        }
        if (item.getRotatedAt() != null) {
            parts.add("rotated_at=" + item.getRotatedAt());
        }
        if (item.getRotationIntervalDays() != null) {
            parts.add("rotation_interval_days=" + item.getRotationIntervalDays());
        }
        if (item.getNextRotationDueAt() != null) {
            parts.add("next_rotation_due_at=" + item.getNextRotationDueAt());
        }
        if (StringUtils.hasText(item.getOwnerName())) {
            parts.add("owner=" + item.getOwnerName().trim());
        }
        if (StringUtils.hasText(item.getNote())) {
            parts.add("note=" + item.getNote().trim());
        }
        if (StringUtils.hasText(item.getStatusReason())) {
            parts.add("reason=" + item.getStatusReason().trim());
        }
        return String.join("; ", parts);
    }

    private List<CredentialRotationRegistryEntry> sortEntries(List<CredentialRotationRegistryEntry> items) {
        return items.stream()
            .sorted(Comparator
                .comparingInt((CredentialRotationRegistryEntry item) -> severityRank(item.getStatusLevel()))
                .thenComparing(item -> normalizeOptional(item.getDisplayName()))
                .thenComparing(item -> item.getId() == null ? Long.MAX_VALUE : item.getId()))
            .toList();
    }

    private int severityRank(String statusLevel) {
        String normalized = normalizeKey(statusLevel, LEVEL_CRITICAL);
        if (LEVEL_CRITICAL.equals(normalized)) {
            return 0;
        }
        if (LEVEL_WARNING.equals(normalized)) {
            return 1;
        }
        return 2;
    }

    private long elapsedMillis(long startedAtNs) {
        return Math.max(0L, Duration.ofNanos(System.nanoTime() - startedAtNs).toMillis());
    }

    private void register(Map<String, DiscoveredCredential> target, DiscoveredCredential discovered) {
        if (discovered == null || !StringUtils.hasText(discovered.entryKey())) {
            return;
        }
        target.putIfAbsent(discovered.entryKey(), discovered);
    }

    private String normalizePlatform(Channel channel) {
        return normalizeKey(channel != null ? channel.getPlatform() : null, "telegram");
    }

    private String normalizeKey(String raw, String fallback) {
        String normalized = normalizeOptional(raw);
        return StringUtils.hasText(normalized) ? normalized.toLowerCase(Locale.ROOT) : fallback;
    }

    private String normalizeOptional(Object raw) {
        if (raw == null) {
            return null;
        }
        String text = String.valueOf(raw).trim();
        return StringUtils.hasText(text) ? text : null;
    }

    private String defaultIfBlank(String value, String fallback) {
        return StringUtils.hasText(value) ? value.trim() : fallback;
    }

    private Integer normalizeRotationIntervalDays(Integer value) {
        if (value == null) {
            return null;
        }
        if (value < 1 || value > 3_650) {
            throw new IllegalArgumentException("rotation_interval_days must be between 1 and 3650");
        }
        return value;
    }

    private OffsetDateTime parseTimestamp(String raw, String fieldName) {
        String normalized = normalizeOptional(raw);
        if (!StringUtils.hasText(normalized)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(normalized).withOffsetSameInstant(ZoneOffset.UTC);
        } catch (Exception ex) {
            throw new IllegalArgumentException(fieldName + " must be a valid ISO-8601 timestamp");
        }
    }

    private String trim(String value, int limit) {
        if (!StringUtils.hasText(value)) {
            return value == null ? null : value.trim();
        }
        String normalized = value.trim();
        if (normalized.length() <= limit) {
            return normalized;
        }
        return normalized.substring(0, limit);
    }

    private String formatWhen(OffsetDateTime value) {
        return value == null ? "—" : value.truncatedTo(ChronoUnit.MINUTES).toString();
    }

    private String slug(String raw) {
        String value = normalizeOptional(raw);
        if (!StringUtils.hasText(value)) {
            return "";
        }
        return value.toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9._-]+", "-")
            .replaceAll("-{2,}", "-")
            .replaceAll("^-+", "")
            .replaceAll("-+$", "");
    }

    private Map<String, Object> parseJsonMap(String rawJson) {
        String normalized = normalizeOptional(rawJson);
        if (!StringUtils.hasText(normalized)) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(normalized, new TypeReference<LinkedHashMap<String, Object>>() { });
        } catch (Exception ex) {
            return Map.of();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapValue(Object raw) {
        if (raw instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                result.put(Objects.toString(entry.getKey(), ""), entry.getValue());
            }
            return result;
        }
        return Map.of();
    }

    private String readString(Map<String, Object> map, String... keys) {
        if (map == null || map.isEmpty() || keys == null) {
            return "";
        }
        for (String key : keys) {
            if (map.containsKey(key) && StringUtils.hasText(Objects.toString(map.get(key), "").trim())) {
                return Objects.toString(map.get(key), "").trim();
            }
        }
        return "";
    }

    private Integer readInteger(Map<String, Object> map, String... keys) {
        String value = readString(map, keys);
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private boolean parseBoolean(Object raw) {
        if (raw instanceof Boolean value) {
            return value;
        }
        if (raw instanceof Number number) {
            return number.intValue() != 0;
        }
        String text = normalizeOptional(raw);
        return "true".equalsIgnoreCase(text) || "1".equals(text) || "on".equalsIgnoreCase(text);
    }

    private record DiscoveredCredential(String entryKey,
                                        String integrationKind,
                                        String credentialKind,
                                        String displayName,
                                        String sourceType,
                                        String sourceRef,
                                        boolean secretPresent,
                                        boolean required) {
        private DiscoveredCredential(String entryKey, String integrationKind, String credentialKind,
                                     String displayName, String sourceType, String sourceRef, boolean secretPresent) {
            this(entryKey, integrationKind, credentialKind, displayName, sourceType, sourceRef, secretPresent, true);
        }
    }

    private record StatusAssessment(String statusCode,
                                    String statusLevel,
                                    String reason,
                                    OffsetDateTime nextRotationDueAt) {
    }

    private record StatusCandidate(String statusCode,
                                   String statusLevel,
                                   String reason,
                                   OffsetDateTime dueAt) {
    }

    private record AlertState(boolean critical, String fingerprint) {
    }

    private record IncidentWorkbenchState(boolean active, int contextVersion) {
    }

    public record RegistrySnapshot(OffsetDateTime generatedAt,
                                   RegistryOverview overview,
                                   List<CredentialRotationRegistryEntry> items) {
    }

    public record RegistryOverview(int total,
                                   int ok,
                                   int warning,
                                   int critical,
                                   int trackingMissing,
                                   int missingSecret,
                                   int sourceRemoved) {
    }

    public record MetadataPatch(String ownerName,
                                String note,
                                String expiresAt,
                                String rotatedAt,
                                Integer rotationIntervalDays) {
    }
}
