package com.example.panel.service;

import com.example.panel.model.dialog.DialogChannelStat;
import com.example.panel.model.dialog.DialogListItem;
import com.example.panel.model.dialog.DialogListPage;
import com.example.panel.model.dialog.DialogListQuery;
import com.example.panel.model.dialog.DialogMyDialogs;
import com.example.panel.model.dialog.DialogSummary;
import com.example.panel.support.JdbcSchemaInspector;
import com.example.panel.support.PanelTimestampSqlSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class DialogLookupReadService {

    private static final Logger log = LoggerFactory.getLogger(DialogLookupReadService.class);
    private static final DateTimeFormatter REQUEST_NUMBER_ISO_DATE_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter REQUEST_NUMBER_DISPLAY_DATE_FORMAT = DateTimeFormatter.BASIC_ISO_DATE;
    private static final DateTimeFormatter REQUEST_NUMBER_LEGACY_DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final JdbcTemplate jdbcTemplate;
    private final JdbcTemplate usersJdbcTemplate;
    private final PanelUserPhotoService panelUserPhotoService;
    private final PanelTimestampSqlSupport timestampSqlSupport;
    private final LegacyTicketIdJdbcGuard legacyTicketIdJdbcGuard;

    public DialogLookupReadService(JdbcTemplate jdbcTemplate,
                                   @Qualifier("usersJdbcTemplate") JdbcTemplate usersJdbcTemplate,
                                   PanelUserPhotoService panelUserPhotoService,
                                   PanelTimestampSqlSupport timestampSqlSupport,
                                   LegacyTicketIdJdbcGuard legacyTicketIdJdbcGuard) {
        this.jdbcTemplate = jdbcTemplate;
        this.usersJdbcTemplate = usersJdbcTemplate;
        this.panelUserPhotoService = panelUserPhotoService;
        this.timestampSqlSupport = timestampSqlSupport;
        this.legacyTicketIdJdbcGuard = legacyTicketIdJdbcGuard;
    }

    private String latestMessageOrderSql(String alias) {
        return timestampSqlSupport.orderByTimestampDesc(alias + ".created_at") + ", " + alias + ".group_msg_id DESC";
    }

    private String latestChatHistoryOrderSql(String alias) {
        return timestampSqlSupport.orderByTimestampDesc(alias + ".timestamp")
                + ", COALESCE(" + alias + ".tg_message_id, 0) DESC, " + alias + ".id DESC";
    }

    private String categoryAggregationSql(String alias) {
        return timestampSqlSupport.stringAggregationExpression(alias + ".category", "', '", alias + ".category");
    }

    /** BUSINESS categories are owned by the canonical ticket work record. */
    private String categoriesProjectionSql(String ticketAlias) {
        return """
                CASE WHEN %1$s.business_id IS NOT NULL THEN (
                    SELECT string_agg(category.value, ', ' ORDER BY category.value)
                      FROM jsonb_array_elements_text(%1$s.business_categories) AS category(value)
                ) ELSE (
                    SELECT %2$s
                      FROM ticket_categories tc
                     WHERE tc.ticket_id = %1$s.ticket_id
                ) END
                """.formatted(ticketAlias, categoryAggregationSql("tc"));
    }

    private String unreadBoundarySql(String ticketAlias) {
        String lastOperatorReply = """
                (
                    SELECT MAX(op.timestamp)
                      FROM chat_history op
                     WHERE op.ticket_id = %s.ticket_id
                       AND lower(op.sender) IN ('operator', 'support', 'admin', 'system', 'ai_agent')
                )
                """.formatted(ticketAlias);
        return "COALESCE(tr.last_read_at, " + lastOperatorReply + ")";
    }

    public DialogSummary loadSummary() {
        try {
            long total = Objects.requireNonNullElse(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM tickets WHERE is_general = FALSE", Long.class), 0L);
            long resolved = Objects.requireNonNullElse(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM tickets WHERE is_general = FALSE AND status = 'resolved'", Long.class), 0L);
            long pending = Math.max(0, total - resolved);
            List<DialogChannelStat> channelStats = jdbcTemplate.query(
                    "SELECT COALESCE(c.channel_name, 'Без канала') AS name, COUNT(*) AS total " +
                            "FROM tickets t LEFT JOIN channels c ON c.id = t.channel_id " +
                            "WHERE t.is_general = FALSE GROUP BY COALESCE(c.channel_name, 'Без канала') ORDER BY total DESC",
                    (rs, rowNum) -> new DialogChannelStat(rs.getString("name"), rs.getLong("total"))
            );
            return new DialogSummary(total, resolved, pending, channelStats);
        } catch (DataAccessException ex) {
            log.warn("Unable to load dialog summary, returning empty view: {}", DialogDataAccessSupport.summarizeDataAccessException(ex));
            return new DialogSummary(0, 0, 0, List.of());
        }
    }

    public List<DialogListItem> loadDialogs(String currentOperator) {
        return loadDialogsInternal(currentOperator,null);
    }

    public record ScopedSlaDialog(DialogListItem dialog,UiEventTicketScope scope,Long channelId,long revision,String expectedResponsible) {}

    /** Frozen scope and CAS revision come from the same statement as the routing attributes. */
    public List<ScopedSlaDialog> loadScopedSlaDialogs() {
        List<ScopedSlaDialog> captured=new ArrayList<>();
        List<DialogListItem> views=loadDialogsInternal(null,captured);
        Map<String,ScopedSlaDialog> byId=new java.util.HashMap<>();
        for(var row:captured) byId.put(row.dialog().ticketId(),row);
        List<ScopedSlaDialog> result=new ArrayList<>();
        for(var view:views) {
            var row=byId.get(view.ticketId());
            if(row!=null) result.add(new ScopedSlaDialog(view,row.scope(),row.channelId(),row.revision(),row.expectedResponsible()));
        }
        return result;
    }

    private List<DialogListItem> loadDialogsInternal(String currentOperator,List<ScopedSlaDialog> captured) {
        return loadDialogsInternal(currentOperator, captured, null);
    }

    DialogListPage loadDialogsPage(String operator, DialogListQuery query, DialogListPageSql.Policy policy) {
        var selection = new DialogListPageSql.Selection(query, policy, false);
        var items = loadDialogsInternal(operator, null, selection);
        return new DialogListPage(items, selection.total, selection.page, query.pageSize());
    }

    record MyDialogsPreview(DialogMyDialogs dialogs, Map<String, Long> counts) {}

    record NavigationWindow(int position, int total, DialogListItem previous, DialogListItem next) {}

    NavigationWindow loadNavigationWindow(String operator, String currentTicketId) {
        var selection = new DialogListPageSql.Selection(DialogListQuery.defaults(), null, false);
        selection.navigationTicketId = Objects.requireNonNullElse(currentTicketId, "");
        var items = loadDialogsInternal(operator, null, selection);
        DialogListItem previous = null, next = null;
        for (var item : items) {
            int position = selection.navigationPositions.get(item.ticketId());
            if (position == selection.page - 1) previous = item;
            if (position == selection.page + 1) next = item;
        }
        return new NavigationWindow(selection.page, Math.toIntExact(selection.total), previous, next);
    }

    MyDialogsPreview loadMyDialogsPreview(String operator, DialogListPageSql.Policy policy) {
        return loadMyDialogsPreview(operator, policy, DialogListQuery.defaults());
    }

    MyDialogsPreview loadMyDialogsPreview(String operator, DialogListPageSql.Policy policy, DialogListQuery query) {
        if (!StringUtils.hasText(operator)) return new MyDialogsPreview(DialogMyDialogs.empty(), Map.of());
        var selection = new DialogListPageSql.Selection(query, policy, true);
        var items = loadDialogsInternal(operator, null, selection);
        return new MyDialogsPreview(groupMyActiveDialogs(items, operator), Map.copyOf(selection.counts));
    }

    private record SelectedDialog(String ticketId, String requestNumber) {}

    private List<DialogListItem> loadDialogsInternal(String currentOperator, List<ScopedSlaDialog> captured,
                                                    DialogListPageSql.Selection selection) {
        var source = jdbcTemplate.getDataSource();
        if (selection != null && source != null
                && !org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) {
            var read = new org.springframework.transaction.support.TransactionTemplate(
                    new org.springframework.jdbc.datasource.DataSourceTransactionManager(source));
            read.setReadOnly(true);
            read.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
            var items = read.execute(status -> loadSelectedSnapshot(currentOperator, selection));
            return enrichResponsibleProfiles(items);
        }
        // Existing transactions retain the single-statement path and see their own pending writes.
        return loadDialogsInternal(currentOperator, captured, selection, null, null);
    }

    private List<DialogListItem> loadSelectedSnapshot(String operator, DialogListPageSql.Selection selection) {
        List<SelectedDialog> selected = new ArrayList<>();
        loadDialogsInternal(operator, null, selection, null, selected);
        if (selected.isEmpty()) return List.of();
        Set<String> ids = selected.stream().map(SelectedDialog::ticketId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        var details = loadDialogsInternal(operator, null, null, ids, null);
        Map<String, List<DialogListItem>> byId = details.stream().collect(Collectors.groupingBy(
                DialogListItem::ticketId, LinkedHashMap::new, Collectors.toList()));
        List<DialogListItem> result = new ArrayList<>();
        for (var key : selected) for (var item : byId.getOrDefault(key.ticketId(), List.of()))
            result.add(item.withRequestNumber(key.requestNumber()));
        return result;
    }

    private List<DialogListItem> loadDialogsInternal(String currentOperator, List<ScopedSlaDialog> captured,
                                                    DialogListPageSql.Selection selection, Set<String> requestedIds,
                                                    List<SelectedDialog> selectedRows) {
        try {
            Set<String> feedbackColumns = loadTableColumns("feedbacks");
            boolean feedbackHasTicketId = feedbackColumns.contains("ticket_id");
            boolean feedbackHasId = feedbackColumns.contains("id");
            String feedbackOrderBy = feedbackHasTicketId ? "f.timestamp DESC, f.id DESC" : "f.timestamp DESC";
            String latestMessageOrder = latestMessageOrderSql("m3");
            String latestMessageSnapshotOrder = latestMessageOrderSql("m2");
            String latestHistoryOrder = latestChatHistoryOrderSql("ch");
            String categoriesAggregation = categoriesProjectionSql("t");
            String lastActivityExpression = "COALESCE(recent.timestamp, m.created_at, t.created_at)";
            String ratingSelect = feedbackHasTicketId
                    ? """
                       (
                           SELECT rating
                             FROM feedbacks f
                            WHERE f.ticket_id = m.ticket_id
                            ORDER BY %s
                            LIMIT 1
                       ) AS rating,
                       """
                    .formatted(feedbackOrderBy)
                    : "NULL AS rating,";
            String requested = requestedIds == null ? "" : "requested_tickets(ticket_id) AS (VALUES "
                    + String.join(",", java.util.Collections.nCopies(requestedIds.size(), "(?::text)")) + "), ";
            String requestedMessages = requestedIds == null ? "" : "WHERE m2.ticket_id IN (SELECT ticket_id FROM requested_tickets)";
            String requestedHistory = requestedIds == null ? "" : "WHERE ch.ticket_id IN (SELECT ticket_id FROM requested_tickets)";
            String requestedBoundary = requestedIds == null ? "" : "AND ticket_id IN (SELECT ticket_id FROM requested_tickets)";
            String requestedUnread = requestedIds == null ? "" : "AND ch.ticket_id IN (SELECT ticket_id FROM requested_tickets)";
            if (selectedRows != null && selection.myPreview) {
                String active = "SELECT active.ticket_id FROM tickets active "
                        + "WHERE lower(trim(COALESCE(active.status, ''))) NOT IN ('closed', 'resolved')";
                requestedHistory = "WHERE ch.ticket_id IN (" + active + ")";
                if (currentOperator != null && !currentOperator.isBlank()) {
                    // Unassigned new rows enter the new bucket regardless of unread count.
                    // Details still read their complete unread count in the same snapshot.
                    String assigned = active + " AND EXISTS (SELECT 1 FROM ticket_responsibles assigned "
                            + "WHERE assigned.ticket_id = active.ticket_id AND trim(COALESCE(assigned.responsible, '')) <> '')";
                    requestedBoundary = "AND ticket_id IN (" + assigned + ")";
                    requestedUnread = "AND ch.ticket_id IN (" + assigned + ")";
                }
            }
            // Key selection needs only the most recent timestamp unless a filter classifies the sender.
            // Details and the existing-transaction path still read the exact last row, including tie breakers.
            boolean timestampOnly = selectedRows != null && (selection.navigationTicketId != null
                    || !selection.myPreview && selection.query.search().isEmpty()
                    && selection.query.status().isEmpty() && !"new".equals(selection.query.view()));
            String recentHistory = timestampOnly
                    ? "SELECT ch.ticket_id,NULL::text AS sender,MAX(ch.timestamp) AS timestamp FROM chat_history ch "
                        + requestedHistory + " GROUP BY ch.ticket_id"
                    : "SELECT DISTINCT ON (ticket_id) ticket_id,sender,timestamp FROM chat_history ch "
                        + requestedHistory + " ORDER BY ticket_id," + latestHistoryOrder;
            // Ranking scans shared message keys once; details limit all history to selected IDs.
            String historyCtes = requested + """
                    latest_message_ids AS MATERIALIZED (
                        SELECT DISTINCT ON (m2.ticket_id) m2.ticket_id, m2.group_msg_id
                          FROM messages m2 %s
                         ORDER BY m2.ticket_id, %s
                    ), recent_history AS MATERIALIZED (
                        %s
                    ), operator_boundary AS (
                        SELECT ticket_id, MAX(timestamp) AS last_operator_reply FROM chat_history
                         WHERE lower(sender) IN ('operator', 'support', 'admin', 'system', 'ai_agent') %s
                         GROUP BY ticket_id
                    ), unread_history AS MATERIALIZED (
                        SELECT ch.ticket_id, COUNT(*) AS unread_count FROM chat_history ch
                          LEFT JOIN ticket_responsibles reads ON reads.ticket_id = ch.ticket_id
                          LEFT JOIN operator_boundary boundary ON boundary.ticket_id = ch.ticket_id
                         WHERE lower(ch.sender) NOT IN ('operator', 'support', 'admin', 'system', 'ai_agent')
                           AND (COALESCE(reads.last_read_at, boundary.last_operator_reply) IS NULL
                                OR ch.timestamp > COALESCE(reads.last_read_at, boundary.last_operator_reply)) %s
                         GROUP BY ch.ticket_id
                    )
                    """.formatted(requestedMessages, latestMessageSnapshotOrder, recentHistory,
                            requestedBoundary, requestedUnread);
            boolean needsUnread = selectedRows == null || selection.myPreview;
            String unreadJoin = needsUnread ? "LEFT JOIN unread_history unread ON unread.ticket_id = t.ticket_id" : "";
            String unreadProjection = needsUnread ? "COALESCE(unread.unread_count, 0)" : "0";
            String sql = """
                    SELECT %s %s AS last_activity, t.ticket_id, t.ticket_public_id, t.business_id,
                           m.group_msg_id AS request_number,
                           COALESCE(
                               m.user_id,
                               t.user_id,
                               (
                                   SELECT m3.user_id
                                     FROM messages m3
                                    WHERE m3.ticket_id = t.ticket_id
                                      AND m3.user_id IS NOT NULL
                                    ORDER BY %s
                                    LIMIT 1
                               )
                           ) AS user_id,
                           m.username, m.client_name, business.display_name AS business,
                           COALESCE(m.channel_id, t.channel_id) AS channel_id,
                           c.channel_name AS channel_name,
                           m.city, m.location_name,
                           m.problem,
                           COALESCE(m.created_at, t.created_at) AS created_at,
                           t.status, t.resolved_by, t.resolved_at,
                           COALESCE(tas.is_processing, 0) AS ai_processing,
                           tr.responsible AS responsible,
                           m.created_date AS created_date,
                           m.created_time AS created_time,
                           cs.status AS client_status,
                           %s
                           recent.sender AS last_sender,
                           recent.timestamp AS last_sender_time,
                           %s AS categories,
                           CASE WHEN tr.responsible IS NULL OR trim(tr.responsible) = ''
                                      OR lower(COALESCE(tr.responsible, '')) = lower(?)
                                THEN %s ELSE 0 END AS unread_count
                      FROM tickets t
                      LEFT JOIN recent_history recent ON recent.ticket_id = t.ticket_id
                      %s
                      LEFT JOIN latest_message_ids latest_message ON latest_message.ticket_id = t.ticket_id
                      LEFT JOIN messages m ON m.group_msg_id = latest_message.group_msg_id
                      LEFT JOIN channels c ON c.id = COALESCE(m.channel_id, t.channel_id)
                      LEFT JOIN businesses business ON business.id = t.business_id
                      LEFT JOIN ticket_responsibles tr ON tr.ticket_id = t.ticket_id
                      LEFT JOIN ticket_ai_agent_state tas ON tas.ticket_id = t.ticket_id
                      LEFT JOIN client_statuses cs ON cs.user_id = COALESCE(
                               m.user_id,
                               t.user_id,
                               (
                                   SELECT m3.user_id
                                     FROM messages m3
                                    WHERE m3.ticket_id = t.ticket_id
                                      AND m3.user_id IS NOT NULL
                                    ORDER BY %s
                                    LIMIT 1
                               )
                           )
                           AND cs.updated_at = (
                               SELECT MAX(updated_at) FROM client_statuses WHERE user_id = COALESCE(
                                   m.user_id,
                                   t.user_id,
                                   (
                                       SELECT m3.user_id
                                         FROM messages m3
                                        WHERE m3.ticket_id = t.ticket_id
                                          AND m3.user_id IS NOT NULL
                                        ORDER BY %s
                                        LIMIT 1
                                   )
                               )
                           )
                     WHERE t.is_general = FALSE
                       AND %s
                       AND NOT EXISTS (SELECT 1 FROM tickets legacy_ticket
                            WHERE legacy_ticket.ticket_id = t.ticket_id
                              AND legacy_ticket.user_id IS DISTINCT FROM t.user_id)
                      %s
                      %s
                    """.formatted(
                    captured==null?"":"t.user_id AS scoped_user_id,t.business_id AS scoped_business_id,t.channel_id AS scoped_channel_id,t.responsibility_revision,",
                    lastActivityExpression,
                    latestMessageOrder,
                    ratingSelect,
                    categoriesAggregation,
                    unreadProjection,
                    unreadJoin,
                    latestMessageOrder,
                    latestMessageOrder,
                    captured==null?"TRUE":"(m.user_id IS NULL OR m.user_id=t.user_id) AND (m.channel_id IS NULL OR m.channel_id=t.channel_id)",
                    requestedIds == null ? "" : "AND t.ticket_id IN (SELECT ticket_id FROM requested_tickets)",
                    selection == null ? "ORDER BY " + timestampSqlSupport.orderByTimestampDesc(lastActivityExpression) + ", t.ticket_id DESC" : ""
            );
            List<Object> parameters = new ArrayList<>();
            if (requestedIds != null) parameters.addAll(requestedIds);
            parameters.add(currentOperator);
            Object[] bindings = parameters.toArray();
            if (selection != null) {
                var statement = selectedRows == null ? DialogListPageSql.build(sql, currentOperator, selection, historyCtes)
                        : DialogListPageSql.select(sql, currentOperator, selection, historyCtes);
                sql = statement.sql();
                bindings = statement.bindings();
            } else sql = "WITH " + historyCtes + "\n" + sql;
            List<DialogListItem> items = jdbcTemplate.query(sql, (rs, rowNum) -> {
                if (selection != null) {
                    if (selection.myPreview) {
                        selection.counts.put(rs.getString("my_bucket"), rs.getLong("page_total"));
                    } else {
                        selection.total = rs.getLong("page_total");
                        selection.page = rs.getInt("current_page");
                    }
                    if (rs.getString("ticket_id") == null) return null;
                    if (selection.navigationTicketId != null) {
                        selection.navigationPositions.put(rs.getString("ticket_id"), rs.getInt("navigation_position"));
                    }
                }
                if (selectedRows != null) {
                    selectedRows.add(new SelectedDialog(rs.getString("ticket_id"), rs.getString("display_number")));
                    return null;
                }
                var item=new DialogListItem(
                    rs.getString("ticket_id"),
                    rs.getString("request_number"),
                    rs.getObject("user_id") != null ? rs.getLong("user_id") : null,
                    rs.getString("username"),
                    rs.getString("client_name"),
                    rs.getString("business"),
                    rs.getObject("channel_id") != null ? rs.getLong("channel_id") : null,
                    rs.getString("channel_name"),
                    rs.getString("city"),
                    rs.getString("location_name"),
                    rs.getString("problem"),
                    rs.getString("created_at"),
                    rs.getString("status"),
                    rs.getObject("ai_processing") != null && rs.getInt("ai_processing") > 0,
                    rs.getString("resolved_by"),
                    rs.getString("resolved_at"),
                    rs.getString("responsible"),
                    resolveCreatedDate(rs.getString("created_date"), rs.getString("created_at")),
                    resolveCreatedTime(rs.getString("created_time"), rs.getString("created_at")),
                    rs.getString("client_status"),
                    rs.getString("last_sender"),
                    rs.getString("last_sender_time"),
                    rs.getObject("unread_count") != null ? rs.getInt("unread_count") : 0,
                    rs.getObject("rating") != null ? rs.getInt("rating") : null,
                    rs.getString("categories"),
                    null,
                    null,
                    rs.getObject("business_id", Long.class),
                    rs.getString("ticket_public_id"),
                    rs.getObject("business_id", Long.class) == null ? "UNRESOLVED" : "BUSINESS"
                );
                if(captured!=null) {
                    Long business=rs.getObject("scoped_business_id",Long.class);
                    var scope=new UiEventTicketScope(rs.getObject("scoped_user_id",Long.class),item.ticketId(),rs.getString("ticket_public_id"),
                        business==null?"UNRESOLVED":"BUSINESS",business);
                    Long channel=rs.getObject("scoped_channel_id",Long.class);
                    if(scope.isValid() && channel!=null && channel>0) captured.add(new ScopedSlaDialog(item,scope,channel,rs.getLong("responsibility_revision"),rs.getString("responsible")));
                }
                return selection != null ? item.withRequestNumber(rs.getString("display_number")) : item;
            }, bindings);
            if (selectedRows != null) return List.of();
            if (selection != null) return enrichResponsibleProfiles(items.stream().filter(Objects::nonNull).toList());
            if (requestedIds != null) return items;
            return assignDailyRequestNumbers(enrichResponsibleProfiles(items));
        } catch (DataAccessException ex) {
            if (selection != null || requestedIds != null) throw ex; // A failed bounded read is not an empty page.
            log.warn("Unable to load dialogs, returning empty list: {}", DialogDataAccessSupport.summarizeDataAccessException(ex));
            return List.of();
        }
    }

    public DialogMyDialogs loadMyActiveDialogs(String currentOperator) {
        return groupMyActiveDialogs(loadDialogs(currentOperator), currentOperator);
    }

    public String resolveRequestNumber(String ticketId) {
        if (!StringUtils.hasText(ticketId) || !legacyTicketIdJdbcGuard.hasUniqueNonGeneralTicket(ticketId)) {
            return null;
        }
        // Number formatting must not load history, unread counters, feedback or operator profiles.
        try {
            var roots = jdbcTemplate.query("""
                    SELECT m.group_msg_id AS request_number,COALESCE(m.created_at,t.created_at) AS created_at,m.created_date,m.created_time
                      FROM tickets t LEFT JOIN messages m ON m.group_msg_id=(
                          SELECT m0.group_msg_id FROM messages m0 WHERE m0.ticket_id=t.ticket_id
                          ORDER BY %s LIMIT 1)
                     WHERE t.ticket_id=? AND t.is_general=FALSE
                       AND 1=(SELECT count(*) FROM tickets collision WHERE collision.ticket_id=t.ticket_id)
                    """.formatted(latestMessageOrderSql("m0")),
                    (rs,row) -> {
                        String createdAt=rs.getString("created_at");
                        LocalDate date=parseRequestDate(rs.getString("created_date"),createdAt);
                        String sortKey=timestampSqlSupport.normalizeComparableTimestamp(createdAt);
                        if (sortKey==null && date!=null) {
                            String time=resolveCreatedTime(rs.getString("created_time"),createdAt);
                            sortKey=date.format(REQUEST_NUMBER_ISO_DATE_FORMAT)+"T"+(time==null?"00:00:00":time);
                        }
                        var seed=date==null||sortKey==null ? null : new RequestNumberSeed(
                                date.format(REQUEST_NUMBER_ISO_DATE_FORMAT),date.format(REQUEST_NUMBER_DISPLAY_DATE_FORMAT),sortKey);
                        return new RequestNumberLookup(seed,trimToNull(rs.getString("request_number")));
                    },ticketId);
            if(roots.size()!=1)return null;
            var root=roots.get(0);
            String number=resolveDailyRequestNumber(root.seed(),ticketId);
            return number!=null?number:isCanonicalRequestNumber(root.fallback())?root.fallback():null;
        } catch (DataAccessException ex) {
            return null;
        }
    }

    private boolean isCanonicalRequestNumber(String value) {
        return value != null && value.matches("\\d{8}-\\d{3,}");
    }

    private record RequestNumberLookup(RequestNumberSeed seed,String fallback) {}

    public DialogMyDialogs groupMyActiveDialogs(List<DialogListItem> dialogs, String currentOperator) {
        String normalizedOperator = normalizeIdentity(currentOperator);
        if (normalizedOperator == null || dialogs == null || dialogs.isEmpty()) {
            return DialogMyDialogs.empty();
        }
        List<DialogListItem> newUnassigned = new ArrayList<>();
        List<DialogListItem> unanswered = new ArrayList<>();
        List<DialogListItem> inWork = new ArrayList<>();
        for (DialogListItem item : dialogs) {
            if (isClosedDialog(item)) {
                continue;
            }
            if (isNewUnassignedDialog(item)) {
                newUnassigned.add(item);
                continue;
            }
            if (!belongsToCurrentOperator(item, normalizedOperator)) {
                continue;
            }
            int unreadCount = item.unreadCount() != null ? item.unreadCount() : 0;
            if (unreadCount > 0) {
                unanswered.add(item);
                continue;
            }
            inWork.add(item);
        }
        return new DialogMyDialogs(List.copyOf(newUnassigned), List.copyOf(unanswered), List.copyOf(inWork));
    }

    public Optional<DialogListItem> findDialog(String ticketId, String operator) {
        if (!legacyTicketIdJdbcGuard.hasUniqueNonGeneralTicket(ticketId)) {
            return Optional.empty();
        }
        try {
            Set<String> feedbackColumns = loadTableColumns("feedbacks");
            boolean feedbackHasTicketId = feedbackColumns.contains("ticket_id");
            boolean feedbackHasId = feedbackColumns.contains("id");
            String feedbackOrderBy = feedbackHasTicketId ? "f.timestamp DESC, f.id DESC" : "f.timestamp DESC";
            String latestMessageOrder = latestMessageOrderSql("m3");
            String latestMessageSnapshotOrder = latestMessageOrderSql("m2");
            String latestHistoryOrder = latestChatHistoryOrderSql("ch");
            String unreadBoundary = unreadBoundarySql("t");
            String categoriesAggregation = categoriesProjectionSql("t");
            String ratingSelect = feedbackHasTicketId
                    ? """
                       (
                           SELECT rating
                             FROM feedbacks f
                            WHERE f.ticket_id = m.ticket_id
                            ORDER BY %s
                            LIMIT 1
                       ) AS rating,
                       """
                    .formatted(feedbackOrderBy)
                    : "NULL AS rating,";
            String sql = """
                    SELECT t.ticket_id, t.ticket_public_id, t.business_id,
                           m.group_msg_id AS request_number,
                           COALESCE(
                               m.user_id,
                               t.user_id,
                               (
                                   SELECT m3.user_id
                                     FROM messages m3
                                    WHERE m3.ticket_id = t.ticket_id
                                      AND m3.user_id IS NOT NULL
                                    ORDER BY %s
                                    LIMIT 1
                               )
                           ) AS user_id,
                           m.username, m.client_name, business.display_name AS business,
                           COALESCE(m.channel_id, t.channel_id) AS channel_id,
                           c.channel_name AS channel_name,
                           m.city, m.location_name,
                           m.problem,
                           COALESCE(m.created_at, t.created_at) AS created_at,
                           t.status, t.resolved_by, t.resolved_at,
                           COALESCE(tas.is_processing, 0) AS ai_processing,
                           tr.responsible AS responsible,
                           m.created_date AS created_date,
                           m.created_time AS created_time,
                           cs.status AS client_status,
                           %s
                           (
                               SELECT sender
                                 FROM chat_history ch
                                WHERE ch.ticket_id = t.ticket_id
                                ORDER BY %s
                                LIMIT 1
                           ) AS last_sender,
                           (
                               SELECT timestamp
                                 FROM chat_history ch
                                WHERE ch.ticket_id = t.ticket_id
                                ORDER BY %s
                                LIMIT 1
                           ) AS last_sender_time,
                           %s AS categories,
                           CASE
                               WHEN tr.responsible IS NULL OR trim(tr.responsible) = '' OR lower(COALESCE(tr.responsible, '')) = lower(?) THEN (
                                   SELECT COUNT(*)
                                     FROM chat_history ch
                                    WHERE ch.ticket_id = t.ticket_id
                                      AND lower(ch.sender) NOT IN ('operator', 'support', 'admin', 'system', 'ai_agent')
                                      AND (%s IS NULL OR ch.timestamp > %s)
                               )
                               ELSE 0
                           END AS unread_count
                      FROM tickets t
                      LEFT JOIN messages m ON m.group_msg_id = (
                          SELECT m2.group_msg_id
                            FROM messages m2
                           WHERE m2.ticket_id = t.ticket_id
                           ORDER BY %s
                           LIMIT 1
                      )
                      LEFT JOIN channels c ON c.id = COALESCE(m.channel_id, t.channel_id)
                      LEFT JOIN businesses business ON business.id = t.business_id
                      LEFT JOIN ticket_responsibles tr ON tr.ticket_id = t.ticket_id
                      LEFT JOIN ticket_ai_agent_state tas ON tas.ticket_id = t.ticket_id
                      LEFT JOIN client_statuses cs ON cs.user_id = COALESCE(
                               m.user_id,
                               t.user_id,
                               (
                                   SELECT m3.user_id
                                     FROM messages m3
                                    WHERE m3.ticket_id = t.ticket_id
                                      AND m3.user_id IS NOT NULL
                                    ORDER BY %s
                                    LIMIT 1
                               )
                           )
                           AND cs.updated_at = (
                               SELECT MAX(updated_at) FROM client_statuses WHERE user_id = COALESCE(
                                   m.user_id,
                                   t.user_id,
                                   (
                                       SELECT m3.user_id
                                         FROM messages m3
                                        WHERE m3.ticket_id = t.ticket_id
                                          AND m3.user_id IS NOT NULL
                                        ORDER BY %s
                                        LIMIT 1
                                   )
                               )
                           )
                     WHERE t.ticket_id = ? AND t.is_general = FALSE
                       AND (SELECT COUNT(*) FROM tickets legacy_ticket
                             WHERE legacy_ticket.ticket_id = t.ticket_id) = 1
                    """.formatted(
                    latestMessageOrder,
                    ratingSelect,
                    latestHistoryOrder,
                    latestHistoryOrder,
                    categoriesAggregation,
                    unreadBoundary,
                    unreadBoundary,
                    latestMessageSnapshotOrder,
                    latestMessageOrder,
                    latestMessageOrder
            );
            List<DialogListItem> items = jdbcTemplate.query(sql, (rs, rowNum) -> new DialogListItem(
                    rs.getString("ticket_id"),
                    rs.getString("request_number"),
                    rs.getObject("user_id") != null ? rs.getLong("user_id") : null,
                    rs.getString("username"),
                    rs.getString("client_name"),
                    rs.getString("business"),
                    rs.getObject("channel_id") != null ? rs.getLong("channel_id") : null,
                    rs.getString("channel_name"),
                    rs.getString("city"),
                    rs.getString("location_name"),
                    rs.getString("problem"),
                    rs.getString("created_at"),
                    rs.getString("status"),
                    rs.getObject("ai_processing") != null && rs.getInt("ai_processing") > 0,
                    rs.getString("resolved_by"),
                    rs.getString("resolved_at"),
                    rs.getString("responsible"),
                    resolveCreatedDate(rs.getString("created_date"), rs.getString("created_at")),
                    resolveCreatedTime(rs.getString("created_time"), rs.getString("created_at")),
                    rs.getString("client_status"),
                    rs.getString("last_sender"),
                    rs.getString("last_sender_time"),
                    rs.getObject("unread_count") != null ? rs.getInt("unread_count") : 0,
                    rs.getObject("rating") != null ? rs.getInt("rating") : null,
                    rs.getString("categories"),
                    null,
                    null,
                    rs.getObject("business_id", Long.class),
                    rs.getString("ticket_public_id"),
                    rs.getObject("business_id", Long.class) == null ? "UNRESOLVED" : "BUSINESS"
            ), operator, ticketId);
            List<DialogListItem> enriched = enrichResponsibleProfiles(items);
            return enriched.isEmpty() ? Optional.empty() : Optional.of(assignDailyRequestNumber(enriched.get(0)));
        } catch (DataAccessException ex) {
            log.warn("Unable to load dialog {} details: {}", ticketId, DialogDataAccessSupport.summarizeDataAccessException(ex));
            return Optional.empty();
        }
    }

    private List<DialogListItem> enrichResponsibleProfiles(List<DialogListItem> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        Map<String, ResponsibleProfile> profileByIdentity = loadResponsibleProfiles(items);
        if (profileByIdentity.isEmpty()) {
            return items;
        }
        List<DialogListItem> enriched = new ArrayList<>(items.size());
        for (DialogListItem item : items) {
            String identity = resolveResponsibleIdentity(item);
            ResponsibleProfile profile = identity != null ? profileByIdentity.get(identity) : null;
            if (profile == null) {
                enriched.add(item);
                continue;
            }
            enriched.add(new DialogListItem(
                    item.ticketId(),
                    item.requestNumber(),
                    item.userId(),
                    item.username(),
                    item.clientName(),
                    item.business(),
                    item.channelId(),
                    item.channelName(),
                    item.city(),
                    item.locationName(),
                    item.problem(),
                    item.createdAt(),
                    item.status(),
                    item.aiProcessing(),
                    item.resolvedBy(),
                    item.resolvedAt(),
                    item.rawResponsible(),
                    item.createdDate(),
                    item.createdTime(),
                    item.clientStatus(),
                    item.lastMessageSender(),
                    item.lastMessageTimestamp(),
                    item.unreadCount(),
                    item.rating(),
                    item.categories(),
                    profile.displayName(),
                    profile.avatarUrl(),
                    item.businessId(),
                    item.ticketPublicId(),
                    item.scopeKind()
            ));
        }
        return enriched;
    }

    private List<DialogListItem> assignDailyRequestNumbers(List<DialogListItem> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<DialogListItem> ordered = new ArrayList<>(items);
        ordered.sort(Comparator
                .comparing(this::requestNumberSortKey, Comparator.nullsLast(String::compareTo))
                .thenComparing(DialogListItem::ticketId, Comparator.nullsLast(String::compareTo)));
        Map<String, Integer> sequenceByDay = new HashMap<>();
        Map<String, String> requestNumberByTicketId = new HashMap<>();
        for (DialogListItem item : ordered) {
            RequestNumberSeed seed = buildRequestNumberSeed(item);
            if (seed == null || !StringUtils.hasText(item.ticketId())) {
                continue;
            }
            int sequence = sequenceByDay.merge(seed.isoDate(), 1, Integer::sum);
            requestNumberByTicketId.put(item.ticketId(), formatRequestNumber(seed.displayDate(), sequence));
        }
        List<DialogListItem> numbered = new ArrayList<>(items.size());
        for (DialogListItem item : items) {
            String requestNumber = requestNumberByTicketId.get(item.ticketId());
            numbered.add(requestNumber != null ? item.withRequestNumber(requestNumber) : item);
        }
        return numbered;
    }

    private DialogListItem assignDailyRequestNumber(DialogListItem item) {
        if (item == null) {
            return null;
        }
        RequestNumberSeed seed = buildRequestNumberSeed(item);
        String ticketId = item.ticketId();
        String number = resolveDailyRequestNumber(seed, ticketId);
        return number != null ? item.withRequestNumber(number) : item;
    }

    private String resolveDailyRequestNumber(RequestNumberSeed seed, String ticketId) {
        if (seed == null || !StringUtils.hasText(ticketId)) {
            return null;
        }
        String comparableCreatedAt = timestampSqlSupport.normalizeComparableTimestamp(seed.sortKey());
        if (comparableCreatedAt == null) {
            return null;
        }
        String createdAtExpr = "COALESCE(message_dates.created_at, t.created_at)";
        String sql = """
                SELECT COUNT(*)
                  FROM tickets t
                  LEFT JOIN (SELECT ticket_id, MIN(created_at) AS created_at
                               FROM messages WHERE created_at IS NOT NULL GROUP BY ticket_id) message_dates
                    ON message_dates.ticket_id = t.ticket_id
                 WHERE %2$s = ? AND t.is_general = FALSE
                   AND NOT EXISTS (SELECT 1 FROM tickets legacy_ticket
                         WHERE legacy_ticket.ticket_id = t.ticket_id
                           AND legacy_ticket.user_id IS DISTINCT FROM t.user_id)
                   AND (
                        %1$s < ?
                        OR (%1$s = ? AND t.ticket_id <= ?)
                   )
                """.formatted(createdAtExpr, timestampSqlSupport.dateBucketExpression(createdAtExpr));
        Object comparableCreatedAtParam = timestampSqlSupport.comparableTimestampParam(comparableCreatedAt);
        Long count = jdbcTemplate.queryForObject(
                sql,
                Long.class,
                seed.isoDate(),
                comparableCreatedAtParam,
                comparableCreatedAtParam,
                ticketId
        );
        int sequence = count != null && count > 0 ? count.intValue() : 1;
        return formatRequestNumber(seed.displayDate(), sequence);
    }

    private RequestNumberSeed buildRequestNumberSeed(DialogListItem item) {
        if (item == null) {
            return null;
        }
        LocalDate date = parseRequestDate(item.createdDate(), item.createdAt());
        String sortKey = requestNumberSortKey(item);
        if (date == null || !StringUtils.hasText(sortKey)) {
            return null;
        }
        return new RequestNumberSeed(
                date.format(REQUEST_NUMBER_ISO_DATE_FORMAT),
                date.format(REQUEST_NUMBER_DISPLAY_DATE_FORMAT),
                sortKey
        );
    }

    private LocalDate parseRequestDate(String createdDate, String createdAt) {
        String normalizedCreatedDate = trimToNull(createdDate);
        if (normalizedCreatedDate != null) {
            LocalDate parsed = parseLocalDate(normalizedCreatedDate);
            if (parsed != null) {
                return parsed;
            }
        }
        String normalizedCreatedAt = trimToNull(createdAt);
        if (normalizedCreatedAt != null && normalizedCreatedAt.length() >= 10) {
            return parseLocalDate(normalizedCreatedAt.substring(0, 10));
        }
        return null;
    }

    private LocalDate parseLocalDate(String value) {
        try {
            return LocalDate.parse(value, REQUEST_NUMBER_ISO_DATE_FORMAT);
        } catch (DateTimeParseException ignored) {
            // fall through
        }
        try {
            return LocalDate.parse(value, REQUEST_NUMBER_LEGACY_DATE_FORMAT);
        } catch (DateTimeParseException ignored) {
            // fall through
        }
        try {
            return LocalDate.parse(value, REQUEST_NUMBER_DISPLAY_DATE_FORMAT);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private String requestNumberSortKey(DialogListItem item) {
        if (item == null) {
            return null;
        }
        String createdAt = timestampSqlSupport.normalizeComparableTimestamp(item.createdAt());
        if (createdAt != null) {
            return createdAt.length() > 19 ? createdAt.substring(0, 19) : createdAt;
        }
        LocalDate date = parseRequestDate(item.createdDate(), item.createdAt());
        if (date == null) {
            return null;
        }
        String time = trimToNull(item.createdTime());
        String timePart = time != null
                ? (time.length() > 8 ? time.substring(0, 8) : time)
                : "00:00:00";
        return date.format(REQUEST_NUMBER_ISO_DATE_FORMAT) + "T" + timePart;
    }


    private String ticketCreatedAtSql(String ticketAlias) {
        return """
                COALESCE(
                    (
                        SELECT MIN(m0.created_at)
                          FROM messages m0
                         WHERE m0.ticket_id = %1$s.ticket_id
                           AND m0.created_at IS NOT NULL
                    ),
                    %1$s.created_at
                )
                """.formatted(ticketAlias);
    }

    private String formatRequestNumber(String displayDate, int sequence) {
        return displayDate + "-" + String.format("%03d", sequence);
    }

    private String resolveCreatedDate(String createdDate, String createdAt) {
        String explicit = trimToNull(createdDate);
        if (explicit != null) {
            return explicit;
        }
        String normalized = timestampSqlSupport.normalizeComparableTimestamp(createdAt);
        return normalized != null && normalized.length() >= 10 ? normalized.substring(0, 10) : null;
    }

    private String resolveCreatedTime(String createdTime, String createdAt) {
        String explicit = trimToNull(createdTime);
        if (explicit != null) {
            return explicit.length() > 8 ? explicit.substring(0, 8) : explicit;
        }
        String normalized = timestampSqlSupport.normalizeComparableTimestamp(createdAt);
        return normalized != null && normalized.length() >= 19 ? normalized.substring(11, 19) : null;
    }

    private Map<String, ResponsibleProfile> loadResponsibleProfiles(List<DialogListItem> items) {
        Set<String> identities = new LinkedHashSet<>();
        for (DialogListItem item : items) {
            String identity = resolveResponsibleIdentity(item);
            if (identity != null) {
                identities.add(identity);
            }
        }
        if (identities.isEmpty()) {
            return Map.of();
        }
        try {
            Set<String> userColumns = loadUsersTableColumns();
            String fullNameSelect = userColumns.contains("full_name")
                    ? "full_name"
                    : "NULL AS full_name";
            String photoSelect = userColumns.contains("photo")
                    ? "photo"
                    : "NULL AS photo";
            String placeholders = identities.stream().map(identity -> "?").collect(Collectors.joining(", "));
            String sql = """
                    SELECT username, %s, %s
                      FROM users
                     WHERE lower(username) IN (%s)
                    """.formatted(fullNameSelect, photoSelect, placeholders);
            Map<String, ResponsibleProfile> profiles = new LinkedHashMap<>();
            usersJdbcTemplate.query(sql, (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                String username = normalizeIdentity(rs.getString("username"));
                if (username == null) {
                    return;
                }
                String displayName = trimToNull(rs.getString("full_name"));
                if (displayName == null) {
                    displayName = trimToNull(rs.getString("username"));
                }
                profiles.put(username, new ResponsibleProfile(displayName, rs.getString("photo")));
            }, identities.toArray());
            // Avatar resolution may query object storage; release JDBC before that handoff.
            profiles.replaceAll((identity, profile) -> new ResponsibleProfile(profile.displayName(),
                    panelUserPhotoService.resolveUrl(profile.avatarUrl())));
            return profiles;
        } catch (DataAccessException ex) {
            log.warn("Unable to load responsible profiles for dialog list: {}", DialogDataAccessSupport.summarizeDataAccessException(ex));
            return Map.of();
        }
    }

    private Set<String> loadUsersTableColumns() {
        try {
            return JdbcSchemaInspector.loadColumnNames(usersJdbcTemplate, "users");
        } catch (DataAccessException ex) {
            log.warn("Unable to inspect users table columns: {}", DialogDataAccessSupport.summarizeDataAccessException(ex));
            return Set.of();
        }
    }

    private Set<String> loadTableColumns(String tableName) {
        try {
            return JdbcSchemaInspector.loadColumnNames(jdbcTemplate, tableName);
        } catch (DataAccessException ex) {
            log.warn("Unable to inspect {} columns: {}", tableName, DialogDataAccessSupport.summarizeDataAccessException(ex));
            return Set.of();
        }
    }

    private String resolveResponsibleIdentity(DialogListItem item) {
        if (item == null) {
            return null;
        }
        String responsibleIdentity = normalizeIdentity(item.rawResponsible());
        if (responsibleIdentity != null) {
            return responsibleIdentity;
        }
        String resolvedByIdentity = normalizeIdentity(item.resolvedBy());
        if (resolvedByIdentity != null && !resolvedByIdentity.contains("auto") && !resolvedByIdentity.contains("авто")) {
            return resolvedByIdentity;
        }
        return null;
    }

    private String normalizeIdentity(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return normalized.isEmpty() ? null : normalized;
    }

    private boolean belongsToCurrentOperator(DialogListItem item, String normalizedOperator) {
        return normalizedOperator != null
                && normalizedOperator.equals(normalizeIdentity(item != null ? item.rawResponsible() : null));
    }

    private boolean isNewUnassignedDialog(DialogListItem item) {
        if (item == null) {
            return false;
        }
        String statusKey = normalizeIdentity(item.statusKey());
        if (normalizeIdentity(item.rawResponsible()) != null) {
            return false;
        }
        return "new".equals(statusKey) || "auto_processing".equals(statusKey);
    }

    private boolean isClosedDialog(DialogListItem item) {
        String statusKey = normalizeIdentity(item != null ? item.statusKey() : null);
        return "closed".equals(statusKey) || "auto_closed".equals(statusKey);
    }

    private String trimToNull(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }

    private record RequestNumberSeed(String isoDate, String displayDate, String sortKey) {
    }

    private record ResponsibleProfile(String displayName, String avatarUrl) {
    }
}
