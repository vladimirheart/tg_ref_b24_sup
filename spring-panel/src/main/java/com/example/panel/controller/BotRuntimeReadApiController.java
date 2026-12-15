package com.example.panel.controller;

import com.example.panel.entity.Channel;
import com.example.panel.security.InternalBotApiRequestGuardService;
import com.example.panel.service.BotRuntimeBlacklistService;
import com.example.panel.service.BotRuntimeChannelService;
import com.example.panel.service.BotRuntimeConfigService;
import com.example.panel.service.BotRuntimeTicketReadService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@org.springframework.transaction.annotation.Transactional
@RestController
@RequestMapping("/internal/api/bot")
public class BotRuntimeReadApiController {

    private static final String AUTH_HEADER = "X-Iguana-Bot-Api-Token";

    private final BotRuntimeTicketReadService ticketReadService;
    private final BotRuntimeChannelService channelService;
    private final BotRuntimeConfigService runtimeConfigService;
    private final BotRuntimeBlacklistService blacklistService;
    private final InternalBotApiRequestGuardService requestGuardService;

    public BotRuntimeReadApiController(BotRuntimeTicketReadService ticketReadService,
                                       BotRuntimeChannelService channelService,
                                       BotRuntimeConfigService runtimeConfigService,
                                       BotRuntimeBlacklistService blacklistService,
                                       InternalBotApiRequestGuardService requestGuardService) {
        this.ticketReadService = ticketReadService;
        this.channelService = channelService;
        this.runtimeConfigService = runtimeConfigService;
        this.blacklistService = blacklistService;
        this.requestGuardService = requestGuardService;
    }

    @GetMapping("/tickets/active")
    public BotRuntimeTicketReadService.ActiveTicketLookup activeTicket(
        HttpServletRequest request,
        HttpServletResponse response,
        @RequestHeader(name = AUTH_HEADER, required = false) String token,
        @RequestParam(required = false) Long userId,
        @RequestParam(required = false) String username,
        @RequestParam(required = false) Long channelId
    ) {
        requireAuthorized(request, token);
        var active = ticketReadService.findActiveTicket(userId, username, channelId);
        // A routing/auth/read failure must never masquerade as a completed, empty lookup.
        response.setHeader("X-Iguana-Active-Lookup-Version", "1");
        response.setHeader("Cache-Control", "no-store");
        return active.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Active ticket not found"));
    }

    @GetMapping("/tickets/{ticketId}")
    public BotRuntimeTicketReadService.TicketLookup ticket(
        HttpServletRequest request,
        @RequestHeader(name = AUTH_HEADER, required = false) String token,
        @PathVariable String ticketId
    ) {
        requireAuthorized(request, token);
        return ticketReadService.findTicket(ticketId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket not found"));
    }

    @GetMapping("/tickets/{ticketId}/request-number")
    public BotRuntimeTicketReadService.RequestNumberLookup requestNumber(
        HttpServletRequest request,
        @RequestHeader(name = AUTH_HEADER, required = false) String token,
        @PathVariable String ticketId
    ) {
        requireAuthorized(request, token);
        return ticketReadService.resolveRequestNumber(ticketId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Request number not found"));
    }

    @GetMapping("/users/{userId}/last-ticket-context")
    public BotRuntimeTicketReadService.LastTicketContext lastTicketContext(
        HttpServletRequest request,
        @RequestHeader(name = AUTH_HEADER, required = false) String token,
        @PathVariable Long userId
    ) {
        requireAuthorized(request, token);
        return (com.example.panel.security.ChildBotRequestScopeService.channelId(request) == null ? ticketReadService.findLastTicketContext(userId) : ticketReadService.findLastTicketContext(userId, com.example.panel.security.ChildBotRequestScopeService.channelId(request)))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Last ticket context not found"));
    }

    @GetMapping("/users/{userId}/tickets/recent")
    public List<BotRuntimeTicketReadService.TicketSummaryLookup> recentTickets(
        HttpServletRequest request,
        @RequestHeader(name = AUTH_HEADER, required = false) String token,
        @PathVariable Long userId,
        @RequestParam(defaultValue = "10") int limit
    ) {
        requireAuthorized(request, token);
        return com.example.panel.security.ChildBotRequestScopeService.channelId(request) == null ? ticketReadService.findRecentTickets(userId, limit) : ticketReadService.findRecentTickets(userId, limit, com.example.panel.security.ChildBotRequestScopeService.channelId(request));
    }

    @GetMapping("/users/{userId}/feedback/pending")
    public BotRuntimeTicketReadService.PendingFeedbackRequestLookup pendingFeedbackRequest(
        HttpServletRequest request,
        @RequestHeader(name = AUTH_HEADER, required = false) String token,
        @PathVariable Long userId,
        @RequestParam(required = false) Long channelId
    ) {
        requireAuthorized(request, token);
        return ticketReadService.findActiveFeedbackRequest(userId, com.example.panel.security.ChildBotRequestScopeService.channelId(request) != null ? com.example.panel.security.ChildBotRequestScopeService.channelId(request) : channelId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pending feedback request not found"));
    }

    @GetMapping("/channels/{channelId}")
    public ChannelLookup channel(
        HttpServletRequest request,
        @RequestHeader(name = AUTH_HEADER, required = false) String token,
        @PathVariable Long channelId
    ) {
        requireAuthorized(request, token);
        return channelService.findChannel(channelId)
            .map(ChannelLookup::from)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Channel not found"));
    }

    private com.example.panel.service.RegistrationNoticeService registrationNotices;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    public void setRegistrationNotices(com.example.panel.service.RegistrationNoticeService service){this.registrationNotices=service;}
    @GetMapping("/channels/{channelId}/delivery-capabilities")
    public java.util.Map<String,Object> deliveryCapabilities(HttpServletRequest request,
        @RequestHeader(name=AUTH_HEADER,required=false) String token,@PathVariable Long channelId){
        requireAuthorized(request,token);
        channelService.findChannel(channelId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        return java.util.Map.of("channelId",channelId,"registrationNotices",registrationNotices!=null&&registrationNotices.available()?2:1);
    }

    @GetMapping("/channels/{channelId}/runtime-config")
    public BotRuntimeConfigService.RuntimeConfigLookup runtimeConfig(
        HttpServletRequest request,
        @RequestHeader(name = AUTH_HEADER, required = false) String token,
        @PathVariable Long channelId
    ) {
        requireAuthorized(request, token);
        try {
            return runtimeConfigService.findRuntimeConfig(channelId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Runtime config not found"));
        } catch (BotRuntimeConfigService.ScopedRuntimeConfigUnavailableException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, ex.getMessage(), ex);
        }
    }

    @GetMapping("/blacklist/status")
    public BotRuntimeBlacklistService.ResolvedBlacklistStatusLookup blacklistStatus(
        HttpServletRequest request,
        @RequestHeader(name = AUTH_HEADER, required = false) String token,
        @RequestParam(required = false) Long userId,
        @RequestParam(name = "alias", required = false) List<String> aliases
    ) {
        requireAuthorized(request, token);
        return blacklistService.resolveStatus(userId, aliases);
    }

    @GetMapping("/unblock-requests/pending-summary")
    public BotRuntimeBlacklistService.PendingUnblockSummaryLookup pendingUnblockSummary(
        HttpServletRequest request,
        @RequestHeader(name = AUTH_HEADER, required = false) String token,
        @RequestParam(defaultValue = "3") int limit
    ) {
        requireAuthorized(request, token);
        return com.example.panel.security.ChildBotRequestScopeService.channelId(request) == null ? blacklistService.pendingSummary(limit) : blacklistService.pendingSummary(limit, com.example.panel.security.ChildBotRequestScopeService.channelId(request));
    }

    private void requireAuthorized(HttpServletRequest request, String token) {
        requestGuardService.authorize(request, token);
    }

    public record ChannelLookup(Long id,
                                String token,
                                String channelName,
                                String questionsCfg,
                                Integer maxQuestions,
                                Boolean active,
                                String botUsername,
                                String questionTemplateId,
                                String ratingTemplateId,
                                String publicId,
                                String autoActionTemplateId,
                                String description,
                                String filters,
                                String deliverySettings,
                                String platform,
                                String platformConfig,
                                Long credentialId,
                                String supportChatId) {
        static ChannelLookup from(Channel channel) {
            return new ChannelLookup(
                channel.getId(),
                channel.getToken(),
                channel.getChannelName(),
                channel.getQuestionsCfg(),
                channel.getMaxQuestions(),
                channel.getActive(),
                channel.getBotUsername(),
                channel.getQuestionTemplateId(),
                channel.getRatingTemplateId(),
                channel.getPublicId(),
                channel.getAutoActionTemplateId(),
                channel.getDescription(),
                channel.getFilters(),
                channel.getDeliverySettings(),
                channel.getPlatform(),
                channel.getPlatformConfig(),
                channel.getCredentialId(),
                channel.getSupportChatId()
            );
        }
    }
}
