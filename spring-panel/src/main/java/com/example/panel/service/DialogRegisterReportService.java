package com.example.panel.service;

import com.example.panel.security.PanelUserPrincipal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

/** A bounded business register: no conversation text or internal employee messages. */
@Service
public class DialogRegisterReportService {
    public static final int MAX_ROWS = BusinessScopedTicketReadService.MAX_EXPORT_TICKETS;
    public static final ZoneId ZONE = ZoneId.of("Europe/Moscow");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss").withZone(ZONE);
    private final NamedParameterJdbcTemplate jdbc;
    private final BusinessAccessService access;

    public DialogRegisterReportService(JdbcTemplate jdbc, BusinessAccessService access) {
        var bounded = new JdbcTemplate(Objects.requireNonNull(jdbc.getDataSource()));
        bounded.setQueryTimeout(30);
        this.jdbc = new NamedParameterJdbcTemplate(bounded);
        this.access = access;
    }

    public record Request(int periodDays, Long businessId, String status) {
        public Request {
            if (periodDays < 1 || periodDays > 366) throw new IllegalArgumentException("Период: от 1 до 366 дней.");
            if (businessId != null && businessId <= 0) throw new IllegalArgumentException("Выберите бизнес из списка.");
            status = status == null || status.isBlank() ? null : status;
            if (status != null && !Set.of("pending", "open", "resolved", "closed").contains(status))
                throw new IllegalArgumentException("Неизвестный статус обращения.");
        }
    }
    public record Row(String number, String business, String channel, String city, String location,
                      String client, String username, String clientStatus, String status, String responsible,
                      OffsetDateTime createdAt, OffsetDateTime resolvedAt, String categories, String problem) {}
    public record Register(List<Row> rows, long total, LocalDate from, LocalDate through, int maximumRows) {}

    public Register load(Authentication auth, Request request, boolean preview) {
        return load(auth,request,preview,LocalDate.now(ZONE));
    }
    public Register load(Authentication auth, Request request, boolean preview, LocalDate through) {
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof PanelUserPrincipal actor)
                || !actor.isEnabled()) throw new AccessDeniedException("Войдите в панель заново.");
        Set<Long> businesses = access.requireSelectedBusiness(actor.getUserId(),
                request.businessId() == null ? BusinessAccessService.AllAccessibleBusinesses.INSTANCE
                        : new BusinessAccessService.OneBusiness(request.businessId())).businessIds();
        LocalDate from = through.minusDays(request.periodDays() - 1L);
        if (businesses.isEmpty()) return new Register(List.of(), 0, from, through, MAX_ROWS);
        var args = new MapSqlParameterSource("businesses", businesses)
                .addValue("actor", actor.getUserId()).addValue("username", actor.getUsername())
                .addValue("from", Timestamp.from(from.atStartOfDay(ZONE).toInstant()))
                .addValue("until", Timestamp.from(through.plusDays(1).atStartOfDay(ZONE).toInstant()))
                .addValue("status", request.status()).addValue("limit", preview ? 20 : MAX_ROWS + 1);
        // Rank thin global keys before filters; enrich only the selected business/date slice.
        // PRIMARY KEY(user_id,ticket_id) makes a second owner equivalent to an ambiguous raw ID.
        String sql = """
                WITH roots AS (
                    SELECT t.user_id,t.ticket_id,
                           COALESCE(root.created_at,t.created_at) AS opened_at,
                           CASE WHEN root.created_date ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' THEN replace(root.created_date,'-','')
                                WHEN root.created_date ~ '^[0-9]{2}[.][0-9]{2}[.][0-9]{4}$' THEN
                                     substring(root.created_date,7,4)||substring(root.created_date,4,2)||substring(root.created_date,1,2)
                                WHEN root.created_date ~ '^[0-9]{8}$' THEN root.created_date
                                ELSE to_char(COALESCE(root.created_at,t.created_at) AT TIME ZONE 'UTC','YYYYMMDD') END AS number_day
                      FROM tickets t
                      LEFT JOIN messages root ON root.group_msg_id=t.group_msg_id AND root.user_id=t.user_id
                           AND root.ticket_id=t.ticket_id AND (root.channel_id IS NULL OR root.channel_id=t.channel_id)
                     WHERE t.is_general=FALSE
                       AND NOT EXISTS (SELECT 1 FROM tickets duplicate WHERE duplicate.ticket_id=t.ticket_id
                                        AND duplicate.user_id IS DISTINCT FROM t.user_id)
                ), numbered AS MATERIALIZED (
                    SELECT r.*, row_number() OVER (PARTITION BY number_day
                        ORDER BY date_trunc('second',opened_at AT TIME ZONE 'UTC'),ticket_id COLLATE "C") AS sequence
                      FROM roots r
                ), selected AS (
                    SELECT t.user_id,t.ticket_id,t.business_id,t.channel_id,t.status,t.resolved_by,t.resolved_at,
                           t.business_categories,root.client_name,root.username,root.city,root.location_name,
                           root.problem,assigned.responsible,n.opened_at,n.number_day,n.sequence
                      FROM numbered n JOIN tickets t ON t.user_id=n.user_id AND t.ticket_id=n.ticket_id
                      LEFT JOIN messages root ON root.group_msg_id=t.group_msg_id AND root.user_id=t.user_id
                           AND root.ticket_id=t.ticket_id AND (root.channel_id IS NULL OR root.channel_id=t.channel_id)
                      LEFT JOIN ticket_responsibles assigned ON assigned.ticket_id=t.ticket_id
                     WHERE t.business_id IN (:businesses) AND n.opened_at>=:from AND n.opened_at<:until
                       AND (CAST(:status AS text) IS NULL OR t.status=CAST(:status AS text))
                )
                SELECT n.number_day||'-'||lpad(n.sequence::text,greatest(3,length(n.sequence::text)),'0') AS number,
                       b.display_name AS business_name, c.channel_name, n.city, n.location_name,
                       n.client_name, n.username, cs.status AS client_status, n.status,
                       COALESCE(NULLIF(trim(employee.full_name),''), NULLIF(trim(n.responsible),''), n.resolved_by,'') AS operator_name,
                       n.opened_at, CASE WHEN n.status IN ('closed','resolved') THEN n.resolved_at END AS resolved_at,
                       (SELECT string_agg(value,', ' ORDER BY value) FROM jsonb_array_elements_text(n.business_categories)) AS categories,
                       left(n.problem,10000) AS problem, count(*) OVER () AS total
                  FROM selected n
                  JOIN businesses b ON b.id=n.business_id AND b.status='active'
                  LEFT JOIN channels c ON c.id=n.channel_id
                  LEFT JOIN client_statuses cs ON cs.user_id=n.user_id
                  LEFT JOIN users employee ON lower(employee.username)=lower(COALESCE(NULLIF(trim(n.responsible),''),n.resolved_by))
                       AND 1=(SELECT count(*) FROM users du WHERE lower(du.username)=lower(employee.username))
                 WHERE EXISTS (SELECT 1 FROM users reader WHERE reader.id=:actor AND reader.username=:username
                       AND reader.enabled=TRUE AND reader.is_blocked=FALSE
                       AND 1=(SELECT count(*) FROM users du WHERE lower(du.username)=lower(reader.username)))
                   AND (EXISTS (SELECT 1 FROM business_memberships m WHERE m.user_id=:actor
                         AND m.business_id=n.business_id AND m.is_active=TRUE)
                        OR EXISTS (SELECT 1 FROM business_access_grants g WHERE g.user_id=:actor
                         AND g.grant_scope='ALL_BUSINESSES' AND g.is_active=TRUE))
                 ORDER BY n.opened_at DESC,n.ticket_id COLLATE "C" LIMIT :limit
                """;
        long[] total = {0};
        List<Row> rows = jdbc.query(sql, args, (rs, index) -> {
            total[0] = rs.getLong("total");
            return new Row(rs.getString("number"),rs.getString("business_name"),rs.getString("channel_name"),
                    rs.getString("city"),rs.getString("location_name"),rs.getString("client_name"),rs.getString("username"),
                    rs.getString("client_status"),rs.getString("status"),rs.getString("operator_name"),
                    rs.getObject("opened_at",OffsetDateTime.class),rs.getObject("resolved_at",OffsetDateTime.class),
                    rs.getString("categories"),rs.getString("problem"));
        });
        if (!preview && total[0] > MAX_ROWS)
            throw new IllegalArgumentException("В реестре больше " + MAX_ROWS + " обращений. Сократите период или выберите бизнес/статус.");
        return new Register(List.copyOf(rows),total[0],from,through,MAX_ROWS);
    }

    public static byte[] csv(Register report) {
        StringBuilder text = new StringBuilder("\uFEFF");
        text.append("Номер обращения;Бизнес;Канал;Город;Локация;Клиент;Логин клиента;Статус клиента;Статус обращения;Ответственный;Создано (МСК);Закрыто (МСК);Категории;Описание (первые 10000 знаков)\r\n");
        for (Row r : report.rows()) {
            List<String> cells = Arrays.asList(r.number(),r.business(),r.channel(),r.city(),r.location(),r.client(),r.username(),
                    r.clientStatus(),statusLabel(r.status()),r.responsible(),date(r.createdAt()),date(r.resolvedAt()),r.categories(),r.problem());
            text.append(cells.stream().map(DialogRegisterReportService::cell).collect(java.util.stream.Collectors.joining(";"))).append("\r\n");
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }
    private static String date(OffsetDateTime value) { return value == null ? "" : DATE.format(value); }
    private static String cell(String raw) {
        String value = Objects.requireNonNullElse(raw, "");
        String significant = value.stripLeading();
        if (!significant.isEmpty() && "=+-@".indexOf(significant.charAt(0)) >= 0
                || value.startsWith("\t") || value.startsWith("\r") || value.startsWith("\n")) value = "'" + value;
        return "\"" + value.replace("\"","\"\"") + "\"";
    }
    public static String statusLabel(String status) {
        return switch (Objects.requireNonNullElse(status,"")) {
            case "pending" -> "Новое"; case "open" -> "В работе";
            case "resolved" -> "Решено"; case "closed" -> "Закрыто"; default -> Objects.requireNonNullElse(status, "");
        };
    }
}
