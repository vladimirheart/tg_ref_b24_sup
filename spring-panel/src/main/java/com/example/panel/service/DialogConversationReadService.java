package com.example.panel.service;

import com.example.panel.model.dialog.ChatMessageDto;
import com.example.panel.model.dialog.DialogListItem;
import com.example.panel.model.dialog.DialogPreviousHistoryBatch;
import com.example.panel.model.dialog.DialogPreviousHistoryPage;
import com.example.panel.storage.AttachmentService;
import com.example.panel.storage.AttachmentStorageKeyResolver;
import com.example.panel.support.PanelTimestampSqlSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
public class DialogConversationReadService {

    private static final Logger log = LoggerFactory.getLogger(DialogConversationReadService.class);

    private final JdbcTemplate jdbcTemplate;
    private final AttachmentService attachmentService;
    private final PanelTimestampSqlSupport timestampSqlSupport;
    private final LegacyTicketIdJdbcGuard legacyTicketIdJdbcGuard;
    private PanelUserPhotoService panelUserPhotoService;
    private DialogLookupReadService dialogLookupReadService;

    @Autowired
    void setDialogLookupReadService(DialogLookupReadService dialogLookupReadService) {
        this.dialogLookupReadService = dialogLookupReadService;
    }

    public DialogConversationReadService(JdbcTemplate jdbcTemplate,
                                         AttachmentService attachmentService,
                                         PanelTimestampSqlSupport timestampSqlSupport,
                                         LegacyTicketIdJdbcGuard legacyTicketIdJdbcGuard) {
        this.jdbcTemplate = jdbcTemplate;
        this.attachmentService = attachmentService;
        this.timestampSqlSupport = timestampSqlSupport;
        this.legacyTicketIdJdbcGuard = legacyTicketIdJdbcGuard;
    }

    @Autowired
    void setPanelUserPhotoService(PanelUserPhotoService panelUserPhotoService) {
        this.panelUserPhotoService = panelUserPhotoService;
    }

    public List<ChatMessageDto> loadHistory(String ticketId, Long channelId) {
        if (!legacyTicketIdJdbcGuard.hasUniqueNonGeneralTicket(ticketId)) {
            return Collections.emptyList();
        }
        try {
            Set<String> columns = loadTableColumns("chat_history");
            Set<String> attachmentMetadataColumns = loadTableColumns("chat_attachment_metadata");
            List<Object> args = new ArrayList<>();
            args.add(ticketId);
            if (channelId != null) {
                args.add(channelId);
            }
            List<Map<String, Object>> rows = queryHistoryRows(
                    ticketId,
                    channelId != null,
                    columns,
                    !attachmentMetadataColumns.isEmpty(),
                    args
            );
            Map<String, String> previewByMessage = new HashMap<>();
            for (Map<String, Object> row : rows) {
                Long tgMessageId = parseLong(row.get("tg_message_id"));
                if (tgMessageId == null) {
                    continue;
                }
                String key = previewKey(parseLong(row.get("channel_id")), tgMessageId);
                String preview = buildPreview(row.get("message"), row.get("message_type"));
                if (StringUtils.hasText(preview)) {
                    previewByMessage.put(key, preview);
                }
            }

            List<ChatMessageDto> history = new ArrayList<>();
            for (Map<String, Object> row : rows) {
                Long replyTo = parseLong(row.get("reply_to_tg_id"));
                String replyPreview = null;
                if (replyTo != null) {
                    String key = previewKey(parseLong(row.get("channel_id")), replyTo);
                    replyPreview = previewByMessage.get(key);
                }
                boolean readableAttachment = isReadableAttachmentMetadata(ticketId, row);
                String rawAttachment = readableAttachment ? value(row.get("attachment")) : null;
                String storageKey = readableAttachment ? value(row.get("attachment_storage_key")) : null;
                String attachmentProvider = readableAttachment ? value(row.get("attachment_storage_provider")) : null;
                String attachmentStatus = readableAttachment ? value(row.get("attachment_availability_status")) : null;
                String legacyAttachmentRef = readableAttachment ? value(row.get("attachment_legacy_ref")) : null;
                String attachment = toAttachmentUrl(ticketId, rawAttachment, storageKey, attachmentProvider, attachmentStatus, legacyAttachmentRef);
                AttachmentMeta attachmentMeta = readableAttachment ? resolveAttachmentMeta(
                        ticketId,
                        rawAttachment,
                        storageKey,
                        attachmentProvider,
                        attachmentStatus,
                        attachment,
                        value(row.get("attachment_original_name")),
                        parseLong(row.get("attachment_size"))
                ) : new AttachmentMeta(null, null);
                String message = value(row.get("message"));
                String originalMessage = value(row.get("original_message"));
                String deletedAt = value(row.get("deleted_at"));
                Long senderUserId = parseLong(row.get("sender_user_id"));
                String senderAvatarUrl = senderUserId != null && panelUserPhotoService != null
                        ? panelUserPhotoService.resolveUserAvatarUrl(senderUserId, value(row.get("sender_photo")), null)
                        : value(row.get("sender_photo"));
                history.add(new ChatMessageDto(
                        value(row.get("sender")),
                        deletedAt != null ? "" : message,
                        originalMessage != null ? originalMessage : message,
                        value(row.get("timestamp")),
                        value(row.get("message_type")),
                        attachment,
                        readableAttachment ? firstNonBlank(value(row.get("file_name")), attachmentMeta.name()) : null,
                        attachmentMeta.size(),
                        attachmentStatus,
                        attachmentProvider,
                        buildAttachmentNote(attachmentStatus, attachmentProvider),
                        parseLong(row.get("tg_message_id")),
                        replyTo,
                        replyPreview,
                        value(row.get("edited_at")),
                        deletedAt,
                        value(row.get("forwarded_from")),
                        deletedAt!=null?null:com.example.panel.service.integration.MessageSourceLinkJson.read(row.get("source_link_json") instanceof String json?json:null),
                        Boolean.TRUE.equals(row.get("questionnaire_answer")),
                        value(row.get("sender_username")),
                        value(row.get("sender_name")),
                        senderAvatarUrl
                ));
            }
            return history;
        } catch (DataAccessException ex) {
            log.warn("Unable to load chat history for ticket {}: {}", ticketId, DialogDataAccessSupport.summarizeDataAccessException(ex));
            return List.of();
        }
    }

    private boolean isReadableAttachmentMetadata(String ticketId, Map<String, Object> row) {
        if (row.get("attachment_metadata_history_id") == null) {
            String reference = value(row.get("attachment"));
            // No locator and external URLs carry no local-storage grant.
            return !StringUtils.hasText(reference) || AttachmentStorageKeyResolver.isExternalUrl(reference)
                    || attachmentService.hasTicketAttachmentOwnerByLegacyReference(ticketId, reference);
        }
        // Для identity нельзя использовать value(): он trim-ит текст.
        if (!StringUtils.hasText(ticketId) || !ticketId.equals(row.get("attachment_metadata_ticket_id"))
                || !"dialog_attachment".equals(row.get("attachment_storage_class"))
                || row.get("attachment_metadata_deleted_at") != null) {
            return false;
        }
        Object provider = row.get("attachment_storage_provider");
        if (!"local_fs".equals(provider) && !"s3".equals(provider) && !"external_url".equals(provider)) {
            return false;
        }
        Object key = row.get("attachment_storage_key");
        return key == null || (key instanceof String storageKey && StringUtils.hasText(storageKey)
                && attachmentService.hasTicketAttachmentOwnerByStorageKey(ticketId, storageKey));
    }

    private List<Map<String, Object>> queryHistoryRows(String ticketId,
                                                       boolean filterByChannelId,
                                                       Set<String> columns,
                                                       boolean attachmentMetadataAvailable,
                                                       List<Object> args) {
        try {
            return jdbcTemplate.queryForList(
                    buildHistorySql(columns, filterByChannelId, attachmentMetadataAvailable),
                    args.toArray()
            );
        } catch (DataAccessException ex) {
            if (!attachmentMetadataAvailable) {
                throw ex;
            }
            log.warn(
                    "Unable to load attachment metadata for ticket {}: {}. Retrying dialog history without metadata join.",
                    ticketId,
                    DialogDataAccessSupport.summarizeDataAccessException(ex)
            );
            return jdbcTemplate.queryForList(
                    buildHistorySql(columns, filterByChannelId, false),
                    args.toArray()
            );
        }
    }

    public Optional<DialogPreviousHistoryPage> loadPreviousDialogHistory(String ticketId, int offset) {
        if (!legacyTicketIdJdbcGuard.hasUniqueNonGeneralTicket(ticketId) || offset < 0) {
            return Optional.empty();
        }
        try {
            String sql = """
                    SELECT
                        m.ticket_id,
                        COALESCE(t.status, 'pending') AS status,
                        MAX(COALESCE(m.created_at, t.created_at)) AS created_at,
                        MAX(COALESCE(NULLIF(m.problem, ''), '')) AS problem,
                        MAX(COALESCE(c.channel_name, 'Без канала')) AS channel_name,
                        CASE
                            WHEN EXISTS (
                                SELECT 1
                                  FROM web_form_sessions w
                                 WHERE w.ticket_id = m.ticket_id
                            ) THEN 'web_form'
                            WHEN lower(COALESCE(MAX(c.platform), '')) = 'vk' THEN 'vk'
                            WHEN lower(COALESCE(MAX(c.platform), '')) = 'max' THEN 'max'
                            WHEN lower(COALESCE(MAX(c.platform), '')) = 'telegram'
                                 OR trim(COALESCE(MAX(c.platform), '')) = '' THEN 'telegram'
                            ELSE lower(MAX(c.platform))
                        END AS source_key
                      FROM messages m
                      JOIN tickets t ON t.ticket_id = m.ticket_id AND t.user_id = m.user_id
                      LEFT JOIN channels c ON c.id = m.channel_id
                     WHERE m.user_id = (
                            SELECT current_ticket.user_id
                              FROM tickets current_ticket
                             WHERE current_ticket.ticket_id = ? AND current_ticket.is_general = FALSE
                        )
                       AND m.ticket_id <> ?
                       AND t.is_general = FALSE
                       AND (SELECT COUNT(*) FROM tickets candidates
                             WHERE candidates.ticket_id = m.ticket_id) = 1
                     GROUP BY m.ticket_id, COALESCE(t.status, 'pending')
                     ORDER BY MAX(COALESCE(m.created_at, t.created_at)) DESC,
                              m.ticket_id DESC
                     LIMIT 2 OFFSET ?
                    """;
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, ticketId, ticketId, offset);
            List<DialogPreviousHistoryBatch> batches = new ArrayList<>();
            for (Map<String, Object> row : rows) {
                String previousTicketId = (String) row.get("ticket_id");
                String sourceKey = normalizeDialogSourceKey(value(row.get("source_key")));
                batches.add(new DialogPreviousHistoryBatch(
                        previousTicketId,
                        dialogLookupReadService != null ? dialogLookupReadService.resolveRequestNumber(previousTicketId) : null,
                        value(row.get("status")),
                        value(row.get("created_at")),
                        value(row.get("problem")),
                        value(row.get("channel_name")),
                        sourceKey,
                        resolveDialogSourceLabel(sourceKey),
                        loadHistory(previousTicketId, null)
                ));
            }
            if (batches.isEmpty()) {
                return Optional.empty();
            }
            boolean hasMore = batches.size() > 1;
            Integer nextOffset = hasMore ? offset + 1 : null;
            return Optional.of(new DialogPreviousHistoryPage(batches.get(0), nextOffset, hasMore));
        } catch (DataAccessException ex) {
            log.warn("Unable to load previous chat history for ticket {}: {}", ticketId, DialogDataAccessSupport.summarizeDataAccessException(ex));
            return Optional.empty();
        }
    }

    /** Read BUSINESS categories from the same canonical owner shown in the dialog summary. */
    public List<String> loadTicketCategories(DialogListItem dialog) {
        if (!dialog.isBusinessScope()) return loadTicketCategories(dialog.ticketId());
        try {
            return jdbcTemplate.query("""
                    SELECT category.value AS category
                      FROM tickets owner
                      CROSS JOIN LATERAL jsonb_array_elements_text(owner.business_categories) WITH ORDINALITY AS category(value, position)
                     WHERE owner.user_id = ? AND owner.ticket_id = ?
                       AND owner.ticket_public_id = ? AND owner.business_id = ?
                       AND owner.is_general = FALSE
                       AND 1 = (SELECT COUNT(*) FROM tickets candidate WHERE candidate.ticket_id = owner.ticket_id)
                     ORDER BY category.position
                    """, (rs, rowNum) -> rs.getString("category"),
                    dialog.userId(), dialog.ticketId(), dialog.ticketPublicId(), dialog.businessId());
        } catch (DataAccessException ex) {
            log.warn("Unable to load business dialog categories: {}", DialogDataAccessSupport.summarizeDataAccessException(ex));
            return List.of();
        }
    }

    public List<String> loadTicketCategories(String ticketId) {
        if (!legacyTicketIdJdbcGuard.hasUniqueNonGeneralTicket(ticketId)) {
            return List.of();
        }
        try {
            return jdbcTemplate.query(
                    "SELECT category FROM ticket_categories WHERE ticket_id = ? ORDER BY category ASC",
                    (rs, rowNum) -> rs.getString("category"),
                    ticketId
            );
        } catch (DataAccessException ex) {
            log.warn("Unable to load categories for ticket {}: {}", ticketId, DialogDataAccessSupport.summarizeDataAccessException(ex));
            return List.of();
        }
    }

    private String normalizeDialogSourceKey(String value) {
        String normalized = value(value);
        return normalized == null ? "telegram" : normalized.toLowerCase();
    }

    private String resolveDialogSourceLabel(String value) {
        return switch (normalizeDialogSourceKey(value)) {
            case "vk" -> "VK";
            case "max" -> "MAX";
            case "web_form" -> "Внешняя форма";
            case "telegram" -> "Telegram";
            default -> "Источник не определён";
        };
    }

    private static String buildPreview(Object message, Object messageType) {
        String base = value(message);
        if (StringUtils.hasText(base)) {
            return base.length() > 96 ? base.substring(0, 93) + "..." : base;
        }
        String type = value(messageType);
        if (!StringUtils.hasText(type)) {
            return "Сообщение";
        }
        return switch (type.trim().toLowerCase()) {
            case "image" -> "Изображение";
            case "video" -> "Видео";
            case "audio", "voice" -> "Аудио";
            case "document", "file" -> "Файл";
            case "sticker" -> "Стикер";
            case "location" -> "Локация";
            case "contact" -> "Контакт";
            default -> "Вложение";
        };
    }

    private static String previewKey(Long channelId, Long telegramMessageId) {
        return (channelId != null ? channelId : 0L) + ":" + telegramMessageId;
    }

    private static String toAttachmentUrl(String ticketId,
                                          String attachment,
                                          String storageKey,
                                          String attachmentProvider,
                                          String attachmentStatus,
                                          String legacyAttachmentRef) {
        if ("external_url".equalsIgnoreCase(trimToNull(attachmentProvider))) {
            return trimToNull(legacyAttachmentRef);
        }
        if ("missing".equalsIgnoreCase(trimToNull(attachmentStatus))) {
            return null;
        }
        if (StringUtils.hasText(storageKey)) {
            return "/api/attachments/tickets/by-storage-key?key="
                    + encodeAttachmentQueryValue(storageKey.trim());
        }
        if (!StringUtils.hasText(attachment)) {
            return attachment;
        }
        String trimmed = attachment.trim();
        if (AttachmentStorageKeyResolver.isExternalUrl(trimmed)) {
            return trimmed;
        }
        var reference = AttachmentStorageKeyResolver.parseLegacyDialogReference(trimmed);
        if (reference == null || (reference.ticketId() != null && !reference.ticketId().equals(ticketId))) {
            return null;
        }
        if (reference.kind() == AttachmentStorageKeyResolver.LegacyDialogReferenceKind.STORED_PATH) {
            return "/api/attachments/tickets/by-path?path="
                    + encodeAttachmentQueryValue(reference.reference());
        }
        if (reference.kind() == AttachmentStorageKeyResolver.LegacyDialogReferenceKind.STORAGE_KEY) {
            return "/api/attachments/tickets/by-storage-key?key="
                    + encodeAttachmentQueryValue(reference.reference());
        }
        if (!StringUtils.hasText(ticketId)) {
            return trimmed;
        }
        return AttachmentStorageKeyResolver.buildTicketAttachmentDownloadUrl(ticketId, reference.reference());
    }

    private static String encodeAttachmentQueryValue(String value) {
        // Servlet query decoding treats a literal '+' as a space.
        return UriUtils.encodeQueryParam(value, StandardCharsets.UTF_8).replace("+", "%2B");
    }

    private AttachmentMeta resolveAttachmentMeta(String ticketId,
                                                 String rawAttachment,
                                                 String storageKey,
                                                 String attachmentProvider,
                                                 String attachmentStatus,
                                                 String attachmentUrl,
                                                 String metadataOriginalName,
                                                 Long metadataSize) {
        if ("missing".equalsIgnoreCase(trimToNull(attachmentStatus))
                || "external".equalsIgnoreCase(trimToNull(attachmentStatus))
                || "external_url".equalsIgnoreCase(trimToNull(attachmentProvider))) {
            return new AttachmentMeta(
                    AttachmentStorageKeyResolver.resolveOriginalName(metadataOriginalName, rawAttachment, storageKey),
                    metadataSize
            );
        }
        if (StringUtils.hasText(storageKey) && (StringUtils.hasText(metadataOriginalName) || metadataSize != null)) {
            return new AttachmentMeta(
                    AttachmentStorageKeyResolver.resolveOriginalName(metadataOriginalName, rawAttachment, storageKey),
                    metadataSize
            );
        }
        if (!StringUtils.hasText(rawAttachment)) {
            return new AttachmentMeta(resolveAttachmentName(rawAttachment, storageKey, attachmentUrl), metadataSize);
        }
        try {
            AttachmentService.AttachmentDescriptor descriptor;
            if (StringUtils.hasText(storageKey)) {
                descriptor = attachmentService.describeTicketAttachmentByStorageKey(ticketId, storageKey.trim());
            } else {
                descriptor = AttachmentStorageKeyResolver.isExternalUrl(rawAttachment) ? null
                        : attachmentService.describeTicketAttachmentByLegacyReference(ticketId, rawAttachment);
            }
            if (descriptor != null) {
                return new AttachmentMeta(
                        AttachmentStorageKeyResolver.resolveOriginalName(
                                firstNonBlank(metadataOriginalName, descriptor.originalName()),
                                rawAttachment,
                                storageKey
                        ),
                        metadataSize != null ? metadataSize : (descriptor.size() >= 0 ? descriptor.size() : null)
                );
            }
        } catch (Exception ex) {
            log.debug("Unable to resolve attachment meta for ticket {} and attachment {}: {}", ticketId, rawAttachment, ex.getMessage());
        }
        return new AttachmentMeta(
                resolveAttachmentName(rawAttachment, storageKey, attachmentUrl),
                metadataSize
        );
    }

    private static String buildAttachmentNote(String attachmentStatus, String attachmentProvider) {
        String status = trimToNull(attachmentStatus);
        if ("missing".equalsIgnoreCase(status)) {
            return "Файл отсутствует в локальном storage.";
        }
        if ("external".equalsIgnoreCase(status) || "external_url".equalsIgnoreCase(trimToNull(attachmentProvider))) {
            return "Внешнее вложение.";
        }
        if ("unresolved".equalsIgnoreCase(status)) {
            return "Ссылка на вложение не нормализована.";
        }
        return null;
    }

    private String resolveAttachmentName(String rawAttachment, String storageKey, String attachmentUrl) {
        var reference = AttachmentStorageKeyResolver.parseLegacyDialogReference(rawAttachment);
        String resolved = AttachmentStorageKeyResolver.resolveOriginalName(null,
                reference != null ? reference.reference() : rawAttachment, storageKey);
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }
        String candidate = StringUtils.hasText(attachmentUrl) ? attachmentUrl.trim() : "";
        if (!StringUtils.hasText(candidate)) {
            return null;
        }
        String filename = AttachmentStorageKeyResolver.extractFileName(candidate);
        if (!StringUtils.hasText(filename)) {
            return null;
        }
        String normalized = AttachmentStorageKeyResolver.stripStoredAttachmentPrefix(decodeFileName(filename));
        if (!StringUtils.hasText(normalized)) {
            return null;
        }
        if (isOpaqueAttachmentName(normalized)) {
            String extension = extractExtension(normalized);
            return StringUtils.hasText(extension) ? "Файл " + extension.toUpperCase() : null;
        }
        return normalized;
    }

    private static String qualifyChatHistoryColumn(String columnExpression) {
        if (!StringUtils.hasText(columnExpression) || columnExpression.contains(" AS ") || columnExpression.contains(" as ")) {
            return columnExpression;
        }
        return "ch." + columnExpression;
    }

    private String buildHistorySql(Set<String> columns,
                                   boolean filterByChannelId,
                                   boolean attachmentMetadataAvailable) {
        String originalMessageColumn = columns.contains("original_message")
                ? "original_message"
                : "NULL AS original_message";
        String forwardedFromColumn = columns.contains("forwarded_from")
                ? "forwarded_from"
                : "NULL AS forwarded_from";
        String sourceLinkColumn = columns.contains("source_link_json") ? "source_link_json" : "NULL AS source_link_json";
        String editedAtColumn = columns.contains("edited_at")
                ? "edited_at"
                : "NULL AS edited_at";
        String deletedAtColumn = columns.contains("deleted_at")
                ? "deleted_at"
                : "NULL AS deleted_at";
        String fileNameColumn = columns.contains("file_name")
                ? "file_name"
                : "NULL AS file_name";
        String senderIdentityExpression = columns.contains("sender_identity")
                ? "ch.sender_identity"
                : "NULL::text";
        String questionnaireAnswerColumn = columns.contains("ticket_public_id")
                ? """
                        CASE WHEN lower(COALESCE(ch.sender, '')) = 'client'
                                  AND ch.ticket_public_id IS NULL
                                  AND EXISTS (
                                      SELECT 1
                                        FROM tickets ticket
                                       WHERE ticket.ticket_id = ch.ticket_id
                                         AND ticket.user_id = ch.ticket_owner_user_id
                                         AND ticket.channel_id = ch.channel_id
                                         AND ticket.ticket_public_id IS NOT NULL
                                  )
                             THEN TRUE ELSE FALSE END AS questionnaire_answer
                        """
                : "FALSE AS questionnaire_answer";
        String metadataSelect = attachmentMetadataAvailable
                ? """
                        , cam.chat_history_id AS attachment_metadata_history_id,
                          cam.ticket_id AS attachment_metadata_ticket_id,
                          cam.storage_class AS attachment_storage_class,
                          cam.deleted_at AS attachment_metadata_deleted_at,
                          cam.storage_key AS attachment_storage_key,
                          cam.storage_provider AS attachment_storage_provider,
                          cam.original_name AS attachment_original_name,
                          cam.size AS attachment_size,
                          cam.availability_status AS attachment_availability_status,
                          cam.legacy_attachment_ref AS attachment_legacy_ref
                        """
                : """
                        , NULL AS attachment_metadata_history_id,
                          NULL AS attachment_metadata_ticket_id,
                          NULL AS attachment_storage_class,
                          NULL AS attachment_metadata_deleted_at,
                          NULL AS attachment_storage_key,
                          NULL AS attachment_storage_provider,
                          NULL AS attachment_original_name,
                          NULL AS attachment_size,
                          NULL AS attachment_availability_status,
                          NULL AS attachment_legacy_ref
                        """;
        String metadataJoin = attachmentMetadataAvailable
                ? " LEFT JOIN chat_attachment_metadata cam ON cam.chat_history_id = ch.id "
                : "";
        String senderProfileSelect = """
                        , %s AS sender_identity,
                          sender_account.id AS sender_user_id,
                          sender_account.username AS sender_username,
                          COALESCE(NULLIF(btrim(sender_account.full_name), ''), sender_account.username) AS sender_name,
                          sender_account.photo AS sender_photo
                        """.formatted(senderIdentityExpression);
        String senderProfileJoin = " LEFT JOIN users sender_account ON lower(sender_account.username) = lower("
                + senderIdentityExpression + ") ";
        StringBuilder sql = new StringBuilder("""
                SELECT ch.sender, ch.message, ch.timestamp, ch.message_type, ch.attachment,
                       ch.tg_message_id, ch.reply_to_tg_id, ch.channel_id,
                       %s, %s, %s, %s, %s, %s, %s
                       %s
                       %s
                  FROM chat_history ch
                  %s
                  %s
                 WHERE ch.ticket_id = ?
                """.formatted(
                qualifyChatHistoryColumn(originalMessageColumn),
                qualifyChatHistoryColumn(editedAtColumn),
                qualifyChatHistoryColumn(deletedAtColumn),
                qualifyChatHistoryColumn(forwardedFromColumn),
                qualifyChatHistoryColumn(fileNameColumn),
                qualifyChatHistoryColumn(sourceLinkColumn),
                questionnaireAnswerColumn,
                metadataSelect,
                senderProfileSelect,
                metadataJoin,
                senderProfileJoin
        ));
        if (filterByChannelId) {
            sql.append(" AND ch.channel_id = ?");
        }
        sql.append(" ORDER BY ")
                .append(timestampSqlSupport.orderByTimestampAsc("ch.timestamp"))
                .append(", COALESCE(ch.tg_message_id, 0) ASC, ch.id ASC");
        return sql.toString();
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private static String decodeFileName(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return UriUtils.decode(value.trim(), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            return value.trim();
        }
    }

    private static boolean isOpaqueAttachmentName(String value) {
        if (!StringUtils.hasText(value)) {
            return true;
        }
        String normalized = value.trim();
        int dotIndex = normalized.lastIndexOf('.');
        String stem = dotIndex > 0 ? normalized.substring(0, dotIndex) : normalized;
        return stem.matches("(?i)[0-9a-f]{16,}");
    }

    private static String extractExtension(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String normalized = value.trim();
        int dotIndex = normalized.lastIndexOf('.');
        if (dotIndex <= 0 || dotIndex == normalized.length() - 1) {
            return null;
        }
        return normalized.substring(dotIndex + 1).trim();
    }

    private static Long parseLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String value(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof java.time.OffsetDateTime timestamp) {
            return timestamp.toInstant().toString();
        }
        if (value instanceof java.sql.Timestamp timestamp) {
            return timestamp.toInstant().toString();
        }
        if (value instanceof java.time.Instant timestamp) {
            return timestamp.toString();
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private static String trimToNull(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }

    private Set<String> loadTableColumns(String tableName) {
        try {
            return jdbcTemplate.execute((ConnectionCallback<Set<String>>) connection -> {
                Set<String> columns = new LinkedHashSet<>();
                var metaData = connection.getMetaData();
                String schema = connection.getSchema();
                if (!StringUtils.hasText(schema)) {
                    return columns;
                }
                String catalog = connection.getCatalog();
                try (var resultSet = metaData.getColumns(catalog, schema, tableName, null)) {
                    while (resultSet.next()) {
                        columns.add(resultSet.getString("COLUMN_NAME").toLowerCase());
                    }
                }
                if (!columns.isEmpty()) {
                    return columns;
                }
                try (var resultSet = metaData.getColumns(catalog, schema, tableName.toUpperCase(), null)) {
                    while (resultSet.next()) {
                        columns.add(resultSet.getString("COLUMN_NAME").toLowerCase());
                    }
                }
                return columns;
            });
        } catch (DataAccessException ex) {
            log.warn("Unable to inspect {} columns: {}", tableName, DialogDataAccessSupport.summarizeDataAccessException(ex));
            return Set.of();
        }
    }

    private record AttachmentMeta(String name, Long size) {}
}
