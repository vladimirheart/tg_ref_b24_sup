package com.example.panel.service;

import com.example.panel.security.PanelUserPrincipal;
import java.time.*;
import java.util.*;
import org.springframework.security.core.Authentication;

/** Server-owned identity and activation boundary; legacy drafts never activate delivery. */
public final class ReportScheduleConfig {
    public static final String FORMAT = "appeal_register_v1";
    private ReportScheduleConfig() {}
    public static Map<String,Object> normalize(Map<?,?> raw, Authentication auth) {
        if (!(auth != null && auth.getPrincipal() instanceof PanelUserPrincipal actor) || !actor.isEnabled())
            throw new IllegalArgumentException("Войдите в панель заново перед сохранением автоотчёта.");
        int days = integer(raw.get("period_days"),7), weekday = integer(raw.get("weekday"),1), monthday = integer(raw.get("monthday"),1);
        Long business = nullableLong(raw.get("business_id"));
        String status = text(raw.get("status"));
        new DialogRegisterReportService.Request(days,business,status);
        String frequency = text(raw.get("frequency"));
        if (!Set.of("daily","weekly","monthly").contains(frequency)) throw new IllegalArgumentException("Выберите периодичность отправки.");
        String time = text(raw.get("send_at"));
        if (!time.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9]")) throw new IllegalArgumentException("Время отправки: ЧЧ:ММ, по МСК.");
        if (weekday<1 || weekday>7 || monthday<1 || monthday>28) throw new IllegalArgumentException("День недели: 1–7; день месяца: 1–28.");
        boolean enabled = Boolean.TRUE.equals(raw.get("enabled"));
        if (enabled && !com.example.panel.security.PanelAccessPolicy.has(auth,"PAGE_DIALOGS"))
            throw new IllegalArgumentException("Для автоотправки нужен доступ к странице «Диалоги».");
        Long channel = nullableLong(raw.get("channel_id"));
        String recipient = text(raw.get("recipient_user"));
        if (enabled && (channel == null || channel <= 0 || !recipient.matches("-?[1-9][0-9]{0,18}")))
            throw new IllegalArgumentException("Для автоотправки выберите Telegram-бота и укажите числовой chat_id получателя.");
        if (enabled) try { Long.parseLong(recipient); } catch(NumberFormatException ex) { throw new IllegalArgumentException("Некорректный chat_id получателя."); }
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("format",FORMAT); result.put("enabled",enabled);result.put("period_days",days);
        result.put("business_id",business);result.put("status",status);result.put("frequency",frequency);
        result.put("send_at",time);result.put("weekday",weekday);result.put("monthday",monthday);
        result.put("timezone","Europe/Moscow");result.put("channel_id",channel);result.put("recipient_user",recipient);
        result.put("owner_id",actor.getUserId());result.put("owner_username",actor.getUsername());
        result.put("revision",UUID.randomUUID().toString());result.put("activated_at",Instant.now().toString());
        return result;
    }
    public static Instant due(Map<String,Object> config, Instant now) {
        var local = now.atZone(DialogRegisterReportService.ZONE);
        var candidate = local.toLocalDate().atTime(LocalTime.parse(text(config.get("send_at")))).atZone(DialogRegisterReportService.ZONE);
        switch (text(config.get("frequency"))) {
            case "daily" -> { if(candidate.isAfter(local)) candidate=candidate.minusDays(1); }
            case "weekly" -> {
                candidate=candidate.with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.of(integer(config.get("weekday"),1))));
                if(candidate.isAfter(local)) candidate=candidate.minusWeeks(1);
            }
            case "monthly" -> {
                candidate=candidate.withDayOfMonth(integer(config.get("monthday"),1));
                if(candidate.isAfter(local)) candidate=candidate.minusMonths(1);
            }
            default -> throw new IllegalArgumentException("Неизвестное расписание.");
        }
        return candidate.toInstant();
    }
    public static String text(Object raw) { return raw == null ? "" : String.valueOf(raw).strip(); }
    private static int integer(Object value,int fallback) { return value == null ? fallback : Integer.parseInt(value.toString()); }
    public static Long nullableLong(Object value) { return value == null || text(value).isEmpty() ? null : Long.valueOf(text(value)); }
}
