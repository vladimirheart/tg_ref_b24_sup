package com.example.supportbot.max;

import com.example.supportbot.config.MaxBotProperties;
import com.example.supportbot.entity.Channel;
import com.example.supportbot.entity.PendingFeedbackRequest;
import com.example.supportbot.entity.TicketActive;
import com.example.supportbot.service.ActiveInboundClientMessageCommand;
import com.example.supportbot.service.AttachmentService;
import com.example.supportbot.service.BlacklistService;
import com.example.supportbot.service.BotWebhookDeliveryGuardService;
import com.example.supportbot.service.ChannelService;
import com.example.supportbot.service.ChatHistoryService;
import com.example.supportbot.service.ConversationHistoryEntry;
import com.example.supportbot.service.ConversationProblemTextSupport;
import com.example.supportbot.service.ConversationTicketCreationCommand;
import com.example.supportbot.service.BotIngressCoordinationService;
import com.example.supportbot.service.BotSessionStoreService;
import com.example.supportbot.service.FeedbackService;
import com.example.supportbot.service.GeneralQuestionnaireFlow;
import com.example.supportbot.service.MessagingService;
import com.example.supportbot.service.QuestionnaireScope;
import com.example.supportbot.service.PanelRuntimeConfigClient;
import com.example.supportbot.service.RuntimeConfigService;
import com.example.supportbot.service.SessionStateConflictException;
import com.example.supportbot.service.TicketService;
import com.example.supportbot.settings.BotSettingsService;
import com.example.supportbot.settings.dto.BotSettingsDto;
import com.example.supportbot.settings.dto.QuestionFlowItemDto;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/webhooks/max")
public class MaxWebhookController {

    private static final Logger log = LoggerFactory.getLogger(MaxWebhookController.class);
    private static final Duration LOCATION_CACHE_TTL = Duration.ofMinutes(5);
    private static final int DEFAULT_FIRST_RESPONSE_TIMEOUT_MINUTES = 10;
    private static final String DEFAULT_FIRST_RESPONSE_TIMEOUT_MESSAGE =
            "Вы не ответили. Диалог был закрыт. При возникновении или актуализации вопросов создайте новое обращение.";
    private static final String BLACKLISTED_TEXT =
            "Ваш аккаунт заблокирован. Отправьте /unblock, чтобы подать запрос на разблокировку.";
    private static final String BLACKLISTED_PENDING_TEXT =
            "Ваш аккаунт заблокирован. Запрос уже на рассмотрении.";
    private static final String SESSION_PLATFORM = "max";
    private static final String EXPIRE_SESSIONS_JOB = "expire-silent-question-flow-sessions";
    private static final int SESSION_MUTATION_MAX_RETRIES = 3;

    private final MaxBotProperties properties;
    private final BlacklistService blacklistService;
    private final ChannelService channelService;
    private final TicketService ticketService;
    private final ChatHistoryService chatHistoryService;
    private final MessagingService messagingService;
    private final FeedbackService feedbackService;
    private final BotSettingsService botSettingsService;
    private final BotIngressCoordinationService ingressCoordinationService;
    private final BotWebhookDeliveryGuardService webhookDeliveryGuardService;
    private final BotSessionStoreService sessionStoreService;
    private final RuntimeConfigService runtimeConfigService;
    private final AttachmentService attachmentService;
    private final MaxApiClient maxApiClient;
    private final MaxClientAvatarSyncService maxClientAvatarSyncService;
    private final ObjectMapper objectMapper;
    private final MaxQuestionnaireMediaWriter questionnaireMediaWriter;

    private static String defaultFirstResponseTimeoutMessage() {
        return "Вы не ответили. Диалог был закрыт. При возникновении или актуализации вопросов создайте новое обращение.";
    }

    private final Object locationCacheMonitor = new Object();
    private volatile Map<String, Object> cachedLocationTree;
    private volatile Map<String, Object> cachedPresetDefinitions;
    private volatile Instant locationCacheUpdatedAt;

    public MaxWebhookController(MaxBotProperties properties,
                                BlacklistService blacklistService,
                                ChannelService channelService,
                                TicketService ticketService,
                                ChatHistoryService chatHistoryService,
                                MessagingService messagingService,
                                FeedbackService feedbackService,
                                BotSettingsService botSettingsService,
                                BotIngressCoordinationService ingressCoordinationService,
                                BotWebhookDeliveryGuardService webhookDeliveryGuardService,
                                BotSessionStoreService sessionStoreService,
                                RuntimeConfigService runtimeConfigService,
                                AttachmentService attachmentService,
                                MaxApiClient maxApiClient,
                                MaxClientAvatarSyncService maxClientAvatarSyncService,
                                ObjectMapper objectMapper) {
        this.properties = properties;
        this.blacklistService = blacklistService;
        this.channelService = channelService;
        this.ticketService = ticketService;
        this.chatHistoryService = chatHistoryService;
        this.messagingService = messagingService;
        this.feedbackService = feedbackService;
        this.botSettingsService = botSettingsService;
        this.ingressCoordinationService = ingressCoordinationService;
        this.webhookDeliveryGuardService = webhookDeliveryGuardService;
        this.sessionStoreService = sessionStoreService;
        this.runtimeConfigService = runtimeConfigService;
        this.attachmentService = attachmentService;
        this.maxApiClient = maxApiClient;
        this.maxClientAvatarSyncService = maxClientAvatarSyncService;
        this.objectMapper = objectMapper;
        this.questionnaireMediaWriter=new MaxQuestionnaireMediaWriter(maxApiClient,attachmentService);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> handleUpdate(
        @RequestBody JsonNode update,
        @RequestHeader(value = "X-Max-Bot-Api-Secret", required = false) String secret
    ) {
        return handleUpdate(update, secret, 0);
    }

    private ResponseEntity<Map<String, Object>> handleUpdate(JsonNode update, String secret, int attempt) {
        try {
            return handleUpdateOnce(update, secret);
        } catch (SessionStateConflictException ex) {
            Long userId = MaxWebhookInputSupport.asLong(update.path("message").path("sender").path("user_id"));
            if (attempt + 1 >= SESSION_MUTATION_MAX_RETRIES) {
                log.warn("MAX session mutation conflict for user {} after {} attempt(s): {}",
                        userId,
                        attempt + 1,
                        ex.getMessage());
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                        .body(Map.of("ok", false, "error", "session-conflict", "retryable", true));
            }
            log.info("Retrying MAX session mutation for user {} after optimistic conflict (attempt {}/{})",
                    userId,
                    attempt + 2,
                    SESSION_MUTATION_MAX_RETRIES);
            return handleUpdate(update, secret, attempt + 1);
        }
    }

    private ResponseEntity<Map<String, Object>> handleUpdateOnce(JsonNode update, String secret) {
        try(var pipelineTiming378=com.example.supportbot.service.BotStageTimer.update("max")){
        if (!properties.isEnabled()) {
            return ResponseEntity.ok(Map.of("ok", true, "ignored", "max-bot-disabled"));
        }
        if (!MaxWebhookInputSupport.isSecretValid(properties.getWebhookSecret(), secret)) {
            return ResponseEntity.status(403).body(Map.of("ok", false, "error", "invalid-secret"));
        }
        String updateType = MaxWebhookInputSupport.text(update, "update_type");
        if (!"message_created".equals(updateType)) {
            return ResponseEntity.ok(Map.of("ok", true, "ignored", updateType));
        }
        if (!ingressCoordinationService.tryAcquireOrRenew(SESSION_PLATFORM, properties.getChannelId())) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("ok", false, "error", "not-owner", "retryable", true));
        }
        String deliveryKey = MaxDeliveryIdentitySupport.buildDeliveryKey(update);
        BotWebhookDeliveryGuardService.DeliveryClaim claim = webhookDeliveryGuardService.tryClaim(
                SESSION_PLATFORM,
                properties.getChannelId(),
                deliveryKey);
        if (claim.alreadyProcessed()) {
            return ResponseEntity.ok(Map.of("ok", true, "duplicate", true));
        }
        if (claim.inFlight()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("ok", false, "error", "delivery-inflight", "retryable", true));
        }

        JsonNode message = update.path("message");
        Long userId = MaxWebhookInputSupport.asLong(message.path("sender").path("user_id"));
        Long chatId = MaxWebhookInputSupport.asLong(message.path("recipient").path("chat_id"));
        Long providerMessageId = MaxDeliveryIdentitySupport.resolveProviderMessageId(update, message);
        MaxInboundPayloadSupport.ClientProfile clientProfile = MaxInboundPayloadSupport.resolveClientProfile(message, userId);
        MaxInboundPayloadSupport.InboundPayload inboundPayload = MaxInboundPayloadSupport.resolveInboundPayload(message, clientProfile);
        String text = inboundPayload.text();
        List<MaxInboundPayloadSupport.IncomingAttachment> attachments = inboundPayload.attachments();
        boolean hasAttachments = !attachments.isEmpty();
        boolean questionnaireMedia = hasAttachments || MaxInboundPayloadSupport.hasDeclaredAttachments(message);
        try {
            // Declared media still needs admission even when neither a URL nor a name was decoded.
            if (userId == null || (text.isBlank() && !questionnaireMedia)) {
                return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "ignored", "missing-user-or-text")));
            }

            maxClientAvatarSyncService.schedule(userId, chatId);
            Channel channel = getChannel();
            BlacklistService.ResolvedBlacklistStatus resolvedBlacklist = blacklistService.resolveStatus(
                    userId,
                    clientProfile.identity(),
                    clientProfile.username(),
                    chatId != null ? String.valueOf(chatId) : null
            );
            BlacklistService.BlacklistStatus status = resolvedBlacklist.status();
            if (status.blacklisted()) {
                log.info("Blocked message from blacklisted MAX user {} (matched key: {})",
                        userId,
                        resolvedBlacklist.matchedUserId());
                if (MaxCommandSupport.isUnblockCommand(text)) {
                    handleUnblockRequest(channel, userId);
                    return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "unblock_requested", true)));
                }
                handleBlacklistedUser(channel, userId, status);
                return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "blocked", true)));
            }

        MaxConversationSession session = loadSession(userId);
        if(session!=null && session.selection()!=null && !java.util.Objects.equals(session.chatId(),chatId)) {
            webhookDeliveryGuardService.release(claim);
            return ResponseEntity.status(409).body(Map.of("ok",false,"error","session-chat-mismatch"));
        }
        if(questionnaireMedia && providerMessageId!=null && providerMessageId>0) {
            var recorded=ticketService.findRecordedMaxMediaTicket(channel,userId,providerMessageId);
            if(recorded.isPresent())return completeDelivery(claim,ResponseEntity.ok(Map.of("ok",true,"ticket_id",recorded.get(),"media_replayed",true)));
        }
        if(session!=null && session.scope()==null && session.selection()==null
                && !MaxCommandSupport.isStartCommand(text) && !MaxCommandSupport.isCancelCommand(text)) {
            var current=runtimeConfigService.findChannelConfig(channel);
            if(current.isPresent() && QuestionnaireScope.from(current.get())!=null)
                throw new PanelRuntimeConfigClient.ScopedRuntimeConfigUnavailableException("Legacy session requires a new scope selection");
        }
        if(session!=null && session.selection()!=null) {
            if(!java.util.Objects.equals(session.chatId(),chatId)) {
                webhookDeliveryGuardService.release(claim);
                return ResponseEntity.status(409).body(Map.of("ok",false,"error","session-chat-mismatch"));
            }
            if(deliveryKey.equals(session.selection().startEventKey())) {
                if (unsupportedQuestionnaireMedia(session, questionnaireMedia)) return rejectQuestionnaireMedia(claim, channel, session);
                promptCurrentQuestion(channel,session);
                return completeDelivery(claim,ResponseEntity.ok(Map.of("ok",true,"questionnaire_replayed",true)));
            }
            if(session.selectedBusiness() && (session.selection().submissionEventKey()!=null
                    || (session.isComplete() && session.lastAcceptedEvent()!=null))) {
                if(session.selection().submittedTicketId()==null) finalizeConversation(channel,session,
                    session.selection().submissionEventKey()!=null?session.selection().submissionEventKey():session.lastAcceptedEvent());
                if(deliveryKey.equals(session.selection().submissionEventKey()))
                    return completeDelivery(claim,ResponseEntity.ok(Map.of("ok",true,"ticket_id",session.selection().submittedTicketId())));
            }
            // Session CAS commits progress and event identity together, before prompt/HTTP acknowledgement.
            // The transport dedup cache may be lost or its acknowledgement may fail independently.
            if(session.acceptedEvent(deliveryKey)) {
                promptCurrentQuestion(channel,session);
                return completeDelivery(claim,ResponseEntity.ok(Map.of("ok",true,"questionnaire_replayed",true)));
            }
            if (unsupportedQuestionnaireMedia(session,questionnaireMedia) && session.selection().submittedTicketId()==null
                    && !MaxCommandSupport.isStartCommand(text) && !MaxCommandSupport.isCancelCommand(text))
                return acceptQuestionnaireMedia(claim,channel,session,message,attachments,text,clientProfile.identity(),providerMessageId,deliveryKey);
        }
        if (MaxCommandSupport.isStartCommand(text)) {
            if (session != null) {
                deleteSession(session);
            }
            session = startSession(userId, chatId, clientProfile.username(), clientProfile.clientName(), channel, deliveryKey);
            saveSession(session);
            if (unsupportedQuestionnaireMedia(session, questionnaireMedia)) return rejectQuestionnaireMedia(claim, channel, session);
            promptCurrentQuestion(channel, session);
            return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true)));
        }

        if (MaxCommandSupport.isCancelCommand(text)) {
            if (session != null) {
                deleteSession(session);
            } else {
                deleteSession(userId);
            }
            messagingService.sendToUser(channel, userId, "Текущая заявка отменена.");
            return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "cancelled", true)));
        }

        if(session!=null && session.awaitingBusinessSelection()) {
            var page=MaxQuestionnaireChoiceSupport.resolvePage(session.selection().catalog(),session.selection().nonce(),text);
            if(page.isPresent()) {
                session.questionnairePage(page.get());session.acceptEvent(deliveryKey);saveSession(session);promptCurrentQuestion(channel,session);
                return completeDelivery(claim,ResponseEntity.ok(Map.of("ok",true,"questionnaire_page",page.get())));
            }
            var business=MaxQuestionnaireChoiceSupport.resolveChoice(session.selection().catalog(),session.selection().nonce(),text);
            if(business.isEmpty()) {
                promptCurrentQuestion(channel,session);
                return completeDelivery(claim,ResponseEntity.ok(Map.of("ok",true,"awaiting_business",true)));
            }
            try {
                var selected=business.get().general()?runtimeConfigService.selectGeneralQuestionnaire(channel,session.selection().catalog())
                    :runtimeConfigService.selectQuestionnaire(channel,session.selection().catalog(),business.get().businessId());
                var settings=botSettingsService.loadSelectedQuestionnaire(selected);
                session=session.choose(selected,settings,GeneralQuestionnaireFlow.from(botSettingsService.questionFlow(settings)));
                session.acceptEvent(deliveryKey);
                saveSession(session); // Frozen choice is durable before the first question is sent.
            } catch(PanelRuntimeConfigClient.ScopedRuntimeConfigUnavailableException ex) {
                return acknowledgeQuestionnaireRestart(claim, channel, userId, ex);
            }
            promptCurrentQuestion(channel,session);
            return completeDelivery(claim,ResponseEntity.ok(Map.of("ok",true,"business_selected",true)));
        }
        if(MaxQuestionnaireChoiceSupport.isChoiceCommand(text)) {
            if(session!=null) promptCurrentQuestion(channel,session);
            else messagingService.sendToUser(channel,userId,"Это меню больше не активно. Отправьте /start для нового выбора.");
            return completeDelivery(claim,ResponseEntity.ok(Map.of("ok",true,"choice_ignored",true)));
        }

        Optional<TicketActive> active = ticketService.findActiveTicketForUser(
                userId,
                clientProfile.identity(),
                channel != null ? channel.getId() : null
        );
        var activeRoot = active.flatMap(value -> ticketService.findByTicketId(value.getTicketId())).orElse(null);
        if (active.isPresent() && !matchesFollowupRoot(activeRoot, active.get().getTicketId(), userId, channel)) {
            webhookDeliveryGuardService.release(claim);
            return ResponseEntity.status(503).body(Map.of("ok", false, "error", "canonical-ticket-not-ready", "retryable", true));
        }
        if (active.isPresent() && isStaleActiveTicket(activeRoot)) {
            ticketService.clearTicketActivity(active.get().getTicketId());
            active = Optional.empty();
        }
        if (active.isPresent()) {
            // The durable root wins over an evicted, missing or older session and current channel settings.
            if (Integer.valueOf(4).equals(activeRoot.questionnaireVersion()) && questionnaireMedia) {
                if(session!=null && session.selectedBusiness() && !java.util.Objects.equals(session.selection().submittedTicketId(),active.get().getTicketId())) {
                    webhookDeliveryGuardService.release(claim);
                    return ResponseEntity.status(503).body(Map.of("ok",false,"error","questionnaire-ticket-not-ready","retryable",true));
                }
                return acceptPublishedMedia(claim,channel,userId,active.get().getTicketId(),session,message,attachments,text,clientProfile,providerMessageId);
            }
            if (text.isBlank() && !hasAttachments) return rejectUnresolvedAttachment(claim, channel, userId);
            if(session!=null && session.selectedBusiness()
                    && !java.util.Objects.equals(session.selection().submittedTicketId(),active.get().getTicketId())) {
                webhookDeliveryGuardService.release(claim);
                return ResponseEntity.status(503).body(Map.of("ok",false,"error","questionnaire-ticket-not-ready","retryable",true));
            }
            if (session != null && !session.selectedBusiness()) {
                deleteSession(session);
            }
            String ticketId = active.get().getTicketId();
            String clientText = !text.isBlank() ? text : "[вложение от клиента]";
            String messageType = hasAttachments ? MaxInboundPayloadSupport.normalizeAttachmentType(attachments.get(0).type()) : "text";
            StoredIncomingAttachment storedAttachment = hasAttachments
                    ? storeIncomingAttachment(channel, attachments.get(0))
                    : null;
            String attachmentRef = storedAttachment != null ? storedAttachment.storageKey() : null;
            String attachmentName = storedAttachment != null ? storedAttachment.originalName() : null;
            ticketService.recordActiveClientMessage(new ActiveInboundClientMessageCommand(
                userId,
                clientProfile.identity(),
                clientProfile.username(),
                clientProfile.clientName(),
                channel,
                ticketId,
                clientText,
                messageType,
                attachmentRef,
                attachmentName,
                providerMessageId,
                MaxDeliveryIdentitySupport.resolveReplyToProviderMessageId(message),
                inboundPayload.forwardedFrom(),
                OffsetDateTime.now()
            ));
            if(!Integer.valueOf(4).equals(activeRoot.questionnaireVersion())
                    && (session==null || !session.selectedBusiness()))
                notifyOperatorsAboutActiveMessage(channel, ticketId, clientProfile, clientText, messageType, attachmentRef, attachments.size());
            return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "ticket_id", ticketId)));
        }

        if(session!=null && session.selectedBusiness() && session.selection().submittedTicketId()!=null) {
            boolean closed=ticketService.findByTicketId(session.selection().submittedTicketId())
                .map(ticket->"closed".equalsIgnoreCase(ticket.status())).orElse(false);
            if(closed) {
                messagingService.sendToUser(channel,userId,"Обращение закрыто. Для нового выбора отправьте /start.");
                return completeDelivery(claim,ResponseEntity.ok(Map.of("ok",true,"questionnaire_finished",true)));
            }
            webhookDeliveryGuardService.release(claim);
            return ResponseEntity.status(503).body(Map.of("ok",false,"error","questionnaire-ticket-not-ready","retryable",true));
        }
        if (text.isBlank() && !hasAttachments) return rejectUnresolvedAttachment(claim, channel, userId);
        if (session == null) {
            ResponseEntity<Map<String, Object>> feedbackResponse = tryHandleFeedback(channel, userId, text);
            if (feedbackResponse != null) {
                return completeDelivery(claim, feedbackResponse);
            }
            session = startSession(userId, chatId, clientProfile.username(), clientProfile.clientName(), channel, deliveryKey);
            if (shouldCaptureBootstrapProblemText(text) && !unsupportedQuestionnaireMedia(session, questionnaireMedia)) {
                session.captureBootstrapClientText(text);
            }
            saveSession(session);
            if (unsupportedQuestionnaireMedia(session, questionnaireMedia)) return rejectQuestionnaireMedia(claim, channel, session);
            promptCurrentQuestion(channel, session);
            return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "session_started", true)));
        }

        session.markClientResponseReceived();
        saveSession(session);

        if (session.awaitingReuseDecision()) {
            if (!session.consumeReuseDecision(text)) {
                messagingService.sendToUser(channel, userId,
                        "Ответьте 'да', чтобы использовать прошлые значения, или 'нет', чтобы заполнить заново.");
                return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "awaiting_reuse_decision", true)));
            }
            if (session.isComplete()) {
                TicketService.TicketCreationResult created = finalizeConversation(channel, session, deliveryKey);
                return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "ticket_id", created.ticketId())));
            }
            saveSession(session);
            promptCurrentQuestion(channel, session);
            return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "question_prompted", true)));
        }

        if (MaxQuestionInputSupport.BACK_BUTTON.equalsIgnoreCase(Optional.ofNullable(text).orElse("").trim())) {
            if (session.stepBack()) {
                session.acceptEvent(deliveryKey);
                saveSession(session);
                promptCurrentQuestion(channel, session);
                return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "stepped_back", true)));
            }
            promptCurrentQuestion(channel, session);
            return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "already_at_first_question", true)));
        }

        QuestionFlowItemDto current = session.currentQuestion();
        String resolvedAnswer = text;
        if (MaxQuestionInputSupport.isOptionalFreeQuestion(current) && MaxQuestionInputSupport.SKIP_BUTTON.equalsIgnoreCase(String.valueOf(text).trim())) {
            resolvedAnswer = "";
        } else if (MaxQuestionInputSupport.isChoiceQuestion(current)) {
            List<String> options = resolveQuestionOptions(current, session);
            if (options.isEmpty()) {
                messagingService.sendToUser(channel, userId,
                        "Сейчас нет доступных вариантов для выбора. Обратитесь к администратору.");
                return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "missing_options", true)));
            }
            resolvedAnswer = MaxQuestionInputSupport.resolveChoiceAnswer(resolvedAnswer, options);
            if (!options.contains(resolvedAnswer)) {
                messagingService.sendToUser(channel, userId,
                        "Введите один из вариантов: " + String.join(", ", options));
                return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "invalid_option", true)));
            }
        }

        if (resolvedAnswer.isBlank() && !MaxQuestionInputSupport.isOptionalFreeQuestion(current)) {
            promptCurrentQuestion(channel, session);
            return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "blank_answer", true)));
        }

        session.recordAnswer(resolvedAnswer);
        session.acceptEvent(deliveryKey);
        if (session.isComplete()) {
            TicketService.TicketCreationResult created = finalizeConversation(channel, session, deliveryKey);
            return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "ticket_id", created.ticketId())));
        }

        saveSession(session);
        promptCurrentQuestion(channel, session);
        return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "question_prompted", true)));
        } catch (PanelRuntimeConfigClient.ScopedRuntimeConfigUnavailableException ex) {
            try {
                return acknowledgeQuestionnaireRestart(claim, getChannel(), userId, ex);
            } catch (RuntimeException warningFailure) {
                // A failure inside this catch is not handled by the sibling RuntimeException catch.
                webhookDeliveryGuardService.release(claim);
                throw warningFailure;
            }
        } catch (RuntimeException ex) {
            webhookDeliveryGuardService.release(claim);
            throw ex;
        }

        }
    }

    private ResponseEntity<Map<String, Object>> acknowledgeQuestionnaireRestart(BotWebhookDeliveryGuardService.DeliveryClaim claim,
                                                                              Channel channel, Long userId,
                                                                              PanelRuntimeConfigClient.ScopedRuntimeConfigUnavailableException failure) {
        boolean delivered;
        try {
            delivered = messagingService.sendToUser(channel, userId,
                    failure.userMessage("Настройки опроса изменились или недоступны. Отправьте /start для нового выбора."));
        } catch (RuntimeException deliveryFailure) {
            // Provider errors must not be mistaken for another runtime-config failure by the outer catch.
            throw new IllegalStateException("MAX questionnaire restart warning delivery failed", deliveryFailure);
        }
        if (!delivered) throw new IllegalStateException("MAX questionnaire restart warning delivery was not confirmed");
        return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "restart_questionnaire", true)));
    }

    private boolean unsupportedQuestionnaireMedia(MaxConversationSession session, boolean hasAttachments) {
        return hasAttachments && session != null && session.selection() != null && session.selection().catalog().version() == 4;
    }
    private ResponseEntity<Map<String,Object>> acceptQuestionnaireMedia(BotWebhookDeliveryGuardService.DeliveryClaim claim,
            Channel channel,MaxConversationSession session,JsonNode message,List<MaxInboundPayloadSupport.IncomingAttachment> attachments,
            String text,String identity,Long providerId,String eventKey) {
        if(!session.selectedBusiness() || session.isComplete() || session.selection().submittedTicketId()!=null
                || session.selection().submissionEventKey()!=null || session.currentQuestion()==null || session.awaitingReuseDecision() || MaxQuestionInputSupport.isChoiceQuestion(session.currentQuestion()))
            return rejectQuestionnaireMedia(claim,channel,session);
        final MaxQuestionnaireMedia.Batch batch;
        try {batch=MaxQuestionnaireMedia.describeBatch(message,attachments);}
        catch(IllegalArgumentException invalid){return rejectInitialQuestionnaireMedia(claim,channel,session);}
        var items=batch.items();
        if(providerId==null || providerId<=0 || session.history().stream().filter(h->h.attachmentPath()!=null).count()+items.size()>10)
            return rejectInitialQuestionnaireMedia(claim,channel,session);
        if(ticketService.findActiveTicketForUser(session.userId(),identity,channel.getId()).isPresent())
            return rejectQuestionnaireMedia(claim,channel,session);
        if(!(batch.sourceLink()==null?runtimeConfigService.confirmMaxQuestionnaireMedia(channel,session.selection().catalog(),session.selection().selected())
            :runtimeConfigService.confirmMaxLinkedQuestionnaireMedia(channel,session.selection().catalog(),session.selection().selected())))
            throw new PanelRuntimeConfigClient.ScopedRuntimeConfigUnavailableException("MAX media writer is not ready");
        String answer=text.isBlank()?"[вложение от клиента]":text;
        var history=new java.util.ArrayList<MaxConversationSession.HistoryEvent>();
        var owner=new MaxQuestionnaireMediaWriter.Owner(channel.getId(),session.scope().businessId(),session.userId(),session.scope().catalogSha256(),providerId);
        var time=OffsetDateTime.now();
        try {
            for(var item:items) {
                var stored=questionnaireMediaWriter.store(owner,item.slot(),item.type(),item.url(),item.name());
                history.add(new MaxConversationSession.HistoryEvent(session.userId(),answer,item.type(),stored.storageKey(),stored.name(),providerId.toString(),time,batch.sourceLink()));
            }
        }catch(AttachmentService.MediaSizeException rejected){return rejectInitialQuestionnaireMedia(claim,channel,session);}
        catch(java.io.IOException failure){throw new com.example.supportbot.service.InboundMediaException("max",failure);}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IllegalStateException("MAX questionnaire media interrupted");}
        session.recordMediaAnswer(answer,history);session.acceptEvent(eventKey);saveSession(session);
        if(session.isComplete()) {
            var created=finalizeConversation(channel,session,eventKey);
            return completeDelivery(claim,ResponseEntity.ok(Map.of("ok",true,"ticket_id",created.ticketId())));
        }
        promptCurrentQuestion(channel,session);
        return completeDelivery(claim,ResponseEntity.ok(Map.of("ok",true,"question_prompted",true)));
    }

    private ResponseEntity<Map<String,Object>> acceptPublishedMedia(BotWebhookDeliveryGuardService.DeliveryClaim claim,
            Channel channel,Long userId,String ticketId,MaxConversationSession session,JsonNode message,
            List<MaxInboundPayloadSupport.IncomingAttachment> attachments,String text,MaxInboundPayloadSupport.ClientProfile profile,Long providerId) {
        final MaxQuestionnaireMedia.Batch batch;
        try{batch=MaxQuestionnaireMedia.describeBatch(message,attachments);}
        catch(IllegalArgumentException invalid){return rejectQuestionnaireMedia(claim,channel,userId,null);}
        var items=batch.items();
        if(providerId==null || providerId<=0)return rejectQuestionnaireMedia(claim,channel,userId,null);
        var proof=batch.sourceLink()==null?runtimeConfigService.selectedMaxMediaAdmission(channel,userId,ticketId):runtimeConfigService.selectedMaxLinkedMediaAdmission(channel,userId,ticketId);
        if(proof==null || proof.version()!=(batch.sourceLink()==null?3:4) || proof.channelId()!=channel.getId() || proof.userId()!=userId || !ticketId.equals(proof.ticketId())
                || items.size()>proof.remainingFiles() || proof.remainingFiles()>10 || proof.remainingFiles()<1)
            return rejectQuestionnaireMedia(claim,channel,userId,null);
        if(session!=null && session.selectedBusiness()) {
            var scope=session.scope();
            if(!java.util.Objects.equals(scope.businessId(),proof.businessId()) || !scope.scopeKind().equals(proof.scopeKind())
                    || !scope.questionTemplateId().equals(proof.questionTemplateId()) || !scope.templateSha256().equals(proof.templateSha256())
                    || !scope.catalogSha256().equals(proof.catalogSha256()))return rejectQuestionnaireMedia(claim,channel,userId,null);
        }
        var owner=new MaxQuestionnaireMediaWriter.Owner(channel.getId(),proof.businessId(),userId,proof.catalogSha256(),providerId);
        var stored=new java.util.ArrayList<com.example.supportbot.service.InboundClientMessageEvent.MediaItem>();
        try {
            for(var item:items) {
                var file=questionnaireMediaWriter.store(owner,item.slot(),item.type(),item.url(),item.name());
                stored.add(new com.example.supportbot.service.InboundClientMessageEvent.MediaItem(file.type(),file.storageKey(),file.name()));
            }
        }catch(AttachmentService.MediaSizeException invalid){return rejectQuestionnaireMedia(claim,channel,userId,null);}
        catch(IOException failure){throw new com.example.supportbot.service.InboundMediaException("max",failure);}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IllegalStateException("MAX followup media interrupted",interrupted);}
        // This transaction commits the entire immutable batch before webhook acknowledgement.
        // Retry reads it above, without rebuilding timestamps, profile, files or the current root.
        ticketService.recordSelectedMediaBatch(new ActiveInboundClientMessageCommand(userId,profile.identity(),profile.username(),profile.clientName(),
            channel,ticketId,text.isBlank()?"[вложение от клиента]":text,"selected_media_batch.v1",null,null,providerId,null,null,OffsetDateTime.now(),batch.sourceLink()),stored);
        return completeDelivery(claim,ResponseEntity.ok(Map.of("ok",true,"ticket_id",ticketId,"media_queued",true)));
    }

    private ResponseEntity<Map<String, Object>> rejectQuestionnaireMedia(BotWebhookDeliveryGuardService.DeliveryClaim claim,
                                                                        Channel channel, MaxConversationSession session) {
        return rejectQuestionnaireMedia(claim, channel, session.userId(), session);
    }

    private ResponseEntity<Map<String, Object>> rejectQuestionnaireMedia(BotWebhookDeliveryGuardService.DeliveryClaim claim,
                                                                        Channel channel, Long userId, MaxConversationSession session) {
        return warnQuestionnaireMedia(claim,channel,userId,session,"Вложение не сохранено; подпись не принята. Отправьте поддерживаемый непустой файл напрямую, пересылкой или в ответ на сообщение; либо продолжите текстом.");
    }
    private ResponseEntity<Map<String,Object>> rejectInitialQuestionnaireMedia(BotWebhookDeliveryGuardService.DeliveryClaim claim,Channel channel,MaxConversationSession session) {
        return warnQuestionnaireMedia(claim,channel,session.userId(),session,"Вложение не сохранено; подпись не принята. Отправьте поддерживаемый непустой файл со свободным ответом или продолжите текстом.");
    }
    private ResponseEntity<Map<String,Object>> warnQuestionnaireMedia(BotWebhookDeliveryGuardService.DeliveryClaim claim,Channel channel,Long userId,MaxConversationSession session,String warning) {
        // An unsupported batch must not consume its caption or use the legacy attachment store.
        if (!messagingService.sendToUser(channel,userId,warning)) {
            throw new IllegalStateException("MAX questionnaire media warning delivery was not confirmed");
        }
        if (session != null) promptCurrentQuestion(channel, session);
        return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "questionnaire_media_unsupported", true)));
    }

    private ResponseEntity<Map<String, Object>> rejectUnresolvedAttachment(BotWebhookDeliveryGuardService.DeliveryClaim claim,
                                                                          Channel channel, Long userId) {
        if (!messagingService.sendToUser(channel, userId,
                "Вложение не сохранено: не удалось распознать файл. Отправьте его повторно или опишите проблему текстом.")) {
            throw new IllegalStateException("MAX unresolved attachment warning delivery was not confirmed");
        }
        return completeDelivery(claim, ResponseEntity.ok(Map.of("ok", true, "attachment_unresolved", true)));
    }

    private ResponseEntity<Map<String, Object>> tryHandleFeedback(Channel channel, Long userId, String text) {
        if (userId == null) {
            return null;
        }
        String normalized = MaxFeedbackInputSupport.normalizeNumericRating(text);
        if (normalized == null) {
            return null;
        }
        Optional<PendingFeedbackRequest> pendingOpt = feedbackService.findActiveRequest(userId, channel);
        if (pendingOpt.isEmpty()) {
            return null;
        }

        log.info("Processing MAX feedback rating {} from user {}", normalized, userId);
        BotSettingsDto settings = botSettingsService.loadFromChannel(channel);
        if (!MaxFeedbackInputSupport.isAllowedRating(
                normalized,
                botSettingsService.ratingAllowedValues(settings)
        )) {
            int scale = botSettingsService.ratingScale(settings, 5);
            messagingService.sendToUser(
                    channel,
                    userId,
                    MaxFeedbackInputSupport.buildInvalidRatingPrompt(scale)
            );
            return ResponseEntity.ok(Map.of("ok", true, "awaiting_valid_rating", true));
        }

        int rating = MaxFeedbackInputSupport.parseRating(normalized);
        feedbackService.storeFeedback(pendingOpt.get(), rating);
        String response = botSettingsService.ratingResponseFor(settings, rating).orElse("Спасибо за оценку!");
        messagingService.sendToUser(channel, userId, response);
        return ResponseEntity.ok(Map.of("ok", true, "feedback_saved", true, "rating", rating));
    }

    @Scheduled(fixedDelay = 60000L)
    public void expireSilentQuestionFlowSessions() {
        if (!ingressCoordinationService.tryAcquireOrRenewJob(SESSION_PLATFORM, properties.getChannelId(), EXPIRE_SESSIONS_JOB)) {
            return;
        }
        Channel channel;
        try {
            channel = getChannel();
        } catch (IllegalStateException ex) {
            log.warn("Skipping MAX silent-session cleanup because channel resolution is temporarily unavailable: {}", ex.getMessage());
            return;
        }
        if (channel == null) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        sessionStoreService.loadAll(SESSION_PLATFORM, properties.getChannelId(), MaxConversationSession.State.class).forEach(storedSession -> {
            MaxConversationSession session = restoreSession(storedSession);
            int timeoutMinutes = botSettingsService.firstResponseTimeoutMinutes(
                    session.settings(),
                    DEFAULT_FIRST_RESPONSE_TIMEOUT_MINUTES
            );
            if (!session.shouldExpireDueToMissingFirstResponse(now, timeoutMinutes)) {
                return;
            }
            if (!sessionStoreService.deleteIfUnchanged(
                    SESSION_PLATFORM,
                    properties.getChannelId(),
                    storedSession.userId(),
                    storedSession.rawPayload())) {
                return;
            }
            messagingService.sendToUser(
                    channel,
                    session.userId(),
                    botSettingsService.firstResponseTimeoutMessage(
                            session.settings(),
                            defaultFirstResponseTimeoutMessage()
                    )
            );
            log.info("Expired MAX question-flow session for user {} after {} minutes without first response",
                    storedSession.userId(),
                    timeoutMinutes);
        });
    }

    private Channel getChannel() {
        return channelService.resolveConfiguredChannel(properties.getChannelId(), properties.getToken(), "MAX", "max");
    }

    private void handleUnblockRequest(Channel channel, Long userId) {
        if (channel == null || userId == null) {
            return;
        }
        BotSettingsDto settings = botSettingsService.loadFromChannel(channel);
        int cooldownMinutes = botSettingsService.unblockRequestCooldownMinutes(settings, 60);
        Duration cooldown = cooldownMinutes > 0 ? Duration.ofMinutes(cooldownMinutes) : Duration.ZERO;
        Long channelId = channel.getId();
        BlacklistService.UnblockRequestDecision decision =
                blacklistService.requestUnblock(userId, "", channelId, cooldown);
        if (decision.created()) {
            notifyOperatorsAboutUnblockRequest(channel, decision.request());
        }
        messagingService.sendToUser(
                channel,
                userId,
                MaxUnblockMessageSupport.buildClientResponse(decision.request(), decision.created(), decision.retryAfter())
        );
    }

    private void handleBlacklistedUser(Channel channel, Long userId, BlacklistService.BlacklistStatus status) {
        if (channel == null || userId == null || status == null) {
            return;
        }
        messagingService.sendToUser(channel, userId,
                status.unblockRequested() ? BLACKLISTED_PENDING_TEXT : BLACKLISTED_TEXT);
    }

    private void notifyOperatorsAboutUnblockRequest(Channel channel,
                                                    com.example.supportbot.entity.ClientUnblockRequest request) {
        if (channel == null || request == null) {
            return;
        }
        messagingService.sendToSupportChat(channel, MaxUnblockMessageSupport.buildOperatorRequestMessage(request));
    }

    private boolean matchesFollowupRoot(TicketService.TicketWithUser root, String ticketId, Long userId, Channel channel) {
        if (root == null || !StringUtils.hasText(ticketId) || channel == null || channel.getId() == null || channel.getId() <= 0
                || userId == null || userId <= 0 || !java.util.Objects.equals(root.userId(), userId)
                || !java.util.Objects.equals(root.ticketId(), ticketId) || !java.util.Objects.equals(root.channelId(), channel.getId())
                || !Integer.valueOf(1).equals(root.followupContextVersion())) return false;
        Integer version = root.questionnaireVersion();
        if (version != null && (version < 1 || version > 4)) return false;
        return root.status() != null && java.util.Set.of("open", "pending", "in_progress", "resolved", "closed")
            .contains(root.status().trim().toLowerCase(java.util.Locale.ROOT));
    }

    private boolean isStaleActiveTicket(TicketService.TicketWithUser ticket) {
        String status = ticket.status().trim().toLowerCase(java.util.Locale.ROOT);
        return "resolved".equals(status) || "closed".equals(status);
    }

    private MaxConversationSession startSession(Long userId, Long chatId, String username, String clientName, Channel channel, String eventKey) {
        Optional<PanelRuntimeConfigClient.RuntimeConfigSnapshot> runtime;
        try { runtime=runtimeConfigService.findChannelConfig(channel); }
        catch(PanelRuntimeConfigClient.ScopedRuntimeConfigUnavailableException ex) {
            return MaxConversationSession.pending(userId,chatId,username,clientName,
                runtimeConfigService.questionnaireChoices(channel),eventKey);
        }
        QuestionnaireScope scope = QuestionnaireScope.from(runtime.orElse(null));
        BotSettingsDto settings = botSettingsService.loadFromChannel(channel, runtime);
        List<QuestionFlowItemDto> flow = scope != null
                ? GeneralQuestionnaireFlow.from(botSettingsService.questionFlow(settings))
                : MaxIncidentFlowSupport.normalize(botSettingsService.questionFlow(settings));

        MaxConversationSession session = new MaxConversationSession(userId, chatId, username, clientName, flow, settings, scope);
        if (scope == null) {
            ticketService.findLastMessage(userId)
                    .ifPresent(last -> session.enableReusePrompt(Map.of(
                            "business", Optional.ofNullable(last.getBusiness()).orElse(""),
                            "location_type", Optional.ofNullable(last.getLocationType()).orElse(""),
                            "city", Optional.ofNullable(last.getCity()).orElse(""),
                            "location_name", Optional.ofNullable(last.getLocationName()).orElse("")
                    )));
        }
        return session;
    }

    private boolean shouldCaptureBootstrapProblemText(String text) {
        String normalized = ConversationProblemTextSupport.trimToNull(text);
        return normalized != null && !normalized.startsWith("/");
    }

    private void promptCurrentQuestion(Channel channel, MaxConversationSession session) {
        if(session.awaitingBusinessSelection()) {
            boolean delivered=session.selection().catalog().version()==4
                ?maxApiClient.sendQuestionnaireChoices(session.userId(),session.selection().catalog(),session.selection().nonce(),session.selection().page())
                :maxApiClient.sendQuestionnaireChoices(session.userId(),session.selection().catalog(),session.selection().nonce());
            if(!delivered)
                throw new IllegalStateException("Questionnaire menu delivery was not confirmed");
            return;
        }
        if (session.awaitingReuseDecision()) {
            messagingService.sendToUser(channel, session.userId(), session.reusePrompt());
            return;
        }
        QuestionFlowItemDto current = session.currentQuestion();
        if (current == null) {
            return;
        }
        List<String> options = MaxQuestionInputSupport.isChoiceQuestion(current) ? resolveQuestionOptions(current, session) : List.of();
        boolean sent=messagingService.sendToUser(channel, session.userId(), MaxQuestionInputSupport.buildQuestionPromptText(current, options, session.canGoBack()));
        if(session.selectedBusiness() && !sent) throw new IllegalStateException("Questionnaire prompt delivery was not confirmed");
    }

    private TicketService.TicketCreationResult finalizeConversation(Channel channel,
                                                                      MaxConversationSession session,
                                                                      String providerEventKey) {
        if(session.selectedBusiness()) {
            if(session.selection().submissionEventKey()==null) {
                saveSession(session); // Keep the final answer even if configuration validation is unavailable.
                var current="GENERAL".equals(session.scope().scopeKind())
                    ?runtimeConfigService.selectGeneralQuestionnaire(channel,session.selection().catalog())
                    :runtimeConfigService.selectQuestionnaire(channel,session.selection().catalog(),session.scope().businessId());
                if(!com.example.supportbot.service.QuestionnaireScope.fromSelection(current).equals(session.scope()))
                    throw new IllegalStateException("Selected MAX questionnaire changed");
                if(session.history().stream().anyMatch(entry->entry.attachmentPath()!=null)
                        && !runtimeConfigService.confirmMaxQuestionnaireMedia(channel,session.selection().catalog(),session.selection().selected()))
                    throw new PanelRuntimeConfigClient.ScopedRuntimeConfigUnavailableException("MAX media writer is not ready for submission");
            }
            session.prepareSubmission(providerEventKey);
            saveSession(session);
            providerEventKey=session.selection().submissionEventKey();
        } else deleteSession(session);
        List<TicketService.TicketAttributeInput> attributes = session.ticketAttributes();
        QuestionnaireScope scope = session.scope() != null
                ? session.scope().resolveQuestionnaireBusiness(attributes)
                : null;
        var registrationNotice=session.selectedBusiness()?null:ticketService.prepareRegistrationNotice(channel,session.buildSummary(null),null);
        TicketService.TicketCreationResult created = ticketService.createConversationTicket(
                new ConversationTicketCreationCommand(
                        session.userId(),
                        session.username() != null ? session.username() : String.valueOf(session.userId()),
                        session.username(),
                        session.clientName(),
                        session.answers(),
                        attributes,
                        session.history().stream()
                                .map(event -> new ConversationHistoryEntry(
                                        event.userId(),
                                        event.text(),
                                        event.messageType(),
                                        event.attachmentPath(),
                                        event.attachmentName(),
                                        event.providerMessageId(),
                                        event.occurredAt()!=null?event.occurredAt():session.startedAt(),
                                        event.sourceLink()
                                ))
                                .toList(),
                        channel,
                        session.startedAt(),
                        providerEventKey,
                        scope != null ? scope.businessId() : null,
                        scope != null ? scope.scopeKind() : null,
                        scope != null ? scope.scopeSelectionSource() : null,
                        scope != null ? scope.questionTemplateId() : null,
                        scope != null ? scope.templateSha256() : null,
                        scope != null ? scope.catalogSha256() : null
                ).withRegistrationNotice(registrationNotice)
        );
        if(session.selectedBusiness()) {
            session.markSubmitted(created.ticketId());
            saveSession(session);
        }
        if ("duplicate".equals(created.status())) {
            log.info("Skipped duplicate MAX ticket finalization for user {} event {}",
                    session.userId(),
                    providerEventKey);
            return created;
        }
        if(registrationNotice!=null || session.selectedBusiness() && ticketService.usesParentReceiptDelivery())return created;
        Optional<String> requestNumber = ticketService.awaitClientTicketNumber(created);
        if (!ticketService.usesParentReceiptDelivery()) {
            messagingService.sendToUser(
                    channel, session.userId(),
                    requestNumber.map(number -> "Заявка создана. Номер: " + number)
                            .orElse("Заявка принята и передана оператору. Номер появится после регистрации."));
        }
        if(!session.selectedBusiness())
            messagingService.sendToSupportChat(channel, session.buildSummary(requestNumber.orElse(null)));
        return created;
    }

    private ResponseEntity<Map<String, Object>> completeDelivery(BotWebhookDeliveryGuardService.DeliveryClaim claim,
                                                                 ResponseEntity<Map<String, Object>> response) {
        webhookDeliveryGuardService.markProcessed(claim);
        return response;
    }

    private List<String> resolveQuestionOptions(QuestionFlowItemDto current,MaxConversationSession session) {
        if(session.selectedBusiness()) return com.example.supportbot.service.SelectedQuestionnaireOptions.options(session.selection().selected(),current,session.answers());
        return resolveQuestionOptions(current,session.answers());
    }
    private List<String> resolveQuestionOptions(QuestionFlowItemDto current, Map<String, String> answers) {
        if (MaxQuestionInputSupport.isSelectQuestion(current)) {
            return MaxQuestionOptionSupport.resolveSelectOptions(current);
        }
        return resolvePresetOptions(current, answers);
    }

    private List<String> resolvePresetOptions(QuestionFlowItemDto current, Map<String, String> answers) {
        if (current == null || current.getPreset() == null) {
            return List.of();
        }
        String group = current.getPreset().group();
        String field = current.getPreset().field();
        if (field == null || field.isBlank() || group == null || group.isBlank()) {
            return List.of();
        }
        List<String> options;
        if ("locations".equalsIgnoreCase(group)) {
            Map<String, Object> tree = locationTree();
            options = MaxQuestionOptionSupport.resolveLocationOptions(field, answers, tree);
            if (options.isEmpty()) {
                options = MaxQuestionOptionSupport.resolvePresetDefinitionOptions(group, field, presetDefinitions());
            }
        } else {
            options = MaxQuestionOptionSupport.resolvePresetDefinitionOptions(group, field, presetDefinitions());
        }
        return MaxQuestionOptionSupport.applyExcludedOptions(options, current.getExcludedOptions());
    }

    private Map<String, Object> locationTree() {
        ensureLocationCacheFresh();
        return cachedLocationTree;
    }

    private Map<String, Object> presetDefinitions() {
        ensureLocationCacheFresh();
        return cachedPresetDefinitions;
    }

    private void ensureLocationCacheFresh() {
        if (isLocationCacheFresh()) {
            return;
        }
        synchronized (locationCacheMonitor) {
            if (isLocationCacheFresh()) {
                return;
            }
            Map<String, Object> resolvedTree = runtimeConfigService.locationTree(getChannel());
            Map<String, Object> baseDefinitions = runtimeConfigService.basePresetDefinitions(getChannel());
            Map<String, Object> mergedDefinitions = botSettingsService.buildLocationPresets(resolvedTree, baseDefinitions);
            cachedLocationTree = resolvedTree != null ? resolvedTree : new LinkedHashMap<>();
            cachedPresetDefinitions = mergedDefinitions != null ? mergedDefinitions : new LinkedHashMap<>();
            locationCacheUpdatedAt = Instant.now();
        }
    }

    private boolean isLocationCacheFresh() {
        return cachedLocationTree != null
                && cachedPresetDefinitions != null
                && locationCacheUpdatedAt != null
                && locationCacheUpdatedAt.plus(LOCATION_CACHE_TTL).isAfter(Instant.now());
    }

    private void notifyOperatorsAboutActiveMessage(Channel channel,
                                                   String ticketId,
                                                   MaxInboundPayloadSupport.ClientProfile clientProfile,
                                                   String text,
                                                   String messageType,
                                                   String attachmentRef,
                                                   int attachmentCount) {
        if (channel == null || ticketId == null || ticketId.isBlank()) {
            return;
        }
        messagingService.sendToSupportChat(
                channel,
                MaxActiveMessageSupport.buildOperatorMessage(
                        ticketService.resolveClientTicketNumber(ticketId),
                        clientProfile.displayLabel(),
                        text,
                        messageType,
                        attachmentRef,
                        attachmentCount
                )
        );
    }

    private StoredIncomingAttachment storeIncomingAttachment(Channel channel, MaxInboundPayloadSupport.IncomingAttachment attachment) {
        if (attachment == null) {
            return null;
        }
        String fallbackRef = attachment.urlOrName();
        if (!StringUtils.hasText(attachment.url())) {
            return StringUtils.hasText(fallbackRef)
                    ? new StoredIncomingAttachment(fallbackRef, attachment.name())
                    : null;
        }
        try (MaxApiClient.DownloadedAttachment downloaded = maxApiClient.downloadAttachment(attachment.url())) {
            String originalName = MaxAttachmentMetadataSupport.firstNonBlank(attachment.name(), downloaded.filename());
            String extension = MaxAttachmentMetadataSupport.resolveAttachmentExtension(originalName, downloaded.contentType(), attachment.type());
            String channelPublicId = MaxAttachmentMetadataSupport.firstNonBlank(
                    channel != null ? channel.getPublicId() : null,
                    channel != null && channel.getId() != null ? "max-" + channel.getId() : "max"
            );
            AttachmentService.StoredAttachment stored = attachmentService.store(channelPublicId, extension, downloaded.body());
            return new StoredIncomingAttachment(stored.storageKey(), originalName);
        } catch (IOException | InterruptedException | RuntimeException ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("Unable to persist incoming MAX attachment for channel {}: {}",
                    channel != null ? channel.getId() : null,
                    ex.getMessage());
            return StringUtils.hasText(fallbackRef)
                    ? new StoredIncomingAttachment(fallbackRef, attachment.name())
                    : null;
        }
    }

    private record StoredIncomingAttachment(String storageKey, String originalName) {
    }

    private MaxConversationSession loadSession(Long userId) {
        return sessionStoreService.load(SESSION_PLATFORM, properties.getChannelId(), userId, MaxConversationSession.State.class)
                .map(this::restoreSession)
                .orElse(null);
    }

    private MaxConversationSession restoreSession(BotSessionStoreService.StoredBotSession<MaxConversationSession.State> stored) {
        if (stored == null || stored.payload() == null) {
            return null;
        }
        MaxConversationSession session = new MaxConversationSession(stored.payload());
        if(session.selection()!=null && (!java.util.Objects.equals(stored.userId(),session.userId())
                || session.selection().catalog().channelId()!=properties.getChannelId()))
            throw new IllegalStateException("Saved questionnaire owner or channel mismatch");
        if(session.scope()!=null && "BUSINESS".equals(session.scope().scopeKind()) && !session.selectedBusiness())
            throw new IllegalStateException("Saved business questionnaire has no selection snapshot");
        session.restorePersistedRawPayload(stored.rawPayload());
        return session;
    }

    private void saveSession(MaxConversationSession session) {
        if (session == null) {
            return;
        }
        String rawPayload = sessionStoreService.saveIfUnchanged(
                SESSION_PLATFORM,
                properties.getChannelId(),
                session.userId(),
                session.persistedRawPayload(),
                session.snapshot())
            .orElseThrow(() -> new SessionStateConflictException(
                    "MAX session changed concurrently for user " + session.userId()));
        session.restorePersistedRawPayload(rawPayload);
    }

    private void deleteSession(Long userId) {
        sessionStoreService.delete(SESSION_PLATFORM, properties.getChannelId(), userId);
    }

    private void deleteSession(MaxConversationSession session) {
        if (session == null) {
            return;
        }
        if (!StringUtils.hasText(session.persistedRawPayload())) {
            deleteSession(session.userId());
            return;
        }
        if (!sessionStoreService.deleteIfUnchanged(
                SESSION_PLATFORM,
                properties.getChannelId(),
                session.userId(),
                session.persistedRawPayload())) {
            throw new SessionStateConflictException(
                    "MAX session delete conflicted for user " + session.userId());
        }
        session.restorePersistedRawPayload(null);
    }
}
