package com.example.panel.service;

import com.example.panel.entity.Incident;
import com.example.panel.entity.IncidentEvent;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** Reads counts and only the events needed by summaries. Full history remains a detail operation. */
final class IncidentSummaryBatchReader {
    static final int BATCH_SIZE = 128;
    private static final int EVENT_PAGE_SIZE = 32;
    private final NamedParameterJdbcTemplate jdbc;
    private final Function<IncidentEvent, Map<String, Object>> parse;
    private final Function<Object, String> normalize;

    record Summary(int eventCount, int watcherCount, IncidentEvent priority, IncidentEvent context) {}

    IncidentSummaryBatchReader(JdbcTemplate jdbc, Function<IncidentEvent, Map<String, Object>> parse,
                               Function<Object, String> normalize) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
        this.parse = parse;
        this.normalize = normalize;
    }

    Map<Long, Summary> load(List<Incident> incidents) {
        Map<Long, State> states = new LinkedHashMap<>();
        for (Incident incident : incidents) states.put(incident.getId(), new State(incident));
        if (states.isEmpty()) return Map.of();
        var args = new MapSqlParameterSource("ids", new ArrayList<>(states.keySet()));
        jdbc.query("""
            SELECT owner.id, (SELECT count(*) FROM incident_events e WHERE e.incident_id=owner.id) AS event_count,
                (SELECT max(e.id) FROM incident_events e WHERE e.incident_id=owner.id) AS max_event_id,
                (SELECT count(*) FROM incident_watchers w WHERE w.incident_id=owner.id) AS watcher_count,
                priority.id AS priority_id, priority.payload_json AS priority_payload
            FROM incidents owner
            LEFT JOIN LATERAL (SELECT e.id,e.payload_json FROM incident_events e
                WHERE e.incident_id=owner.id AND e.event_type='priority_override' ORDER BY e.id DESC LIMIT 1) priority ON TRUE
            WHERE owner.id IN (:ids)
            """, args, rs -> {
                State state = states.get(rs.getLong("id"));
                state.eventCount = Math.toIntExact(rs.getLong("event_count"));
                state.watcherCount = Math.toIntExact(rs.getLong("watcher_count"));
                state.maxId = rs.getObject("max_event_id", Long.class);
                Long priorityId = rs.getObject("priority_id", Long.class);
                if (priorityId != null) {
                    state.priority = event(priorityId, null, rs.getString("priority_payload"));
                    state.priority.setEventType("priority_override");
                }
            });
        List<State> pending = states.values().stream()
            .filter(state -> state.maxId != null && normalize.apply(state.incident.getSignalType()) != null).toList();
        int pageSize = 1;
        while (!pending.isEmpty()) {
            List<String> wanted = new ArrayList<>();
            var parameters = new MapSqlParameterSource("limit", pageSize);
            for (int i = 0; i < pending.size(); i++) {
                State state = pending.get(i);
                state.rows = 0;
                wanted.add("(:owner"+i+",CAST(:cursor"+i+" AS boolean),CAST(:stamp"+i+" AS timestamptz),CAST(:id"+i+" AS bigint),:max"+i+")");
                parameters.addValue("owner"+i, state.incident.getId()).addValue("cursor"+i, state.cursor)
                    .addValue("stamp"+i, state.createdAt).addValue("id"+i, state.id).addValue("max"+i, state.maxId);
            }
            // Reverse exactly the old ASC(created_at NULLS LAST, id) order, including legacy NULL timestamps.
            String sql = "WITH wanted(owner_id,has_cursor,stamp,event_id,max_id) AS (VALUES "
                + String.join(",", wanted) + """
                ) SELECT wanted.owner_id,e.id,e.created_at,e.payload_json
                FROM wanted CROSS JOIN LATERAL (
                    SELECT entry.id,entry.created_at,entry.payload_json FROM incident_events entry
                    WHERE entry.incident_id=wanted.owner_id AND entry.id<=wanted.max_id
                      AND (NOT wanted.has_cursor
                        OR (wanted.stamp IS NULL AND (entry.created_at IS NOT NULL OR entry.id<wanted.event_id))
                        OR (wanted.stamp IS NOT NULL AND (entry.created_at<wanted.stamp
                            OR (entry.created_at=wanted.stamp AND entry.id<wanted.event_id))))
                    ORDER BY entry.created_at DESC NULLS FIRST,entry.id DESC LIMIT :limit
                ) e ORDER BY wanted.owner_id,e.created_at DESC NULLS FIRST,e.id DESC
                """;
            jdbc.query(sql, parameters, rs -> {
                State state = states.get(rs.getLong("owner_id"));
                state.rows++;
                if (state.match != null) return;
                state.id = rs.getLong("id");
                state.createdAt = rs.getObject("created_at", OffsetDateTime.class);
                state.cursor = true;
                IncidentEvent event = event(state.id, state.createdAt, rs.getString("payload_json"));
                Map<String, Object> payload = parse.apply(event);
                if (payload.isEmpty()) return;
                String family = normalize.apply(payload.get("signal_family"));
                if (family != null && family.equalsIgnoreCase(normalize.apply(state.incident.getSignalType()))) {
                    state.match = event;
                } else if (state.fallback == null
                    && (payload.containsKey("incident_reason") || payload.containsKey("incident_severity_reason"))) {
                    state.fallback = event;
                }
            });
            final int fetched = pageSize;
            pending = pending.stream().filter(state -> state.match == null && state.rows == fetched).toList();
            pageSize = EVENT_PAGE_SIZE;
        }
        Map<Long, Summary> result = new LinkedHashMap<>();
        states.forEach((id, state) -> result.put(id, new Summary(state.eventCount, state.watcherCount,
            state.priority, state.match != null ? state.match : state.fallback)));
        return result;
    }

    private static IncidentEvent event(long id, OffsetDateTime createdAt, String payload) {
        IncidentEvent event = new IncidentEvent();
        event.setId(id); event.setCreatedAt(createdAt); event.setPayloadJson(payload);
        return event;
    }

    private static final class State {
        final Incident incident;
        int eventCount, watcherCount, rows;
        Long maxId, id;
        OffsetDateTime createdAt;
        boolean cursor;
        IncidentEvent priority, match, fallback;
        State(Incident incident) { this.incident = incident; }
    }
}
