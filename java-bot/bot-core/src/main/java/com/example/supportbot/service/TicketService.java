package com.example.supportbot.service;

import com.example.supportbot.entity.Channel;
import com.example.supportbot.entity.Feedback;
import com.example.supportbot.entity.PendingFeedbackRequest;
import com.example.supportbot.entity.Ticket;
import com.example.supportbot.entity.TicketActive;
import com.example.supportbot.entity.TicketId;
import com.example.supportbot.entity.TicketMessage;
import com.example.supportbot.entity.TicketSpan;
import com.example.supportbot.settings.dto.QuestionFlowItemDto;
import com.example.supportbot.repository.ChatHistoryRepository;
import com.example.supportbot.repository.FeedbackRepository;
import com.example.supportbot.repository.PendingFeedbackRequestRepository;
import com.example.supportbot.repository.TicketActiveRepository;
import com.example.supportbot.repository.TicketMessageRepository;
import com.example.supportbot.repository.TicketRepository;
import com.example.supportbot.repository.TicketSpanRepository;
import com.example.supportbot.config.BotIntegrationTransportMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class TicketService {

    private static final Logger log = LoggerFactory.getLogger(TicketService.class);
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter CLIENT_TICKET_NUMBER_DATE_FORMAT = DateTimeFormatter.BASIC_ISO_DATE;
    private static final Duration CLIENT_TICKET_NUMBER_WAIT_TIMEOUT = Duration.ofSeconds(6);
    private static final Duration CLIENT_TICKET_NUMBER_POLL_INTERVAL = Duration.ofMillis(150);
    private static final String AUTO_CLOSE_RESOLVED_BY = "auto_close";
    private static final List<String> ACTIVITY_SENDERS = Arrays.asList("client", "operator", "support", "admin", "ai_agent");
    private static final List<String> STAFF_REPLY_SENDERS = List.of("operator", "support", "admin");

    private final TicketRepository ticketRepository;
    private final TicketMessageRepository messageRepository;
    private final PendingFeedbackRequestRepository pendingFeedbackRequestRepository;
    private final TicketSpanRepository ticketSpanRepository;
    private final TicketActiveRepository ticketActiveRepository;
    private final ChatHistoryRepository chatHistoryRepository;
    private final ChatHistoryService chatHistoryService;
    private final FeedbackRepository feedbackRepository;
    private final AutoCloseFollowUpTaskSupport autoCloseFollowUpTaskSupport;
    private final UiEventOutboxService uiEventOutboxService;
    private final TicketAttributeService ticketAttributeService;
    private final InboundClientMessagePublisher inboundClientMessagePublisher;
    private final BotIntegrationTransportMode integrationTransportMode;
    private final ConversationTicketCreatedPublisher conversationTicketCreatedPublisher;
    private final PanelTicketReadClient panelTicketReadClient;
    private final PanelTicketWriteClient panelTicketWriteClient;

    public TicketService(TicketRepository ticketRepository,
                         TicketMessageRepository messageRepository,
                         PendingFeedbackRequestRepository pendingFeedbackRequestRepository,
                         TicketSpanRepository ticketSpanRepository,
                         TicketActiveRepository ticketActiveRepository,
                         ChatHistoryRepository chatHistoryRepository,
                         ChatHistoryService chatHistoryService,
                         FeedbackRepository feedbackRepository,
                         AutoCloseFollowUpTaskSupport autoCloseFollowUpTaskSupport,
                         UiEventOutboxService uiEventOutboxService,
                         TicketAttributeService ticketAttributeService,
                         InboundClientMessagePublisher inboundClientMessagePublisher,
                         BotIntegrationTransportMode integrationTransportMode,
                         ConversationTicketCreatedPublisher conversationTicketCreatedPublisher,
                         PanelTicketReadClient panelTicketReadClient,
                         PanelTicketWriteClient panelTicketWriteClient) {
        this.ticketRepository = ticketRepository;
        this.messageRepository = messageRepository;
        this.pendingFeedbackRequestRepository = pendingFeedbackRequestRepository;
        this.ticketSpanRepository = ticketSpanRepository;
        this.ticketActiveRepository = ticketActiveRepository;
        this.chatHistoryRepository = chatHistoryRepository;
        this.chatHistoryService = chatHistoryService;
        this.feedbackRepository = feedbackRepository;
        this.autoCloseFollowUpTaskSupport = autoCloseFollowUpTaskSupport;
        this.uiEventOutboxService = uiEventOutboxService;
        this.ticketAttributeService = ticketAttributeService;
        this.inboundClientMessagePublisher = inboundClientMessagePublisher;
        this.integrationTransportMode = integrationTransportMode;
        this.conversationTicketCreatedPublisher = conversationTicketCreatedPublisher;
        this.panelTicketReadClient = panelTicketReadClient;
        this.panelTicketWriteClient = panelTicketWriteClient;
    }

    @Transactional
    public void recordActiveClientMessage(ActiveInboundClientMessageCommand command) {
        if (command == null || !StringUtils.hasText(command.ticketId())) {
            return;
        }
        if(command.sourceLink()!=null)throw new IllegalStateException("Source links require the selected media batch writer");
        if (integrationTransportMode.isRabbitMqMode()) {
            inboundClientMessagePublisher.publish(command);
            return;
        }

        chatHistoryService.storeUserMessage(
            command.userId(),
            command.providerMessageId(),
            command.text(),
            command.channel(),
            command.ticketId(),
            command.messageType(),
            command.attachmentPath(),
            command.attachmentName(),
            command.replyToProviderMessageId(),
            command.forwardedFrom()
        );
        updateClientProfile(command.ticketId(), command.username(), command.clientName());
        registerActivity(command.ticketId(), command.userIdentity());
    }

    @Transactional(readOnly=true)
    public Optional<String> findRecordedMaxMediaTicket(Channel channel,long userId,long providerId) {
        if(!integrationTransportMode.isRabbitMqMode())return Optional.empty();
        if(channel==null || channel.getId()==null || channel.getId()<=0 || !channel.isActive()
                || !"max".equals(channel.getPlatform()) || userId<=0 || providerId<=0)
            throw new IllegalStateException("Invalid MAX media replay owner");
        return inboundClientMessagePublisher.findRecordedMaxMediaTicket(channel.getId(),userId,providerId);
    }

    @Transactional
    public void recordSelectedMediaBatch(ActiveInboundClientMessageCommand command,java.util.List<InboundClientMessageEvent.MediaItem> items) {
        if(!integrationTransportMode.isRabbitMqMode()) throw new IllegalStateException("Selected media batches require the canonical Rabbit writer");
        inboundClientMessagePublisher.publishSelectedMediaBatch(command,items);
    }

    @Transactional
    public TicketCreationResult createTicket(long userId,
                                             String username,
                                             Map<String, String> answers,
                                             Channel channel) {
        return createTicket(userId, username, null, answers, List.of(), channel);
    }

    @Transactional
    public TicketCreationResult createTicket(long userId,
                                             String username,
                                             String clientName,
                                             Map<String, String> answers,
                                             Channel channel) {
        return createTicket(userId, username, clientName, answers, List.of(), channel);
    }

    @Transactional
    public TicketCreationResult createTicket(long userId,
                                             String username,
                                             String clientName,
                                             Map<String, String> answers,
                                             List<TicketAttributeInput> attributes,
                                             Channel channel) {
        ensureLocalTicketStorageAllowed("create ticket");
        return createTicketDirect(userId, username, clientName, answers, attributes, channel);
    }

    @Transactional
    public TicketCreationResult createConversationTicket(ConversationTicketCreationCommand command) {
        if (command == null || command.channel() == null) {
            throw new IllegalArgumentException("Conversation ticket creation requires a channel.");
        }
        if (integrationTransportMode.isRabbitMqMode()) {
            String ticketId = InboundProviderIdentity.deterministicId("ticket", command);
            if (ticketId == null) {
                ticketId = UUID.randomUUID().toString();
            }
            List<TicketAttributeInput> attributes = command.attributes() != null ? command.attributes() : List.of();
            Map<String, String> answers = command.answers() != null ? command.answers() : Map.of();
            String business = resolvePromotedValue(attributes, answers, "business");
            String locationType = resolvePromotedValue(attributes, answers, "location_type");
            String city = resolvePromotedValue(attributes, answers, "city");
            String locationName = resolvePromotedValue(attributes, answers, "location_name");
            String problem = resolvePromotedValue(attributes, answers, "problem");
            long enqueueStarted=System.nanoTime();
            boolean queued = conversationTicketCreatedPublisher.publish(
                command,
                ticketId,
                business,
                locationType,
                city,
                locationName,
                problem
            );
            log.info("bot_stage stage=registration_outbox platform={} queued={} elapsed_ms={}",command.channel().getPlatform(),queued,(System.nanoTime()-enqueueStarted)/1_000_000);
            return new TicketCreationResult(ticketId, null, queued ? "queued" : "duplicate");
        }
        if (command.historyEntries()!=null && command.historyEntries().stream().anyMatch(entry -> entry!=null && entry.sourceLink()!=null))
            throw new IllegalStateException("Source links require the canonical Rabbit questionnaire writer");
        if (command.businessId() != null || command.scopeKind() != null
            || command.scopeSelectionSource() != null || command.questionTemplateId() != null
            || command.templateSha256() != null || command.catalogSha256() != null) {
            throw new IllegalStateException("Direct ticket storage cannot persist a canonical ticket scope");
        }
        TicketCreationResult created = createTicketDirect(
            command.userId(),
            command.username(),
            command.clientName(),
            command.answers(),
            command.attributes(),
            command.channel()
        );
        storeConversationHistory(created.ticketId(), command.channel(), command.historyEntries());
        registerActivity(created.ticketId(), command.userIdentity());
        return created;
    }

    private TicketCreationResult createTicketDirect(long userId,
                                                    String username,
                                                    String clientName,
                                                    Map<String, String> answers,
                                                    List<TicketAttributeInput> attributes,
                                                    Channel channel) {
        OffsetDateTime now = OffsetDateTime.now();
        String ticketId = UUID.randomUUID().toString();
        String normalizedUsername = normalizeUsername(username, userId);
        String normalizedClientName = normalizeClientName(clientName);
        String business = resolvePromotedValue(attributes, answers, "business");
        String locationType = resolvePromotedValue(attributes, answers, "location_type");
        String city = resolvePromotedValue(attributes, answers, "city");
        String locationName = resolvePromotedValue(attributes, answers, "location_name");
        String problem = resolvePromotedValue(attributes, answers, "problem");

        TicketMessage message = new TicketMessage();
        message.setId(now.toInstant().toEpochMilli());
        message.setUserId(userId);
        message.setBusiness(business);
        message.setLocationType(locationType);
        message.setCity(city);
        message.setLocationName(locationName);
        message.setProblem(problem);
        message.setCreatedAt(now);
        message.setCreatedDate(now.toLocalDate());
        message.setCreatedTime(TIME_FORMATTER.format(now));
        message.setUsername(normalizedUsername);
        message.setClientName(normalizedClientName);
        message.setTicketId(ticketId);
        message.setChannel(channel);
        messageRepository.save(message);

        Ticket ticket = new Ticket();
        ticket.setId(new TicketId(userId, ticketId));
        ticket.setGroupMessageId(message.getId());
        ticket.setStatus("open");
        ticket.setChannel(channel);
        ticket.setReopenCount(0);
        ticket.setClosedCount(0);
        ticket.setWorkTimeTotalSec(0L);
        ticket.setLastReopenAt(now);
        ticketRepository.save(ticket);

        TicketSpan span = new TicketSpan();
        span.setTicketId(ticketId);
        span.setSpanNumber(1);
        span.setStartedAt(now);
        ticketSpanRepository.save(span);

        TicketActive active = new TicketActive();
        active.setTicketId(ticketId);
        active.setUser(normalizedUsername != null ? normalizedUsername : Long.toString(userId));
        active.setLastSeen(now);
        ticketActiveRepository.save(active);
        ticketAttributeService.replaceAttributes(ticketId, attributes);
        uiEventOutboxService.publishTicketCreated(ticketId, channel, message.getProblem());

        return new TicketCreationResult(ticketId, message.getId(), "open");
    }

    private void storeConversationHistory(String ticketId,
                                          Channel channel,
                                          List<ConversationHistoryEntry> historyEntries) {
        if (!StringUtils.hasText(ticketId) || historyEntries == null || historyEntries.isEmpty()) {
            return;
        }
        for (ConversationHistoryEntry entry : historyEntries) {
            if (entry == null) {
                continue;
            }
            chatHistoryService.storeEntry(
                entry.userId(),
                parseProviderMessageId(entry.providerMessageId()),
                channel,
                ticketId,
                entry.text(),
                entry.messageType(),
                entry.attachmentPath(),
                entry.attachmentName(),
                null,
                null
            );
        }
    }

    private Long parseProviderMessageId(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    @Transactional(readOnly = true)
    public Optional<TicketMessage> findLastMessage(long userId) {
        if (usePanelReadBoundary("load last ticket context")) {
            return panelTicketReadClient.findLastTicketContext(userId);
        }
        return messageRepository.findTopByUserIdOrderByCreatedAtDesc(userId);
    }

    @Transactional(readOnly = true)
    public List<TicketSummary> findRecentTicketsForUser(long userId, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        if (usePanelReadBoundary("load recent tickets")) {
            return panelTicketReadClient.findRecentTickets(userId, limit);
        }
        List<TicketMessage> messages = messageRepository.findTop10ByUserIdOrderByCreatedAtDesc(userId);
        if (messages.isEmpty()) {
            return List.of();
        }
        if (messages.size() > limit) {
            messages = messages.subList(0, limit);
        }
        List<String> ticketIds = messages.stream()
                .map(TicketMessage::getTicketId)
                .filter(id -> id != null && !id.isBlank())
                .toList();
        Map<String, Feedback> latestFeedback = feedbackRepository.findByTicketIdIn(ticketIds).stream()
                .filter(feedback -> feedback.getTicketId() != null)
                .collect(Collectors.toMap(
                        Feedback::getTicketId,
                        Function.identity(),
                        (left, right) -> pickLatestFeedback(left, right)));
        return messages.stream()
                .map(message -> new TicketSummary(
                        message.getTicketId(),
                        resolveClientTicketNumber(message),
                        message.getProblem(),
                        message.getBusiness(),
                        message.getLocationType(),
                        message.getCity(),
                        message.getLocationName(),
                        Optional.ofNullable(latestFeedback.get(message.getTicketId()))
                                .map(Feedback::getRating)
                                .orElse(null),
                        message.getCreatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public String resolveClientTicketNumber(String ticketId) {
        if (!StringUtils.hasText(ticketId)) {
            return null;
        }
        if (usePanelReadBoundary("resolve client ticket number")) {
            return panelTicketReadClient.resolveRequestNumber(ticketId)
                    .map(String::trim)
                    .filter(StringUtils::hasText)
                    .filter(number -> !ticketId.equals(number))
                    .orElse(null);
        }
        return messageRepository.findByTicketId(ticketId)
                .map(this::resolveClientTicketNumber)
                .orElse(ticketId);
    }

    @Transactional(readOnly = true)
    public String resolveClientTicketNumber(TicketCreationResult ticket) {
        if (ticket == null) {
            return null;
        }
        return resolveClientTicketNumber(ticket.ticketId());
    }

    public Optional<String> awaitClientTicketNumber(TicketCreationResult ticket) {
        return awaitClientTicketNumber(ticket, CLIENT_TICKET_NUMBER_WAIT_TIMEOUT);
    }

    public boolean usesParentReceiptDelivery() { return integrationTransportMode.isRabbitMqMode(); }

    private RegistrationNoticeClient registrationNotices;
    @org.springframework.beans.factory.annotation.Autowired
    public void setRegistrationNotices(RegistrationNoticeClient client){this.registrationNotices=client;}
    /** Called before the registration transaction. Old parents retain their existing contract. */
    public RegistrationNotice prepareRegistrationNotice(Channel channel,String summary,String legacyVkPrompt) {
        return prepareRegistrationNotice(channel,summary,legacyVkPrompt,null);
    }
    public RegistrationNotice prepareRegistrationNotice(Channel channel,String summary,String legacyVkPrompt,Long legacyVkRecipient) {
        if(!usesParentReceiptDelivery()||registrationNotices==null||channel==null||channel.getId()==null
                ||!registrationNotices.supports(channel.getId()))return null;
        if(channel.getToken()==null||channel.getToken().isBlank())return null;
        try {
            String digest=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(channel.getToken().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            return new RegistrationNotice(summary,legacyVkPrompt,channel.getSupportChatId(),digest,java.time.OffsetDateTime.now(),legacyVkRecipient);
        }catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }


    Optional<String> awaitClientTicketNumber(TicketCreationResult ticket, Duration timeout) {
        if (ticket == null || !StringUtils.hasText(ticket.ticketId())) {
            return Optional.empty();
        }
        if (!integrationTransportMode.isRabbitMqMode()) {
            return Optional.ofNullable(resolveClientTicketNumber(ticket));
        }
        if (!panelTicketReadClient.isEnabled()) {
            log.warn("Canonical request number cannot be resolved for ticket {} because panel read API is unavailable", ticket.ticketId());
            return Optional.empty();
        }

        Duration safeTimeout = timeout == null ? CLIENT_TICKET_NUMBER_WAIT_TIMEOUT : timeout;
        if (safeTimeout.isNegative()) {
            safeTimeout = Duration.ZERO;
        }
        if (safeTimeout.compareTo(Duration.ofSeconds(10)) > 0) {
            safeTimeout = Duration.ofSeconds(10);
        }
        long deadline = System.nanoTime() + safeTimeout.toNanos();
        do {
            Optional<String> resolved = panelTicketReadClient.resolveRequestNumber(ticket.ticketId())
                    .map(String::trim)
                    .filter(StringUtils::hasText)
                    .filter(number -> !ticket.ticketId().equals(number));
            if (resolved.isPresent()) {
                return resolved;
            }
            long remainingNanos = deadline - System.nanoTime();
            if (remainingNanos <= 0L) {
                break;
            }
            long sleepMillis = Math.min(
                    CLIENT_TICKET_NUMBER_POLL_INTERVAL.toMillis(),
                    Math.max(1L, Duration.ofNanos(remainingNanos).toMillis())
            );
            try {
                Thread.sleep(sleepMillis);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            }
        } while (true);

        log.warn("Canonical request number was not available for ticket {} within {} ms; technical ticket id will not be shown to client",
                ticket.ticketId(), safeTimeout.toMillis());
        return Optional.empty();
    }

    @Transactional(readOnly = true)
    public Optional<TicketActive> findActiveTicketForUser(Long userId, String username) {
        return findActiveTicketForUser(userId, username, null);
    }

    @Transactional(readOnly = true)
    public Optional<TicketActive> findActiveTicketForUser(Long userId, String username, Long channelId) {
        if (usePanelReadBoundary("load active ticket")) {
            return panelTicketReadClient.findActiveTicket(userId, username, channelId);
        }
        List<String> identities = new ArrayList<>();
        if (userId != null && userId > 0) {
            identities.add(userId.toString());
        }
        if (username != null && !username.isBlank()) {
            identities.add(username);
        }
        if (identities.isEmpty()) {
            return Optional.empty();
        }
        List<TicketActive> active = channelId != null
                ? ticketActiveRepository.findByUserInOrderByLastSeenDescAndChannelId(identities, channelId)
                : ticketActiveRepository.findByUserInOrderByLastSeenDesc(identities);
        return active.isEmpty() ? Optional.empty() : Optional.of(active.get(0));
    }

    @Transactional(readOnly = true)
    public Optional<TicketWithUser> findByTicketId(String ticketId) {
        if (usePanelReadBoundary("load ticket by id")) {
            return panelTicketReadClient.findTicket(ticketId);
        }
        return ticketRepository.findByIdTicketId(ticketId)
                .map(ticket -> new TicketWithUser(ticket.getUserId(), ticket.getTicketId(), ticket.getStatus()));
    }

    @Transactional
    public boolean reopenTicket(String ticketId) {
        return reopenTicket(ticketId, null);
    }

    @Transactional
    public boolean reopenTicket(String ticketId, String operatorIdentity) {
        if (usePanelWriteBoundary("reopen ticket")) {
            return panelTicketWriteClient.reopenTicket(ticketId, operatorIdentity);
        }
        Optional<Ticket> ticketOpt = ticketRepository.findByIdTicketId(ticketId);
        if (ticketOpt.isEmpty()) {
            return false;
        }
        Ticket ticket = ticketOpt.get();
        OffsetDateTime now = OffsetDateTime.now();
        ticket.setStatus("open");
        ticket.setReopenCount(Optional.ofNullable(ticket.getReopenCount()).orElse(0) + 1);
        ticket.setLastReopenAt(now);
        ticketRepository.save(ticket);

        int nextSpan = ticketSpanRepository.findTopByTicketIdOrderBySpanNumberDesc(ticketId)
                .map(span -> span.getSpanNumber() + 1)
                .orElse(1);
        TicketSpan span = new TicketSpan();
        span.setTicketId(ticketId);
        span.setSpanNumber(nextSpan);
        span.setStartedAt(now);
        ticketSpanRepository.save(span);

        TicketActive active = new TicketActive();
        active.setTicketId(ticketId);
        active.setUser(ticket.getUserId() != null ? ticket.getUserId().toString() : "");
        active.setLastSeen(now);
        ticketActiveRepository.save(active);

        chatHistoryService.storeSystemEvent(ticket.getUserId(), ticketId, ticket.getChannel(),
                "Заявка переоткрыта оператором.");
        uiEventOutboxService.publishTicketReopened(ticketId, ticket.getChannel(), "Заявка переоткрыта оператором.");

        return true;
    }

    @Transactional
    public boolean closeTicket(String ticketId, String resolvedBy, String source) {
        ensureLocalTicketStorageAllowed("close ticket");
        Optional<Ticket> ticketOpt = ticketRepository.findByIdTicketId(ticketId);
        if (ticketOpt.isEmpty()) {
            return false;
        }

        Ticket ticket = ticketOpt.get();
        OffsetDateTime now = OffsetDateTime.now();
        ticket.setStatus("closed");
        ticket.setResolvedAt(now);
        ticket.setResolvedBy(resolvedBy);
        ticket.setClosedCount(Optional.ofNullable(ticket.getClosedCount()).orElse(0) + 1);
        Long totalWork = Optional.ofNullable(ticket.getWorkTimeTotalSec()).orElse(0L);
        long spanSeconds = closeOpenSpan(ticketId, now);
        ticket.setWorkTimeTotalSec(totalWork + spanSeconds);
        ticketRepository.save(ticket);

        ticketActiveRepository.findById(ticketId).ifPresent(ticketActiveRepository::delete);

        chatHistoryService.storeSystemEvent(
                ticket.getUserId(),
                ticketId,
                ticket.getChannel(),
                resolveCloseEventText(source)
        );
        uiEventOutboxService.publishTicketClosed(
                ticketId,
                ticket.getChannel(),
                resolveCloseEventText(source),
                "inactivity".equalsIgnoreCase(source)
        );

        pendingFeedbackRequestRepository.findFirstByTicketIdOrderByCreatedAtDesc(ticketId)
                .ifPresentOrElse(request -> {
                    request.setExpiresAt(now.plusDays(1));
                    if (source != null && !source.isBlank()) {
                        request.setSource(source);
                    }
                    pendingFeedbackRequestRepository.save(request);
                }, () -> createPendingFeedback(ticket, source, now));
        return true;
    }

    @Transactional
    public int closeInactiveTickets(Duration inactivityLimit) {
        ensureLocalTicketStorageAllowed("auto-close inactive tickets");
        AutoCloseRunResult result = closeInactiveTickets(ticket ->
                AutoClosePolicy.enabled(inactivityLimit, "legacy:auto_close_duration_api", null, toHours(inactivityLimit)));
        return result.closedTickets();
    }

    @Transactional
    public AutoCloseRunResult closeInactiveTickets(Function<Ticket, AutoClosePolicy> policyResolver) {
        ensureLocalTicketStorageAllowed("scan inactive tickets");
        OffsetDateTime now = OffsetDateTime.now();
        List<TicketActive> activeTickets = ticketActiveRepository.findAll();
        int checked = 0;
        int closed = 0;

        for (TicketActive active : activeTickets) {
            checked++;
            if (active == null || !StringUtils.hasText(active.getTicketId())) {
                log.debug("Skipping auto-close candidate because there is no active ticket id in ticket_active");
                continue;
            }

            Optional<Ticket> ticketOpt = ticketRepository.findByIdTicketId(active.getTicketId());
            if (ticketOpt.isEmpty()) {
                log.debug("Skipping auto-close for ticket {} because active state has no matching ticket",
                        active.getTicketId());
                ticketActiveRepository.delete(active);
                continue;
            }

            Ticket ticket = ticketOpt.get();
            AutoClosePolicy policy = policyResolver != null ? policyResolver.apply(ticket) : null;
            if (policy == null || !policy.enabled() || policy.inactivityLimit() == null
                    || policy.inactivityLimit().isZero() || policy.inactivityLimit().isNegative()) {
                log.debug("Skipping auto-close for ticket {} because config is disabled (source={}, templateId={}, hours={})",
                        active.getTicketId(),
                        policy != null ? policy.source() : "unknown",
                        policy != null ? policy.templateId() : null,
                        policy != null ? policy.hours() : null);
                continue;
            }

            if (isResolvedStatus(ticket.getStatus())) {
                log.debug("Skipping auto-close for ticket {} because it is already {}",
                        active.getTicketId(), ticket.getStatus());
                ticketActiveRepository.delete(active);
                continue;
            }

            OffsetDateTime threshold = now.minus(policy.inactivityLimit());
            OffsetDateTime lastActivity = resolveLastActivityAt(active, ticket);
            if (lastActivity == null) {
                log.debug("Skipping auto-close for ticket {} because last activity is unknown (threshold={}, source={}, templateId={})",
                        active.getTicketId(), threshold, policy.source(), policy.templateId());
                continue;
            }
            if (!lastActivity.isBefore(threshold)) {
                log.debug("Skipping auto-close for ticket {} because lastActivity {} is newer than threshold {} (source={}, templateId={})",
                        active.getTicketId(), lastActivity, threshold, policy.source(), policy.templateId());
                continue;
            }

            if (closeTicket(active.getTicketId(), AUTO_CLOSE_RESOLVED_BY, "inactivity")) {
                autoCloseFollowUpTaskSupport.createTaskForAutoClosedDialog(active.getTicketId());
                log.info("Auto-closed ticket {} using source={}, templateId={}, hours={}, threshold={}",
                        active.getTicketId(), policy.source(), policy.templateId(), policy.hours(), threshold);
                closed++;
            }
        }

        return new AutoCloseRunResult(checked, closed);
    }

    public void registerActivity(String ticketId, String username) {
        if (usePanelWriteBoundary("register ticket activity")) {
            panelTicketWriteClient.registerActivity(ticketId, username);
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        TicketActive active = ticketActiveRepository.findById(ticketId).orElseGet(() -> {
            TicketActive placeholder = new TicketActive();
            placeholder.setTicketId(ticketId);
            return placeholder;
        });
        active.setLastSeen(now);
        if (active.getUser() == null || active.getUser().isBlank()) {
            active.setUser(username);
        }
        ticketActiveRepository.save(active);
    }

    @Transactional
    public void updateClientProfile(String ticketId, String username, String clientName) {
        ensureLocalTicketStorageAllowed("update client profile");
        if (!StringUtils.hasText(ticketId)) {
            return;
        }
        String normalizedUsername = normalizeUsername(username, null);
        String normalizedClientName = normalizeClientName(clientName);

        messageRepository.findByTicketId(ticketId).ifPresent(message -> {
            boolean changed = false;
            if (StringUtils.hasText(normalizedUsername)
                    && !normalizedUsername.equals(message.getUsername())) {
                message.setUsername(normalizedUsername);
                changed = true;
            }
            if (StringUtils.hasText(normalizedClientName)
                    && !normalizedClientName.equals(message.getClientName())) {
                message.setClientName(normalizedClientName);
                changed = true;
            }
            if (changed) {
                message.setUpdatedAt(OffsetDateTime.now());
                message.setUpdatedBy("profile_sync");
                messageRepository.save(message);
            }
        });

        if (StringUtils.hasText(normalizedUsername)) {
            ticketActiveRepository.findById(ticketId).ifPresent(active -> {
                if (!normalizedUsername.equals(active.getUser())) {
                    active.setUser(normalizedUsername);
                    active.setLastSeen(OffsetDateTime.now());
                    ticketActiveRepository.save(active);
                }
            });
        }
    }

    @Transactional
    public void clearTicketActivity(String ticketId) {
        if (!StringUtils.hasText(ticketId)) {
            return;
        }
        if (usePanelWriteBoundary("clear ticket activity")) {
            panelTicketWriteClient.clearActivity(ticketId);
            return;
        }
        ticketActiveRepository.findById(ticketId).ifPresent(ticketActiveRepository::delete);
    }

    @Transactional
    public boolean markClientMessageEdited(String platform, Long channelId, Long userId,
                                           Long providerMessageId, String text) {
        if (platform == null || !java.util.Set.of("telegram", "vk", "max").contains(platform)
                || channelId == null || channelId <= 0 || userId == null || userId <= 0
                || providerMessageId == null || providerMessageId <= 0 || !StringUtils.hasText(text)) {
            return false;
        }
        if (!usePanelWriteBoundary("edit an author-scoped client message")) return false;
        return panelTicketWriteClient.markClientMessageEdited(platform, channelId, userId, providerMessageId, text);
    }

    @Transactional
    public boolean markClientMessageEdited(Long channelId,
                                           Long telegramMessageId,
                                           String text) {
        if (channelId == null || telegramMessageId == null || !StringUtils.hasText(text)) {
            return false;
        }
        if (usePanelWriteBoundary("mark client message edited")) {
            return panelTicketWriteClient.markClientMessageEdited(channelId, telegramMessageId, text);
        }
        return chatHistoryService.markClientMessageEdited(channelId, telegramMessageId, text);
    }

    @Transactional
    public boolean markOperatorMessageEdited(String ticketId,
                                             Long telegramMessageId,
                                             String text,
                                             String operatorIdentity) {
        return false;
    }

    @Transactional
    public void recordOperatorRelay(Long userId,
                                    String ticketId,
                                    String text,
                                    Channel channel,
                                    Long telegramMessageId,
                                    Long replyToTelegramId,
                                    String operatorIdentity) {
        throw new UnsupportedOperationException("Operator replies require authenticated panel controls");
    }

    @Transactional
    public void ensureFeedbackRequest(String ticketId, Long userId, Channel channel, String source) {
        ensureLocalTicketStorageAllowed("ensure pending feedback request");
        OffsetDateTime now = OffsetDateTime.now();
        boolean markAsSent = "user_prompt".equalsIgnoreCase(source);
        pendingFeedbackRequestRepository.findFirstByTicketIdOrderByCreatedAtDesc(ticketId)
                .ifPresentOrElse(request -> {
                    request.setExpiresAt(now.plusDays(1));
                    request.setSource(source);
                    if (markAsSent && request.getSentAt() == null) {
                        request.setSentAt(now);
                    }
                    pendingFeedbackRequestRepository.save(request);
                }, () -> {
                    PendingFeedbackRequest request = new PendingFeedbackRequest();
                    request.setUserId(userId);
                    request.setChannel(channel);
                    request.setTicketId(ticketId);
                    request.setSource(source);
                    request.setCreatedAt(now);
                    request.setExpiresAt(now.plusDays(1));
                    if (markAsSent) {
                        request.setSentAt(now);
                    }
                    pendingFeedbackRequestRepository.save(request);
                });
    }

    private long closeOpenSpan(String ticketId, OffsetDateTime now) {
        return ticketSpanRepository.findFirstByTicketIdAndEndedAtIsNullOrderBySpanNumberDesc(ticketId)
                .map(span -> {
                    span.setEndedAt(now);
                    span.setDurationSeconds((int) Duration.between(span.getStartedAt(), now).getSeconds());
                    ticketSpanRepository.save(span);
                    return span.getDurationSeconds().longValue();
                })
                .orElse(0L);
    }

    private void createPendingFeedback(Ticket ticket, String source, OffsetDateTime now) {
        PendingFeedbackRequest request = new PendingFeedbackRequest();
        request.setUserId(ticket.getUserId());
        request.setChannel(ticket.getChannel());
        request.setTicketId(ticket.getTicketId());
        request.setSource(source);
        request.setCreatedAt(now);
        request.setExpiresAt(now.plusDays(1));
        pendingFeedbackRequestRepository.save(request);
    }

    private boolean isResolvedStatus(String status) {
        if (status == null) {
            return false;
        }
        String normalized = status.trim().toLowerCase();
        return "resolved".equals(normalized) || "closed".equals(normalized);
    }

    private OffsetDateTime resolveLastActivityAt(TicketActive active, Ticket ticket) {
        var lastMessage = chatHistoryRepository
                .findTopByTicketIdAndSenderInOrderByIdDesc(ticket.getTicketId(), ACTIVITY_SENDERS)
                .orElse(null);
        // Match the panel rule: only a staff reply can start the client-wait timeout.
        if (lastMessage == null || !STAFF_REPLY_SENDERS.contains(lastMessage.getSender())
                || lastMessage.getDeletedAt() != null
                || !Objects.equals(ticket.getUserId(), lastMessage.getUserId())
                || ticket.getChannel() == null || lastMessage.getChannel() == null
                || !Objects.equals(ticket.getChannel().getId(), lastMessage.getChannel().getId())
                || (!StringUtils.hasText(lastMessage.getMessage()) && !StringUtils.hasText(lastMessage.getAttachment()))) {
            return null;
        }
        OffsetDateTime repliedAt = parseTimestamp(lastMessage.getTimestamp());
        if (repliedAt == null || (ticket.getLastReopenAt() != null && repliedAt.isBefore(ticket.getLastReopenAt()))) {
            return null;
        }
        OffsetDateTime lastSeen = active.getLastSeen();
        return lastSeen != null && lastSeen.isAfter(repliedAt) ? lastSeen : repliedAt;
    }

    private OffsetDateTime parseTimestamp(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw.trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    private String resolveCloseEventText(String source) {
        if (isAutoCloseSource(source)) {
            return "Диалог автоматически закрыт из-за отсутствия активности.";
        }
        return "Заявка закрыта. Причина: " + Optional.ofNullable(source).orElse("оператор");
    }

    private boolean isAutoCloseSource(String source) {
        if (!StringUtils.hasText(source)) {
            return false;
        }
        String normalized = source.trim().toLowerCase();
        return "inactivity".equals(normalized)
                || normalized.contains("auto_close")
                || "channel:auto_action_template_id".equals(normalized);
    }

    private Integer toHours(Duration inactivityLimit) {
        if (inactivityLimit == null) {
            return null;
        }
        return Math.toIntExact(inactivityLimit.toHours());
    }

    private boolean usePanelReadBoundary(String operation) {
        if (!integrationTransportMode.isRabbitMqMode()) {
            return false;
        }
        if (!panelTicketReadClient.isEnabled()) {
            throw new IllegalStateException("RabbitMQ transport requires internal panel read API to " + operation + ".");
        }
        return true;
    }

    private boolean usePanelWriteBoundary(String operation) {
        if (!integrationTransportMode.isRabbitMqMode()) {
            return false;
        }
        if (!panelTicketWriteClient.isEnabled()) {
            throw new IllegalStateException("RabbitMQ transport requires internal panel write API to " + operation + ".");
        }
        return true;
    }

    private void ensureLocalTicketStorageAllowed(String operation) {
        if (integrationTransportMode.isRabbitMqMode()) {
            throw new IllegalStateException("RabbitMQ transport forbids bot-local business storage for operation: " + operation + ".");
        }
    }

    public record AutoClosePolicy(Duration inactivityLimit,
                                  boolean enabled,
                                  String source,
                                  String templateId,
                                  Integer hours) {
        public static AutoClosePolicy enabled(Duration inactivityLimit,
                                              String source,
                                              String templateId,
                                              Integer hours) {
            return new AutoClosePolicy(inactivityLimit, true, source, templateId, hours);
        }

        public static AutoClosePolicy disabled(String source,
                                               String templateId,
                                               Integer hours) {
            return new AutoClosePolicy(null, false, source, templateId, hours);
        }
    }

    public record AutoCloseRunResult(int checkedTickets, int closedTickets) {
    }

    public record TicketCreationResult(String ticketId, Long groupMessageId, String status) {
    }

    public record TicketWithUser(Long userId, String ticketId, String status,
                                 Long channelId, Integer questionnaireVersion, Integer followupContextVersion) {
        /** Old or direct-storage lookups carry no proof of the frozen questionnaire version. */
        public TicketWithUser(Long userId, String ticketId, String status) {
            this(userId, ticketId, status, null, null, null);
        }
    }

    public record TicketSummary(String ticketId,
                                String requestNumber,
                                String problem,
                                String business,
                                String locationType,
                                String city,
                                String locationName,
                                Integer rating,
                                OffsetDateTime createdAt) {
    }

    private String resolveClientTicketNumber(TicketMessage message) {
        if (message == null) {
            return null;
        }
        LocalDate createdDate = message.getCreatedDate();
        OffsetDateTime createdAt = message.getCreatedAt();
        Long messageId = message.getId();
        if (createdDate == null && createdAt != null) {
            createdDate = createdAt.toLocalDate();
        }
        if (createdDate == null || createdAt == null || messageId == null) {
            return message.getTicketId();
        }
        long sequence = messageRepository.countClientSequenceForDay(createdDate, createdAt, messageId);
        if (sequence <= 0) {
            return message.getTicketId();
        }
        return createdDate.format(CLIENT_TICKET_NUMBER_DATE_FORMAT) + "-" + String.format("%03d", sequence);
    }

    private static Feedback pickLatestFeedback(Feedback left, Feedback right) {
        OffsetDateTime leftTime = left.getTimestamp();
        OffsetDateTime rightTime = right.getTimestamp();
        if (leftTime == null && rightTime == null) {
            return right;
        }
        if (leftTime == null) {
            return right;
        }
        if (rightTime == null) {
            return left;
        }
        return Comparator.comparing(Feedback::getTimestamp).compare(left, right) >= 0 ? left : right;
    }

    private String normalizeUsername(String username, Long userId) {
        if (StringUtils.hasText(username)) {
            return username.trim();
        }
        if (userId != null && userId > 0) {
            return Long.toString(userId);
        }
        return null;
    }

    private String normalizeClientName(String clientName) {
        if (!StringUtils.hasText(clientName)) {
            return null;
        }
        return clientName.trim();
    }

    private String resolvePromotedValue(List<TicketAttributeInput> attributes,
                                        Map<String, String> answers,
                                        String key) {
        if (attributes != null) {
            for (TicketAttributeInput attribute : attributes) {
                if (attribute == null || !key.equals(attribute.attributeKey())) {
                    continue;
                }
                if (StringUtils.hasText(attribute.valueLabel())) {
                    return attribute.valueLabel().trim();
                }
                if (StringUtils.hasText(attribute.valueText())) {
                    return attribute.valueText().trim();
                }
            }
        }
        if (answers == null) {
            return "";
        }
        return answers.getOrDefault(key, "");
    }

    public record TicketAttributeInput(String questionId,
                                       String attributeKey,
                                       String questionText,
                                       String inputType,
                                       String valueId,
                                       String valueLabel,
                                       String valueText,
                                       boolean includeInDashboard) {
        public static TicketAttributeInput fromQuestion(QuestionFlowItemDto question,
                                                        String valueId,
                                                        String valueLabel,
                                                        String valueText) {
            String questionId = question != null ? question.getId() : null;
            String fallbackKey = question != null && StringUtils.hasText(question.getBindingKey())
                    ? question.getBindingKey().trim()
                    : questionId;
            String inputType = question != null && StringUtils.hasText(question.getType())
                    ? question.getType().trim()
                    : "custom";
            String questionText = question != null ? question.getText() : null;
            boolean includeInDashboard = question != null && Boolean.TRUE.equals(question.getIncludeInDashboard());
            return new TicketAttributeInput(questionId, fallbackKey, questionText, inputType, valueId, valueLabel, valueText, includeInDashboard);
        }
    }
}
