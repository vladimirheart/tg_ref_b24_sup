package com.example.panel.service;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import com.example.panel.model.clients.ClientAnalyticsItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.*;

/** Aggregates stay in PostgreSQL; analytics do not depend on the displayed history page. */
final class ClientAnalyticsQuery {
    private static final ZoneId ZONE=ZoneId.of("Europe/Moscow");
    private static final String ROOTS="""
        SELECT m.ticket_id,m.created_at,t.resolved_at,lower(trim(t.status)) AS status,
            COALESCE(NULLIF(trim(m.category),''),'Без категории') AS category,
            COALESCE(NULLIF(concat_ws(' — ',NULLIF(trim(m.city),''),NULLIF(trim(m.location_name),'')),''),'Без локации') AS location
        FROM messages m LEFT JOIN tickets t ON t.ticket_id=m.ticket_id AND t.user_id=m.user_id
            AND t.channel_id IS NOT DISTINCT FROM m.channel_id
        WHERE m.user_id=:user AND (CAST(:from AS timestamptz) IS NULL OR CAST(m.created_at AS timestamptz)>=CAST(:from AS timestamptz))
            AND (CAST(:until AS timestamptz) IS NULL OR CAST(m.created_at AS timestamptz)<CAST(:until AS timestamptz))
        """;
    record Slice(long total,long resolved,long closed,long active,Double averageMinutes,
                 List<ClientAnalyticsItem> categories,List<ClientAnalyticsItem> locations) {}
    private ClientAnalyticsQuery() {}
    private static NamedParameterJdbcTemplate sql(JdbcTemplate jdbc) {
        var bounded=new JdbcTemplate(Objects.requireNonNull(jdbc.getDataSource()));bounded.setQueryTimeout(10);
        return new NamedParameterJdbcTemplate(bounded);
    }
    private static MapSqlParameterSource parameters(long user,Instant from,Instant until) {
        return new MapSqlParameterSource("user",user).addValue("from",from==null?null:Timestamp.from(from))
            .addValue("until",until==null?null:Timestamp.from(until));
    }
    static Slice load(JdbcTemplate jdbc,long user,LocalDate from,LocalDate to,String query) {
        if(from!=null&&to!=null&&from.isAfter(to))throw new IllegalArgumentException("Дата окончания должна быть не раньше начала.");
        var args=parameters(user,from==null?null:from.atStartOfDay(ZONE).toInstant(),to==null?null:to.plusDays(1).atStartOfDay(ZONE).toInstant())
            .addValue("query",query==null?"":query.strip());
        String filtered="WITH roots AS ("+ROOTS+"),selected AS (SELECT * FROM roots WHERE :query='' OR strpos(replace(lower(category||' '||location),'ё','е'),replace(lower(:query),'ё','е'))>0) ";
        long[] counts=new long[4];Double[] average={null};
        sql(jdbc).query(filtered+"""
            SELECT count(*) AS total,count(*) FILTER(WHERE status='resolved') AS resolved,
                count(*) FILTER(WHERE status='closed') AS closed,
                AVG(EXTRACT(EPOCH FROM (CAST(resolved_at AS timestamptz)-CAST(created_at AS timestamptz)))/60)
                    FILTER(WHERE status='resolved' AND CAST(resolved_at AS timestamptz)>=CAST(created_at AS timestamptz)) AS average
            FROM selected
            """,args,rs->{if(rs.next()){counts[0]=rs.getLong("total");counts[1]=rs.getLong("resolved");counts[2]=rs.getLong("closed");counts[3]=counts[0]-counts[1]-counts[2];double value=rs.getDouble("average");average[0]=rs.wasNull()?null:value;}return null;});
        var categories=sql(jdbc).query(filtered+"SELECT category AS label,count(*) AS count FROM selected GROUP BY category ORDER BY count DESC,label LIMIT 20",args,
            (rs,n)->new ClientAnalyticsItem(rs.getString("label"),rs.getLong("count")));
        var locations=sql(jdbc).query(filtered+"SELECT location AS label,count(*) AS count FROM selected GROUP BY location ORDER BY count DESC,label LIMIT 20",args,
            (rs,n)->new ClientAnalyticsItem(rs.getString("label"),rs.getLong("count")));
        return new Slice(counts[0],counts[1],counts[2],counts[3],average[0],categories,locations);
    }
    static Map<String,Long> period(JdbcTemplate jdbc,long user,Instant from,Instant until) {
        return sql(jdbc).query("WITH roots AS ("+ROOTS+") SELECT category,count(*) AS count FROM roots GROUP BY category",
            parameters(user,from,until),rs->{Map<String,Long> result=new LinkedHashMap<>();while(rs.next())result.put(rs.getString("category"),rs.getLong("count"));return result;});
    }
}
