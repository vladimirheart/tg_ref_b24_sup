package com.example.panel.service;

import com.example.panel.entity.Channel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.OffsetDateTime;
import java.util.Optional;

@Service
public class DialogReplyService {

    private final DialogReplyTargetService dialogReplyTargetService;
    private final DialogReplyTransportService dialogReplyTransportService;
    private final DialogResponsibilityService dialogResponsibilityService;
    private final ProviderDeliveryLedgerService providerDeliveryLedgerService;
    private final DialogLookupReadService dialogLookupReadService;
    private final OperatorReplySignatureService operatorSignatures;

    public DialogReplyService(DialogReplyTargetService dialogReplyTargetService,
                              DialogReplyTransportService dialogReplyTransportService,
                              DialogResponsibilityService dialogResponsibilityService,
                              ProviderDeliveryLedgerService providerDeliveryLedgerService) {
        this(
                dialogReplyTargetService,
                dialogReplyTransportService,
                dialogResponsibilityService,
                providerDeliveryLedgerService,
                null
        );
    }

    public DialogReplyService(DialogReplyTargetService dialogReplyTargetService,
                              DialogReplyTransportService dialogReplyTransportService,
                              DialogResponsibilityService dialogResponsibilityService,
                              ProviderDeliveryLedgerService providerDeliveryLedgerService,
                              DialogLookupReadService dialogLookupReadService) {
        this(dialogReplyTargetService, dialogReplyTransportService, dialogResponsibilityService,
            providerDeliveryLedgerService, dialogLookupReadService, null);
    }

    @Autowired
    public DialogReplyService(DialogReplyTargetService dialogReplyTargetService,
                              DialogReplyTransportService dialogReplyTransportService,
                              DialogResponsibilityService dialogResponsibilityService,
                              ProviderDeliveryLedgerService providerDeliveryLedgerService,
                              DialogLookupReadService dialogLookupReadService,
                              OperatorReplySignatureService operatorSignatures) {
        this.dialogReplyTargetService = dialogReplyTargetService;
        this.dialogReplyTransportService = dialogReplyTransportService;
        this.dialogResponsibilityService = dialogResponsibilityService;
        this.providerDeliveryLedgerService = providerDeliveryLedgerService;
        this.dialogLookupReadService = dialogLookupReadService;
        this.operatorSignatures = operatorSignatures;
    }

    public DialogReplyResult sendReply(String ticketId, String message, Long replyToTelegramId, String operator) {
        return sendReply(ticketId, message, replyToTelegramId, operator, "operator");
    }

    public DialogReplyResult sendReply(String ticketId,
                                       String message,
                                       Long replyToTelegramId,
                                       String operator,
                                       String sender) {
        if (!StringUtils.hasText(ticketId) || !StringUtils.hasText(message)) {
            return DialogReplyResult.error("Сообщение не может быть пустым.");
        }
        Optional<DialogReplyTarget> targetOpt = dialogReplyTargetService.loadReplyTarget(ticketId);
        if (targetOpt.isEmpty()) {
            return DialogReplyResult.error("Не удалось определить получателя сообщения.");
        }
        DialogReplyTarget target = targetOpt.get();
        if (!dialogReplyTargetService.hasReplyTargetOwner(ticketId, target)) {
            return DialogReplyResult.error("Не удалось определить получателя сообщения.");
        }
        Channel channel = dialogReplyTransportService.loadChannel(target.channelId()).orElse(null);
        if (channel == null) {
            return DialogReplyResult.error("Канал для отправки сообщения не найден.");
        }
        if (dialogReplyTargetService.hasWebFormSession(ticketId)) {
            Long localTelegramMessageId = dialogReplyTargetService.nextLocalTelegramMessageId(ticketId);
            String timestamp = dialogReplyTargetService.logOutgoingMessage(
                target,
                ticketId,
                message,
                "operator_message",
                localTelegramMessageId,
                replyToTelegramId,
                sender,
                operator
            );
            dialogReplyTargetService.touchTicketActivity(ticketId, operator);
            String responsible = assignResponsibleIfMissing(ticketId, operator);
            return DialogReplyResult.success(timestamp, localTelegramMessageId, responsible);
        }
        if (!StringUtils.hasText(channel.getToken())) {
            providerDeliveryLedgerService.recordAttempt(
                channel,
                ticketId,
                target.userId(),
                sender,
                "text",
                replyToTelegramId,
                DialogReplyTransportService.DialogReplyTransportResult.failure(
                    "Не задан токен бота для канала.",
                    "validation_error",
                    "critical",
                    "terminal",
                    null,
                    null,
                    null,
                    null,
                    null
                )
            );
            return DialogReplyResult.error("Не задан токен бота для канала.");
        }

        DialogReplyTransportService.DialogReplyTransportResult transportResult =
            dialogReplyTransportService.sendText(channel, target.userId(),
                signOutgoing(channel, sender, operator, message), replyToTelegramId);
        providerDeliveryLedgerService.recordAttempt(
            channel,
            ticketId,
            target.userId(),
            sender,
            "text",
            replyToTelegramId,
            transportResult
        );
        if (transportResult.error() != null) {
            return DialogReplyResult.error(transportResult.error());
        }

        String timestamp = dialogReplyTargetService.logOutgoingMessage(
            target,
            ticketId,
            message,
            "operator_message",
            transportResult.telegramMessageId(),
            replyToTelegramId,
            sender,
            operator
        );
        dialogReplyTargetService.touchTicketActivity(ticketId, operator);
        String responsible = assignResponsibleIfMissing(ticketId, operator);
        return DialogReplyResult.success(timestamp, transportResult.telegramMessageId(), responsible);
    }

    public DialogReplyResult editOperatorMessage(String ticketId, Long telegramMessageId, String message, String operator) {
        if (!StringUtils.hasText(ticketId) || telegramMessageId == null || !StringUtils.hasText(message)) {
            return DialogReplyResult.error("Некорректные параметры редактирования.");
        }
        Optional<DialogReplyTarget> targetOpt = dialogReplyTargetService.loadReplyTarget(ticketId);
        if (targetOpt.isEmpty()) {
            return DialogReplyResult.error("Не удалось определить получателя сообщения.");
        }
        DialogReplyTarget target = targetOpt.get();
        if (!dialogReplyTargetService.hasOperatorMessageOwner(ticketId, target, telegramMessageId)) {
            return DialogReplyResult.error("Сообщение оператора не найдено.");
        }
        Channel channel = dialogReplyTransportService.loadChannel(target.channelId()).orElse(null);
        if (channel == null) {
            return DialogReplyResult.error("Канал Telegram не найден.");
        }
        if (dialogReplyTargetService.hasWebFormSession(ticketId)) {
            int updated = dialogReplyTargetService.markOperatorMessageEdited(ticketId, telegramMessageId, message, target);
            if (updated == 0) {
                return DialogReplyResult.error("Сообщение оператора не найдено.");
            }
            String responsible = assignResponsibleIfMissing(ticketId, operator);
            return DialogReplyResult.success(OffsetDateTime.now().toString(), telegramMessageId, responsible);
        }
        if (!StringUtils.hasText(channel.getToken())) {
            providerDeliveryLedgerService.recordAttempt(
                channel,
                ticketId,
                target.userId(),
                "operator",
                "text_edit",
                null,
                DialogReplyTransportService.DialogReplyTransportResult.failure(
                    "Не задан токен Telegram-бота для канала.",
                    "validation_error",
                    "critical",
                    "terminal",
                    null,
                    null,
                    null,
                    null,
                    null
                )
            );
            return DialogReplyResult.error("Канал Telegram не найден.");
        }
        DialogReplyTransportService.DialogReplyTransportResult transportResult =
            dialogReplyTransportService.editTelegramMessage(channel, target.userId(), telegramMessageId,
                operatorSignatures == null ? message
                    : operatorSignatures.signExisting(channel, target.userId(), ticketId, telegramMessageId, message));
        providerDeliveryLedgerService.recordAttempt(
            channel,
            ticketId,
            target.userId(),
            "operator",
            "text_edit",
            null,
            transportResult
        );
        if (transportResult.error() != null) {
            return DialogReplyResult.error(transportResult.error());
        }
        int updated = dialogReplyTargetService.markOperatorMessageEdited(ticketId, telegramMessageId, message, target);
        if (updated == 0) {
            return DialogReplyResult.error("Сообщение оператора не найдено.");
        }
        String responsible = assignResponsibleIfMissing(ticketId, operator);
        return DialogReplyResult.success(OffsetDateTime.now().toString(), telegramMessageId, responsible);
    }

    public DialogReplyResult deleteOperatorMessage(String ticketId, Long telegramMessageId, String operator) {
        if (!StringUtils.hasText(ticketId) || telegramMessageId == null) {
            return DialogReplyResult.error("Некорректные параметры удаления.");
        }
        Optional<DialogReplyTarget> targetOpt = dialogReplyTargetService.loadReplyTarget(ticketId);
        if (targetOpt.isEmpty()) {
            return DialogReplyResult.error("Не удалось определить получателя сообщения.");
        }
        DialogReplyTarget target = targetOpt.get();
        if (!dialogReplyTargetService.hasOperatorMessageOwner(ticketId, target, telegramMessageId)) {
            return DialogReplyResult.error("Сообщение оператора не найдено.");
        }
        Channel channel = dialogReplyTransportService.loadChannel(target.channelId()).orElse(null);
        if (channel == null) {
            return DialogReplyResult.error("Канал Telegram не найден.");
        }
        if (dialogReplyTargetService.hasWebFormSession(ticketId)) {
            int updated = dialogReplyTargetService.markOperatorMessageDeleted(ticketId, telegramMessageId, target);
            if (updated == 0) {
                return DialogReplyResult.error("Сообщение оператора не найдено.");
            }
            String responsible = assignResponsibleIfMissing(ticketId, operator);
            return DialogReplyResult.success(OffsetDateTime.now().toString(), telegramMessageId, responsible);
        }
        if (!StringUtils.hasText(channel.getToken())) {
            providerDeliveryLedgerService.recordAttempt(
                channel,
                ticketId,
                target.userId(),
                "operator",
                "message_delete",
                null,
                DialogReplyTransportService.DialogReplyTransportResult.failure(
                    "Не задан токен Telegram-бота для канала.",
                    "validation_error",
                    "critical",
                    "terminal",
                    null,
                    null,
                    null,
                    null,
                    null
                )
            );
            return DialogReplyResult.error("Канал Telegram не найден.");
        }
        DialogReplyTransportService.DialogReplyTransportResult transportResult =
            dialogReplyTransportService.deleteTelegramMessage(channel, target.userId(), telegramMessageId);
        providerDeliveryLedgerService.recordAttempt(
            channel,
            ticketId,
            target.userId(),
            "operator",
            "message_delete",
            null,
            transportResult
        );
        if (transportResult.error() != null) {
            return DialogReplyResult.error(transportResult.error());
        }
        int updated = dialogReplyTargetService.markOperatorMessageDeleted(ticketId, telegramMessageId, target);
        if (updated == 0) {
            return DialogReplyResult.error("Сообщение оператора не найдено.");
        }
        String responsible = assignResponsibleIfMissing(ticketId, operator);
        return DialogReplyResult.success(OffsetDateTime.now().toString(), telegramMessageId, responsible);
    }

    public DialogMediaReplyResult sendMediaReply(String ticketId,
                                                 MultipartFile file,
                                                 String caption,
                                                 Long replyToTelegramId,
                                                 String operator,
                                                 String storedName,
                                                 String originalName,
                                                 String mimeType,
                                                 Long size) {
        if (!StringUtils.hasText(ticketId) || file == null || file.isEmpty()) {
            return DialogMediaReplyResult.error("Файл не выбран.");
        }
        Optional<DialogReplyTarget> targetOpt = dialogReplyTargetService.loadReplyTarget(ticketId);
        if (targetOpt.isEmpty()) {
            return DialogMediaReplyResult.error("Не удалось определить получателя сообщения.");
        }
        DialogReplyTarget target = targetOpt.get();
        if (!dialogReplyTargetService.hasReplyTargetOwner(ticketId, target)) {
            return DialogMediaReplyResult.error("Не удалось определить получателя сообщения.");
        }
        Channel channel = dialogReplyTransportService.loadChannel(target.channelId()).orElse(null);
        if (channel == null) {
            return DialogMediaReplyResult.error("Канал для отправки сообщения не найден.");
        }
        if (dialogReplyTargetService.hasWebFormSession(ticketId)) {
            return DialogMediaReplyResult.error("Для внешней формы доступны только текстовые ответы в общем окне диалога.");
        }
        String platform = channel.getPlatform() != null ? channel.getPlatform().trim().toLowerCase() : "telegram";
        String messageType = DialogReplyTransportService.resolveMessageType(file.getContentType(), originalName);
        if (!StringUtils.hasText(channel.getToken())) {
            providerDeliveryLedgerService.recordAttempt(
                channel,
                ticketId,
                target.userId(),
                "operator",
                messageType,
                replyToTelegramId,
                DialogReplyTransportService.DialogReplyTransportResult.failure(
                    "max".equals(platform)
                        ? "Не задан токен MAX-бота для канала."
                        : "Не задан токен Telegram-бота для канала.",
                    "validation_error",
                    "critical",
                    "terminal",
                    null,
                    null,
                    null,
                    null,
                    null
                )
            );
            return DialogMediaReplyResult.error(
                "max".equals(platform) ? "Не задан токен MAX-бота для канала." : "Не задан токен Telegram-бота для канала."
            );
        }

        DialogReplyTransportService.DialogReplyTransportResult transportResult =
            dialogReplyTransportService.sendMedia(channel, target.userId(), file,
                signOutgoing(channel, "operator", operator, caption), originalName, replyToTelegramId);
        providerDeliveryLedgerService.recordAttempt(
            channel,
            ticketId,
            target.userId(),
            "operator",
            messageType,
            replyToTelegramId,
            transportResult
        );
        if (transportResult.error() != null) {
            return DialogMediaReplyResult.error(transportResult.error());
        }

        String timestamp = dialogReplyTargetService.logOutgoingMediaMessage(
            target,
            ticketId,
            caption,
            storedName,
            originalName,
            mimeType,
            size,
            messageType,
            transportResult.telegramMessageId(),
            replyToTelegramId,
            operator
        );
        dialogReplyTargetService.touchTicketActivity(ticketId, operator);
        String responsible = assignResponsibleIfMissing(ticketId, operator);
        return DialogMediaReplyResult.success(timestamp, transportResult.telegramMessageId(), storedName, messageType, caption, responsible);
    }

    private String signOutgoing(Channel channel, String sender, String operator, String message) {
        if (operatorSignatures == null || !("operator".equals(sender) || "support".equals(sender) || "admin".equals(sender))) return message;
        return operatorSignatures.sign(channel, operator, message);
    }

    /**
     * Production replies claim an unassigned scoped ticket, but never steal an
     * existing assignee. BUSINESS never enters the retired bare-ticket writer.
     */
    private String assignResponsibleIfMissing(String ticketId, String operator) {
        if (dialogLookupReadService == null) {
            // Focused unit tests still construct the lightweight four-argument service.
            return dialogResponsibilityService.assignResponsibleIfMissing(ticketId, operator);
        }
        return dialogLookupReadService.findDialog(ticketId, operator)
                .map(dialog -> new UiEventTicketScope(
                        dialog.userId(),
                        dialog.ticketId(),
                        dialog.ticketPublicId(),
                        dialog.scopeKind(),
                        dialog.businessId()
                ))
                .filter(UiEventTicketScope::isValid)
                .map(scope -> dialogResponsibilityService.assignScopedResponsibleIfMissing(scope, operator, operator))
                .orElse(null);
    }

    public record DialogReplyResult(boolean success,
                                    String error,
                                    String timestamp,
                                    Long telegramMessageId,
                                    String responsible) {
        public static DialogReplyResult error(String error) {
            return new DialogReplyResult(false, error, null, null, null);
        }

        public static DialogReplyResult success(String timestamp, Long telegramMessageId, String responsible) {
            return new DialogReplyResult(true, null, timestamp, telegramMessageId, responsible);
        }
    }

    public record DialogMediaReplyResult(boolean success,
                                         String error,
                                         String timestamp,
                                         Long telegramMessageId,
                                         String storedName,
                                         String messageType,
                                         String message,
                                         String responsible) {
        static DialogMediaReplyResult error(String error) {
            return new DialogMediaReplyResult(false, error, null, null, null, null, null, null);
        }

        static DialogMediaReplyResult success(String timestamp,
                                              Long telegramMessageId,
                                              String storedName,
                                              String messageType,
                                              String message,
                                              String responsible) {
            return new DialogMediaReplyResult(true, null, timestamp, telegramMessageId, storedName, messageType, message, responsible);
        }
    }
}
