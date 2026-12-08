package com.example.panel.service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Bounded keyset reads; IDs keep paging stable when comments are added or edited. */
@Service
@Transactional
public class TaskCommentReadService {
    public record Window(List<Map<String, Object>> items, boolean hasMore, String beforeId) {}
    private final JdbcTemplate jdbc;
    private final SharedWorkAccessService access;

    public TaskCommentReadService(JdbcTemplate jdbc, SharedWorkAccessService access) {
        this.jdbc = jdbc; this.access = access;
    }

    public Window read(long taskId, Long beforeId, Authentication actor) {
        access.require(SharedWorkAccessService.Kind.TASK, taskId, SharedWorkAccessService.Access.READ, actor);
        if (beforeId != null && beforeId <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректный курсор сообщений");
        boolean administrator = access.isSystemAdministrator(actor);
        String identity = actor == null ? null : actor.getName();
        String query = "SELECT id,author,html,created_at FROM task_comments WHERE task_id=?"
            + (beforeId == null ? "" : " AND id<?") + " ORDER BY id DESC LIMIT 21";
        Object[] args = beforeId == null ? new Object[]{taskId} : new Object[]{taskId, beforeId};
        List<Map<String, Object>> rows = jdbc.query(query, (rs, row) -> {
            Map<String, Object> item = new HashMap<>();
            item.put("id", rs.getLong("id")); item.put("author", rs.getString("author"));
            item.put("html", rs.getString("html"));
            var created = rs.getObject("created_at", OffsetDateTime.class);
            item.put("created_at", created == null ? "" : created.toString());
            item.put("can_edit", administrator || (identity != null && identity.equals(rs.getString("author"))));
            return item;
        }, args);
        boolean more = rows.size() > 20;
        var items = new ArrayList<>(rows.subList(0, Math.min(20, rows.size())));
        Collections.reverse(items);
        String cursor = items.isEmpty() ? null : items.getFirst().get("id").toString();
        return new Window(List.copyOf(items), more, cursor);
    }
}
