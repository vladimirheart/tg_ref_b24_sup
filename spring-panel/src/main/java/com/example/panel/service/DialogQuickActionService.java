package com.example.panel.service;

import com.example.panel.model.dialog.DialogListItem;
import com.example.panel.model.dialog.DialogOperatorOption;
import com.example.panel.model.dialog.DialogParticipantDto;
import com.example.panel.storage.AttachmentService;
import com.example.panel.storage.AttachmentStorageKeyResolver;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class DialogQuickActionService {

    private static final Logger log = LoggerFactory.getLogger(DialogQuickActionService.class);

    private final DialogTicketLifecycleService dialogTicketLifecycleService;
    private final DialogLookupReadService dialogLookupReadService;
    private final DialogResponsibilityService dialogResponsibilityService;
    private final DialogParticipantService dialogParticipantService;
    private final DialogReplyService dialogReplyService;
    private final DialogNotificationService dialogNotificationService;
    private final DialogAiAssistantService dialogAiAssistantService;
    private final NotificationService notificationService;
    private final UiEventStreamService uiEventStreamService;
    private final AttachmentService attachmentService;
    private final ClientBlacklistService clientBlacklistService;
    private BusinessTicketWorkService businessTicketWorkService;

    @Autowired
    void setBusinessTicketWorkService(BusinessTicketWorkService businessTicketWorkService) {
        this.businessTicketWorkService = businessTicketWorkService;
    }

    @Autowired
    public DialogQuickActionService(DialogTicketLifecycleService dialogTicketLifecycleService,
                                    DialogLookupReadService dialogLookupReadService,
                                    DialogResponsibilityService dialogResponsibilityService,
                                    DialogParticipantService dialogParticipantService,
                                    DialogReplyService dialogReplyService,
                                    DialogNotificationService dialogNotificationService,
                                    DialogAiAssistantService dialogAiAssistantService,
                                    NotificationService notificationService,
                                    UiEventStreamService uiEventStreamService,
                                    AttachmentService attachmentService,
                                    ClientBlacklistService clientBlacklistService) {
        this.dialogTicketLifecycleService = dialogTicketLifecycleService;
        this.dialogLookupReadService = dialogLookupReadService;
        this.dialogResponsibilityService = dialogResponsibilityService;
        this.dialogParticipantService = dialogParticipantService;
        this.dialogReplyService = dialogReplyService;
        this.dialogNotificationService = dialogNotificationService;
        this.dialogAiAssistantService = dialogAiAssistantService;
        this.notificationService = notificationService;
        this.uiEventStreamService = uiEventStreamService;
        this.attachmentService = attachmentService;
        this.clientBlacklistService = clientBlacklistService;
    }

    DialogQuickActionService(DialogTicketLifecycleService dialogTicketLifecycleService,
                             DialogLookupReadService dialogLookupReadService,
                             DialogResponsibilityService dialogResponsibilityService,
                             DialogParticipantService dialogParticipantService,
                             DialogReplyService dialogReplyService,
                             DialogNotificationService dialogNotificationService,
                             DialogAiAssistantService dialogAiAssistantService,
                             NotificationService notificationService,
                             AttachmentService attachmentService,
                             ClientBlacklistService clientBlacklistService) {
        this(
                dialogTicketLifecycleService,
                dialogLookupReadService,
                dialogResponsibilityService,
                dialogParticipantService,
                dialogReplyService,
                dialogNotificationService,
                dialogAiAssistantService,
                notificationService,
                null,
                attachmentService,
                clientBlacklistService
        );
    }

    DialogQuickActionService(DialogTicketLifecycleService dialogTicketLifecycleService,
                             DialogLookupReadService dialogLookupReadService,
                             DialogResponsibilityService dialogResponsibilityService,
                             DialogParticipantService dialogParticipantService,
                             DialogReplyService dialogReplyService,
                             DialogNotificationService dialogNotificationService,
                             DialogAiAssistantService dialogAiAssistantService,
                             NotificationService notificationService,
                             AttachmentService attachmentService) {
        this(
                dialogTicketLifecycleService,
                dialogLookupReadService,
                dialogResponsibilityService,
                dialogParticipantService,
                dialogReplyService,
                dialogNotificationService,
                dialogAiAssistantService,
                notificationService,
                null,
                attachmentService,
                null
        );
    }

    DialogQuickActionService(DialogTicketLifecycleService dialogTicketLifecycleService,
                             DialogLookupReadService dialogLookupReadService,
                             DialogResponsibilityService dialogResponsibilityService,
                             DialogParticipantService dialogParticipantService,
                             DialogReplyService dialogReplyService,
                             DialogNotificationService dialogNotificationService,
                             DialogAiAssistantService dialogAiAssistantService,
                             NotificationService notificationService,
                             UiEventStreamService uiEventStreamService,
                             AttachmentService attachmentService) {
        this(
                dialogTicketLifecycleService,
                dialogLookupReadService,
                dialogResponsibilityService,
                dialogParticipantService,
                dialogReplyService,
                dialogNotificationService,
                dialogAiAssistantService,
                notificationService,
                uiEventStreamService,
                attachmentService,
                null
        );
    }

    public DialogReplyService.DialogReplyResult sendReply(String ticketId,
                                                          String message,
                                                          Long replyToTelegramId,
                                                          String operator) {
        dialogAiAssistantService.clearProcessing(ticketId, "operator_reply", null);
        DialogReplyService.DialogReplyResult result = dialogReplyService.sendReply(ticketId, message, replyToTelegramId, operator);
        if (result.success()) {
            dialogAiAssistantService.registerOperatorReply(ticketId, message, operator);
            notifyDialogParticipantsSafely(
                    ticketId,
                    "Новое сообщение в обращении " + ticketId,
                    notificationService.buildDialogUrl(ticketId),
                    operator
            );
            publishDialogRefresh(ticketId, "operator_reply");
        }
        return result;
    }

    public DialogReplyService.DialogReplyResult editReply(String ticketId,
                                                          Long telegramMessageId,
                                                          String message,
                                                          String operator) {
        DialogReplyService.DialogReplyResult result = dialogReplyService.editOperatorMessage(
                ticketId,
                telegramMessageId,
                message,
                operator
        );
        if (result.success()) {
            notifyDialogParticipantsSafely(
                    ticketId,
                    "Сообщение в обращении " + ticketId + " было отредактировано",
                    notificationService.buildDialogUrl(ticketId),
                    operator
            );
            publishDialogRefresh(ticketId, "operator_reply_edited");
        }
        return result;
    }

    public DialogReplyService.DialogReplyResult deleteReply(String ticketId,
                                                            Long telegramMessageId,
                                                            String operator) {
        DialogReplyService.DialogReplyResult result = dialogReplyService.deleteOperatorMessage(
                ticketId,
                telegramMessageId,
                operator
        );
        if (result.success()) {
            notifyDialogParticipantsSafely(
                    ticketId,
                    "Сообщение в обращении " + ticketId + " было удалено",
                    notificationService.buildDialogUrl(ticketId),
                    operator
            );
            publishDialogRefresh(ticketId, "operator_reply_deleted");
        }
        return result;
    }

    public Map<String, Object> sendMediaReply(String ticketId,
                                              MultipartFile file,
                                              String message,
                                              Long replyToTelegramId,
                                              String operator,
                                              Authentication authentication) throws IOException {
        dialogAiAssistantService.clearProcessing(ticketId, "operator_reply_media", null);
        CachedMultipartFile cachedFile = CachedMultipartFile.from(file);
        var upload = attachmentService.prepareTicketAttachment(authentication, ticketId, cachedFile);
        var metadata = upload.metadata();
        DialogReplyService.DialogMediaReplyResult result;
        try {
            result = dialogReplyService.sendMediaReply(
                    ticketId,
                    cachedFile,
                    message,
                    replyToTelegramId,
                    operator,
                    metadata.storedName(),
                    metadata.originalName(),
                    metadata.mimeType(),
                    metadata.size()
            );
        } catch (RuntimeException ex) {
            cleanupStoredTicketAttachment(ticketId, upload);
            throw ex;
        }
        if (!result.success()) {
            cleanupStoredTicketAttachment(ticketId, upload);
            return Map.of(
                    "success", false,
                    "error", result.error()
            );
        }
        upload.retain();
        dialogAiAssistantService.registerOperatorReply(ticketId, message, operator);
        String attachmentUrl = AttachmentStorageKeyResolver.buildTicketAttachmentDownloadUrl(ticketId, result.storedName());
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", true);
        response.put("timestamp", result.timestamp());
        response.put("telegramMessageId", result.telegramMessageId());
        response.put("responsible", result.responsible());
        response.put("attachment", attachmentUrl);
        response.put("messageType", result.messageType());
        response.put("message", result.message());
        notifyDialogParticipantsSafely(
                ticketId,
                "Новое медиа-сообщение в обращении " + ticketId,
                notificationService.buildDialogUrl(ticketId),
                operator
        );
        publishDialogRefresh(ticketId, "operator_reply_media");
        return response;
    }

    private void cleanupStoredTicketAttachment(String ticketId, AttachmentService.TicketAttachmentUpload upload) {
        try {
            upload.rollback();
        } catch (IOException | RuntimeException ex) {
            log.warn("Unable to delete failed media attachment for ticket {} and storedName {}: {}",
                    ticketId, upload.metadata().storedName(), ex.getMessage());
        }
    }

    public DialogResolveResult resolveTicket(String ticketId,
                                             String operator,
                                             List<String> categories) {
        DialogResolveResult result = dialogTicketLifecycleService.resolveTicket(ticketId, operator, categories);
        if (result.exists() && !dialogTicketLifecycleService.canMutateLegacyTicket(ticketId)) {
            return new DialogResolveResult(false, false, null);
        }
        if (result.updated()) {
            dialogAiAssistantService.clearProcessing(ticketId, "resolved", null);
            dialogNotificationService.notifyResolved(ticketId);
            notifyDialogParticipantsSafely(
                    ticketId,
                    "Обращение " + ticketId + " закрыто",
                    notificationService.buildDialogUrl(ticketId),
                    operator
            );
            publishDialogsChanged(ticketId, "dialog_resolved");
        }
        return result;
    }

    public DialogResolveResult resolveBusinessTicket(String ticketId, Authentication authentication, List<String> categories) {
        if (businessTicketWorkService == null) return new DialogResolveResult(false, false, null);
        DialogResolveResult result = businessTicketWorkService.closeByTicketId(ticketId, authentication, categories);
        if (result.updated()) publishDialogsChanged(ticketId, "business_resolved");
        return result;
    }

    public DialogResolveResult reopenBusinessTicket(String ticketId, Authentication authentication) {
        if (businessTicketWorkService == null) return new DialogResolveResult(false, false, null);
        DialogResolveResult result = businessTicketWorkService.reopenByTicketId(ticketId, authentication);
        if (result.updated()) publishDialogsChanged(ticketId, "business_reopened");
        return result;
    }

    public DialogResolveResult reopenTicket(String ticketId, String operator) {
        DialogResolveResult result = dialogTicketLifecycleService.reopenTicket(ticketId, operator);
        if (result.exists() && !dialogTicketLifecycleService.canMutateLegacyTicket(ticketId)) {
            return new DialogResolveResult(false, false, null);
        }
        if (result.updated()) {
            dialogAiAssistantService.clearProcessing(ticketId, "reopened", null);
            dialogNotificationService.notifyReopened(ticketId);
            notifyDialogParticipantsSafely(
                    ticketId,
                    "Обращение " + ticketId + " снова открыто",
                    notificationService.buildDialogUrl(ticketId),
                    operator
            );
            publishDialogsChanged(ticketId, "dialog_reopened");
        }
        return result;
    }

    public DialogCategoryUpdateResult updateCategories(String ticketId,
                                                       String operator,
                                                       List<String> categories) {
        Optional<DialogListItem> dialog = dialogLookupReadService.findDialog(ticketId, operator);
        if (dialog.isEmpty()) {
            return new DialogCategoryUpdateResult(false, List.of());
        }
        List<String> normalizedCategories = normalizeCategories(categories);
        if (!dialogTicketLifecycleService.canMutateLegacyTicket(ticketId)) {
            return new DialogCategoryUpdateResult(false, List.of());
        }
        dialogTicketLifecycleService.setTicketCategories(ticketId, normalizedCategories);
        if (!dialogTicketLifecycleService.canMutateLegacyTicket(ticketId)) {
            return new DialogCategoryUpdateResult(false, List.of());
        }
        notifyDialogParticipantsSafely(
                ticketId,
                "В обращении " + ticketId + " обновлены категории",
                notificationService.buildDialogUrl(ticketId),
                operator
        );
        publishDialogsChanged(ticketId, "dialog_categories_updated");
        return new DialogCategoryUpdateResult(true, normalizedCategories);
    }

    /** The Inbox uses the canonical BUSINESS work record instead of the retired raw category path. */
    public BusinessCategoryUpdateResult updateBusinessCategories(String ticketId,
                                                                 Authentication authentication,
                                                                 List<String> categories) {
        if (businessTicketWorkService == null) {
            return new BusinessCategoryUpdateResult(false, false, false, false, List.of());
        }
        BusinessTicketWorkService.CategoryUpdate update = businessTicketWorkService
                .updateCategoriesByTicketId(ticketId, authentication, categories);
        if (update.changed()) {
            publishDialogsChanged(ticketId, "business_categories_updated");
        }
        return new BusinessCategoryUpdateResult(update.found(), update.valid(), update.changed(), update.committed(), update.categories());
    }

    /** A raw ticket ID must not silently select the legacy workflow for BUSINESS. */
    public boolean requiresBusinessWorkflow(String ticketId, String operator) {
        return dialogLookupReadService.findDialog(ticketId, operator)
                .map(DialogListItem::isBusinessScope)
                .orElse(false);
    }

    public DialogSpamResult markBusinessClientAsSpam(String ticketId,Authentication actor,String reason) {
        if(businessTicketWorkService==null)return new DialogSpamResult(false,false,"Диалог недоступен",null,List.of());
        var result=businessTicketWorkService.markSpamByTicketId(ticketId,actor,reason);
        return new DialogSpamResult(result.found(),result.committed(),
                result.committed()?null:"Не удалось пометить диалог как спам. Обновите диалог и повторите.",
                result.userId(),result.categories());
    }

    public DialogSpamResult markClientAsSpam(String ticketId,
                                             String operator,
                                             String reason) {
        Optional<DialogListItem> dialog = dialogLookupReadService.findDialog(ticketId, operator);
        if (dialog.isEmpty()) {
            return new DialogSpamResult(false, false, "Диалог не найден", null, List.of());
        }
        if (!dialogTicketLifecycleService.canMutateLegacyTicket(ticketId)) {
            return new DialogSpamResult(false, false, "Диалог недоступен", null, List.of());
        }
        String userId = dialog.get().userId() != null ? String.valueOf(dialog.get().userId()) : null;
        if (!StringUtils.hasText(userId)) {
            return new DialogSpamResult(true, false, "Не удалось определить клиента для блокировки", null, List.of());
        }
        if (clientBlacklistService == null) {
            return new DialogSpamResult(true, false, "Blacklist service is not configured", userId, List.of());
        }

        String normalizedReason = StringUtils.hasText(reason)
                ? reason.trim()
                : "Спам в диалоге " + ticketId;
        ClientBlacklistService.BlacklistMutationResult blockResult = clientBlacklistService.blockClient(
                userId,
                normalizedReason,
                operator,
                false
        );
        if (!blockResult.ok()) {
            return new DialogSpamResult(true, false, blockResult.error(), userId, List.of());
        }

        List<String> categories = mergeCategoriesWithSpam(dialog.get().categories());
        dialogTicketLifecycleService.setTicketCategories(ticketId, categories);
        if (!dialogTicketLifecycleService.canMutateLegacyTicket(ticketId)) {
            return new DialogSpamResult(false, false, "Диалог недоступен", null, List.of());
        }
        notifyDialogParticipantsSafely(
                ticketId,
                "Обращение " + ticketId + " помечено как спам",
                notificationService.buildDialogUrl(ticketId),
                operator
        );
        publishDialogsChanged(ticketId, "dialog_marked_spam");
        return new DialogSpamResult(true, true, null, userId, categories);
    }

    public DialogSnoozeResult snoozeTicket(String ticketId,
                                           String operator,
                                           Integer minutes) {
        Optional<DialogListItem> dialog = dialogLookupReadService.findDialog(ticketId, operator);
        if (dialog.isEmpty()) {
            return new DialogSnoozeResult(false, minutes, null);
        }
        if (isClosedDialog(dialog.get())) {
            return new DialogSnoozeResult(true, minutes, "Отложить можно только открытый диалог");
        }
        return new DialogSnoozeResult(true, minutes, null);
    }

    public DialogTakeResult takeTicket(String ticketId, String operator) {
        if(!dialogResponsibilityService.canAssignLegacyResponsible(ticketId))return new DialogTakeResult(false,false,null,null);
        Optional<DialogListItem> dialog = dialogLookupReadService.findDialog(ticketId, operator);
        if (dialog.isEmpty()) {
            return new DialogTakeResult(false, false, null, null);
        }
        if (isClosedDialog(dialog.get())) {
            return new DialogTakeResult(
                    true,
                    false,
                    dialog.get().responsible(),
                    "Взять в работу можно только открытый диалог"
            );
        }
        String currentResponsible = firstNonBlank(
                dialogResponsibilityService.loadResponsible(ticketId),
                dialog.get().rawResponsible()
        );
        if (sameIdentity(currentResponsible, operator)) {
            String responsible = StringUtils.hasText(dialog.get().responsible())
                    ? dialog.get().responsible()
                    : operator;
            return new DialogTakeResult(true, false, responsible, null);
        }
        return dialogResponsibilityService.withLegacyRedirect(ticketId,operator,operator,assignment->{
        if(!assignment.allowed())return new DialogTakeResult(false,false,null,null);
        if(!assignment.changed())return new DialogTakeResult(true,false,assignment.responsible(),null);
        dialogParticipantService.removeParticipant(ticketId, operator);
        dialogAiAssistantService.clearProcessing(ticketId, "operator_take", null);
        Optional<DialogListItem> updated = dialogLookupReadService.findDialog(ticketId, operator);
        String responsible = updated.map(DialogListItem::responsible).orElse(dialog.get().responsible());
        notifyDialogParticipantsSafely(
                ticketId,
                "Обращение " + ticketId + " взято в работу оператором " + operator,
                notificationService.buildDialogUrl(ticketId),
                operator
        );
        publishDialogsChanged(ticketId, "dialog_taken");
        return new DialogTakeResult(true, true, responsible != null && !responsible.isBlank() ? responsible : operator, null);
        });
    }

    public DialogParticipantMutationResult addParticipant(String ticketId,
                                                          String username,
                                                          String operator) {
        Optional<DialogListItem> dialog = dialogLookupReadService.findDialog(ticketId, operator);
        if (dialog.isEmpty()) {
            return new DialogParticipantMutationResult(false, false, "Диалог не найден", List.of());
        }
        if (isClosedDialog(dialog.get())) {
            return new DialogParticipantMutationResult(true, false, "К закрытому диалогу нельзя добавлять новых участников", dialogParticipantService.loadParticipants(ticketId));
        }
        Optional<DialogOperatorOption> targetOperator = dialogParticipantService.findOperator(username);
        if (targetOperator.isEmpty()) {
            return new DialogParticipantMutationResult(true, false, "Пользователь панели не найден", dialogParticipantService.loadParticipants(ticketId));
        }
        String currentResponsible = dialogResponsibilityService.loadResponsible(ticketId);
        if (sameIdentity(currentResponsible, targetOperator.get().username())) {
            return new DialogParticipantMutationResult(true, false, "Этот пользователь уже назначен ответственным за диалог", dialogParticipantService.loadParticipants(ticketId));
        }
        boolean changed = dialogParticipantService.addParticipant(ticketId, targetOperator.get().username(), operator);
        List<DialogParticipantDto> participants = dialogParticipantService.loadParticipants(ticketId);
        if (changed) {
            notifyDialogParticipantsSafely(
                    ticketId,
                    "К обращению " + ticketId + " подключен оператор " + targetOperator.get().displayLabel(),
                    notificationService.buildDialogUrl(ticketId),
                    operator
            );
            publishDialogsChanged(ticketId, "dialog_participant_added");
        }
        return new DialogParticipantMutationResult(true, changed, null, participants);
    }

    public DialogParticipantMutationResult removeParticipant(String ticketId,
                                                             String username,
                                                             String operator) {
        Optional<DialogListItem> dialog = dialogLookupReadService.findDialog(ticketId, operator);
        if (dialog.isEmpty()) {
            return new DialogParticipantMutationResult(false, false, "Диалог не найден", List.of());
        }
        Optional<DialogOperatorOption> targetOperator = dialogParticipantService.findOperator(username);
        String targetLabel = targetOperator.map(DialogOperatorOption::displayLabel).orElse(username);
        boolean changed = dialogParticipantService.removeParticipant(ticketId, username);
        List<DialogParticipantDto> participants = dialogParticipantService.loadParticipants(ticketId);
        if (changed) {
            notifyDialogParticipantsSafely(
                    ticketId,
                    "Из обращения " + ticketId + " исключен оператор " + targetLabel,
                    notificationService.buildDialogUrl(ticketId),
                    operator
            );
            publishDialogsChanged(ticketId, "dialog_participant_removed");
        }
        return new DialogParticipantMutationResult(true, changed, null, participants);
    }

    public DialogReassignResult reassignTicket(String ticketId,
                                               String username,
                                               String operator) {
        if(!dialogResponsibilityService.canAssignLegacyResponsible(ticketId))return new DialogReassignResult(false,"Диалог не найден",null,null,null,List.of());
        Optional<DialogListItem> dialog = dialogLookupReadService.findDialog(ticketId, operator);
        if (dialog.isEmpty()) {
            return new DialogReassignResult(false, "Диалог не найден", null, null, null, List.of());
        }
        if (isClosedDialog(dialog.get())) {
            return new DialogReassignResult(true, "Переадресовать можно только открытый диалог", null, null, null, dialogParticipantService.loadParticipants(ticketId));
        }
        Optional<DialogOperatorOption> targetOperator = dialogParticipantService.findOperator(username);
        if (targetOperator.isEmpty()) {
            return new DialogReassignResult(true, "Пользователь панели не найден", null, null, null, dialogParticipantService.loadParticipants(ticketId));
        }
        String currentResponsible = dialogResponsibilityService.loadResponsible(ticketId);
        if (sameIdentity(currentResponsible, targetOperator.get().username())) {
            return new DialogReassignResult(true, "Диалог уже назначен на этого пользователя", currentResponsible, dialog.get().responsible(), dialog.get().responsibleAvatarUrl(), dialogParticipantService.loadParticipants(ticketId));
        }
        return dialogResponsibilityService.withLegacyRedirect(ticketId,targetOperator.get().username(),operator,assignment->{
        if(!assignment.allowed())return new DialogReassignResult(false,"Диалог не найден",null,null,null,List.of());
        if(!assignment.changed())return new DialogReassignResult(true,"Диалог уже назначен на этого пользователя",assignment.responsible(),null,null,List.of());
        dialogParticipantService.removeParticipant(ticketId, targetOperator.get().username());
        dialogAiAssistantService.clearProcessing(ticketId, "operator_reassign", null);
        List<DialogParticipantDto> participants = dialogParticipantService.loadParticipants(ticketId);
        notifyDialogParticipantsSafely(
                ticketId,
                "Обращение " + ticketId + " передано оператору " + targetOperator.get().displayLabel(),
                notificationService.buildDialogUrl(ticketId),
                operator
        );
        publishDialogsChanged(ticketId, "dialog_reassigned");
        return new DialogReassignResult(
                true,
                null,
                targetOperator.get().username(),
                targetOperator.get().displayLabel(),
                targetOperator.get().avatarUrl(),
                participants
        );
        });
    }

    private void notifyDialogParticipantsSafely(String ticketId,
                                                String text,
                                                String url,
                                                String excludedIdentity) {
        try {
            notificationService.notifyDialogParticipants(ticketId, text, url, excludedIdentity);
        } catch (RuntimeException ex) {
            log.warn("Unable to create dialog notifications for ticket {}: {}", ticketId, ex.getMessage());
        }
    }

    private void publishDialogRefresh(String ticketId, String reason) {
        if (uiEventStreamService == null) {
            return;
        }
        uiEventStreamService.publishDialogsChanged(reason, ticketId);
        uiEventStreamService.publishDialogHistoryChanged(ticketId, null, reason);
    }

    private void publishDialogsChanged(String ticketId, String reason) {
        if (uiEventStreamService == null) {
            return;
        }
        uiEventStreamService.publishDialogsChanged(reason, ticketId);
    }

    private static final class CachedMultipartFile implements MultipartFile {
        private final String name;
        private final String originalFilename;
        private final String contentType;
        private final byte[] bytes;

        private CachedMultipartFile(String name, String originalFilename, String contentType, byte[] bytes) {
            this.name = name;
            this.originalFilename = originalFilename;
            this.contentType = contentType;
            this.bytes = bytes;
        }

        private static CachedMultipartFile from(MultipartFile source) throws IOException {
            if (source == null) {
                throw new IllegalArgumentException("File is required");
            }
            return new CachedMultipartFile(
                    source.getName(),
                    source.getOriginalFilename(),
                    source.getContentType(),
                    source.getBytes()
            );
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public String getOriginalFilename() {
            return originalFilename;
        }

        @Override
        public String getContentType() {
            return contentType;
        }

        @Override
        public boolean isEmpty() {
            return bytes.length == 0;
        }

        @Override
        public long getSize() {
            return bytes.length;
        }

        @Override
        public byte[] getBytes() {
            return bytes.clone();
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public void transferTo(java.io.File dest) throws IOException, IllegalStateException {
            java.nio.file.Files.write(dest.toPath(), bytes);
        }
    }

    private boolean isClosedDialog(DialogListItem dialog) {
        if (dialog == null) {
            return false;
        }
        String statusKey = dialog.statusKey();
        return "closed".equalsIgnoreCase(statusKey) || "auto_closed".equalsIgnoreCase(statusKey);
    }

    private boolean sameIdentity(String left, String right) {
        if (left == null || right == null) {
            return false;
        }
        return left.trim().equalsIgnoreCase(right.trim());
    }

    private String firstNonBlank(String... values) {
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

    private List<String> mergeCategoriesWithSpam(String categoriesRaw) {
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        if (StringUtils.hasText(categoriesRaw)) {
            for (String part : categoriesRaw.split(",")) {
                if (StringUtils.hasText(part)) {
                    normalized.add(part.trim());
                }
            }
        }
        normalized.add("Спам");
        return new ArrayList<>(normalized);
    }

    private List<String> normalizeCategories(List<String> categories) {
        if (categories == null || categories.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String category : categories) {
            if (StringUtils.hasText(category)) {
                normalized.add(category.trim());
            }
        }
        return List.copyOf(normalized);
    }

    public record DialogParticipantMutationResult(boolean exists,
                                                  boolean changed,
                                                  String error,
                                                  List<DialogParticipantDto> participants) {
    }

    public record DialogReassignResult(boolean exists,
                                       String error,
                                       String responsible,
                                       String responsibleDisplayName,
                                       String responsibleAvatarUrl,
                                       List<DialogParticipantDto> participants) {
    }

    public record DialogSpamResult(boolean exists,
                                   boolean updated,
                                   String error,
                                   String userId,
                                   List<String> categories) {
    }

    public record DialogSnoozeResult(boolean exists,
                                     Integer minutes,
                                     String error) {
    }

    public record DialogTakeResult(boolean exists,
                                   boolean changed,
                                   String responsible,
                                   String error) {
    }

    public record DialogCategoryUpdateResult(boolean exists,
                                             List<String> categories) {
    }

    public record BusinessCategoryUpdateResult(boolean exists,
                                               boolean valid,
                                               boolean changed,
                                               boolean committed,
                                               List<String> categories) {
    }
}
