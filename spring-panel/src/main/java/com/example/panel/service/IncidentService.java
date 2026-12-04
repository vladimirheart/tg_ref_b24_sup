package com.example.panel.service;

import com.example.panel.entity.Incident;
import com.example.panel.entity.IncidentEvent;
import com.example.panel.entity.IncidentRelation;
import com.example.panel.entity.IncidentRoute;
import com.example.panel.entity.IncidentWatcher;
import com.example.panel.entity.Task;
import com.example.panel.repository.IncidentEventRepository;
import com.example.panel.repository.IncidentRelationRepository;
import com.example.panel.repository.IncidentRepository;
import com.example.panel.repository.IncidentRouteRepository;
import com.example.panel.repository.IncidentWatcherRepository;
import com.example.panel.repository.TaskRepository;
import com.example.panel.repository.TicketRepository;
import com.example.panel.support.LegacyTicketIdSupport;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

@Service
public class IncidentService {
    @org.springframework.beans.factory.annotation.Autowired
    private IncidentMonitoringPolicyService monitoringPolicy;

    private String requireResolutionComment(Object raw) {
        if (!(raw instanceof String text) || text.length() > 5000
            || text.codePoints().noneMatch(cp -> !Character.isWhitespace(cp) && !Character.isSpaceChar(cp))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Для решения или закрытия инцидента обязателен комментарий: что конкретно сделано (до 5000 символов).");
        }
        return ((String) raw).strip();
    }

    private static final Logger log = LoggerFactory.getLogger(IncidentService.class);
    private static final Set<String> STATUSES = Set.of("open", "acknowledged", "investigating", "resolved", "closed");
    private static final Set<String> SEVERITIES = Set.of("low", "medium", "high", "critical");
    private static final String PRIORITY_OVERRIDE_EVENT = "priority_override";
    private static final Set<String> RELATION_TYPES = Set.of("ticket", "task", "object_passport", "external_object");
    private static final Set<String> ROUTE_TYPES = Set.of("webhook", "user", "users", "department", "all_operators");

    private final IncidentSummaryBatchReader summaryReader;
    private final IncidentRepository incidentRepository;
    private final IncidentEventRepository incidentEventRepository;
    private final IncidentRelationRepository incidentRelationRepository;
    private final IncidentWatcherRepository incidentWatcherRepository;
    private final IncidentRouteRepository incidentRouteRepository;
    private final TicketRepository ticketRepository;
    private final TaskRepository taskRepository;
    private final IncidentRelatedObjectService relatedObjects;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final NotificationRoutingService notificationRoutingService;
    private final IncidentRouteDeliveryOutboxService incidentRouteDeliveryOutboxService;

    public IncidentService(IncidentRepository incidentRepository,
                           IncidentEventRepository incidentEventRepository,
                           IncidentRelationRepository incidentRelationRepository,
                           IncidentWatcherRepository incidentWatcherRepository,
                           IncidentRouteRepository incidentRouteRepository,
                           TicketRepository ticketRepository,
                           TaskRepository taskRepository,
                           JdbcTemplate jdbcTemplate,
                           ObjectMapper objectMapper,
                           NotificationRoutingService notificationRoutingService,
                           IncidentRouteDeliveryOutboxService incidentRouteDeliveryOutboxService,
                           IncidentRelatedObjectService relatedObjects) {
        this.incidentRepository = incidentRepository;
        this.incidentEventRepository = incidentEventRepository;
        this.incidentRelationRepository = incidentRelationRepository;
        this.incidentWatcherRepository = incidentWatcherRepository;
        this.incidentRouteRepository = incidentRouteRepository;
        this.ticketRepository = ticketRepository;
        this.taskRepository = taskRepository;
                this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.notificationRoutingService = notificationRoutingService;
        this.incidentRouteDeliveryOutboxService = incidentRouteDeliveryOutboxService;
        this.relatedObjects = relatedObjects;
        this.summaryReader = new IncidentSummaryBatchReader(jdbcTemplate, this::parseIncidentEventPayload, this::normalizeNullableText);
			}

			private Incident saveNewIncidentWithGeneratedKey(
					Incident incident) {

				incident.setIncidentKey(
					"INC-PENDING-" + UUID.randomUUID()
				);

				incident =
					incidentRepository.saveAndFlush(
						incident
					);

				incident.setIncidentKey(
					"INC-" + incident.getId()
				);

				return incidentRepository.saveAndFlush(
					incident
				);
			}

	public Map<String, Object> listIncidents(String status,
											 String severity,
                                             String relationType,
                                             String relationKey,
                                             String query,
                                             String signalType,
                                             Integer limit) {
        int safeLimit = limit == null || limit <= 0 ? 100 : Math.min(limit, 200);
        String normalizedStatus = normalizeStatus(status, null);
        String normalizedSeverity = normalizeSeverity(severity, null);
        String normalizedQuery = normalizeNullableText(query);
        String normalizedSignalType = normalizeNullableText(signalType);
        List<Incident> incidents = loadFilteredIncidents(normalizedStatus, relationType, relationKey, normalizedSignalType);
        List<Incident> selected = incidents.stream()
            .filter(incident -> normalizedSeverity == null || normalizedSeverity.equals(incident.getSeverity()))
            .filter(incident -> matchesQuery(incident, normalizedQuery)).limit(safeLimit).toList();
        List<Map<String, Object>> items = buildIncidentSummaries(selected);
        return Map.of(
            "success", true,
            "items", items,
            "total", items.size()
        );
    }

    public List<Map<String, Object>> listIncidentSummariesForTicket(String ticketId) {
        return listIncidentSummariesForRelation("ticket", ticketId);
    }

    public List<Map<String, Object>> listIncidentSummariesForTask(Long taskId) {
        if (taskId == null) {
            return List.of();
        }
        return listIncidentSummariesForRelation("task", String.valueOf(taskId));
    }

    public List<Map<String, Object>> listIncidentSummariesForObjectPassport(long passportId) {
        return listIncidentSummariesForRelation("object_passport", String.valueOf(passportId));
    }

    public List<Map<String, Object>> listIncidentSummariesForSignalType(String signalType) {
        String normalized = normalizeNullableText(signalType);
        if (!StringUtils.hasText(normalized)) {
            return List.of();
        }
        return buildIncidentSummaries(incidentRepository.findBySignalTypeOrderByUpdatedAtDescIdDesc(normalized));
    }

    public List<Map<String, Object>> listIncidentSummariesForSignal(String signalType, String signalKey) {
        String normalizedSignalType = normalizeNullableText(signalType);
        String normalizedSignalKey = normalizeNullableText(signalKey);
        if (!StringUtils.hasText(normalizedSignalType) || !StringUtils.hasText(normalizedSignalKey)) {
            return List.of();
        }
        return buildIncidentSummaries(incidentRepository.findBySignalTypeAndSignalKeyOrderByUpdatedAtDescIdDesc(normalizedSignalType, normalizedSignalKey));
    }

    public Map<String, Object> getIncident(Long id) {
        if (id == null || id <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Укажите incident id");
        Incident incident = incidentRepository.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Incident не найден"));
        return Map.of(
            "success", true,
            "incident", buildIncidentDetails(incident)
        );
    }

    @Transactional
    public Map<String, Object> createIncident(Map<String, Object> payload, String actor) {
        OffsetDateTime now = OffsetDateTime.now();
        Incident incident = new Incident();
        incident.setTitle(requiredText(payload.get("title"), "Укажите заголовок incident."));
        incident.setSummary(normalizeNullableText(payload.get("summary")));
        incident.setDescription(normalizeNullableText(payload.get("description")));
        incident.setStatus(normalizeStatus(payload.get("status"), "open"));
        if (isResolvedStatus(incident.getStatus())) requireResolutionComment(payload.get("resolution_comment"));
        incident.setSeverity(normalizeSeverity(payload.get("severity"), "medium"));
        incident.setSource(normalizeNullableText(payload.get("source")));
        incident.setSignalType(normalizeNullableText(payload.get("signal_type")));
        incident.setSignalKey(normalizeNullableText(payload.get("signal_key")));
        incident.setOwner(normalizeNullableIdentity(payload.get("owner")));
        incident.setCreatedBy(normalizeNullableIdentity(actor));
        incident.setCreatedAt(now);
        incident.setUpdatedAt(now);
        if ("acknowledged".equals(incident.getStatus())) {
            incident.setAcknowledgedAt(now);
        }
        if (isResolvedStatus(incident.getStatus())) {
            incident.setResolvedAt(now);
        }
        incident =
			saveNewIncidentWithGeneratedKey(
				incident
			);

        syncRelations(incident, payload, actor);
        syncWatchers(incident, extractWatchers(payload), actor);
        syncRoutes(incident, extractRoutes(payload), now);
        appendEvent(incident, "created", "Incident создан", payload, actor, now);
        if (isResolvedStatus(incident.getStatus())) {
            appendEvent(incident, "resolution", requireResolutionComment(payload.get("resolution_comment")),
                Map.of("status", incident.getStatus()), actor, now);
        }
        notifyIncidentParticipants(incident, "incident_created", "Создан incident " + incident.getIncidentKey() + ": " + incident.getTitle(), actor);
        incidentRouteDeliveryOutboxService.enqueueIncidentRoutes(incident, "incident_created", "Incident создан", payload, actor);
        log.info(
            "Incident created id={} key={} status={} severity={} actor={}",
            incident.getId(),
            incident.getIncidentKey(),
            incident.getStatus(),
            incident.getSeverity(),
            normalizeNullableIdentity(actor)
        );
        return Map.of(
            "success", true,
            "incident", buildIncidentDetails(incident)
        );
    }

    @Transactional
    public Map<String, Object> updateIncident(Long id, Map<String, Object> payload, String actor) {
        Incident incident = requireIncident(id);
        String nextStatus = payload.containsKey("status") ? normalizeStatus(payload.get("status"), incident.getStatus()) : incident.getStatus();
        String resolutionComment = null;
        if (!Objects.equals(nextStatus, incident.getStatus()) && isResolvedStatus(nextStatus)) {
            resolutionComment = requireResolutionComment(payload.get("resolution_comment"));
        }
        OffsetDateTime now = OffsetDateTime.now();
        List<String> changes = new ArrayList<>();

        if (payload.containsKey("title")) {
            String value = requiredText(payload.get("title"), "Укажите заголовок incident.");
            if (!Objects.equals(value, incident.getTitle())) {
                incident.setTitle(value);
                changes.add("title");
            }
        }
        if (payload.containsKey("summary")) {
            String value = normalizeNullableText(payload.get("summary"));
            if (!Objects.equals(value, incident.getSummary())) {
                incident.setSummary(value);
                changes.add("summary");
            }
        }
        if (payload.containsKey("description")) {
            String value = normalizeNullableText(payload.get("description"));
            if (!Objects.equals(value, incident.getDescription())) {
                incident.setDescription(value);
                changes.add("description");
            }
        }
        if (payload.containsKey("severity")) {
            String value = normalizeSeverity(payload.get("severity"), null);
            if (value == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Укажите приоритет: low, medium, high или critical.");
            }
            if (!Objects.equals(value, incident.getSeverity())) {
                incident.setSeverity(value);
                changes.add("severity");
                appendEvent(incident, PRIORITY_OVERRIDE_EVENT,
                    "Приоритет назначен вручную: " + value, Map.of("severity", value), actor, now);
            }
        }
        if (payload.containsKey("status")) {
            String value = normalizeStatus(payload.get("status"), incident.getStatus());
            if (!Objects.equals(value, incident.getStatus())) {
                incident.setStatus(value);
                if ("acknowledged".equals(value) && incident.getAcknowledgedAt() == null) {
                    incident.setAcknowledgedAt(now);
                }
                if (isResolvedStatus(value)) {
                    incident.setResolvedAt(now);
                } else {
                    incident.setResolvedAt(null);
                }
                changes.add("status");
            }
        }
        if (payload.containsKey("owner")) {
            String value = normalizeNullableIdentity(payload.get("owner"));
            if (!Objects.equals(value, incident.getOwner())) {
                incident.setOwner(value);
                changes.add("owner");
            }
        }
        if (payload.containsKey("source")) {
            String value = normalizeNullableText(payload.get("source"));
            if (!Objects.equals(value, incident.getSource())) {
                incident.setSource(value);
                changes.add("source");
            }
        }
        if (payload.containsKey("signal_type")) {
            String value = normalizeNullableText(payload.get("signal_type"));
            if (!Objects.equals(value, incident.getSignalType())) {
                incident.setSignalType(value);
                changes.add("signal_type");
            }
        }
        if (payload.containsKey("signal_key")) {
            String value = normalizeNullableText(payload.get("signal_key"));
            if (!Objects.equals(value, incident.getSignalKey())) {
                incident.setSignalKey(value);
                changes.add("signal_key");
            }
        }

        boolean relationsChanged = payload.containsKey("relations")
            || payload.containsKey("ticket_id")
            || payload.containsKey("ticket_ids")
            || payload.containsKey("task_id")
            || payload.containsKey("task_ids")
            || payload.containsKey("object_passport_id")
            || payload.containsKey("object_passport_ids");
        if (relationsChanged) {
            syncRelations(incident, payload, actor);
            changes.add("relations");
        }
        if (payload.containsKey("watchers")) {
            syncWatchers(incident, extractWatchers(payload), actor);
            changes.add("watchers");
        }
        if (payload.containsKey("routes")) {
            syncRoutes(incident, extractRoutes(payload), now);
            changes.add("routes");
        }

        if (!changes.isEmpty()) {
            incident.setUpdatedAt(now);
            incidentRepository.save(incident);
            if (resolutionComment != null) {
                appendEvent(incident, "resolution", resolutionComment,
                    Map.of("status", nextStatus, "resolution_comment", resolutionComment), actor, now);
            }
            appendEvent(
                incident,
                "updated",
                "Обновлены поля: " + String.join(", ", changes),
                Map.of("changes", changes),
                actor,
                now
            );
            notifyIncidentParticipants(incident, "incident_updated", "Обновлён incident " + incident.getIncidentKey() + ": " + incident.getTitle(), actor);
            incidentRouteDeliveryOutboxService.enqueueIncidentRoutes(
                incident,
                "incident_updated",
                "Обновлены поля: " + String.join(", ", changes),
                Map.of("changes", changes),
                actor
            );
            log.info(
                "Incident updated id={} key={} changes={} status={} actor={}",
                incident.getId(),
                incident.getIncidentKey(),
                changes,
                incident.getStatus(),
                normalizeNullableIdentity(actor)
            );
        }

        return Map.of(
            "success", true,
            "incident", buildIncidentDetails(incident)
        );
    }

    @Transactional
    public boolean escalateIncident(Long id,
                                    String policy,
                                    String eventText,
                                    Map<String, Object> details,
                                    String actor) {
        Incident incident = requireIncident(id);
        if (isResolvedStatus(incident.getStatus()) || (monitoringPolicy != null && monitoringPolicy.isSignalSuppressed(incident.getSignalType(), incident.getSignalKey()))) {
            return false;
        }

        String normalizedPolicy = requiredText(policy, "Укажите escalation policy.");
        String normalizedEventText = requiredText(eventText, "Укажите текст escalation event.");
        OffsetDateTime now = OffsetDateTime.now();
        LinkedHashMap<String, Object> eventPayload = new LinkedHashMap<>();
        eventPayload.put("policy", normalizedPolicy);
        eventPayload.put("details", details == null ? Map.of() : new LinkedHashMap<>(details));

        appendEvent(
            incident,
            "escalation",
            normalizedEventText,
            eventPayload,
            actor,
            now
        );
        incident.setUpdatedAt(now);
        incidentRepository.save(incident);
        notifyIncidentParticipants(
            incident,
            "incident_escalation",
            "Эскалация " + incident.getIncidentKey() + ": " + normalizedEventText,
            actor
        );
        incidentRouteDeliveryOutboxService.enqueueIncidentRoutes(
            incident,
            "incident_escalation",
            normalizedEventText,
            eventPayload,
            actor
        );
        log.info(
            "Incident escalation id={} key={} policy={} status={} severity={} actor={}",
            incident.getId(),
            incident.getIncidentKey(),
            normalizedPolicy,
            incident.getStatus(),
            incident.getSeverity(),
            normalizeNullableIdentity(actor)
        );
        return true;
    }
    @Transactional
    public boolean recordEscalationControlEvent(Long id,
                                                String eventType,
                                                String eventText,
                                                Map<String, Object> details,
                                                String actor) {
        Incident incident = requireIncident(id);
        OffsetDateTime now = OffsetDateTime.now();
        String normalizedEventType = normalizeEventType(eventType);
        rejectReservedEventType(normalizedEventType);
        String normalizedEventText = requiredText(eventText, "Укажите текст escalation control event.");
        appendEvent(
            incident,
            normalizedEventType,
            normalizedEventText,
            details == null ? Map.of() : new LinkedHashMap<>(details),
            actor,
            now
        );
        incident.setUpdatedAt(now);
        incidentRepository.save(incident);
        log.info(
            "Incident escalation control id={} key={} eventType={} actor={}",
            incident.getId(),
            incident.getIncidentKey(),
            normalizedEventType,
            normalizeNullableIdentity(actor)
        );
        return true;
    }

    @Transactional
    public Map<String, Object> addIncidentEvent(Long id, Map<String, Object> payload, String actor) {
        Incident incident = requireIncident(id);
        OffsetDateTime now = OffsetDateTime.now();
        String eventType = normalizeEventType(payload.get("event_type"));
        rejectReservedEventType(eventType);
        String eventText = requiredText(payload.get("event_text"), "Укажите текст события incident.");
        appendEvent(incident, eventType, eventText, payload.get("payload"), actor, now);
        incident.setUpdatedAt(now);
        incidentRepository.save(incident);
        notifyIncidentParticipants(incident, "incident_event", "Новое событие в incident " + incident.getIncidentKey() + ": " + eventText, actor);
        incidentRouteDeliveryOutboxService.enqueueIncidentRoutes(incident, eventType, eventText, payload.get("payload"), actor);
        log.info(
            "Incident event appended id={} key={} eventType={} actor={}",
            incident.getId(),
            incident.getIncidentKey(),
            eventType,
            normalizeNullableIdentity(actor)
        );
        return Map.of(
            "success", true,
            "incident", buildIncidentDetails(incident)
        );
    }

    @Transactional
    public Map<String, Object> openOrRefreshSignalIncident(String signalType,
                                                           String signalKey,
                                                           String title,
                                                           String summary,
                                                           String description,
                                                           String severity,
                                                           String source,
                                                           Object payload,
                                                           String actor) {
        return openOrRefreshSignalIncident(
            signalType,
            signalKey,
            title,
            summary,
            description,
            severity,
            source,
            payload,
            actor,
            List.of()
        );
    }

    @Transactional
    public Map<String, Object> openOrRefreshSignalIncident(String signalType,
                                                           String signalKey,
                                                           String title,
                                                           String summary,
                                                           String description,
                                                           String severity,
                                                           String source,
                                                           Object payload,
                                                           String actor,
                                                           List<Map<String, Object>> initialRoutes) {
        String normalizedSignalType = requiredText(signalType, "Укажите signal type incident.");
        String normalizedSignalKey = requiredText(signalKey, "Укажите signal key incident.");
        if (monitoringPolicy != null && monitoringPolicy.isSignalSuppressed(normalizedSignalType, normalizedSignalKey)) {
            return Map.of("success", true, "suppressed", true);
        }
        OffsetDateTime now = OffsetDateTime.now();
        Incident incident = incidentRepository.findActiveSignalForUpdate(
                normalizedSignalType,
                normalizedSignalKey
            ).stream()
            .filter(item -> !isResolvedStatus(item.getStatus()))
            .findFirst()
            .orElse(null);
        if (incident == null) {
            incident = new Incident();
            incident.setTitle(requiredText(title, "Укажите заголовок incident."));
            incident.setSummary(normalizeNullableText(summary));
            incident.setDescription(normalizeNullableText(description));
            incident.setStatus("open");
            incident.setSeverity(normalizeSeverity(severity, "high"));
            incident.setSource(normalizeNullableText(source));
            incident.setSignalType(normalizedSignalType);
            incident.setSignalKey(normalizedSignalKey);
            incident.setCreatedBy(normalizeNullableIdentity(actor));
            incident.setCreatedAt(now);
            incident.setUpdatedAt(now);
            incident = saveNewIncidentWithGeneratedKey(incident);

            if (initialRoutes != null && !initialRoutes.isEmpty()) {
                Map<String, Object> routePayload = new LinkedHashMap<>();
                routePayload.put("routes", initialRoutes);
                syncRoutes(incident, extractRoutes(routePayload), now);
            }

            appendEvent(incident, "signal_opened", "Signal incident created", payload, actor, now);
        } else {
            incident.setTitle(requiredText(title, "Укажите заголовок incident."));
            incident.setSummary(normalizeNullableText(summary));
            incident.setDescription(normalizeNullableText(description));
            String manualPriority = manualPriority(incidentEventRepository.findByIncidentIdOrderByCreatedAtAscIdAsc(incident.getId()));
            incident.setSeverity(manualPriority != null ? manualPriority
                : normalizeSeverity(severity, incident.getSeverity() != null ? incident.getSeverity() : "high"));
            incident.setSource(normalizeNullableText(source));
            incident.setStatus("investigating");
            incident.setResolvedAt(null);
            incident.setUpdatedAt(now);
            incidentRepository.save(incident);
            appendEvent(incident, "signal_refreshed", "Signal incident refreshed", payload, actor, now);
        }
        notifyIncidentParticipants(incident, "incident_signal_updated", "Обновлён signal incident " + incident.getIncidentKey(), actor);
        incidentRouteDeliveryOutboxService.enqueueIncidentRoutes(
            incident,
            "incident_signal_updated",
            "Signal incident updated",
            payload,
            actor
        );
        return Map.of("success", true, "incident", buildIncidentDetails(incident));
    }

    @Transactional
    public Map<String, Object> resolveSignalIncident(String signalType,
                                                     String signalKey,
                                                     String eventText,
                                                     Object payload,
                                                     String actor) {
        String normalizedSignalType = normalizeNullableText(signalType);
        String normalizedSignalKey = normalizeNullableText(signalKey);
        if (!StringUtils.hasText(normalizedSignalType) || !StringUtils.hasText(normalizedSignalKey)) {
            return Map.of("success", true, "resolved", false);
        }
        Incident incident = incidentRepository.findActiveSignalForUpdate(
                normalizedSignalType,
                normalizedSignalKey
            ).stream()
            .filter(item -> !isResolvedStatus(item.getStatus()))
            .findFirst()
            .orElse(null);
        if (incident == null) {
            return Map.of("success", true, "resolved", false);
        }
        OffsetDateTime now = OffsetDateTime.now();
        incident.setStatus("resolved");
        incident.setResolvedAt(now);
        incident.setUpdatedAt(now);
        incidentRepository.save(incident);
        appendEvent(incident, "signal_resolved", requiredText(eventText, "Укажите текст события incident."), payload, actor, now);
        notifyIncidentParticipants(incident, "incident_signal_resolved", "Signal incident resolved " + incident.getIncidentKey(), actor);
        incidentRouteDeliveryOutboxService.enqueueIncidentRoutes(incident, "incident_signal_resolved", eventText, payload, actor);
        return Map.of("success", true, "resolved", true, "incident", buildIncidentDetails(incident));
    }

    @Transactional
    public void appendSignalEvent(String signalType,
                                  String signalKey,
                                  String eventType,
                                  String eventText,
                                  Object payload,
                                  String actor) {
        rejectReservedEventType(normalizeEventType(eventType));
        String normalizedSignalType = normalizeNullableText(signalType);
        String normalizedSignalKey = normalizeNullableText(signalKey);
        if (!StringUtils.hasText(normalizedSignalType) || !StringUtils.hasText(normalizedSignalKey)) {
            return;
        }
        Incident incident = incidentRepository.findActiveSignalForUpdate(
                normalizedSignalType,
                normalizedSignalKey
            ).stream()
            .filter(item -> !isResolvedStatus(item.getStatus()))
            .findFirst()
            .orElse(null);
        if (incident == null) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        incident.setUpdatedAt(now);
        incidentRepository.save(incident);
        appendEvent(incident, normalizeEventType(eventType), requiredText(eventText, "Укажите текст события incident."), payload, actor, now);
        incidentRouteDeliveryOutboxService.enqueueIncidentRoutes(
            incident,
            normalizeEventType(eventType),
            requiredText(eventText, "Укажите текст события incident."),
            payload,
            actor
        );
    }

    @Transactional
    public Map<String, Object> addWatcher(Long incidentId, Object watcherIdentity, String actor) {
        Incident incident = requireIncident(incidentId);
        String watcher = normalizeRequiredIdentity(watcherIdentity, "Укажите watcher.");
        List<String> watchers = new ArrayList<>(loadWatcherIdentities(incidentId));
        if (!watchers.contains(watcher)) {
            watchers.add(watcher);
            syncWatchers(incident, watchers, actor);
            appendEvent(incident, "watcher_added", "Добавлен watcher " + watcher, Map.of("watcher", watcher), actor, OffsetDateTime.now());
            incident.setUpdatedAt(OffsetDateTime.now());
            incidentRepository.save(incident);
        }
        return Map.of(
            "success", true,
            "incident", buildIncidentDetails(incident)
        );
    }

    @Transactional
    public Map<String, Object> removeWatcher(Long incidentId, String watcherIdentity, String actor) {
        Incident incident = requireIncident(incidentId);
        String watcher = normalizeRequiredIdentity(watcherIdentity, "Укажите watcher.");
        List<String> watchers = new ArrayList<>(loadWatcherIdentities(incidentId));
        if (watchers.removeIf(item -> item.equalsIgnoreCase(watcher))) {
            syncWatchers(incident, watchers, actor);
            appendEvent(incident, "watcher_removed", "Удалён watcher " + watcher, Map.of("watcher", watcher), actor, OffsetDateTime.now());
            incident.setUpdatedAt(OffsetDateTime.now());
            incidentRepository.save(incident);
        }
        return Map.of(
            "success", true,
            "incident", buildIncidentDetails(incident)
        );
    }

    @Transactional
    public Map<String, Object> addRoute(Long incidentId, Map<String, Object> payload, String actor) {
        Incident incident = requireIncident(incidentId);
        IncidentRoute route = new IncidentRoute();
        route.setIncident(incident);
        String routeType = normalizeRouteType(payload.get("route_type"));
        route.setRouteType(routeType);
        route.setRouteTarget(resolveRouteTarget(routeType, payload.get("route_target")));
        route.setRouteStatus(normalizeNullableText(payload.get("route_status")));
        route.setNote(normalizeNullableText(payload.get("note")));
        OffsetDateTime now = OffsetDateTime.now();
        route.setCreatedAt(now);
        route.setUpdatedAt(now);
        incidentRouteRepository.save(route);
        incident.setUpdatedAt(now);
        incidentRepository.save(incident);
        appendEvent(incident, "route_added", "Добавлен маршрут " + route.getRouteType() + " -> " + route.getRouteTarget(), payload, actor, now);
        notifyIncidentParticipants(incident, "incident_route_updated", "Обновлён routing incident " + incident.getIncidentKey(), actor);
        incidentRouteDeliveryOutboxService.enqueueRouteReplay(incident, route.getId(), actor);
        return Map.of(
            "success", true,
            "incident", buildIncidentDetails(incident)
        );
    }

    @Transactional
    public Map<String, Object> updateRoute(Long incidentId, Long routeId, Map<String, Object> payload, String actor) {
        Incident incident = requireIncident(incidentId);
        IncidentRoute route = incidentRouteRepository.findById(routeId)
            .filter(item -> item.getIncident() != null && Objects.equals(item.getIncident().getId(), incidentId))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Маршрут incident не найден"));
        if (payload.containsKey("route_type")) {
            route.setRouteType(normalizeRouteType(payload.get("route_type")));
        }
        if (payload.containsKey("route_target")) {
            route.setRouteTarget(resolveRouteTarget(route.getRouteType(), payload.get("route_target")));
        }
        if (payload.containsKey("route_status")) {
            route.setRouteStatus(normalizeNullableText(payload.get("route_status")));
        }
        if (payload.containsKey("note")) {
            route.setNote(normalizeNullableText(payload.get("note")));
        }
        OffsetDateTime now = OffsetDateTime.now();
        route.setUpdatedAt(now);
        incidentRouteRepository.save(route);
        incident.setUpdatedAt(now);
        incidentRepository.save(incident);
        appendEvent(incident, "route_updated", "Обновлён маршрут " + route.getRouteType() + " -> " + route.getRouteTarget(), payload, actor, now);
        notifyIncidentParticipants(incident, "incident_route_updated", "Обновлён routing incident " + incident.getIncidentKey(), actor);
        incidentRouteDeliveryOutboxService.enqueueRouteReplay(incident, route.getId(), actor);
        return Map.of(
            "success", true,
            "incident", buildIncidentDetails(incident)
        );
    }

    @Transactional
    public Map<String, Object> redeliverRoute(Long incidentId, Long routeId, String actor) {
        Incident incident = requireIncident(incidentId);
        int queued = incidentRouteDeliveryOutboxService.enqueueRouteReplay(incident, routeId, actor);
        if (queued <= 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Маршрут incident не найден");
        }
        appendEvent(incident, "route_redelivery_requested", "Запрошена повторная доставка маршрута " + routeId,
            Map.of("route_id", routeId), actor, OffsetDateTime.now());
        incident.setUpdatedAt(OffsetDateTime.now());
        incidentRepository.save(incident);
        return Map.of("success", true, "queued", queued, "incident", buildIncidentDetails(incident));
    }

    @Transactional
    public Map<String, Object> redeliverFailedRoutes(Long incidentId, Integer limit, String actor) {
        Incident incident = requireIncident(incidentId);
        int safeLimit = limit == null ? 25 : limit;
        int queued = incidentRouteDeliveryOutboxService.enqueueFailedRouteReplays(incident, safeLimit, actor);
        if (queued > 0) {
            appendEvent(incident, "route_redelivery_batch_requested",
                "Запрошена повторная доставка failed routes (" + queued + ")",
                Map.of("count", queued, "limit", safeLimit), actor, OffsetDateTime.now());
            incident.setUpdatedAt(OffsetDateTime.now());
            incidentRepository.save(incident);
        }
        return Map.of("success", true, "queued", queued, "limit", safeLimit, "incident", buildIncidentDetails(incident));
    }

    private List<Map<String, Object>> listIncidentSummariesForRelation(String relationType, String relationKey) {
        String normalizedKey = "ticket".equals(relationType)
            ? LegacyTicketIdSupport.exactTicketIdOrNull(relationKey)
            : normalizeNullableText(relationKey);
        if (!StringUtils.hasText(normalizedKey)) {
            return List.of();
        }
        List<IncidentRelation> relations = incidentRelationRepository.findByRelationTypeAndRelationKeyOrderByCreatedAtDescIdDesc(
            relationType,
            normalizedKey
        );
        if (relations.isEmpty()) {
            return List.of();
        }
        List<Incident> incidents = incidentRepository.findByIdInOrderByUpdatedAtDescIdDesc(
            relations.stream()
                .map(IncidentRelation::getIncident)
                .filter(Objects::nonNull)
                .map(Incident::getId)
                .filter(Objects::nonNull)
                .distinct()
                .toList()
        );
        return buildIncidentSummaries(incidents);
    }

    private List<Incident> loadFilteredIncidents(String status, String relationType, String relationKey, String signalType) {
        if (StringUtils.hasText(relationType) && StringUtils.hasText(relationKey)) {
            String normalizedType = normalizeRelationType(relationType);
            String normalizedKey = normalizeRelationKey(relationKey, normalizedType);
            List<IncidentRelation> relations = incidentRelationRepository.findByRelationTypeAndRelationKeyOrderByCreatedAtDescIdDesc(
                normalizedType,
                normalizedKey
            );
            if (relations.isEmpty()) {
                return List.of();
            }
            List<Long> incidentIds = relations.stream()
                .map(IncidentRelation::getIncident)
                .filter(Objects::nonNull)
                .map(Incident::getId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
            List<Incident> incidents = incidentRepository.findByIdInOrderByUpdatedAtDescIdDesc(incidentIds);
            if (!StringUtils.hasText(status)) {
                return filterBySignalType(incidents, signalType);
            }
            List<Incident> filtered = new ArrayList<>();
            for (Incident incident : incidents) {
                if (status.equals(incident.getStatus()) && matchesSignalType(incident, signalType)) {
                    filtered.add(incident);
                }
            }
            return filtered;
        }
        if (StringUtils.hasText(signalType)) {
            List<Incident> incidents = incidentRepository.findBySignalTypeOrderByUpdatedAtDescIdDesc(signalType);
            if (!StringUtils.hasText(status)) {
                return incidents;
            }
            List<Incident> filtered = new ArrayList<>();
            for (Incident incident : incidents) {
                if (status.equals(incident.getStatus())) {
                    filtered.add(incident);
                }
            }
            return filtered;
        }
        if (StringUtils.hasText(status)) {
            return incidentRepository.findByStatusOrderByUpdatedAtDescIdDesc(status);
        }
        return incidentRepository.findTop200ByOrderByUpdatedAtDescIdDesc();
    }

    private List<Incident> filterBySignalType(List<Incident> incidents, String signalType) {
        if (!StringUtils.hasText(signalType) || incidents == null || incidents.isEmpty()) {
            return incidents == null ? List.of() : incidents;
        }
        List<Incident> filtered = new ArrayList<>();
        for (Incident incident : incidents) {
            if (matchesSignalType(incident, signalType)) {
                filtered.add(incident);
            }
        }
        return filtered;
    }

    private boolean matchesSignalType(Incident incident, String signalType) {
        if (!StringUtils.hasText(signalType)) {
            return true;
        }
        return incident != null
            && StringUtils.hasText(incident.getSignalType())
            && signalType.equalsIgnoreCase(incident.getSignalType().trim());
    }

    private boolean matchesQuery(Incident incident, String query) {
        if (!StringUtils.hasText(query)) {
            return true;
        }
        if (incident == null) {
            return false;
        }
        String normalized = query.trim().toLowerCase(Locale.ROOT);
        return containsIgnoreCase(incident.getIncidentKey(), normalized)
            || containsIgnoreCase(incident.getTitle(), normalized)
            || containsIgnoreCase(incident.getSummary(), normalized)
            || containsIgnoreCase(incident.getSignalKey(), normalized)
            || containsIgnoreCase(incident.getOwner(), normalized)
            || containsIgnoreCase(incident.getSource(), normalized);
    }

    private boolean containsIgnoreCase(String value, String query) {
        return StringUtils.hasText(value)
            && StringUtils.hasText(query)
            && value.toLowerCase(Locale.ROOT).contains(query);
    }

    private Incident requireIncident(Long id) {
        if (id == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Укажите incident id");
        }
        return incidentRepository.findByIdForUpdate(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Incident не найден"));
    }

    private List<Map<String, Object>> buildIncidentSummaries(List<Incident> incidents) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (int offset = 0; offset < incidents.size(); offset += IncidentSummaryBatchReader.BATCH_SIZE) {
            List<Incident> batch = incidents.subList(offset, Math.min(incidents.size(), offset + IncidentSummaryBatchReader.BATCH_SIZE));
            List<Long> ids = batch.stream().map(Incident::getId).toList();
            Map<Long, List<IncidentRelation>> relations = new LinkedHashMap<>();
            for (IncidentRelation relation : incidentRelationRepository.findByIncidentIdInOrderByIncidentIdAscPrimaryRelationDescCreatedAtAscIdAsc(ids)) {
                relations.computeIfAbsent(relation.getIncident().getId(), ignored -> new ArrayList<>()).add(relation);
            }
            Map<Long, List<IncidentRoute>> routes = new LinkedHashMap<>();
            for (IncidentRoute route : incidentRouteRepository.findByIncidentIdInOrderByIncidentIdAscCreatedAtAscIdAsc(ids)) {
                routes.computeIfAbsent(route.getIncident().getId(), ignored -> new ArrayList<>()).add(route);
            }
            Map<Long, IncidentSummaryBatchReader.Summary> summaries = summaryReader.load(batch);
            Map<Long, Map<Long, Map<String, Object>>> deliveries = incidentRouteDeliveryOutboxService.loadLatestRouteDeliverySnapshotsForIncidents(ids);
            for (Incident incident : batch) {
                var summary = summaries.get(incident.getId());
                result.add(buildIncidentSummaryPayload(incident, relations.getOrDefault(incident.getId(), List.of()),
                    summary.watcherCount(), routes.getOrDefault(incident.getId(), List.of()),
                    manualPriority(summary.priority() == null ? List.of() : List.of(summary.priority())) != null,
                    buildSignalContext(incident, summary.context() == null ? List.of() : List.of(summary.context())),
                    summary.eventCount(), deliveries.getOrDefault(incident.getId(), Map.of())));
            }
        }
        return result;
    }

    private Map<String, Object> buildIncidentSummary(Incident incident) {
        List<IncidentRelation> relations = incidentRelationRepository.findByIncidentIdOrderByPrimaryRelationDescCreatedAtAscIdAsc(incident.getId());
        List<IncidentWatcher> watchers = incidentWatcherRepository.findByIncidentIdOrderByWatcherIdentityAsc(incident.getId());
        List<IncidentRoute> routes = incidentRouteRepository.findByIncidentIdOrderByCreatedAtAscIdAsc(incident.getId());
        List<IncidentEvent> events = incidentEventRepository.findByIncidentIdOrderByCreatedAtAscIdAsc(incident.getId());
        Map<Long, Map<String, Object>> routeDeliverySnapshots = incidentRouteDeliveryOutboxService.loadLatestRouteDeliverySnapshots(incident.getId());
        return buildIncidentSummaryPayload(incident, relations, watchers.size(), routes, manualPriority(events) != null,
            buildSignalContext(incident, events), events.size(), routeDeliverySnapshots);
    }

    private Map<String, Object> buildIncidentSummaryPayload(Incident incident, List<IncidentRelation> relations,
            int watcherCount, List<IncidentRoute> routes, boolean manual, Map<String, Object> signalContext,
            int eventCount, Map<Long, Map<String, Object>> routeDeliverySnapshots) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", incident.getId());
        payload.put("incident_key", incident.getIncidentKey());
        payload.put("title", incident.getTitle());
        payload.put("summary", incident.getSummary() == null ? "" : incident.getSummary());
        payload.put("status", incident.getStatus());
        payload.put("severity", incident.getSeverity());
        payload.put("severity_mode", manual ? "manual" : "automatic");
        payload.put("source", incident.getSource() == null ? "" : incident.getSource());
        payload.put("owner", incident.getOwner() == null ? "" : incident.getOwner());
        payload.put("signal_type", incident.getSignalType() == null ? "" : incident.getSignalType());
        payload.put("signal_key", incident.getSignalKey() == null ? "" : incident.getSignalKey());
        payload.put("updated_at", incident.getUpdatedAt() != null ? incident.getUpdatedAt().toString() : null);
        payload.put("created_at", incident.getCreatedAt() != null ? incident.getCreatedAt().toString() : null);
        payload.put("acknowledged_at", incident.getAcknowledgedAt() != null ? incident.getAcknowledgedAt().toString() : null);
        payload.put("resolved_at", incident.getResolvedAt() != null ? incident.getResolvedAt().toString() : null);
        payload.put("relation_count", relations.size());
        payload.put("watcher_count", watcherCount);
        payload.put("route_count", routes.size());
        payload.put("failed_route_count", routes.stream()
            .filter(route -> {
                Map<String, Object> snapshot = routeDeliverySnapshots.get(route.getId());
                return snapshot != null && "failed".equals(String.valueOf(snapshot.get("status")));
            })
            .count());
        payload.put("event_count", eventCount);
        payload.put("signal_context", signalContext);
        payload.put("relations", relations.stream().map(this::toRelationPayload).toList());
        payload.put("routes", routes.stream().map(route -> toRoutePayload(route, routeDeliverySnapshots.get(route.getId()))).toList());
        return payload;
    }

    private void rejectReservedEventType(String eventType) {
        if (PRIORITY_OVERRIDE_EVENT.equals(eventType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Приоритет изменяется через поле приоритета инцидента, не через комментарий.");
        }
    }

    private String manualPriority(List<IncidentEvent> events) {
        if (events == null) return null;
        return events.stream().filter(event -> PRIORITY_OVERRIDE_EVENT.equals(event.getEventType()))
            .max(java.util.Comparator.comparingLong(event -> event.getId() == null ? 0L : event.getId()))
            .map(this::parseIncidentEventPayload)
            .map(payload -> normalizeSeverity(payload.get("severity"), null)).orElse(null);
    }

    private Map<String, Object> buildIncidentDetails(Incident incident) {
        LinkedHashMap<String, Object> payload = new LinkedHashMap<>(buildIncidentSummary(incident));
        payload.put("description", incident.getDescription() == null ? "" : incident.getDescription());
        payload.put("signal_type", incident.getSignalType() == null ? "" : incident.getSignalType());
        payload.put("signal_key", incident.getSignalKey() == null ? "" : incident.getSignalKey());
        payload.put("created_by", incident.getCreatedBy() == null ? "" : incident.getCreatedBy());
        Map<Long, Map<String, Object>> routeDeliverySnapshots = incidentRouteDeliveryOutboxService.loadLatestRouteDeliverySnapshots(incident.getId());
        payload.put("watchers", incidentWatcherRepository.findByIncidentIdOrderByWatcherIdentityAsc(incident.getId()).stream()
            .map(this::toWatcherPayload)
            .toList());
        payload.put("routes", incidentRouteRepository.findByIncidentIdOrderByCreatedAtAscIdAsc(incident.getId()).stream()
            .map(route -> toRoutePayload(route, routeDeliverySnapshots.get(route.getId())))
            .toList());
        List<IncidentEvent> events = incidentEventRepository.findByIncidentIdOrderByCreatedAtAscIdAsc(incident.getId());
        payload.put("events", events.stream()
            .map(this::toEventPayload)
            .toList());
        payload.put("signal_context", buildSignalContext(incident, events));
        return payload;
    }

    private Map<String, Object> buildSignalContext(Incident incident, List<IncidentEvent> events) {
        String signalType = normalizeNullableText(incident != null ? incident.getSignalType() : null);
        if (!StringUtils.hasText(signalType)) {
            return Map.of();
        }

        LinkedHashMap<String, Object> context = new LinkedHashMap<>();
        context.put("signal_type", signalType);
        context.put("signal_key", incident.getSignalKey() == null ? "" : incident.getSignalKey());
        context.put("severity", incident.getSeverity() == null ? "" : incident.getSeverity());

        Map<String, Object> latestPayload = latestSignalEventPayload(signalType, events);
        if (latestPayload.isEmpty()) {
            return context;
        }

        copySignalContextValue(context, latestPayload, "signal_family", "family");
        copySignalContextValue(context, latestPayload, "incident_context_version", "context_version");
        copySignalContextValue(context, latestPayload, "incident_reason", "reason");
        copySignalContextValue(context, latestPayload, "incident_status_label", "status_label");
        copySignalContextValue(context, latestPayload, "incident_severity_policy", "severity_policy");
        copySignalContextValue(context, latestPayload, "incident_severity_reason", "severity_reason");
        copySignalContextValue(context, latestPayload, "incident_next_action", "next_action");
        copySignalContextValue(context, latestPayload, "incident_warning_handling", "warning_handling");
        copySignalContextValue(context, latestPayload, "incident_escalates_to_workbench", "escalates_to_workbench");
        copySignalContextValue(context, latestPayload, "status_level", "status_level");
        copySignalContextValue(context, latestPayload, "last_status", "last_status");
        copySignalContextValue(context, latestPayload, "entry_key", "entry_key");
        copySignalContextValue(context, latestPayload, "display_name", "display_name");
        copySignalContextValue(context, latestPayload, "integration_kind", "integration_kind");
        copySignalContextValue(context, latestPayload, "credential_kind", "credential_kind");
        copySignalContextValue(context, latestPayload, "source_type", "source_type");
        copySignalContextValue(context, latestPayload, "source_ref", "source_ref");
        copySignalContextValue(context, latestPayload, "source_present", "source_present");
        copySignalContextValue(context, latestPayload, "secret_present", "secret_present");
        copySignalContextValue(context, latestPayload, "expires_at", "expires_at");
        copySignalContextValue(context, latestPayload, "rotated_at", "rotated_at");
        copySignalContextValue(context, latestPayload, "next_rotation_due_at", "next_rotation_due_at");
        copySignalContextValue(context, latestPayload, "rotation_interval_days", "rotation_interval_days");
        copySignalContextValue(context, latestPayload, "owner_name", "owner_name");
        copySignalContextValue(context, latestPayload, "note", "note");
        copySignalContextValue(context, latestPayload, "last_checked_at", "last_checked_at");
        copySignalContextValue(context, latestPayload, "last_seen_at", "last_seen_at");
        return context;
    }

    private Map<String, Object> latestSignalEventPayload(String signalType, List<IncidentEvent> events) {
        if (events == null || events.isEmpty()) {
            return Map.of();
        }

        Map<String, Object> compatibilityFallback = null;
        for (int index = events.size() - 1; index >= 0; index--) {
            Map<String, Object> payload = parseIncidentEventPayload(events.get(index));
            if (payload.isEmpty()) {
                continue;
            }

            String signalFamily = normalizeNullableText(payload.get("signal_family"));
            if (StringUtils.hasText(signalFamily) && signalFamily.equalsIgnoreCase(signalType)) {
                return payload;
            }

            if (compatibilityFallback == null
                && (payload.containsKey("incident_reason") || payload.containsKey("incident_severity_reason"))) {
                compatibilityFallback = payload;
            }
        }

        return compatibilityFallback == null ? Map.of() : compatibilityFallback;
    }

    private Map<String, Object> parseIncidentEventPayload(IncidentEvent event) {
        if (event == null || !StringUtils.hasText(event.getPayloadJson())) {
            return Map.of();
        }
        try {
            Object parsed = objectMapper.readValue(event.getPayloadJson(), Object.class);
            return normalizeMetadata(parsed);
        } catch (JsonProcessingException ex) {
            return Map.of();
        }
    }

    private void copySignalContextValue(Map<String, Object> target,
                                        Map<String, Object> source,
                                        String sourceKey,
                                        String targetKey) {
        if (source.containsKey(sourceKey)) {
            target.put(targetKey, source.get(sourceKey));
        }
    }

    private Map<String, Object> toRelationPayload(IncidentRelation relation) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", relation.getId());
        payload.put("relation_type", relation.getRelationType());
        payload.put("relation_key", relation.getRelationKey());
        payload.put("relation_label", relation.getRelationLabel() == null ? "" : relation.getRelationLabel());
        payload.put("primary", Boolean.TRUE.equals(relation.getPrimaryRelation()));
        payload.put("created_at", relation.getCreatedAt() != null ? relation.getCreatedAt().toString() : null);
        payload.put("created_by", relation.getCreatedBy() == null ? "" : relation.getCreatedBy());
        return payload;
    }

    private Map<String, Object> toWatcherPayload(IncidentWatcher watcher) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", watcher.getId());
        payload.put("watcher_identity", watcher.getWatcherIdentity());
        payload.put("added_at", watcher.getAddedAt() != null ? watcher.getAddedAt().toString() : null);
        payload.put("added_by", watcher.getAddedBy() == null ? "" : watcher.getAddedBy());
        return payload;
    }

    private Map<String, Object> toRoutePayload(IncidentRoute route,
                                               Map<String, Object> deliverySnapshot) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", route.getId());
        payload.put("route_type", route.getRouteType());
        payload.put("route_target", route.getRouteTarget());
        payload.put("route_status", route.getRouteStatus() == null ? "" : route.getRouteStatus());
        payload.put("note", route.getNote() == null ? "" : route.getNote());
        payload.put("created_at", route.getCreatedAt() != null ? route.getCreatedAt().toString() : null);
        payload.put("updated_at", route.getUpdatedAt() != null ? route.getUpdatedAt().toString() : null);
        payload.put("delivery", deliverySnapshot == null ? Map.of() : deliverySnapshot);
        return payload;
    }

    private Map<String, Object> toEventPayload(IncidentEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", event.getId());
        payload.put("event_type", event.getEventType());
        payload.put("event_text", event.getEventText());
        payload.put("actor", event.getActor() == null ? "" : event.getActor());
        payload.put("payload_json", event.getPayloadJson() == null ? "" : event.getPayloadJson());
        payload.put("created_at", event.getCreatedAt() != null ? event.getCreatedAt().toString() : null);
        return payload;
    }

    private void syncRelations(Incident incident, Map<String, Object> payload, String actor) {
        List<RelationDraft> relations = extractRelations(payload);
        if (relations.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Incident должен быть связан хотя бы с одним dialog/task/object.");
        }
        incidentRelationRepository.deleteByIncidentId(incident.getId());
        OffsetDateTime now = OffsetDateTime.now();
        boolean primaryAssigned = false;
        for (RelationDraft relation : relations) {
            validateRelation(relation);
            IncidentRelation entity = new IncidentRelation();
            entity.setIncident(incident);
            entity.setRelationType(relation.relationType());
            entity.setRelationKey(relation.relationKey());
            entity.setRelationLabel(resolveRelationLabel(relation));
            entity.setMetadataJson(writeJson(relation.metadata()));
            boolean primary = !primaryAssigned && (relation.primary() || relations.size() == 1);
            entity.setPrimaryRelation(primary);
            entity.setCreatedAt(now);
            entity.setCreatedBy(normalizeNullableIdentity(actor));
            incidentRelationRepository.save(entity);
            if (primary) {
                primaryAssigned = true;
            }
        }
    }

    private void syncWatchers(Incident incident, Collection<String> watchers, String actor) {
        incidentWatcherRepository.deleteByIncidentId(incident.getId());
        OffsetDateTime now = OffsetDateTime.now();
        for (String watcher : sanitizeIdentities(watchers)) {
            IncidentWatcher entity = new IncidentWatcher();
            entity.setIncident(incident);
            entity.setWatcherIdentity(watcher);
            entity.setAddedAt(now);
            entity.setAddedBy(normalizeNullableIdentity(actor));
            incidentWatcherRepository.save(entity);
        }
    }

    private void syncRoutes(Incident incident, List<RouteDraft> routes, OffsetDateTime now) {
        List<IncidentRoute> existing = incidentRouteRepository.findByIncidentIdOrderByCreatedAtAscIdAsc(incident.getId());
        if (!existing.isEmpty()) {
            incidentRouteRepository.deleteAll(existing);
        }
        for (RouteDraft route : routes) {
            IncidentRoute entity = new IncidentRoute();
            entity.setIncident(incident);
            String routeType = normalizeRouteType(route.routeType());
            entity.setRouteType(routeType);
            entity.setRouteTarget(resolveRouteTarget(routeType, route.routeTarget()));
            entity.setRouteStatus(normalizeNullableText(route.routeStatus()));
            entity.setNote(normalizeNullableText(route.note()));
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            incidentRouteRepository.save(entity);
        }
    }

    private List<RelationDraft> extractRelations(Map<String, Object> payload) {
        List<RelationDraft> relations = new ArrayList<>();
        if (payload == null) {
            return relations;
        }
        Object rawRelations = payload.get("relations");
        if (rawRelations instanceof List<?> list) {
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> rawMap)) {
                    continue;
                }
                String relationType = normalizeRelationType(rawMap.get("relation_type"));
                relations.add(new RelationDraft(
                    relationType,
                    requiredRelationKey(rawMap.get("relation_key"), relationType),
                    normalizeNullableText(rawMap.get("relation_label")),
                    parseBoolean(rawMap.get("primary")),
                    normalizeMetadata(rawMap.get("metadata"))
                ));
            }
        }
        addScalarRelations(relations, payload.get("ticket_id"), "ticket", null);
        addScalarRelations(relations, payload.get("ticket_ids"), "ticket", null);
        addScalarRelations(relations, payload.get("task_id"), "task", null);
        addScalarRelations(relations, payload.get("task_ids"), "task", null);
        addScalarRelations(relations, payload.get("object_passport_id"), "object_passport", null);
        addScalarRelations(relations, payload.get("object_passport_ids"), "object_passport", null);
        LinkedHashMap<String, RelationDraft> unique = new LinkedHashMap<>();
        for (RelationDraft relation : relations) {
            String key = relation.relationType() + "::" + relation.relationKey();
            unique.putIfAbsent(key, relation);
        }
        return new ArrayList<>(unique.values());
    }

    private void addScalarRelations(List<RelationDraft> target, Object raw, String relationType, String relationLabel) {
        if (raw == null) {
            return;
        }
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                String relationKey = normalizeRelationKey(item, relationType);
                if (StringUtils.hasText(relationKey)) {
                    target.add(new RelationDraft(relationType, relationKey, relationLabel, target.isEmpty(), Map.of()));
                }
            }
            return;
        }
        String relationKey = normalizeRelationKey(raw, relationType);
        if (StringUtils.hasText(relationKey)) {
            target.add(new RelationDraft(relationType, relationKey, relationLabel, target.isEmpty(), Map.of()));
        }
    }

    private List<String> extractWatchers(Map<String, Object> payload) {
        Object raw = payload == null ? null : payload.get("watchers");
        if (raw == null) {
            return List.of();
        }
        if (raw instanceof List<?> list) {
            List<String> watchers = new ArrayList<>();
            for (Object item : list) {
                String watcher = normalizeNullableIdentity(item);
                if (watcher != null) {
                    watchers.add(watcher);
                }
            }
            return watchers;
        }
        String watcher = normalizeNullableIdentity(raw);
        return watcher == null ? List.of() : List.of(watcher);
    }

    private List<RouteDraft> extractRoutes(Map<String, Object> payload) {
        Object raw = payload == null ? null : payload.get("routes");
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<RouteDraft> routes = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> rawMap)) {
                continue;
            }
            routes.add(new RouteDraft(
                normalizeNullableText(rawMap.get("route_type")),
                rawMap.get("route_target") == null ? null : String.valueOf(rawMap.get("route_target")),
                normalizeNullableText(rawMap.get("route_status")),
                normalizeNullableText(rawMap.get("note"))
            ));
        }
        return routes;
    }

    private void validateRelation(RelationDraft relation) {
        if (relation == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректная связь incident.");
        }
        String relationType = normalizeRelationType(relation.relationType());
        String relationKey = requiredRelationKey(relation.relationKey(), relationType);
        relatedObjects.validateSelection(relationType, relationKey);
        switch (relationType) {
            case "ticket" -> {
                if (ticketRepository.findUniqueByLegacyTicketId(relationKey).isEmpty()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Диалог " + relationKey + " не найден для incident.");
                }
            }
            case "task" -> {
                Long taskId = parseLong(relationKey);
                if (taskId == null || !taskRepository.existsById(taskId)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Задача " + relationKey + " не найдена для incident.");
                }
            }
            case "object_passport" -> {
                Long passportId = parseLong(relationKey);
                if (passportId == null || !objectPassportExists(passportId)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Паспорт объекта " + relationKey + " не найден для incident.");
                }
            }
            case "external_object" -> { /* The catalog lookup and authorization above are mandatory. */ }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Неподдерживаемый relation type incident: " + relationType);
        }
    }

    private boolean objectPassportExists(Long passportId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM object_passports WHERE id = ?",
            Integer.class,
            passportId
        );
        return count != null && count > 0;
    }

    private String resolveRelationLabel(RelationDraft relation) {
        if (relation == null) {
            return null;
        }
        if ("external_object".equals(relation.relationType())) {
            return relatedObjects.selectionLabel("external_object", relation.relationKey());
        }
        if (StringUtils.hasText(relation.relationLabel())) {
            return relation.relationLabel();
        }
        return switch (relation.relationType()) {
            case "ticket" -> "Dialog " + relation.relationKey();
            case "task" -> resolveTaskLabel(relation.relationKey());
            case "object_passport" -> resolveObjectPassportLabel(relation.relationKey());
            default -> relation.relationKey();
        };
    }

    private String resolveTaskLabel(String relationKey) {
        try{return relatedObjects.selectionLabel("task",relationKey);}
        catch(org.springframework.security.access.AccessDeniedException|ResponseStatusException denied){return "Недоступная задача";}
    }

    private String resolveObjectPassportLabel(String relationKey) {
        Long passportId = parseLong(relationKey);
        if (passportId == null) {
            return "Passport #" + relationKey;
        }
        Map<String, Object> payload = jdbcTemplate.query(
            """
                SELECT p.id, p.passport_number, o.name
                  FROM object_passports p
                  LEFT JOIN objects o ON o.id = p.object_id
                 WHERE p.id = ?
                 LIMIT 1
                """,
            rs -> {
                if (!rs.next()) {
                    return null;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", rs.getLong("id"));
                row.put("passport_number", rs.getString("passport_number"));
                row.put("name", rs.getString("name"));
                return row;
            },
            passportId
        );
        if (payload == null) {
            return "Passport #" + passportId;
        }
        String name = normalizeNullableText(payload.get("name"));
        if (StringUtils.hasText(name)) {
            return name;
        }
        String passportNumber = normalizeNullableText(payload.get("passport_number"));
        if (StringUtils.hasText(passportNumber)) {
            return passportNumber;
        }
        return "Passport #" + passportId;
    }

    private List<String> loadWatcherIdentities(Long incidentId) {
        return incidentWatcherRepository.findByIncidentIdOrderByWatcherIdentityAsc(incidentId).stream()
            .map(IncidentWatcher::getWatcherIdentity)
            .filter(StringUtils::hasText)
            .map(value -> value.toLowerCase(Locale.ROOT))
            .distinct()
            .toList();
    }

    private void appendEvent(Incident incident,
                             String eventType,
                             String eventText,
                             Object payload,
                             String actor,
                             OffsetDateTime createdAt) {
        IncidentEvent event = new IncidentEvent();
        event.setIncident(incident);
        event.setEventType(normalizeEventType(eventType));
        event.setEventText(requiredText(eventText, "Укажите текст события incident."));
        event.setPayloadJson(writeJson(payload));
        event.setActor(normalizeNullableIdentity(actor));
        event.setCreatedAt(createdAt != null ? createdAt : OffsetDateTime.now());
        incidentEventRepository.save(event);
    }

    private void notifyIncidentParticipants(Incident incident, String event, String text, String actor) {
        if (monitoringPolicy != null && monitoringPolicy.isSignalSuppressed(incident.getSignalType(), incident.getSignalKey())) return;
        if (!OperationalNotificationPolicy.allowsIncidentNotification(incident, event)) {
            return;
        }
        Set<String> recipients = new LinkedHashSet<>();
        if (StringUtils.hasText(incident.getOwner())) {
            recipients.add(incident.getOwner().toLowerCase(Locale.ROOT));
        }
        recipients.addAll(loadWatcherIdentities(incident.getId()));
        if (recipients.isEmpty()) {
            return;
        }
        notificationRoutingService.notify(
            "incidents",
            event,
            recipients,
            text,
            "/incidents?incidentId=" + incident.getId(),
            actor
        );
    }

    private Set<String> sanitizeIdentities(Collection<String> raw) {
        if (raw == null) {
            return Set.of();
        }
        Set<String> values = new LinkedHashSet<>();
        for (String item : raw) {
            String normalized = normalizeNullableIdentity(item);
            if (normalized != null) {
                values.add(normalized);
            }
        }
        return values;
    }

    private Map<String, Object> normalizeMetadata(Object raw) {
        if (raw instanceof Map<?, ?> map) {
            Map<String, Object> payload = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() == null) {
                    continue;
                }
                payload.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            return payload;
        }
        return Map.of();
    }

    private String writeJson(Object payload) {
        if (payload == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Не удалось сериализовать incident payload", ex);
        }
    }

    private String normalizeStatus(Object raw, String fallback) {
        String normalized = normalizeNullableText(raw);
        if (!StringUtils.hasText(normalized)) {
            return fallback;
        }
        String lowered = normalized.toLowerCase(Locale.ROOT);
        if (!STATUSES.contains(lowered)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Неподдерживаемый статус incident: " + normalized);
        }
        return lowered;
    }

    private String normalizeSeverity(Object raw, String fallback) {
        String normalized = normalizeNullableText(raw);
        if (!StringUtils.hasText(normalized)) {
            return fallback;
        }
        String lowered = normalized.toLowerCase(Locale.ROOT);
        if (!SEVERITIES.contains(lowered)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Неподдерживаемая критичность incident: " + normalized);
        }
        return lowered;
    }

    private String normalizeRelationType(Object raw) {
        String normalized = normalizeNullableText(raw);
        if (!StringUtils.hasText(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Укажите relation type incident.");
        }
        String lowered = normalized.toLowerCase(Locale.ROOT);
        if (!RELATION_TYPES.contains(lowered)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Неподдерживаемый relation type incident: " + normalized);
        }
        return lowered;
    }

    private String normalizeEventType(Object raw) {
        String normalized = normalizeNullableText(raw);
        return StringUtils.hasText(normalized) ? normalized.toLowerCase(Locale.ROOT) : "comment";
    }

    private String normalizeRouteType(Object raw) {
        String normalized = normalizeNullableText(raw);
        if (!StringUtils.hasText(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Укажите тип маршрута incident.");
        }
        String lowered = normalized.toLowerCase(Locale.ROOT);
        String canonical = switch (lowered) {
            case "operator", "operators", "all_operators" -> "all_operators";
            default -> lowered;
        };
        if (!ROUTE_TYPES.contains(canonical)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Неподдерживаемый route type incident: " + normalized);
        }
        return canonical;
    }

    private String resolveRouteTarget(String routeType,
                                      Object rawRouteTarget) {
        if ("all_operators".equals(normalizeNullableText(routeType))) {
            return "all_operators";
        }
        String target = requiredText(rawRouteTarget, "Укажите цель маршрута incident.");
        return "user".equals(normalizeNullableText(routeType)) ? String.valueOf(rawRouteTarget) : target;
    }

    private boolean isResolvedStatus(String status) {
        return "resolved".equals(status) || "closed".equals(status);
    }

    private boolean parseBoolean(Object raw) {
        if (raw instanceof Boolean bool) {
            return bool;
        }
        if (raw instanceof Number number) {
            return number.intValue() != 0;
        }
        String normalized = normalizeNullableText(raw);
        return normalized != null && !"false".equalsIgnoreCase(normalized) && !"0".equals(normalized);
    }

    private Long parseLong(Object raw) {
        String value = normalizeNullableText(raw);
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String requiredText(Object raw, String message) {
        String normalized = normalizeNullableText(raw);
        if (!StringUtils.hasText(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        return normalized;
    }

    private String requiredRelationKey(Object raw, String relationType) {
        String key = normalizeRelationKey(raw, relationType);
        if (!StringUtils.hasText(key)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Укажите ключ связи incident.");
        }
        return key;
    }

    private String normalizeRelationKey(Object raw, String relationType) {
        if ("ticket".equals(relationType)) {
            return raw == null ? null : LegacyTicketIdSupport.exactTicketIdOrNull(String.valueOf(raw));
        }
        return normalizeNullableText(raw);
    }

    private String normalizeNullableText(Object raw) {
        if (raw == null) {
            return null;
        }
        String value = String.valueOf(raw).trim();
        return value.isEmpty() ? null : value;
    }

    private String normalizeRequiredIdentity(Object raw, String message) {
        String normalized = normalizeNullableIdentity(raw);
        if (!StringUtils.hasText(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        return normalized;
    }

    private String normalizeNullableIdentity(Object raw) {
        String value = raw == null ? null : String.valueOf(raw);
        return value == null || value.trim().isEmpty() ? null : value.toLowerCase(Locale.ROOT);
    }

    private record RelationDraft(String relationType,
                                 String relationKey,
                                 String relationLabel,
                                 boolean primary,
                                 Map<String, Object> metadata) {
    }

    private record RouteDraft(String routeType,
                              String routeTarget,
                              String routeStatus,
                              String note) {
    }
}
