package com.example.panel.service;

import com.example.panel.runtime.RuntimeWorkload;
import com.example.panel.runtime.RuntimeRole;
import com.example.panel.runtime.RuntimeReplicaPolicy;
import com.example.panel.config.PanelIntegrationTransportMode;
import com.example.panel.entity.Channel;
import com.example.panel.entity.PendingFeedbackRequest;
import com.example.panel.entity.Ticket;
import com.example.panel.repository.PendingFeedbackRequestRepository;
import com.example.panel.repository.TicketRepository;
import com.example.panel.service.integration.OutboundFeedbackPromptPublisher;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@RuntimeWorkload(
    id = "feedback-prompt-dispatch-scheduler-service",
    roles = {RuntimeRole.WORKER},
    replicaPolicy = RuntimeReplicaPolicy.LEASED
)@Component
public class FeedbackPromptDispatchSchedulerService {

    private static final Logger log = LoggerFactory.getLogger(FeedbackPromptDispatchSchedulerService.class);

    private final PendingFeedbackRequestRepository pendingFeedbackRequestRepository;
    private final BotRuntimeTicketReadService ticketReadService;
    private final PanelBotSettingsService panelBotSettingsService;
    private final OutboundFeedbackPromptPublisher outboundFeedbackPromptPublisher;
    private final PanelIntegrationTransportMode integrationTransportMode;
    private final RuntimeCoordinationService runtimeCoordinationService;
    private final TicketRepository ticketRepository;

    public FeedbackPromptDispatchSchedulerService(PendingFeedbackRequestRepository pendingFeedbackRequestRepository,
                                                  BotRuntimeTicketReadService ticketReadService,
                                                  PanelBotSettingsService panelBotSettingsService,
                                                  OutboundFeedbackPromptPublisher outboundFeedbackPromptPublisher,
                                                  PanelIntegrationTransportMode integrationTransportMode,
                                                  RuntimeCoordinationService runtimeCoordinationService,
                                                  TicketRepository ticketRepository) {
        this.pendingFeedbackRequestRepository = pendingFeedbackRequestRepository;
        this.ticketReadService = ticketReadService;
        this.panelBotSettingsService = panelBotSettingsService;
        this.outboundFeedbackPromptPublisher = outboundFeedbackPromptPublisher;
        this.integrationTransportMode = integrationTransportMode;
        this.runtimeCoordinationService = runtimeCoordinationService;
        this.ticketRepository = ticketRepository;
    }

    @Scheduled(fixedDelayString = "${panel.feedback-prompts.dispatch-interval-ms:5000}")
    @Transactional
    public void dispatchPendingFeedbackRequests() {
        runtimeCoordinationService.runWithLease("feedback-prompt-dispatch", java.time.Duration.ofMinutes(3), this::dispatchPendingFeedbackRequestsInternal);
    }

    void dispatchPendingFeedbackRequestsInternal() {
        if (!integrationTransportMode.isRabbitMqMode()) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        List<PendingFeedbackRequest> pending = pendingFeedbackRequestRepository
            .findTop50BySentAtIsNullAndExpiresAtAfterOrderByCreatedAtAsc(now);
        if (pending.isEmpty()) {
            return;
        }
        for (PendingFeedbackRequest candidate : pending) {
            PendingFeedbackRequest request = candidate;
            Channel channel = request.getChannel();
            Long userId = request.getUserId();
            if (channel == null || channel.getId() == null || userId == null || !StringUtils.hasText(request.getTicketId())) {
                continue;
            }
            Ticket ticket = ticketRepository.findUniqueByLegacyTicketId(request.getTicketId()).orElse(null);
            if (ticket == null || !userId.equals(ticket.getUserId())
                || ticket.getChannel() == null || !channel.getId().equals(ticket.getChannel().getId())) {
                continue;
            }
            if (request.getId() == null) {
                continue;
            }
            request = pendingFeedbackRequestRepository.findByIdForUpdate(request.getId()).orElse(null);
            if (request == null || !hasCurrentUnsentContext(request)) {
                continue;
            }
            channel = request.getChannel();
            userId = request.getUserId();
            // Do not trust a preloaded entity's sent_at/expiry after waiting for a row lock.
            String prompt = buildRatingPrompt(channel, request.getTicketId());
            if (!hasCurrentUnsentContext(request)) {
                continue;
            }
            try {
                outboundFeedbackPromptPublisher.publish(request.getId(), channel, userId, request.getTicketId(), prompt);
                request.setSentAt(OffsetDateTime.now());
                pendingFeedbackRequestRepository.save(request);
            } catch (RuntimeException ex) {
                log.warn("Failed to dispatch feedback prompt for request {}: {}", request.getId(), ex.getMessage());
            }
        }
    }

    private boolean hasCurrentUnsentContext(PendingFeedbackRequest request) {
        return pendingFeedbackRequestRepository.lockCurrentFeedbackContext(request.getId())
            .filter(context -> context.matches(request) && context.getSentAt() == null
                && context.activeAt(OffsetDateTime.now())).isPresent();
    }

    String buildRatingPrompt(Channel channel, String ticketId) {
        PanelBotSettingsService.RatingPromptTemplate template = panelBotSettingsService.resolveRatingPromptTemplate(channel);
        String requestNumber = Optional.ofNullable(ticketId)
            .flatMap(ticketReadService::resolveRequestNumber)
            .map(BotRuntimeTicketReadService.RequestNumberLookup::requestNumber)
            .filter(StringUtils::hasText)
            .orElse(ticketId);
        String fallbackTicketLabel = StringUtils.hasText(requestNumber) ? requestNumber : "заявку";
        return template.prompt()
            .replace("{ticket_id}", fallbackTicketLabel)
            .replace("{scale}", Integer.toString(template.scale()));
    }
}
