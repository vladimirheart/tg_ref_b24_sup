package com.example.panel.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;

/** Count and ordered thin keys share a PostgreSQL statement snapshot. */
final class IncidentListPageReader {
    private final JdbcTemplate jdbc;

    IncidentListPageReader(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    record Page(List<Long> ids, long total, long page, int pageSize) {
        long totalPages() { return Math.max(1, (total + pageSize - 1) / pageSize); }
    }
    private record Row(Long id, long total, long page) {}

    Page load(String status, String severity, String relationType, String relationKey,
              String query, String signalType, Integer limit, Integer requestedPage, Integer pageSize) {
        Integer requestedSize = pageSize != null ? pageSize : limit;
        int size = requestedSize == null || requestedSize <= 0 ? 20 : Math.min(requestedSize, 200);
        long page = requestedPage == null || requestedPage <= 0 ? 1 : requestedPage;
        var predicates = new ArrayList<String>();
        var args = new ArrayList<Object>();
        if (status != null) { predicates.add("i.status = ?"); args.add(status); }
        if (severity != null) { predicates.add("i.severity = ?"); args.add(severity); }
        if (signalType != null) {
            predicates.add("lower(btrim(i.signal_type)) = ?"); args.add(signalType.toLowerCase(Locale.ROOT));
        }
        if (relationType != null && relationKey != null) {
            predicates.add("EXISTS (SELECT 1 FROM incident_relations r WHERE r.incident_id=i.id AND r.relation_type=? AND r.relation_key=?)");
            args.add(relationType); args.add(relationKey);
        }
        if (query != null) {
            String pattern = "%" + query.toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            var search = new ArrayList<String>();
            for (String column : List.of("incident_key", "title", "summary", "signal_key", "owner", "source")) {
                search.add("lower(COALESCE(i." + column + ", '')) LIKE ? ESCAPE '!'"); args.add(pattern);
            }
            predicates.add("(" + String.join(" OR ", search) + ")");
        }
        String where = predicates.isEmpty() ? "TRUE" : String.join(" AND ", predicates);
        args.add(page); args.add(size); args.add(size); args.add(size); args.add(size);
        var rows = jdbc.query("""
            WITH filtered AS NOT MATERIALIZED (
                SELECT i.id, i.updated_at FROM incidents i WHERE %s
            ), totals AS (SELECT COUNT(*) AS total FROM filtered), bounds AS (
                SELECT total, LEAST(?::bigint, GREATEST(1::bigint, (total + ? - 1) / ?)) AS page FROM totals
            ), selected AS (
                SELECT id, updated_at FROM filtered ORDER BY updated_at DESC, id DESC
                LIMIT ? OFFSET (SELECT (page - 1) * ? FROM bounds)
            )
            SELECT s.id, b.total, b.page FROM bounds b LEFT JOIN selected s ON TRUE
            ORDER BY s.updated_at DESC, s.id DESC
            """.formatted(where), (rs, row) -> new Row(rs.getObject("id", Long.class), rs.getLong("total"), rs.getLong("page")), args.toArray());
        if (rows.isEmpty()) return new Page(List.of(), 0, 1, size);
        return new Page(rows.stream().map(Row::id).filter(java.util.Objects::nonNull).toList(), rows.getFirst().total(), rows.getFirst().page(), size);
    }
}
