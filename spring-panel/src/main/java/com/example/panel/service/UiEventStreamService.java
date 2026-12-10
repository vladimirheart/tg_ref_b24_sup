package com.example.panel.service;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import org.springframework.stereotype.Service;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Service
public class UiEventStreamService {

    @org.springframework.beans.factory.annotation.Autowired
    private SharedWorkAccessService sharedWorkAccess;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private NotificationPushService notificationPush;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private DialogFeedbackPushReader feedbackPush;
    private static final long EMITTER_TIMEOUT_MS = 0L;

    private final UiEventFanoutPublisher fanoutPublisher;
    private final LegacyTicketIdJdbcGuard legacyTicketIdJdbcGuard;
    private final UiEventTicketAccessService ticketAccess;
    private final com.example.panel.security.PanelSessionVersionService sessions;
    private final ConcurrentHashMap<UiEventRecipient, CopyOnWriteArraySet<SseEmitter>> emittersByUser =
        new ConcurrentHashMap<>();

    public UiEventStreamService(UiEventFanoutPublisher fanoutPublisher,
                                LegacyTicketIdJdbcGuard legacyTicketIdJdbcGuard,
                                UiEventTicketAccessService ticketAccess) {
        this(fanoutPublisher, legacyTicketIdJdbcGuard, ticketAccess, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public UiEventStreamService(UiEventFanoutPublisher fanoutPublisher, LegacyTicketIdJdbcGuard legacyTicketIdJdbcGuard,
                                UiEventTicketAccessService ticketAccess, com.example.panel.security.PanelSessionVersionService sessions) {
        this.fanoutPublisher = fanoutPublisher;
        this.legacyTicketIdJdbcGuard = legacyTicketIdJdbcGuard;
        this.ticketAccess = ticketAccess;
        this.sessions = sessions;
    }

    public SseEmitter connect(Authentication authentication) {
        UiEventRecipient recipient = UiEventRecipient.from(authentication);
        if (recipient == null) throw new AccessDeniedException("Authenticated user is required");
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
        emittersByUser.computeIfAbsent(recipient, key -> new CopyOnWriteArraySet<>()).add(emitter);
        emitter.onCompletion(() -> unregister(recipient, emitter));
        emitter.onTimeout(() -> unregister(recipient, emitter));
        emitter.onError(error -> unregister(recipient, emitter));
        sendToEmitter(recipient, emitter, "connected", Map.of(
            "connected", true,
            "emittedAt", nowUtc()
        ), null);
        if(notificationPush!=null)notificationPush.request(recipient);
        return emitter;
    }

    public void publishDialogsChanged(String reason, String ticketId) {
        if (!hasUniqueNonGeneralTicket(ticketId)) {
            return;
        }
        publishTicketEvent("dialogs_changed", basePayload(reason, ticketId, null), ticketId);
    }

    public void publishDialogHistoryChanged(String ticketId, Long channelId, String reason) {
        if (!hasUniqueNonGeneralTicket(ticketId)) {
            return;
        }
        publishTicketEvent("dialog_history_changed", basePayload(reason, ticketId, channelId), ticketId);
    }

    public void publishNotificationsChanged(String userIdentity, String reason) {
        if (!StringUtils.hasText(userIdentity)) {
            return;
        }
        publishToUser(userIdentity, "notifications_changed", basePayload(reason, null, null));
    }

    public void publishSharedWorkNotificationsChanged(String username,SharedWorkAccessService.Kind kind,long id,long recipientId) {
        var payload=basePayload("shared_work_changed",null,null);
        payload.put("sharedWorkKind",kind.name());payload.put("sharedWorkId",Long.toString(id));
        payload.put("sharedRecipientId",Long.toString(recipientId));
        publishToUser(username,"notifications_changed",payload);
    }

    public void publishScopedDialogsChanged(String reason, UiEventTicketScope scope) {
        if (scope != null && scope.isValid() && ticketAccess.isCurrentScope(scope)) {
            publishCapturedTicketEvent("dialogs_changed", basePayload(reason, scope.ticketId(), null), scope);
        }
    }

    public void publishScopedInternalMessagesChanged(UiEventTicketScope scope) {
        if (scope != null && scope.isValid() && ticketAccess.isCurrentScope(scope)) {
            Map<String, Object> payload = basePayload("internal_messages_changed", scope.ticketId(), null);
            payload.put("ticketPublicId", scope.ticketPublicId());
            payload.put("businessId", scope.businessId() == null ? "" : scope.businessId().toString());
            publishCapturedTicketEvent("dialog_internal_changed", payload, scope);
        }
    }

    public void publishScopedDialogHistoryChanged(UiEventTicketScope scope, Long channelId, String reason) {
        if (scope != null && scope.isValid() && ticketAccess.isCurrentScope(scope)) {
            publishCapturedTicketEvent("dialog_history_changed", basePayload(reason, scope.ticketId(), channelId), scope);
        }
    }

    public void publishNotificationsChanged(Set<String> userIdentities, String reason) {
        if (userIdentities == null || userIdentities.isEmpty()) {
            return;
        }
        Map<String, Object> payload = basePayload(reason, null, null);
        for (String identity : userIdentities) {
            publishToUser(identity, "notifications_changed", payload);
        }
    }

    public void publishSidebarUnblockChanged(String reason) {
        publishToAll("sidebar_unblock_changed", basePayload(reason, null, null));
    }

    public void publishAttentionChanged() {
        publishToAll("attention_changed", basePayload("attention_changed", null, null));
    }

    public void publishSidebarBotsChanged(String reason, Long channelId) {
        publishToAll("sidebar_bots_changed", basePayload(reason, null, channelId));
    }

    void sendHeartbeat() {
        Map<String, Object> payload = Map.of("emittedAt", nowUtc());
        deliverToAll("ping", payload, null);
        // Redis pub/sub is not a replay log. Reconcile quietly even after a missed fanout event.
        if(notificationPush!=null)emittersByUser.keySet().forEach(notificationPush::request);
    }

    void deliverFanoutEvent(UiEventFanoutEnvelope envelope) {
        if (envelope == null || !StringUtils.hasText(envelope.eventName())) {
            return;
        }

        if (StringUtils.hasText(envelope.targetUser())) {
            deliverToUser(
                normalizeIdentity(envelope.targetUser()),
                envelope.eventName().trim(),
                envelope.payload(),
                envelope.ticketScope()
            );
            return;
        }

        deliverToAll(envelope.eventName().trim(), envelope.payload(), envelope.ticketScope());
    }

    private void publishTicketEvent(String eventName, Map<String, Object> payload, String ticketId) {
        ticketAccess.captureScope(ticketId).ifPresent(scope -> publishCapturedTicketEvent(eventName, payload, scope));
    }

    private void publishCapturedTicketEvent(String eventName, Map<String, Object> payload, UiEventTicketScope scope) {
        if (!fanoutPublisher.publish(null, eventName, payload, scope)) {
            deliverToAll(eventName, payload, scope);
        }
    }

    private void publishToAll(String eventName, Map<String, Object> payload) {
        if (!fanoutPublisher.publish(null, eventName, payload)) {
            deliverToAll(eventName, payload, null);
        }
    }

    private void publishToUser(String userIdentity, String eventName, Map<String, Object> payload) {
        String identity = normalizeIdentity(userIdentity);
        afterCommit(()->{
            if (!fanoutPublisher.publish(identity, eventName, payload))
                deliverToUser(identity, eventName, payload, null);
        });
    }

    private void afterCommit(Runnable action) {
        if(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
                &&org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive())
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization(){@Override public void afterCommit(){
                    try {action.run();}
                    catch(RuntimeException failure){org.slf4j.LoggerFactory.getLogger(UiEventStreamService.class)
                        .warn("UI refresh publication failed after commit; reconnect resync remains available");}
                }});
        else action.run();
    }

    boolean hasRecipient(UiEventRecipient recipient){return emittersByUser.containsKey(recipient);}
    void deliverNotificationSnapshot(UiEventRecipient recipient,Map<String,Object> snapshot) {
        var emitters=emittersByUser.get(recipient);if(emitters==null)return;
        for(var emitter:emitters)sendToEmitter(recipient,emitter,"notifications_snapshot",snapshot,null);
    }
    void deliverNotificationRefreshRequired(UiEventRecipient recipient) {
        var emitters=emittersByUser.get(recipient);if(emitters==null)return;
        for(var emitter:emitters)sendToEmitter(recipient,emitter,"notifications_refresh_required",Map.of("refresh",true),null);
    }
    void revokeNotificationRecipient(UiEventRecipient recipient) {
        var emitters=emittersByUser.get(recipient);if(emitters==null)return;
        for(var emitter:emitters) {
            sendToEmitter(recipient,emitter,"session_revoked",Map.of("login",true),null);
            unregister(recipient,emitter);emitter.complete();
        }
    }

    private void deliverToAll(String eventName, Map<String, Object> payload, UiEventTicketScope scope) {
        if (!canDeliverLegacyEvent(eventName, payload, scope)) {
            return;
        }
        emittersByUser.forEach((recipient, emitters) -> {
            if (emitters == null || emitters.isEmpty()) {
                return;
            }
            for (SseEmitter emitter : emitters) {
                sendToEmitter(recipient, emitter, eventName, payload, scope);
            }
        });
    }

    private void deliverToUser(String identity, String eventName, Map<String, Object> payload, UiEventTicketScope scope) {
        if (!canDeliverLegacyEvent(eventName, payload, scope)) {
            return;
        }
        emittersByUser.forEach((recipient, emitters) -> {
            if (recipient.routingKey().equals(identity)) {
                for (SseEmitter emitter : emitters) {
                    sendToEmitter(recipient, emitter, eventName, payload, scope);
                }
            }
        });
    }

    private void sendToEmitter(UiEventRecipient recipient,
                               SseEmitter emitter,
                               String eventName,
                               Map<String, Object> payload,
                               UiEventTicketScope scope) {
        if (sessions != null && !sessions.isCurrent(recipient.userId(), recipient.username(), recipient.sessionVersion())) {
            try { emitter.send(SseEmitter.event().name("session_revoked").data(Map.of("login", true))); }
            catch (IOException | IllegalStateException ignored) { }
            unregister(recipient, emitter);
            try { emitter.complete(); } catch (RuntimeException ignored) { }
            return;
        }
        if (payload!=null && (payload.containsKey("sharedWorkKind")||payload.containsKey("sharedWorkId")||payload.containsKey("sharedRecipientId"))) {
            if(sharedWorkAccess==null||!"notifications_changed".equals(eventName)||scope!=null)return;
            try {
                if(!(payload.get("sharedWorkKind") instanceof String kind)||!(payload.get("sharedWorkId") instanceof String objectId)
                    ||!(payload.get("sharedRecipientId") instanceof String recipientId)
                    ||!objectId.matches("[1-9][0-9]*")||!recipientId.matches("[1-9][0-9]*")
                    ||Long.parseLong(recipientId)!=recipient.userId())return;
                // Only a bounded, coalesced enqueue runs under the membership transaction.
                // The existing snapshot reader rechecks current access; its JDBC transaction ends before SSE I/O.
                if(notificationPush!=null) {
                    sharedWorkAccess.deliverIfReadable(SharedWorkAccessService.Kind.valueOf(kind),Long.parseLong(objectId),
                        recipient.userId(),recipient.username(),()->notificationPush.request(recipient));
                } else if(!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
                        && sharedWorkAccess.deliverIfReadable(SharedWorkAccessService.Kind.valueOf(kind),Long.parseLong(objectId),
                            recipient.userId(),recipient.username(),()->{})) {
                    // Compatibility hosts without snapshot push may send only an identity-free invalidation,
                    // after the read-gate transaction has ended. Never send it under an outer transaction.
                    sendToEmitter(recipient,emitter,eventName,Map.of("reason","shared_work_changed","emittedAt",nowUtc()),null);
                }
            }catch(IllegalArgumentException invalid){return;}
            return;
        }
        if (isTicketBound(eventName, payload, scope)) {
            Object ticketId = payload != null ? payload.get("ticketId") : null;
            if (!(ticketId instanceof String rawId) || scope == null || !rawId.equals(scope.ticketId())
                    || !ticketAccess.canReadTicketForRecipient(recipient, scope)) {
                return;
            }
        }
        try {
            if(scope!=null&&feedbackPush!=null&&"dialog_feedback_created".equals(payload.get("reason"))) {
                var enriched=new LinkedHashMap<String,Object>(payload);enriched.putAll(feedbackPush.read(scope));payload=enriched;
            }
            if("notifications_changed".equals(eventName)&&notificationPush!=null) {
                notificationPush.request(recipient);
                var announced=new LinkedHashMap<String,Object>(payload);announced.put("snapshotExpected",true);payload=announced;
            }
            emitter.send(SseEmitter.event()
                .name(eventName)
                .data(payload));
        } catch (IOException | IllegalStateException ex) {
            unregister(recipient, emitter);
            try {
                emitter.complete();
            } catch (RuntimeException ignored) {
                // emitter is already closed
            }
        }
    }

    private void unregister(UiEventRecipient recipient, SseEmitter emitter) {
        CopyOnWriteArraySet<SseEmitter> emitters = emittersByUser.get(recipient);
        if (emitters == null) {
            return;
        }
        emitters.remove(emitter);
        if (emitters.isEmpty()) {
            emittersByUser.remove(recipient, emitters);
        }
    }

    private Map<String, Object> basePayload(String reason, String ticketId, Long channelId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("emittedAt", nowUtc());
        if (StringUtils.hasText(reason)) {
            payload.put("reason", reason.trim());
        }
        if (StringUtils.hasText(ticketId)) {
            payload.put("ticketId", ticketId);
        }
        if (channelId != null) {
            payload.put("channelId", channelId);
        }
        return payload;
    }

    private String normalizeIdentity(String userIdentity) {
        return StringUtils.hasText(userIdentity)
            ? userIdentity.toLowerCase(Locale.ROOT)
            : "anonymous";
    }

    /** Recheck at delivery too: queued Redis envelopes and local fallback can outlive the producer check. */
    private boolean canDeliverLegacyEvent(String eventName, Map<String, Object> payload, UiEventTicketScope scope) {
        if (!isTicketBound(eventName, payload, scope)) {
            return true;
        }
        Object ticketId = payload != null ? payload.get("ticketId") : null;
        return scope != null && scope.isValid() && ticketId instanceof String rawId
            && rawId.equals(scope.ticketId()) && hasUniqueNonGeneralTicket(rawId);
    }

    private boolean isTicketBound(String eventName, Map<String, Object> payload, UiEventTicketScope scope) {
        return scope != null || "dialogs_changed".equals(eventName) || "dialog_history_changed".equals(eventName)
            || (payload != null && payload.containsKey("ticketId"));
    }

    private boolean hasUniqueNonGeneralTicket(String ticketId) {
        return StringUtils.hasText(ticketId) && legacyTicketIdJdbcGuard.hasUniqueNonGeneralTicket(ticketId);
    }

    private String nowUtc() {
        return OffsetDateTime.now(ZoneOffset.UTC).toString();
    }
}
