package com.example.panel.service;

import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Objects;
import org.springframework.stereotype.Service;

@Service
public class SettingsDialogRuntimeConfigService {

    public void applySettings(Map<String, Object> payload,
                              Map<String, Object> dialogConfig) {
        putIfPresent(payload, dialogConfig, "dialog_time_metrics", "time_metrics");
        applyBadges(payload, dialogConfig);
        putIfPresent(payload, dialogConfig, "dialog_default_view", "default_view");
        putIfPresent(payload, dialogConfig, "dialog_quick_snooze_minutes", "quick_snooze_minutes");
        putIfPresent(payload, dialogConfig, "dialog_overdue_threshold_hours", "overdue_threshold_hours");
        putIfPresent(payload, dialogConfig, "dialog_list_poll_interval_ms", "list_poll_interval_ms");
        putIfPresent(payload, dialogConfig, "dialog_history_poll_interval_ms", "history_poll_interval_ms");
    }

    private void applyBadges(Map<String,Object> payload, Map<String,Object> config) {
        if (!payload.containsKey("dialog_summary_badges") && !payload.containsKey("dialog_summary_badge_row")) return;
        Map<String,Object> badges = copy(config.get("summary_badges"));
        Map<String,Object> statuses = copy(badges.get("status"));
        if (payload.containsKey("dialog_summary_badges")) {
            Map<String,Object> requested = copy(payload.get("dialog_summary_badges"));
            if (!(requested.get("status") instanceof Map<?,?> raw)) throw new IllegalArgumentException("Укажите настройки статусов.");
            statuses.clear();
            raw.forEach((key,value) -> { String label=label(key); if(statuses.putIfAbsent(label,style(value))!=null) throw new IllegalArgumentException("Названия статусов повторяются."); });
        }
        if (payload.containsKey("dialog_summary_badge_row")) {
            Map<String,Object> patch=copy(payload.get("dialog_summary_badge_row"));
            String previous=patch.get("previous")==null?null:label(patch.get("previous"));
            Object value=patch.get("value");
            if (previous != null && statuses.containsKey(previous) && !Objects.equals(style(statuses.get(previous)),style(patch.get("expected"))))
                throw new IllegalArgumentException("Этот статус изменён другим сотрудником. Обновите настройки перед сохранением.");
            if (value==null) {
                if(previous==null) throw new IllegalArgumentException("Не указан удаляемый статус.");
                statuses.remove(previous);
            } else {
                Map<String,Object> row=copy(value);String next=label(row.get("label"));Map<String,String> colors=style(row);
                if(!next.equals(previous) && statuses.containsKey(next)) throw new IllegalArgumentException("Статус с таким названием уже существует.");
                if(previous!=null && !previous.equals(next)) statuses.remove(previous);statuses.put(next,colors);
            }
        }
        if(statuses.size()>100)throw new IllegalArgumentException("Допустимо не более 100 статусов.");
        badges.put("status",statuses);config.put("summary_badges",badges);
    }
    private static String label(Object value) {
        if(!(value instanceof String text) || text.isBlank() || text.length()>200 || text.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Укажите название статуса до 200 символов.");
        return text.trim().toLowerCase(Locale.ROOT);
    }
    private static Map<String,String> style(Object value) {
        if(!(value instanceof Map<?,?> row))throw new IllegalArgumentException("Укажите цвета статуса.");
        Map<String,String> result=new LinkedHashMap<>();
        for(String key:java.util.List.of("background","text")) {
            Object raw=row.get(key);String color=raw==null?"":raw instanceof String text?text.trim():"invalid";
            if(!color.isEmpty()&&!color.matches("#[a-fA-F0-9]{3}(?:[a-fA-F0-9]{3})?")) throw new IllegalArgumentException("Цвет должен быть в формате HEX, например #e0eff3.");
            result.put(key,color);
        }
        return result;
    }
    private static Map<String,Object> copy(Object value) {
        Map<String,Object> copy=new LinkedHashMap<>();if(value instanceof Map<?,?> map)map.forEach((k,v)->copy.put(String.valueOf(k),v));return copy;
    }

    private void putIfPresent(Map<String, Object> payload,
                              Map<String, Object> dialogConfig,
                              String payloadKey,
                              String configKey) {
        if (payload.containsKey(payloadKey)) {
            dialogConfig.put(configKey, payload.get(payloadKey));
        }
    }
}
