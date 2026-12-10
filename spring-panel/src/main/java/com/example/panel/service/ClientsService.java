package com.example.panel.service;

import com.example.panel.entity.ClientUsername;
import com.example.panel.model.clients.ClientAnalyticsItem;
import com.example.panel.model.clients.ClientBlacklistInfo;
import com.example.panel.model.clients.ClientBlacklistHistoryEntry;
import com.example.panel.model.clients.ClientListItem;
import com.example.panel.model.clients.ClientPhoneEntry;
import com.example.panel.model.clients.ClientProfile;
import com.example.panel.model.clients.ClientProfileHeader;
import com.example.panel.model.clients.ClientProfileStats;
import com.example.panel.model.clients.ClientProfileTicket;
import com.example.panel.model.clients.ClientUsernameEntry;
import com.example.panel.repository.ClientUsernameRepository;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class ClientsService {

    private static final UUID NAMESPACE_URL = UUID.fromString("6ba7b811-9dad-11d1-80b4-00c04fd430c8");
    private static final DateTimeFormatter DISPLAY_DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final DateTimeFormatter PERIOD_RANGE_FORMAT = DateTimeFormatter.ofPattern("dd.MM");
    private static final ZoneId DEFAULT_ZONE = ZoneId.systemDefault();
    private static final int PERIOD_TYPE_LIMIT = 3;

    private final JdbcTemplate jdbcTemplate;
    private final ClientUsernameRepository clientUsernameRepository;
    private final BlacklistHistoryService blacklistHistoryService;

    public ClientsService(JdbcTemplate jdbcTemplate,
                          ClientUsernameRepository clientUsernameRepository,
                          BlacklistHistoryService blacklistHistoryService) {
        this.jdbcTemplate = jdbcTemplate;
        this.clientUsernameRepository = clientUsernameRepository;
        this.blacklistHistoryService = blacklistHistoryService;
    }

    public record ClientTicketPage(List<ClientProfileTicket> items,long total,int page,int pages) {}
    List<ClientProfileTicket> loadProfileTickets(long userId) { return loadProfileTicketPage(userId,1,"").items(); }
    public ClientTicketPage loadProfileTicketPage(long userId,int requestedPage,String query) {
        String sql="""
            WITH roots AS (

                SELECT
                    m.ticket_id,
                    m.group_msg_id AS request_number,
                    m.business,
                    m.city,
                    m.location_type,
                    m.location_name,
                    m.problem,
                    m.created_at,
                    t.status,
                    t.resolved_at AS resolved_at,
                    m.category,
                    m.client_status,
                    m.channel_id,
                    c.channel_name,
                    c.bot_name, t.is_general, t.ticket_public_id,
                    (SELECT count(*) FROM tickets collision WHERE collision.ticket_id = m.ticket_id) AS identity_count
                FROM messages m
                LEFT JOIN tickets t ON m.ticket_id = t.ticket_id AND t.user_id = m.user_id
                    AND t.channel_id IS NOT DISTINCT FROM m.channel_id
                LEFT JOIN channels c ON m.channel_id = c.id
                WHERE m.user_id = :user
 AND (:query='' OR strpos(lower(concat_ws(' ',m.ticket_id,m.group_msg_id::text,m.problem,m.business,m.city,m.location_name,t.status)),lower(:query))>0)
            ),bounds AS (SELECT count(*) AS total,CAST(GREATEST(1,CEIL(count(*)::numeric/20)) AS integer) AS pages,
                CAST(LEAST(:page,GREATEST(1,CEIL(count(*)::numeric/20))) AS integer) AS page FROM roots),
            page_rows AS (SELECT * FROM roots ORDER BY created_at DESC NULLS LAST,ticket_id COLLATE "C" LIMIT 20
                OFFSET (SELECT (page-1)::bigint*20 FROM bounds))
            SELECT bounds.*,p.* FROM bounds LEFT JOIN page_rows p ON TRUE ORDER BY p.created_at DESC NULLS LAST,p.ticket_id COLLATE "C"
            """;
        var args=new org.springframework.jdbc.core.namedparam.MapSqlParameterSource("user",userId).addValue("page",Math.max(1,requestedPage))
            .addValue("query",query==null?"":query.strip());
        return new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(jdbcTemplate).query(sql,args,rs->{
            List<ClientProfileTicket> items=new ArrayList<>();long total=0;int page=1,pages=1;
            while(rs.next()) {
                total=rs.getLong("total");page=rs.getInt("page");pages=rs.getInt("pages");if(rs.getString("ticket_id")==null)continue;
                items.add(new ClientProfileTicket(
                rs.getString("ticket_id"),
                rs.getString("request_number"),
                rs.getString("business"),
                rs.getString("city"),
                rs.getString("location_type"),
                rs.getString("location_name"),
                rs.getString("problem"),
                rs.getString("created_at"),
                rs.getString("status"),
                rs.getString("resolved_at"),
                rs.getString("category"),
                rs.getString("client_status"),
                resolveChannelName(rs.getString("channel_name"), rs.getString("bot_name")),
                rs.getObject("channel_id") != null ? rs.getLong("channel_id") : null,
                profileDialogUrl(rs)
            ));
            }
            return new ClientTicketPage(List.copyOf(items),total,page,pages);
        });
    }

    private String profileDialogUrl(java.sql.ResultSet row) throws java.sql.SQLException {
        String ticketId = row.getString("ticket_id");
        if (!StringUtils.hasText(ticketId)) return null;
        if (Boolean.TRUE.equals(row.getObject("is_general", Boolean.class))) {
            String publicId = row.getString("ticket_public_id");
            return publicId != null && publicId.matches("[0-9a-f]{32}") ? "/general-dialog-work/" + publicId : null;
        }
        if (row.getLong("identity_count") != 1 || row.getObject("is_general") == null) return null;
        var uri = org.springframework.web.util.UriComponentsBuilder.fromPath("/dialogs").queryParam("ticketId", ticketId);
        Long channelId = row.getObject("channel_id", Long.class);
        if (channelId != null) uri.queryParam("channelId", channelId);
        // URLSearchParams uses form decoding: a literal plus must remain a plus.
        return uri.build().encode().toUriString().replace("+", "%2B");
    }

    public List<ClientListItem> loadClients(String blacklistFilter, String statusFilter) {
        return loadClientPage(blacklistFilter, statusFilter).clients();
    }

    public record ClientListPage(List<ClientListItem> clients, long totalCount, long blacklistedCount,
                                 long filteredCount, int page, int pageSize, int totalPages) {
        public ClientListPage(List<ClientListItem> clients,long totalCount,long blacklistedCount) {
            this(clients,totalCount,blacklistedCount,clients.size(),1,20,1);
        }
    }

    public ClientListPage loadClientPage(String blacklistFilter, String statusFilter) {
        return loadClientPage(blacklistFilter,statusFilter,"",1,20,"last","desc");
    }

    public ClientListPage loadClientPage(String blacklist,String status,String query,int page,int size,String sort,String direction) {
        String search=query==null?"":query.strip();
        List<Long> publicIds=null;
        // Compatibility search for the existing SHA-1 public label, without adding a database extension.
        // Only this explicit public-label search reads the compact numeric identity index.
        if(search.toUpperCase(java.util.Locale.ROOT).startsWith("CL-")) {
            final String publicSearch=search.toUpperCase(java.util.Locale.ROOT);
            publicIds=jdbcTemplate.queryForList("SELECT DISTINCT user_id FROM messages WHERE user_id IS NOT NULL",Long.class)
                .stream().filter(id->generatePanelId(id).contains(publicSearch)).toList();
            search="";
        }
        var result=ClientDirectoryQuery.load(jdbcTemplate,blacklist,status,search,publicIds,page,size,sort,direction);
        var clients=result.rows().stream().map(row->new ClientListItem(row.userId(),row.username(),row.clientName(),row.channelName(),
            row.ticketCount(),row.minutes(),formatTimeDuration(row.minutes()),formatTimestamp(row.firstContact()),formatTimestamp(row.lastContact()),
            row.status(),generatePanelId(row.userId()),row.blacklisted(),row.unblockRequested())).toList();
        return new ClientListPage(clients,result.total(),result.blacklisted(),result.filtered(),result.page(),result.size(),result.pages());
    }

    public Optional<ClientProfile> loadClientProfile(long userId) {
        ClientProfileHeader header = jdbcTemplate.query(
            """
                SELECT
                    m.user_id,
                    (
                        SELECT latest_username.username
                          FROM messages latest_username
                         WHERE latest_username.user_id = m.user_id
                           AND latest_username.username IS NOT NULL
                           AND latest_username.username <> ''
                         ORDER BY latest_username.created_at DESC NULLS LAST
                         LIMIT 1
                    ) AS username,
                    (
                        SELECT latest_client.client_name
                          FROM messages latest_client
                         WHERE latest_client.user_id = m.user_id
                           AND latest_client.client_name IS NOT NULL
                           AND latest_client.client_name <> ''
                         ORDER BY latest_client.created_at DESC NULLS LAST
                         LIMIT 1
                    ) AS client_name,
                    m.channel_id,
                    c.channel_name,
                    c.platform,
                    CASE
                        WHEN EXISTS (
                            SELECT 1
                              FROM web_form_sessions w
                             WHERE w.ticket_id = m.ticket_id
                        ) THEN 'web_form'
                        WHEN lower(COALESCE(c.platform, '')) = 'vk' THEN 'vk'
                        WHEN lower(COALESCE(c.platform, '')) = 'max' THEN 'max'
                        WHEN lower(COALESCE(c.platform, '')) = 'telegram'
                             OR c.platform IS NULL
                             OR trim(COALESCE(c.platform, '')) = '' THEN 'telegram'
                        ELSE lower(c.platform)
                    END AS source_key
                FROM messages m
                LEFT JOIN channels c ON m.channel_id = c.id
                WHERE m.user_id = ?
                ORDER BY m.created_at DESC NULLS LAST
                LIMIT 1
                """,
            rs -> rs.next()
                ? new ClientProfileHeader(
                    rs.getLong("user_id"),
                    rs.getString("username"),
                    rs.getString("client_name"),
                    rs.getObject("channel_id") != null ? rs.getLong("channel_id") : null,
                    rs.getString("channel_name"),
                    rs.getString("platform"),
                    normalizeClientSourceKey(rs.getString("source_key"), rs.getString("platform")),
                    resolveClientSourceLabel(rs.getString("source_key"), rs.getString("platform")),
                    resolveClientSourceIdentifierLabel(rs.getString("source_key"), rs.getString("platform")),
                    resolveClientSourceIdentifierHint(rs.getString("source_key"), rs.getString("platform"))
                )
                : null,
            userId
        );
        if (header == null) {
            return Optional.empty();
        }

        List<ClientProfileTicket> tickets = loadProfileTickets(userId);

        int totalMinutes = loadTotalMinutes(userId);
        ClientProfileStats stats = jdbcTemplate.query(
            """
                SELECT
                    COUNT(*) AS total,
                    SUM(CASE WHEN lower(trim(t.status)) = 'resolved' THEN 1 ELSE 0 END) AS resolved,
                    SUM(CASE WHEN COALESCE(lower(trim(t.status)), 'pending') NOT IN ('resolved','closed') THEN 1 ELSE 0 END) AS pending
                FROM messages m
                LEFT JOIN tickets t ON m.ticket_id = t.ticket_id AND t.user_id = m.user_id
                    AND t.channel_id IS NOT DISTINCT FROM m.channel_id
                WHERE m.user_id = ?
                """,
            rs -> {
                if (!rs.next()) {
                    return new ClientProfileStats(
                        0,
                        0,
                        0,
                        totalMinutes,
                        formatTimeDuration(totalMinutes)
                    );
                }
                return new ClientProfileStats(
                    rs.getInt("total"),
                    rs.getInt("resolved"),
                    rs.getInt("pending"),
                    totalMinutes,
                    formatTimeDuration(totalMinutes)
                );
            },
            userId
        );

        ClientBlacklistInfo blacklistInfo = loadClientBlacklist(userId);
        Double averageRating = loadAverageRating(userId);
        List<ClientAnalyticsItem> ratingStats = loadRatingStats(userId);
        long ratingTotal = ratingStats.stream().mapToLong(ClientAnalyticsItem::count).sum();
        String clientStatus = loadClientStatus(userId);
        List<ClientUsernameEntry> usernameHistory = loadUsernameHistory(userId);
        List<ClientBlacklistHistoryEntry> blacklistHistory = loadBlacklistHistory(userId);
        var aggregate=ClientAnalyticsQuery.load(jdbcTemplate,userId,null,null,"");
        List<ClientAnalyticsItem> categoryStats=aggregate.categories();
        List<ClientAnalyticsItem> locationStats=aggregate.locations();
        List<ClientProfile.ClientPeriodComparison> periodComparisons=loadPeriodComparisons(userId);
        List<ClientPhoneEntry> phonesTelegram = loadClientPhones(userId, "telegram");
        List<ClientPhoneEntry> phonesManual = loadClientPhones(userId, "manual");

        return Optional.of(new ClientProfile(
            header,
            stats,
            tickets,
            blacklistInfo,
            averageRating,
            ratingStats,
            ratingTotal,
            clientStatus,
            usernameHistory,
            blacklistHistory,
            categoryStats,
            locationStats,
            periodComparisons,
            phonesTelegram,
            phonesManual
        ));
    }

    private String normalizeClientSourceKey(String sourceKey, String platform) {
        String normalizedSource = sourceKey != null ? sourceKey.trim().toLowerCase() : "";
        if (!normalizedSource.isEmpty()) {
            return normalizedSource;
        }
        String normalizedPlatform = platform != null ? platform.trim().toLowerCase() : "";
        return normalizedPlatform.isEmpty() ? "telegram" : normalizedPlatform;
    }

    private String resolveClientSourceLabel(String sourceKey, String platform) {
        return switch (normalizeClientSourceKey(sourceKey, platform)) {
            case "vk" -> "VK";
            case "max" -> "MAX";
            case "web_form" -> "Внешняя форма";
            case "telegram" -> "Telegram";
            default -> "Неизвестный источник";
        };
    }

    private String resolveClientSourceIdentifierLabel(String sourceKey, String platform) {
        return switch (normalizeClientSourceKey(sourceKey, platform)) {
            case "vk" -> "ID клиента в VK";
            case "max" -> "ID клиента в MAX";
            case "web_form" -> "ID клиента во внешней форме";
            case "telegram" -> "ID клиента в Telegram";
            default -> "ID клиента в источнике";
        };
    }

    private String resolveClientSourceIdentifierHint(String sourceKey, String platform) {
        return switch (normalizeClientSourceKey(sourceKey, platform)) {
            case "web_form" -> "Для внешней формы используется внутренний синтетический идентификатор сессии клиента.";
            case "vk", "max", "telegram" -> "Показывается внешний идентификатор клиента в исходном канале.";
            default -> "Показывается идентификатор клиента в исходном канале.";
        };
    }

    private List<ClientUsernameEntry> loadUsernameHistory(long userId) {
        List<ClientUsername> entries = clientUsernameRepository.findByUserIdOrderBySeenAtDesc(userId);
        if (entries.isEmpty()) {
            return List.of();
        }
        List<ClientUsernameEntry> history = new ArrayList<>();
        for (ClientUsername entry : entries) {
            history.add(new ClientUsernameEntry(
                entry.getUsername(),
                formatOffsetDateTime(entry.getSeenAt())
            ));
        }
        return history;
    }

    public Map<String,Object> loadClientAnalytics(long userId,java.time.LocalDate from,java.time.LocalDate to,String query) {
        var slice=ClientAnalyticsQuery.load(jdbcTemplate,userId,from,to,query);
        Map<String,Object> result=new LinkedHashMap<>();result.put("total",slice.total());result.put("resolved",slice.resolved());
        result.put("closed",slice.closed());result.put("active",slice.active());result.put("averageMinutes",slice.averageMinutes());
        result.put("categories",slice.categories());result.put("locations",slice.locations());result.put("breakdownLimit",20);
        return result;
    }
    private List<ClientProfile.ClientPeriodComparison> loadPeriodComparisons(long userId) {
        var now=ZonedDateTime.now(ZoneId.of("Europe/Moscow"));
        var starts=List.of(now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(now.getZone()),
            now.toLocalDate().withDayOfMonth(1).atStartOfDay(now.getZone()),now.toLocalDate().withDayOfYear(1).atStartOfDay(now.getZone()));
        List<ClientProfile.ClientPeriodComparison> result=new ArrayList<>();
        for(int i=0;i<3;i++) {
            var start=starts.get(i);var previousStart=i==0?start.minusWeeks(1):i==1?start.minusMonths(1):start.minusYears(1);
            var previousEnd=i==0?now.minusWeeks(1):i==1?now.minusMonths(1):now.minusYears(1);
            var current=ClientAnalyticsQuery.period(jdbcTemplate,userId,start.toInstant(),now.toInstant());
            var previous=ClientAnalyticsQuery.period(jdbcTemplate,userId,previousStart.toInstant(),previousEnd.toInstant());
            long currentTotal=current.values().stream().mapToLong(Long::longValue).sum(),previousTotal=previous.values().stream().mapToLong(Long::longValue).sum();
            result.add(new ClientProfile.ClientPeriodComparison(List.of("wow","mom","yoy").get(i),List.of("WoW","MoM","YoY").get(i),
                List.of("Неделя к неделе","Месяц к месяцу","Год к году").get(i),currentTotal,previousTotal,formatPeriodDelta(currentTotal,previousTotal),
                resolvePeriodDeltaTone(currentTotal,previousTotal),formatPeriodRange(start,now),formatPeriodRange(previousStart,previousEnd),buildTypeComparisons(current,previous)));
        }
        return List.copyOf(result);
    }

    List<ClientProfile.ClientPeriodComparison> buildPeriodComparisons(List<ClientProfileTicket> tickets, ZonedDateTime now) {
        ZonedDateTime safeNow = now != null ? now : ZonedDateTime.now(DEFAULT_ZONE);
        ZoneId zone = safeNow.getZone();
        List<ClientTrendTicket> uniqueTickets = buildUniqueTrendTickets(tickets);

        ZonedDateTime weekStart = safeNow.toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .atStartOfDay(zone);
        ZonedDateTime monthStart = safeNow.toLocalDate().withDayOfMonth(1).atStartOfDay(zone);
        ZonedDateTime yearStart = safeNow.toLocalDate().withDayOfYear(1).atStartOfDay(zone);

        return List.of(
            buildPeriodComparison(
                "wow",
                "WoW",
                "Неделя к неделе",
                weekStart,
                safeNow,
                weekStart.minusWeeks(1),
                safeNow.minusWeeks(1),
                uniqueTickets
            ),
            buildPeriodComparison(
                "mom",
                "MoM",
                "Месяц к месяцу",
                monthStart,
                safeNow,
                monthStart.minusMonths(1),
                safeNow.minusMonths(1),
                uniqueTickets
            ),
            buildPeriodComparison(
                "yoy",
                "YoY",
                "Год к году",
                yearStart,
                safeNow,
                yearStart.minusYears(1),
                safeNow.minusYears(1),
                uniqueTickets
            )
        );
    }

    private List<ClientTrendTicket> buildUniqueTrendTickets(List<ClientProfileTicket> tickets) {
        if (tickets == null || tickets.isEmpty()) {
            return List.of();
        }
        Map<String, TrendAccumulator> byTicket = new LinkedHashMap<>();
        for (ClientProfileTicket ticket : tickets) {
            if (ticket == null || !StringUtils.hasText(ticket.ticketId())) {
                continue;
            }
            Instant createdAt = parseInstant(ticket.createdAt());
            if (createdAt == null) {
                continue;
            }
            String ticketId = ticket.ticketId();
            TrendAccumulator accumulator = byTicket.computeIfAbsent(ticketId, key -> new TrendAccumulator());
            if (accumulator.createdAt == null || createdAt.isBefore(accumulator.createdAt)) {
                accumulator.createdAt = createdAt;
            }
            if (StringUtils.hasText(ticket.category())
                    && (accumulator.categoryAt == null || createdAt.isAfter(accumulator.categoryAt))) {
                accumulator.categoryAt = createdAt;
                accumulator.category = ticket.category().trim();
            }
        }
        List<ClientTrendTicket> result = new ArrayList<>(byTicket.size());
        byTicket.values().forEach(accumulator -> {
            if (accumulator.createdAt != null) {
                result.add(new ClientTrendTicket(
                    accumulator.createdAt,
                    StringUtils.hasText(accumulator.category) ? accumulator.category : "Без категории"
                ));
            }
        });
        return result;
    }

    private ClientProfile.ClientPeriodComparison buildPeriodComparison(
            String key,
            String label,
            String description,
            ZonedDateTime currentStart,
            ZonedDateTime currentEnd,
            ZonedDateTime previousStart,
            ZonedDateTime previousEnd,
            List<ClientTrendTicket> tickets) {
        ClientPeriodSlice current = collectPeriodSlice(tickets, currentStart.toInstant(), currentEnd.toInstant());
        ClientPeriodSlice previous = collectPeriodSlice(tickets, previousStart.toInstant(), previousEnd.toInstant());
        List<ClientProfile.ClientTypeComparison> types = buildTypeComparisons(current.types(), previous.types());
        return new ClientProfile.ClientPeriodComparison(
            key,
            label,
            description,
            current.total(),
            previous.total(),
            formatPeriodDelta(current.total(), previous.total()),
            resolvePeriodDeltaTone(current.total(), previous.total()),
            formatPeriodRange(currentStart, currentEnd),
            formatPeriodRange(previousStart, previousEnd),
            types
        );
    }

    private ClientPeriodSlice collectPeriodSlice(List<ClientTrendTicket> tickets, Instant startInclusive, Instant endExclusive) {
        Map<String, Long> typeCounts = new HashMap<>();
        long total = 0L;
        for (ClientTrendTicket ticket : tickets) {
            Instant createdAt = ticket.createdAt();
            if (createdAt.isBefore(startInclusive) || !createdAt.isBefore(endExclusive)) {
                continue;
            }
            total += 1L;
            typeCounts.merge(ticket.type(), 1L, Long::sum);
        }
        return new ClientPeriodSlice(total, typeCounts);
    }

    private List<ClientProfile.ClientTypeComparison> buildTypeComparisons(
            Map<String, Long> current,
            Map<String, Long> previous) {
        Set<String> labels = new HashSet<>();
        labels.addAll(current.keySet());
        labels.addAll(previous.keySet());
        return labels.stream()
            .sorted((left, right) -> {
                long leftPeak = Math.max(current.getOrDefault(left, 0L), previous.getOrDefault(left, 0L));
                long rightPeak = Math.max(current.getOrDefault(right, 0L), previous.getOrDefault(right, 0L));
                int peakCompare = Long.compare(rightPeak, leftPeak);
                if (peakCompare != 0) {
                    return peakCompare;
                }
                long leftCurrent = current.getOrDefault(left, 0L);
                long rightCurrent = current.getOrDefault(right, 0L);
                int currentCompare = Long.compare(rightCurrent, leftCurrent);
                return currentCompare != 0 ? currentCompare : left.compareToIgnoreCase(right);
            })
            .limit(PERIOD_TYPE_LIMIT)
            .map(type -> new ClientProfile.ClientTypeComparison(
                type,
                current.getOrDefault(type, 0L),
                previous.getOrDefault(type, 0L)
            ))
            .toList();
    }

    private String formatPeriodDelta(long current, long previous) {
        if (previous == 0L) {
            return current == 0L ? "0%" : "новое";
        }
        long percent = Math.round(((double) current - previous) * 100.0d / previous);
        if (percent > 0L) {
            return "↑ +" + percent + "%";
        }
        if (percent < 0L) {
            return "↓ " + percent + "%";
        }
        return "0%";
    }

    private String resolvePeriodDeltaTone(long current, long previous) {
        if (previous == 0L && current > 0L) {
            return "new";
        }
        if (current > previous) {
            return "up";
        }
        if (current < previous) {
            return "down";
        }
        return "flat";
    }

    private String formatPeriodRange(ZonedDateTime start, ZonedDateTime end) {
        return PERIOD_RANGE_FORMAT.format(start) + "–" + PERIOD_RANGE_FORMAT.format(end);
    }

    private int loadTotalMinutes(long userId) {
        List<TicketTimingRow> rows = jdbcTemplate.query(
            """
                SELECT DISTINCT
                    t.ticket_id,
                    t.status,
                    t.resolved_at,
                    ch.first_response_time
                FROM messages m
                JOIN tickets t ON m.ticket_id = t.ticket_id AND t.user_id = m.user_id
                    AND t.channel_id IS NOT DISTINCT FROM m.channel_id
                LEFT JOIN (
                    SELECT ticket_id, channel_id, MIN(timestamp) AS first_response_time
                    FROM chat_history
                    WHERE sender IS NOT NULL
                      AND TRIM(sender) <> ''
                      AND LOWER(TRIM(sender)) NOT IN ('user', 'клиент', 'client', 'customer', 'пользователь', 'system', 'bot', 'questionnaire')
                    GROUP BY ticket_id, channel_id
                ) ch ON t.ticket_id = ch.ticket_id AND t.channel_id IS NOT DISTINCT FROM ch.channel_id
                WHERE m.user_id = ?
                  AND 1=(SELECT count(*) FROM tickets collision WHERE collision.ticket_id=t.ticket_id
                    AND collision.channel_id IS NOT DISTINCT FROM t.channel_id)
                """,
            (rs, rowNum) -> new TicketTimingRow(
                rs.getString("ticket_id"),
                rs.getString("status"),
                rs.getString("resolved_at"),
                rs.getString("first_response_time")
            ),
            userId
        );

        int total = 0;
        for (TicketTimingRow row : rows) {
            if (!isResolvedStatus(row.status())) {
                continue;
            }
            Instant resolvedAt = parseInstant(row.resolvedAt());
            Instant firstResponseAt = parseInstant(row.firstResponseTime());
            if (resolvedAt == null || firstResponseAt == null || resolvedAt.isBefore(firstResponseAt)) {
                continue;
            }
            total += Math.toIntExact(Duration.between(firstResponseAt, resolvedAt).toMinutes());
        }
        return Math.max(0, total);
    }

    /** Same client population/current status as /clients; no profile/N+1 loading. */
    public Map<String, Long> loadClientStatusUsage() {
        return jdbcTemplate.query("""
                SELECT TRIM(s.status) AS status, COUNT(*) AS total
                  FROM client_statuses s
                 WHERE NULLIF(TRIM(s.status), '') IS NOT NULL
                   AND EXISTS (SELECT 1 FROM messages m WHERE m.user_id = s.user_id)
                 GROUP BY TRIM(s.status)
                """, rs -> {
            Map<String, Long> counts = new LinkedHashMap<>();
            while (rs.next()) counts.put(rs.getString("status"), rs.getLong("total"));
            return counts;
        });
    }

    public List<String> loadKnownClientStatuses() {
        LinkedHashSet<String> statuses = new LinkedHashSet<>();

        jdbcTemplate.query(
            """
                SELECT status
                FROM client_statuses
                WHERE status IS NOT NULL
                  AND TRIM(status) <> ''
                ORDER BY status
                """,
            rs -> {
                String value = rs.getString("status");
                if (StringUtils.hasText(value)) {
                    statuses.add(value.trim());
                }
            }
        );

        jdbcTemplate.query(
            """
                SELECT DISTINCT client_status
                FROM messages
                WHERE client_status IS NOT NULL
                  AND TRIM(client_status) <> ''
                ORDER BY client_status
                """,
            rs -> {
                String value = rs.getString("client_status");
                if (StringUtils.hasText(value)) {
                    statuses.add(value.trim());
                }
            }
        );

        return List.copyOf(statuses);
    }

    private ClientBlacklistInfo loadClientBlacklist(long userId) {
        return jdbcTemplate.query(
            """
                SELECT is_blacklisted, reason, added_at, added_by, unblock_requested
                FROM client_blacklist
                WHERE user_id = ?
                """,
            rs -> {
                if (!rs.next()) {
                    return new ClientBlacklistInfo(false, false, null, null, null, null);
                }
                boolean blacklisted = rs.getBoolean("is_blacklisted");
                boolean unblockRequested = rs.getBoolean("unblock_requested");
                String addedAt = formatTimestamp(rs.getString("added_at"));
                String addedBy = rs.getString("added_by");
                String reason = rs.getString("reason");
                String blockedFor = blacklistHistoryService.calculateDurationFromLastBlock(String.valueOf(userId), null)
                    .map(blacklistHistoryService::formatDuration)
                    .orElse(null);
                return new ClientBlacklistInfo(blacklisted, unblockRequested, addedAt, addedBy, reason, blockedFor);
            },
            String.valueOf(userId)
        );
    }

    private List<ClientBlacklistHistoryEntry> loadBlacklistHistory(long userId) {
        if (!blacklistHistoryService.historyTableExists()) {
            return List.of();
        }
        return jdbcTemplate.query(
            """
                SELECT action, reason, actor, created_at
                FROM client_blacklist_history
                WHERE user_id = ?
                ORDER BY created_at DESC
                """,
            (rs, rowNum) -> {
                String action = rs.getString("action");
                String actionLabel = "blocked".equalsIgnoreCase(action)
                    ? "Блокировка"
                    : "unblocked".equalsIgnoreCase(action) ? "Разблокировка" : action;
                return new ClientBlacklistHistoryEntry(
                    action,
                    actionLabel,
                    formatTimestamp(rs.getString("created_at")),
                    rs.getString("actor"),
                    rs.getString("reason")
                );
            },
            String.valueOf(userId)
        );
    }

    private String loadClientStatus(long userId) {
        return jdbcTemplate.query(
            "SELECT status FROM client_statuses WHERE user_id = ?",
            rs -> rs.next() ? rs.getString("status") : null,
            userId
        );
    }

    private List<ClientPhoneEntry> loadClientPhones(long userId, String source) {
        return jdbcTemplate.query(
            """
                SELECT id, phone, label, source, is_active, created_at, created_by
                FROM client_phones
                WHERE user_id = ? AND source = ? AND is_active = TRUE
                ORDER BY created_at DESC
                """,
            (rs, rowNum) -> new ClientPhoneEntry(
                rs.getLong("id"),
                rs.getString("phone"),
                rs.getString("label"),
                rs.getString("source"),
                rs.getObject("is_active") != null ? rs.getBoolean("is_active") : null,
                formatTimestamp(rs.getString("created_at")),
                rs.getString("created_by")
            ),
            userId,
            source
        );
    }

    private Double loadAverageRating(long userId) {
        return jdbcTemplate.query(
            "SELECT AVG(rating) AS avg_rating FROM feedbacks WHERE user_id = ?",
            rs -> {
                if (!rs.next()) {
                    return null;
                }
                double average = rs.getDouble("avg_rating");
                return rs.wasNull() ? null : average;
            },
            userId
        );
    }

    private List<ClientAnalyticsItem> loadRatingStats(long userId) {
        Map<Integer, Long> counts = new HashMap<>();
        jdbcTemplate.query(
            "SELECT rating, COUNT(*) AS rating_count FROM feedbacks WHERE user_id = ? GROUP BY rating",
            rs -> {
                while (rs.next()) {
                    Integer rating = rs.getObject("rating") != null ? rs.getInt("rating") : null;
                    if (rating != null && rating >= 1 && rating <= 5) {
                        counts.put(rating, rs.getLong("rating_count"));
                    }
                }
                return null;
            },
            userId
        );

        List<ClientAnalyticsItem> stats = new ArrayList<>();
        for (int rating = 5; rating >= 1; rating--) {
            stats.add(new ClientAnalyticsItem(rating + "★", counts.getOrDefault(rating, 0L)));
        }
        return stats;
    }

    private String resolveChannelName(String channelName, String botName) {
        if (StringUtils.hasText(channelName)) {
            return channelName.trim();
        }
        if (StringUtils.hasText(botName)) {
            return botName.trim();
        }
        return null;
    }

    private String formatTimeDuration(Integer minutes) {
        if (minutes == null) {
            return "0 ч 0 мин";
        }
        int value = Math.max(0, minutes);
        int hours = value / 60;
        int mins = value % 60;
        if (hours == 0) {
            return String.format("%d мин", mins);
        }
        if (mins == 0) {
            return String.format("%d ч", hours);
        }
        return String.format("%d ч %d мин", hours, mins);
    }

    private String formatTimestamp(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String trimmed = value.trim().replace('T', ' ');
        int offsetPlus = trimmed.indexOf('+', 10);
        int offsetMinus = trimmed.indexOf('-', 10);
        int offsetIndex = offsetPlus > 0 ? offsetPlus : offsetMinus;
        if (offsetIndex > 0) {
            trimmed = trimmed.substring(0, offsetIndex);
        }
        int dotIndex = trimmed.indexOf('.');
        if (dotIndex > 0) {
            trimmed = trimmed.substring(0, dotIndex);
        }
        return trimmed;
    }

    private String formatOffsetDateTime(OffsetDateTime value) {
        return value == null ? null : DISPLAY_DATE_FORMAT.format(value);
    }

    private boolean isResolvedStatus(String status) {
        return com.example.panel.model.clients.ClientTicketState.of(status).isCompleted();
    }

    private Instant parseInstant(String rawValue) {
        if (!StringUtils.hasText(rawValue)) {
            return null;
        }
        String raw = rawValue.trim();
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return OffsetDateTime.parse(raw).toInstant();
        } catch (DateTimeParseException ignored) {
        }
        try {
            String normalized = raw.replace(' ', 'T');
            if (normalized.matches(".*[+-]\\d{2}$")) {
                normalized += ":00";
            }
            return OffsetDateTime.parse(normalized).toInstant();
        } catch (DateTimeParseException ignored) {
        }
        try {
            String compact = raw.replace(' ', 'T');
            if (compact.length() >= 19) {
                return LocalDateTime.parse(compact.substring(0, 19)).toInstant(ZoneOffset.UTC);
            }
        } catch (DateTimeParseException ignored) {
        }
        return null;
    }

    private String generatePanelId(Long userId) {
        if (userId == null) {
            return "CL-" + Base64.getEncoder()
                .encodeToString(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8))
                .substring(0, 8)
                .toUpperCase();
        }
        UUID uuid = uuid5(NAMESPACE_URL, "client:" + userId);
        return "CL-" + uuid.toString().replace("-", "").substring(0, 8).toUpperCase();
    }

    private UUID uuid5(UUID namespace, String name) {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            sha1.update(toBytes(namespace));
            sha1.update(name.getBytes(StandardCharsets.UTF_8));
            byte[] hash = sha1.digest();
            hash[6] &= 0x0f;
            hash[6] |= 0x50;
            hash[8] &= 0x3f;
            hash[8] |= 0x80;
            ByteBuffer buffer = ByteBuffer.wrap(hash, 0, 16);
            return new UUID(buffer.getLong(), buffer.getLong());
        } catch (Exception ex) {
            return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
        }
    }

    private byte[] toBytes(UUID uuid) {
        ByteBuffer buffer = ByteBuffer.allocate(16);
        buffer.putLong(uuid.getMostSignificantBits());
        buffer.putLong(uuid.getLeastSignificantBits());
        return buffer.array();
    }

    private static final class TrendAccumulator {
        private Instant createdAt;
        private Instant categoryAt;
        private String category;
    }

    private record ClientTrendTicket(Instant createdAt, String type) {
    }

    private record ClientPeriodSlice(long total, Map<String, Long> types) {
    }

    private record TicketTimingRow(
        String ticketId,
        String status,
        String resolvedAt,
        String firstResponseTime
    ) {
    }
}
