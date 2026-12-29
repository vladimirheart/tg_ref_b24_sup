package com.example.panel.model.dialog;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public record DialogListItem(String ticketId,
                             String requestNumber,
                             Long userId,
                             String username,
                             String clientName,
                             String business,
                             Long channelId,
                             String channelName,
                             String city,
                             String locationName,
                             String problem,
                             String createdAt,
                             String status,
                             Boolean aiProcessing,
                             String resolvedBy,
                             String resolvedAt,
                             String responsible,
                             String createdDate,
                             String createdTime,
                             String clientStatus,
                             String lastMessageSender,
                             String lastMessageTimestamp,
                             Integer unreadCount,
                             Integer rating,
                             String categories,
                             String responsibleDisplayName,
                             String responsibleAvatarUrl,
                             Long businessId,
                             String ticketPublicId,
                             String scopeKind) {

    public DialogListItem {
        problem = DialogProblemText.forDisplay(problem);
    }

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    /**
     * Compatibility constructor for consumers that do not yet receive the
     * canonical ticket scope. New list reads must use the full constructor.
     */
    public DialogListItem(String ticketId,
                          String requestNumber,
                          Long userId,
                          String username,
                          String clientName,
                          String business,
                          Long channelId,
                          String channelName,
                          String city,
                          String locationName,
                          String problem,
                          String createdAt,
                          String status,
                          Boolean aiProcessing,
                          String resolvedBy,
                          String resolvedAt,
                          String responsible,
                          String createdDate,
                          String createdTime,
                          String clientStatus,
                          String lastMessageSender,
                          String lastMessageTimestamp,
                          Integer unreadCount,
                          Integer rating,
                          String categories,
                          String responsibleDisplayName,
                          String responsibleAvatarUrl) {
        this(ticketId, requestNumber, userId, username, clientName, business,
                channelId, channelName, city, locationName, problem, createdAt,
                status, aiProcessing, resolvedBy, resolvedAt, responsible,
                createdDate, createdTime, clientStatus, lastMessageSender,
                lastMessageTimestamp, unreadCount, rating, categories,
                responsibleDisplayName, responsibleAvatarUrl, null, null, null);
    }

    public DialogListItem(String ticketId,
                          String requestNumber,
                          Long userId,
                          String username,
                          String clientName,
                          String business,
                          Long channelId,
                          String channelName,
                          String city,
                          String locationName,
                          String problem,
                          String createdAt,
                          String status,
                          Boolean aiProcessing,
                          String resolvedBy,
                          String responsible,
                          String createdDate,
                          String createdTime,
                          String clientStatus,
                          String lastMessageSender,
                          String lastMessageTimestamp,
                          Integer unreadCount,
                          Integer rating,
                          String categories) {
        this(ticketId,
                requestNumber,
                userId,
                username,
                clientName,
                business,
                channelId,
                channelName,
                city,
                locationName,
                problem,
                createdAt,
                status,
                aiProcessing,
                resolvedBy,
                null,
                responsible,
                createdDate,
                createdTime,
                clientStatus,
                lastMessageSender,
                lastMessageTimestamp,
                unreadCount,
                rating,
                categories,
                null,
                null);
    }

    public DialogListItem(String ticketId,
                          Long requestNumber,
                          Long userId,
                          String username,
                          String clientName,
                          String business,
                          Long channelId,
                          String channelName,
                          String city,
                          String locationName,
                          String problem,
                          String createdAt,
                          String status,
                          Boolean aiProcessing,
                          String resolvedBy,
                          String responsible,
                          String createdDate,
                          String createdTime,
                          String clientStatus,
                          String lastMessageSender,
                          String lastMessageTimestamp,
                          Integer unreadCount,
                          Integer rating,
                          String categories) {
        this(ticketId,
                requestNumber != null ? requestNumber.toString() : null,
                userId,
                username,
                clientName,
                business,
                channelId,
                channelName,
                city,
                locationName,
                problem,
                createdAt,
                status,
                aiProcessing,
                resolvedBy,
                responsible,
                createdDate,
                createdTime,
                clientStatus,
                lastMessageSender,
                lastMessageTimestamp,
                unreadCount,
                rating,
                categories);
    }

    public DialogListItem(String ticketId,
                          Long requestNumber,
                          Long userId,
                          String username,
                          String clientName,
                          String business,
                          Long channelId,
                          String channelName,
                          String city,
                          String locationName,
                          String problem,
                          String createdAt,
                          String status,
                          Boolean aiProcessing,
                          String resolvedBy,
                          String resolvedAt,
                          String responsible,
                          String createdDate,
                          String createdTime,
                          String clientStatus,
                          String lastMessageSender,
                          String lastMessageTimestamp,
                          Integer unreadCount,
                          Integer rating,
                          String categories,
                          String responsibleDisplayName,
                          String responsibleAvatarUrl) {
        this(ticketId,
                requestNumber != null ? requestNumber.toString() : null,
                userId,
                username,
                clientName,
                business,
                channelId,
                channelName,
                city,
                locationName,
                problem,
                createdAt,
                status,
                aiProcessing,
                resolvedBy,
                resolvedAt,
                responsible,
                createdDate,
                createdTime,
                clientStatus,
                lastMessageSender,
                lastMessageTimestamp,
                unreadCount,
                rating,
                categories,
                responsibleDisplayName,
                responsibleAvatarUrl);
    }

    public String avatarInitial() {
        String source = displayClientName();
        if (source != null && !source.isBlank()) {
            return source.substring(0, 1).toUpperCase();
        }
        return "—";
    }

    public String displayClientName() {
        if (clientName != null && !clientName.isBlank()) {
            return clientName;
        }
        if (username != null && !username.isBlank()) {
            return username;
        }
        return "Неизвестный клиент";
    }

    public String displayTicketNumber() {
        if (requestNumber != null && !requestNumber.isBlank()) {
            return requestNumber;
        }
        return ticketId;
    }

    public DialogListItem withRequestNumber(String requestNumber) {
        return new DialogListItem(
                ticketId,
                requestNumber,
                userId,
                username,
                clientName,
                business,
                channelId,
                channelName,
                city,
                locationName,
                problem,
                createdAt,
                status,
                aiProcessing,
                resolvedBy,
                resolvedAt,
                responsible,
                createdDate,
                createdTime,
                clientStatus,
                lastMessageSender,
                lastMessageTimestamp,
                unreadCount,
                rating,
                categories,
                responsibleDisplayName,
                responsibleAvatarUrl,
                businessId,
                ticketPublicId,
                scopeKind
        );
    }

    public String ratingStars() {
        if (rating == null) {
            return "";
        }
        int normalized = Math.min(5, Math.max(0, rating));
        if (normalized == 0) {
            return "";
        }
        return "★".repeat(normalized);
    }

    @JsonProperty("statusLabel")
    public String statusLabel() {
        if (isAutoProcessing()) {
            return "в автоматической обработке";
        }
        if (isClosed()) {
            return isAutoClosed() ? "Закрыт автоматически" : "Закрыт";
        }
        if (!StringUtils.hasText(responsible) && !hasOperatorReply()) {
            return "новый";
        }
        if (!hasOperatorReply()) {
            return "ожидает ответа оператора";
        }
        return "ожидает ответа клиента";
    }

    @JsonProperty("statusKey")
    public String statusKey() {
        if (isAutoProcessing()) {
            return "auto_processing";
        }
        if (isClosed()) {
            return isAutoClosed() ? "auto_closed" : "closed";
        }
        if (!StringUtils.hasText(responsible) && !hasOperatorReply()) {
            return "new";
        }
        if (!hasOperatorReply()) {
            return "waiting_operator";
        }
        return "waiting_client";
    }

    @JsonProperty("statusClass")
    public String statusClass() {
        return switch (statusKey()) {
            case "auto_processing" -> " dialog-status-badge status-auto-processing";
            case "auto_closed" -> " dialog-status-badge status-auto-closed";
            case "closed" -> " dialog-status-badge status-closed";
            case "waiting_operator" -> " dialog-status-badge status-waiting-operator";
            case "waiting_client" -> " dialog-status-badge status-waiting-client";
            case "new" -> " dialog-status-badge status-new";
            default -> " dialog-status-badge status-auto-closed";
        };
    }

    public String channelLabel() {
        if (channelName != null && !channelName.isBlank()) {
            return channelName;
        }
        return "Без канала";
    }

    public String channelToneKey() {
        String label = channelLabel();
        String normalized = label == null ? "" : label.trim().toLowerCase();
        if (normalized.contains("telegram") || normalized.startsWith("tg") || normalized.contains(" тг")) {
            return "telegram";
        }
        if (normalized.contains("vk") || normalized.contains("вк")) {
            return "vk";
        }
        if (normalized.contains("max") || normalized.contains("мах")) {
            return "max";
        }
        if (normalized.contains("form")
                || normalized.contains("форма")
                || normalized.contains("web")
                || normalized.contains("site")
                || normalized.contains("external")
                || normalized.contains("внеш")) {
            return "form";
        }
        return "custom";
    }

    public String channelToneClass() {
        return " channel-tone-" + channelToneKey();
    }

    public String businessLabel() {
        if (isUnresolvedScope()) {
            return "Без бизнеса";
        }
        if (business != null && !business.isBlank()) {
            return business;
        }
        if (isBusinessScope()) {
            return "Бизнес не найден";
        }
        return "Без бизнеса";
    }

    @JsonProperty("businessScope")
    public boolean isBusinessScope() {
        return "BUSINESS".equals(scopeKind);
    }

    @JsonProperty("unresolvedScope")
    public boolean isUnresolvedScope() {
        return "UNRESOLVED".equals(scopeKind);
    }

    public String clientStatusLabel() {
        if (clientStatus != null && !clientStatus.isBlank()) {
            return clientStatus;
        }
        return "статус не указан";
    }

    public String location() {
        if (city == null || city.isBlank()) {
            return locationName;
        }
        if (locationName == null || locationName.isBlank()) {
            return city;
        }
        return city + ", " + locationName;
    }

    public String responsible() {
        if (responsibleDisplayName != null && !responsibleDisplayName.isBlank()) {
            return responsibleDisplayName;
        }
        if (responsible != null && !responsible.isBlank()) {
            return responsible;
        }
        if (isAutoClosed()) {
            return "Авто-система";
        }
        if (resolvedBy != null && !resolvedBy.isBlank()) {
            return resolvedBy;
        }
        return null;
    }

    @JsonProperty("rawResponsible")
    public String rawResponsible() {
        return responsible;
    }

    public String responsibleAvatarInitial() {
        String label = responsible();
        if (label != null && !label.isBlank()) {
            return label.substring(0, 1).toUpperCase();
        }
        return "—";
    }

    public String categoriesSafe() {
        if (categories == null || categories.isBlank()) {
            return "—";
        }
        return categories;
    }

    @JsonProperty("dialogMarker")
    public String dialogMarker() {
        return String.join("|",
                safe(ticketId),
                safe(requestNumber),
                safe(clientName != null && !clientName.isBlank() ? clientName : username),
                safe(clientStatus),
                channelId != null ? channelId.toString() : "",
                safe(channelName),
                safe(business),
                businessId != null ? businessId.toString() : "",
                safe(ticketPublicId),
                safe(scopeKind),
                safe(problem),
                safe(location()),
                safe(categoriesSafe()),
                safe(rawResponsible()),
                safe(responsible()),
                safe(responsibleAvatarUrl),
                safe(status),
                safe(statusKey()),
                unreadCount != null ? unreadCount.toString() : "0",
                safe(lastMessageSender),
                safe(lastMessageTimestamp),
                safe(createdAt),
                safe(createdDateSafe()),
                safe(createdTimeSafe()),
                rating != null ? rating.toString() : "0",
                userId != null ? userId.toString() : ""
        );
    }

    public String createdDateSafe() {
        if (createdDate != null && !createdDate.isBlank()) {
            String formatted = formatEpoch(createdDate, DATE_FORMAT);
            return formatted != null ? formatted : createdDate;
        }
        if (createdAt != null && !createdAt.isBlank() && createdAt.length() >= 10) {
            String formatted = formatEpoch(createdAt, DATE_FORMAT);
            if (formatted != null) {
                return formatted;
            }
            return createdAt.substring(0, 10);
        }
        return "Дата не указана";
    }

    public String createdTimeSafe() {
        if (createdTime != null && !createdTime.isBlank()) {
            String formatted = formatEpoch(createdTime, TIME_FORMAT);
            return formatted != null ? formatted : createdTime;
        }
        if (createdAt != null && !createdAt.isBlank()) {
            String formatted = formatEpoch(createdAt, TIME_FORMAT);
            if (formatted != null) {
                return formatted;
            }
            int timeStart = createdAt.indexOf(' ');
            if (timeStart > 0 && timeStart + 1 < createdAt.length()) {
                return createdAt.substring(timeStart + 1);
            }
        }
        return "—";
    }

    public String problemSafe() {
        if (problem != null && !problem.isBlank()) {
            return problem;
        }
        return "Без проблемы";
    }

    @JsonProperty("unreadCount")
    public Integer unreadCount() {
        return unreadCount != null ? unreadCount : 0;
    }

    private boolean isClosed() {
        if (status == null) {
            return false;
        }
        String normalized = status.trim().toLowerCase();
        return "resolved".equals(normalized) || "closed".equals(normalized);
    }

    private boolean isAutoClosed() {
        if (!isClosed() || !StringUtils.hasText(resolvedBy)) {
            return false;
        }
        String normalized = resolvedBy.trim().toLowerCase();
        return normalized.contains("auto") || normalized.contains("авто");
    }

    private boolean isAutoProcessing() {
        if (isClosed()) {
            return false;
        }
        if (Boolean.TRUE.equals(aiProcessing)) {
            return true;
        }
        return StringUtils.hasText(responsible) && "ai_agent".equalsIgnoreCase(responsible.trim());
    }

    private boolean hasOperatorReply() {
        if (!StringUtils.hasText(lastMessageSender)) {
            return false;
        }
        String normalized = lastMessageSender.trim().toLowerCase();
        return normalized.contains("support")
                || normalized.contains("operator")
                || normalized.contains("admin")
                || normalized.contains("system");
    }

    private static String formatEpoch(String raw, DateTimeFormatter formatter) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (!trimmed.matches("\\d{10,13}")) {
            return null;
        }
        try {
            long epoch = Long.parseLong(trimmed);
            if (trimmed.length() == 10) {
                epoch *= 1000;
            }
            return Instant.ofEpochMilli(epoch)
                    .atZone(ZoneId.systemDefault())
                    .format(formatter);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String safe(String value) {
        return value != null ? value : "";
    }
}
