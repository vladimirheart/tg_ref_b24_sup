package com.example.panel.service;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.*;

/** One PostgreSQL snapshot for filtered counts, a bounded page and batch work times. */
final class ClientDirectoryQuery {
    private ClientDirectoryQuery() {}
    record Row(long userId,String username,String clientName,String channelName,long ticketCount,int minutes,
               String firstContact,String lastContact,String status,boolean blacklisted,boolean unblockRequested) {}
    record Result(List<Row> rows,long total,long blacklisted,long filtered,int page,int size,int pages) {}
    static Result load(JdbcTemplate jdbc,String blacklist,String status,String query,List<Long> publicIds,
                       int requestedPage,int requestedSize,String sort,String direction) {
        int size=requestedSize<1?20:Math.min(100,requestedSize);
        String column=Map.of("id","user_id","username","lower(username)","name","lower(client_name)",
            "channel","lower(channel_name)","tickets","ticket_count","time","minutes","first","first_contact",
            "last","last_contact","status","lower(status)").getOrDefault(sort==null?"last":sort,"last_contact");
        boolean timeSort="minutes".equals(column);
        String order=column+("asc".equalsIgnoreCase(direction)?" ASC":" DESC")+" NULLS LAST,user_id ASC";
        var args=new MapSqlParameterSource("size",size).addValue("page",Math.max(1,requestedPage))
            .addValue("blacklist",Set.of("0","1").contains(Objects.requireNonNullElse(blacklist,""))?blacklist:"")
            .addValue("status",Objects.requireNonNullElse(status,"")).addValue("query",Objects.requireNonNullElse(query,""));
        String identity="";
        if(publicIds!=null) {
            identity=publicIds.isEmpty()?" AND FALSE":" AND user_id IN (:identities)";
            if(!publicIds.isEmpty())args.addValue("identities",publicIds);
        }
        String timing="""
            SELECT m.user_id,CAST(LEAST(2147483647,COALESCE(SUM(GREATEST(0,FLOOR(EXTRACT(EPOCH FROM
                (CAST(t.resolved_at AS timestamptz)-CAST(first_reply.at AS timestamptz)))/60))),0)) AS integer) AS minutes
            FROM messages m JOIN tickets t ON t.ticket_id=m.ticket_id AND t.user_id=m.user_id
                AND t.channel_id IS NOT DISTINCT FROM m.channel_id
            JOIN LATERAL (SELECT MIN(h.timestamp) AS at FROM chat_history h WHERE h.ticket_id=t.ticket_id
                AND h.channel_id IS NOT DISTINCT FROM t.channel_id AND h.sender IS NOT NULL AND trim(h.sender)<>''
                AND lower(trim(h.sender)) NOT IN ('user','клиент','client','customer','пользователь','system','bot','questionnaire')) first_reply ON TRUE
            WHERE lower(trim(t.status)) IN ('resolved','closed') AND t.resolved_at IS NOT NULL AND first_reply.at IS NOT NULL
                AND 1=(SELECT count(*) FROM tickets collision WHERE collision.ticket_id=t.ticket_id
                    AND collision.channel_id IS NOT DISTINCT FROM t.channel_id)
            """+(timeSort?"":" AND m.user_id IN (SELECT user_id FROM page_rows)")+" GROUP BY m.user_id";
        String sql="""
            WITH population AS (
                SELECT m.user_id,count(*) AS ticket_count,MIN(m.created_at) AS first_contact,MAX(m.created_at) AS last_contact,
                    (array_agg(m.username ORDER BY m.created_at DESC NULLS LAST,m.ticket_id COLLATE "C" DESC)
                        FILTER(WHERE m.username IS NOT NULL AND m.username<>''))[1] AS username,
                    (array_agg(m.client_name ORDER BY m.created_at DESC NULLS LAST,m.ticket_id COLLATE "C" DESC)
                        FILTER(WHERE m.client_name IS NOT NULL AND m.client_name<>''))[1] AS client_name,
                    (array_agg(m.channel_id ORDER BY m.created_at DESC NULLS LAST,m.ticket_id COLLATE "C" DESC))[1] AS channel_id
                FROM messages m WHERE m.user_id IS NOT NULL GROUP BY m.user_id
            )
            """+(timeSort?",timing AS ("+timing+")":"")+"""
            ,directory AS (
                SELECT p.*,COALESCE(NULLIF(trim(c.channel_name),''),NULLIF(trim(c.bot_name),'')) AS channel_name,
                    NULLIF(trim(s.status),'') AS status,COALESCE(b.is_blacklisted,FALSE) AS blacklisted,
                    COALESCE(b.unblock_requested,FALSE) AS unblock_requested
            """+(timeSort?",COALESCE(timing.minutes,0) AS minutes ":"")+"""
                FROM population p LEFT JOIN channels c ON c.id=p.channel_id
                    LEFT JOIN client_statuses s ON s.user_id=p.user_id
                    LEFT JOIN client_blacklist b ON b.user_id=p.user_id::text
            """+(timeSort?" LEFT JOIN timing ON timing.user_id=p.user_id":"")+"""
            ),filtered AS (
                SELECT * FROM directory WHERE (:blacklist='' OR blacklisted=(:blacklist='1'))
                    AND (:status='' OR status=:status)
                    AND (:query='' OR strpos(lower(concat_ws(' ',user_id::text,username,client_name,channel_name,status)),lower(:query))>0)
            """+identity+"""
            ),counts AS (
                SELECT (SELECT count(*) FROM directory) AS total,
                    (SELECT count(*) FROM directory WHERE blacklisted) AS blacklist_total,
                    count(*) AS filtered_count FROM filtered
            ),bounds AS (
                SELECT *,CAST(GREATEST(1,CEIL(filtered_count::numeric/:size)) AS integer) AS pages,
                    CAST(LEAST(:page,GREATEST(1,CEIL(filtered_count::numeric/:size))) AS integer) AS page FROM counts
            ),page_rows AS (
                SELECT * FROM filtered ORDER BY
            """+order+" LIMIT :size OFFSET (SELECT (page-1)::bigint*:size FROM bounds))"
            +(timeSort?"":",timing AS ("+timing+")")+"""
            SELECT bounds.*,p.*
            """+(timeSort?"":",COALESCE(timing.minutes,0) AS minutes ")+"""
            FROM bounds LEFT JOIN page_rows p ON TRUE
            """+(timeSort?"":" LEFT JOIN timing ON timing.user_id=p.user_id")+" ORDER BY "+order.replace("user_id","p.user_id");
        return new NamedParameterJdbcTemplate(jdbc).query(sql,args,rs->{
            List<Row> rows=new ArrayList<>();long total=0,blacklisted=0,filtered=0;int page=1,pages=1;
            while(rs.next()) {
                total=rs.getLong("total");blacklisted=rs.getLong("blacklist_total");filtered=rs.getLong("filtered_count");
                page=rs.getInt("page");pages=rs.getInt("pages");if(rs.getObject("user_id")==null)continue;
                rows.add(new Row(rs.getLong("user_id"),rs.getString("username"),rs.getString("client_name"),rs.getString("channel_name"),
                    rs.getLong("ticket_count"),rs.getInt("minutes"),rs.getString("first_contact"),rs.getString("last_contact"),
                    rs.getString("status"),rs.getBoolean("blacklisted"),rs.getBoolean("unblock_requested")));
            }
            return new Result(List.copyOf(rows),total,blacklisted,filtered,page,size,pages);
        });
    }
}
