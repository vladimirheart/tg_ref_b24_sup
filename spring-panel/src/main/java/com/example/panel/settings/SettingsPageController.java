package com.example.panel.settings;

import com.example.panel.config.MultibusinessFeatureFlags;
import com.example.panel.entity.AppSetting;
import com.example.panel.entity.SettingsParameter;
import com.example.panel.repository.AppSettingRepository;
import com.example.panel.repository.ProjectRepository;
import com.example.panel.repository.SettingsParameterRepository;
import com.example.panel.service.AutoCloseConfigNormalizer;
import com.example.panel.service.BotSettingsPayloadNormalizer;
import com.example.panel.service.IikoDepartmentLocationCatalogService;
import com.example.panel.service.NavigationService;
import com.example.panel.service.PermissionService;
import com.example.panel.service.SettingsCatalogService;
import com.example.panel.service.SharedConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Controller
public class SettingsPageController {

    private static final Logger log = LoggerFactory.getLogger(SettingsPageController.class);
    private final NavigationService navigationService;
    private final AppSettingRepository appSettingRepository;
    private final ProjectRepository projectRepository;
    private final SettingsParameterRepository settingsParameterRepository;
    private final SharedConfigService sharedConfigService;
    private final SettingsCatalogService settingsCatalogService;
    private final IikoDepartmentLocationCatalogService locationCatalogService;
    private final PermissionService permissionService;
    private final AutoCloseConfigNormalizer autoCloseConfigNormalizer;
    private final BotSettingsPayloadNormalizer botSettingsPayloadNormalizer;
    private final MultibusinessFeatureFlags multibusinessFlags;
    private final com.example.panel.service.SharedWorkAccessService sharedAccess;
    private final com.example.panel.service.ClientsService clientsService;

    public SettingsPageController(NavigationService navigationService,
                                  AppSettingRepository appSettingRepository,
                                  ProjectRepository projectRepository,
                                  SettingsParameterRepository settingsParameterRepository,
                                  SharedConfigService sharedConfigService,
                                  SettingsCatalogService settingsCatalogService,
                                  IikoDepartmentLocationCatalogService locationCatalogService,
                                  PermissionService permissionService,
                                  AutoCloseConfigNormalizer autoCloseConfigNormalizer,
                                  BotSettingsPayloadNormalizer botSettingsPayloadNormalizer,
                                  MultibusinessFeatureFlags multibusinessFlags, com.example.panel.service.SharedWorkAccessService sharedAccess,
                                  com.example.panel.service.ClientsService clientsService) {
        this.navigationService = navigationService;
        this.appSettingRepository = appSettingRepository;
        this.projectRepository = projectRepository;
        this.settingsParameterRepository = settingsParameterRepository;
        this.sharedConfigService = sharedConfigService;
        this.settingsCatalogService = settingsCatalogService;
        this.locationCatalogService = locationCatalogService;
        this.permissionService = permissionService;
        this.autoCloseConfigNormalizer = autoCloseConfigNormalizer;
        this.botSettingsPayloadNormalizer = botSettingsPayloadNormalizer;
        this.multibusinessFlags = multibusinessFlags;
        this.sharedAccess = sharedAccess;
        this.clientsService = clientsService;
    }

    @GetMapping("/settings")
    @PreAuthorize("hasAuthority('PAGE_SETTINGS')")
    @org.springframework.transaction.annotation.Transactional
    public String settings(Authentication authentication, Model model) {
        navigationService.enrich(model, authentication);
        model.addAttribute("canManageBusinesses", multibusinessFlags.isFoundationEnabled()
                && permissionService.hasAuthority(authentication, "ROLE_ADMIN"));
        try {
            List<AppSetting> appSettings = com.example.panel.security.PanelAccessPolicy.canEdit(authentication, "bot_templates")
                    ? appSettingRepository.findAll() : List.of();
            List<SettingsParameter> systemParameters = settingsParameterRepository.findAll().stream()
                    .filter(parameter -> !com.example.panel.service.SettingsParameterService.isPrivateParameterType(parameter.getParamType()))
                    .filter(parameter -> com.example.panel.security.PanelAccessPolicy.canEdit(authentication,
                            com.example.panel.security.PanelAccessPolicy.parameterBlock(parameter.getParamType())))
                    .toList();
            model.addAttribute("appSettings", appSettings);
            model.addAttribute("systemParameters", systemParameters);
            Map<String, Object> settings = new LinkedHashMap<>(sharedConfigService.loadSettings());
            if (com.example.panel.security.PanelAccessPolicy.canEdit(authentication,"appearance")) {
                java.util.LinkedHashSet<String> statuses = new java.util.LinkedHashSet<>();
                if (settings.get("client_statuses") instanceof List<?> saved)
                    saved.stream().filter(java.util.Objects::nonNull).map(Object::toString).map(String::strip).filter(s->!s.isEmpty()).forEach(statuses::add);
                if (settings.get("client_status_colors") instanceof Map<?,?> colors)
                    colors.keySet().stream().filter(java.util.Objects::nonNull).map(Object::toString).map(String::strip).filter(s->!s.isEmpty()).forEach(statuses::add);
                statuses.addAll(clientsService.loadKnownClientStatuses());
                settings.put("client_statuses",List.copyOf(statuses));
                model.addAttribute("clientStatusUsage", clientsService.loadClientStatusUsage());
            }
            Map<String, Object> normalizedAutoCloseConfig = autoCloseConfigNormalizer.normalize(settings.get("auto_close_config"));
            settings.put("auto_close_config", normalizedAutoCloseConfig);
            settings.put("bot_settings", botSettingsPayloadNormalizer.normalize(settings.get("bot_settings")));
            settings.remove("unblock_request_cooldown_minutes");
            Map<String, Object> visibleSettings = com.example.panel.security.SettingsSecretMasker.settings(settings, authentication);
            model.addAttribute("settingsPayload", visibleSettings);
            Map<String, Boolean> blocks = new LinkedHashMap<>();
            com.example.panel.security.PanelAccessPolicy.BLOCKS.keySet().forEach(key -> blocks.put(key,
                    com.example.panel.security.PanelAccessPolicy.canEdit(authentication, key)));
            model.addAttribute("settingsBlocks", blocks);
            model.addAttribute("autoCloseFallbackHours",
                    com.example.panel.security.PanelAccessPolicy.canEdit(authentication, "auto_close")
                            ? autoCloseConfigNormalizer.resolveFallbackHours(normalizedAutoCloseConfig) : 0);
            model.addAttribute("autoCloseFollowUpProjectId",
                    com.example.panel.security.PanelAccessPolicy.canEdit(authentication, "auto_close")
                            ? autoCloseConfigNormalizer.resolveFollowUpProjectId(normalizedAutoCloseConfig) : null);
            model.addAttribute("autoCloseProjectOptions",
                    com.example.panel.security.PanelAccessPolicy.canEdit(authentication, "auto_close")
                            ? projectRepository.findAllById(sharedAccess.visibleLongIds(com.example.panel.service.SharedWorkAccessService.Kind.PROJECT)).stream()
                                .filter(project->project.getArchivedAt()==null).toList() : List.of());
            model.addAttribute("dialogLegacyQuestionTemplateAudit",
                    buildDialogLegacyQuestionTemplateAudit(visibleSettings));
            IikoDepartmentLocationCatalogService.LocationCatalogSnapshot effectiveCatalog = locationCatalogService.loadCatalog();
            Map<String, Object> effectiveLocationsPayload = locationCatalogService.buildEffectiveLocationsPayload(effectiveCatalog);
            Map<String, Object> effectiveLocationTree = Map.of();
            if (effectiveLocationsPayload.get("tree") instanceof Map<?, ?> tree) {
                effectiveLocationTree = (Map<String, Object>) tree;
            }
            Map<String, Object> effectiveLocationStatuses = Map.of();
            if (effectiveLocationsPayload.get("statuses") instanceof Map<?, ?> statuses) {
                effectiveLocationStatuses = (Map<String, Object>) statuses;
            }
            model.addAttribute("cities", settingsCatalogService.collectCities(effectiveLocationTree));
            Map<String, String> visibleParameterTypes = new LinkedHashMap<>();
            settingsCatalogService.getParameterTypes().forEach((type, label) -> {
                if (com.example.panel.security.PanelAccessPolicy.canEdit(authentication,
                        com.example.panel.security.PanelAccessPolicy.parameterBlock(type))) visibleParameterTypes.put(type, label);
            });
            model.addAttribute("parameterTypes", visibleParameterTypes);
            model.addAttribute("parameterDependencies", settingsCatalogService.getParameterDependencies());
            model.addAttribute("itConnectionCategories", com.example.panel.security.PanelAccessPolicy.canEdit(authentication, "it_connections")
                    ? settingsCatalogService.getItConnectionCategories(settings) : List.of());
            model.addAttribute("itConnectionCategoryFields", settingsCatalogService.getItConnectionCategoryFields());
            model.addAttribute("botQuestionPresets", com.example.panel.security.PanelAccessPolicy.canEdit(authentication, "bot_templates")
                    ? settingsCatalogService.buildLocationPresets(effectiveLocationTree, effectiveLocationStatuses) : Map.of());
            model.addAttribute("canRunStorageInventory", permissionService.isSuperUser(authentication));
            model.addAttribute("canPublishDialogMacros",
                canPublishDialogMacros(authentication, settings));
            log.info("Loaded settings for user {}: {} app settings, {} system parameters", authentication.getName(), appSettings.size(), systemParameters.size());
        } catch (Exception ex) {
            log.error("Failed to load settings page for user {}", authentication != null ? authentication.getName() : "unknown", ex);
            throw ex;
        }
        return "settings/index";
    }

    private boolean canPublishDialogMacros(Authentication authentication, Map<String, Object> settings) {
        if (!permissionService.hasAuthority(authentication, "DIALOG_MACRO_PUBLISH")) {
            return false;
        }
        Set<String> allowedRoles = resolveMacroPublishAllowedRoles(settings);
        return permissionService.hasAnyRole(authentication, allowedRoles);
    }

    private Set<String> resolveMacroPublishAllowedRoles(Map<String, Object> settings) {
        if (settings == null) {
            return Set.of();
        }
        Object dialogConfigRaw = settings.get("dialog_config");
        if (!(dialogConfigRaw instanceof Map<?, ?> dialogConfig)) {
            return Set.of();
        }
        Object allowedRaw = dialogConfig.get("macro_publish_allowed_roles");
        if (!(allowedRaw instanceof List<?> roles)) {
            return Set.of();
        }
        return roles.stream()
                .map(String::valueOf)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
    }

    private Map<String, Object> buildDialogLegacyQuestionTemplateAudit(Map<String, Object> settings) {
        Map<String, Object> audit = new LinkedHashMap<>();
        audit.put("source_path", "dialog_config.question_templates");
        audit.put("classification", "legacy_operator_workspace");
        audit.put("bot_settings_path", "bot_settings.question_templates");
        audit.put("used_by_bot_runtime", false);
        audit.put("workspace_consumers", List.of(
                "settings-dialog-templates-runtime.js",
                "dialogs.js"
        ));
        audit.put("historical_snapshots_are_canonical", false);
        audit.put("historical_snapshot_paths", List.of(
                "temp-recovery/routing-migration-backup-2026-07-08_085737/settings.json"
        ));
        int templateCount = 0;
        if (settings != null) {
            Object dialogConfigRaw = settings.get("dialog_config");
            if (dialogConfigRaw instanceof Map<?, ?> dialogConfig) {
                Object questionTemplatesRaw = dialogConfig.get("question_templates");
                if (questionTemplatesRaw instanceof List<?> questionTemplates) {
                    templateCount = questionTemplates.size();
                }
            }
        }
        audit.put("template_count", templateCount);
        return audit;
    }

}
