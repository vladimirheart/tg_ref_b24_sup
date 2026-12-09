package com.example.panel.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class SettingsUpdateService {

    private static final Logger log = LoggerFactory.getLogger(SettingsUpdateService.class);

    private final SharedConfigService sharedConfigService;
    private final SettingsDialogConfigUpdateService settingsDialogConfigUpdateService;
    private final SettingsTopLevelUpdateService settingsTopLevelUpdateService;
    private final SettingsLocationsUpdateService settingsLocationsUpdateService;
    private final QuestionTemplateSettingsService questionTemplateSettingsService;
    private final com.example.panel.repository.ChannelRepository reportChannels;

    public SettingsUpdateService(SharedConfigService sharedConfigService,
                                 SettingsDialogConfigUpdateService settingsDialogConfigUpdateService,
                                 SettingsTopLevelUpdateService settingsTopLevelUpdateService,
                                 SettingsLocationsUpdateService settingsLocationsUpdateService,
                                 QuestionTemplateSettingsService questionTemplateSettingsService) {
        this(sharedConfigService,settingsDialogConfigUpdateService,settingsTopLevelUpdateService,
                settingsLocationsUpdateService,questionTemplateSettingsService,null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public SettingsUpdateService(SharedConfigService sharedConfigService,
                                 SettingsDialogConfigUpdateService settingsDialogConfigUpdateService,
                                 SettingsTopLevelUpdateService settingsTopLevelUpdateService,
                                 SettingsLocationsUpdateService settingsLocationsUpdateService,
                                 QuestionTemplateSettingsService questionTemplateSettingsService,
                                 com.example.panel.repository.ChannelRepository reportChannels) {
        this.sharedConfigService = sharedConfigService;
        this.settingsDialogConfigUpdateService = settingsDialogConfigUpdateService;
        this.settingsTopLevelUpdateService = settingsTopLevelUpdateService;
        this.settingsLocationsUpdateService = settingsLocationsUpdateService;
        this.questionTemplateSettingsService = questionTemplateSettingsService;
        this.reportChannels = reportChannels;
    }

    public synchronized Map<String, Object> updateSettings(Map<String, Object> payload,
                                              Authentication authentication) {
        try {
            if (payload.get("reporting_config") instanceof Map<?,?> raw
                    && ReportScheduleConfig.FORMAT.equals(raw.get("format"))) {
                var normalized = ReportScheduleConfig.normalize(raw,authentication);
                if (Boolean.TRUE.equals(normalized.get("enabled")) && reportChannels != null) {
                    var channel = reportChannels.findById((Long)normalized.get("channel_id")).orElse(null);
                    if (channel == null || !"telegram".equalsIgnoreCase(channel.getPlatform()) || !Boolean.TRUE.equals(channel.getActive()))
                        throw new IllegalArgumentException("Для автоотправки нужен активный Telegram-бот.");
                }
                payload = new LinkedHashMap<>(payload);
                payload.put("reporting_config",normalized);
            }
            Map<String, Object> previous = sharedConfigService.loadSettings();
            Map<String, Object> settings = new LinkedHashMap<>(previous);
            List<String> updateWarnings = new ArrayList<>();

            boolean modified = settingsTopLevelUpdateService.applyTopLevelUpdates(payload, settings);
            modified |= settingsDialogConfigUpdateService.applyDialogConfigUpdates(
                    payload,
                    settings,
                    authentication,
                    updateWarnings
            );

            if (modified) {
                if (payload.containsKey("bot_settings")) {
                    questionTemplateSettingsService.saveSettings(previous, settings);
                } else {
                    sharedConfigService.saveSettings(settings);
                }
            }

            settingsLocationsUpdateService.applyLocationsUpdate(payload);

            if (payload.get("reporting_config") instanceof Map<?,?> raw && ReportScheduleConfig.FORMAT.equals(raw.get("format"))) {
                Map<String,Object> result = new LinkedHashMap<>();
                result.put("success",true);result.put("reporting_config",settings.get("reporting_config"));
                if (!updateWarnings.isEmpty()) result.put("warnings",updateWarnings);
                return result;
            }
            if (!updateWarnings.isEmpty()) {
                return Map.of("success", true, "warnings", updateWarnings);
            }
            return Map.of("success", true);
        } catch (Exception ex) {
            log.error("Failed to update settings payload", ex);
            String message = ex.getMessage();
            if (!StringUtils.hasText(message)) {
                message = "Не удалось сохранить настройки. Проверьте журнал приложения.";
            }
            return Map.of("success", false, "error", message);
        }
    }
}
