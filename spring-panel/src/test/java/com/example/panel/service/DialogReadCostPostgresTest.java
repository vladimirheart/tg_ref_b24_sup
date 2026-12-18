package com.example.panel.service;

import com.example.panel.model.dialog.DialogListQuery;
import com.example.panel.security.PanelUserPrincipal;
import com.example.panel.support.PanelTimestampSqlSupport;
import com.example.panel.support.PostgresqlJdbcTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

/** Real PostgreSQL plans and result fingerprints; no wall-clock threshold or production connection. */
class DialogReadCostPostgresTest {
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules()
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    private final Map<String, Statement> captured = new LinkedHashMap<>();
    private final Map<String, Object> evidence = new LinkedHashMap<>();
    private String operation;
    private record Statement(String sql, Object[] args, SqlParameterSource named) {}

    @Test @Timeout(120)
    void boundedReadsAndRegisterAvoidPerRootDuplicateAggregates() throws Exception {
        JdbcTemplate jdbc = PostgresqlJdbcTestSupport.freshJdbcTemplateDefaultStringType("dialog_cost391");
        Flyway.configure().dataSource(jdbc.getDataSource()).locations("classpath:db/migration/postgresql").load().migrate();
        jdbc.setQueryTimeout(15);
        jdbc.execute("""
                TRUNCATE tickets,messages,channels,chat_history,ticket_responsibles,client_statuses,
                         feedbacks,ticket_categories,business_memberships,business_access_grants CASCADE
                """);
        long own = jdbc.queryForObject("SELECT id FROM businesses WHERE code='sushi'", Long.class);
        long other = jdbc.queryForObject("SELECT id FROM businesses WHERE code='bliny'", Long.class);
        jdbc.update("""
                INSERT INTO users(id,username,password,enabled,is_blocked,full_name) OVERRIDING SYSTEM VALUE
                VALUES(900001,'cost-operator','fixture',true,false,'Cost operator')
                """);
        jdbc.update("INSERT INTO business_memberships(user_id,business_id,role_code) VALUES(900001,?,'VIEWER')", own);
        jdbc.execute("""
                INSERT INTO channels(id,token,channel_name,platform,is_active) OVERRIDING SYSTEM VALUE
                VALUES(21,'fixture-only','Cost fixture','telegram',true)
                """);
        jdbc.update("""
                INSERT INTO tickets(user_id,ticket_id,group_msg_id,ticket_public_id,business_id,channel_id,status,created_at)
                SELECT 100000+n,'COST-'||lpad(n::text,5,'0'),100000+n,md5('COST-'||n),
                       CASE WHEN n<=80 THEN ? ELSE ? END,21,CASE WHEN n%10=0 THEN 'open' ELSE 'closed' END,
                       timestamptz '2026-12-15 12:00:00+00'+n*interval '1 second'
                  FROM generate_series(1,10000)n
                """, own, other);
        jdbc.execute("""
                INSERT INTO messages(group_msg_id,user_id,ticket_id,channel_id,client_name,username,problem,created_at,created_date)
                SELECT group_msg_id,user_id,ticket_id,channel_id,'Synthetic client','fixture',
                       repeat('Synthetic issue ',200),created_at,'2026-12-15' FROM tickets;
                INSERT INTO chat_history(user_id,ticket_id,sender,message,timestamp,channel_id)
                SELECT t.user_id,t.ticket_id,CASE WHEN part=2 THEN 'operator' ELSE 'user' END,'fixture history',
                       t.created_at+part*interval '1 second',21 FROM tickets t CROSS JOIN generate_series(1,3)part;
                ANALYZE tickets; ANALYZE messages; ANALYZE chat_history;
                ANALYZE businesses; ANALYZE channels; ANALYZE users; ANALYZE business_memberships
                """);
        JdbcTemplate observed = spy(jdbc);
        doAnswer(call -> {
            capture(call.getArgument(0), (Object[]) call.getRawArguments()[2]);
            return call.callRealMethod();
        }).when(observed).query(anyString(), any(RowMapper.class), any(Object[].class));
        doAnswer(call -> {
            capture(call.getArgument(0), (Object[]) call.getRawArguments()[2]);
            return call.callRealMethod();
        }).when(observed).queryForObject(anyString(), any(Class.class), any(Object[].class));
        var lookup = new DialogLookupReadService(observed,jdbc,mock(PanelUserPhotoService.class),
                new PanelTimestampSqlSupport(),new LegacyTicketIdJdbcGuard(jdbc));
        var policy = new DialogListPageSql.Policy(180,60,30,24,true,false,false,
                Instant.parse("2026-12-17T12:00:00Z").toEpochMilli());
        var page = measure("page", () -> lookup.loadDialogsPage("cost-operator",DialogListQuery.defaults(),policy));
        assertThat(page.totalItems()).isEqualTo(10000);assertThat(page.dialogs()).hasSize(20);
        assertThat(page.dialogs().get(0).ticketId()).isEqualTo("COST-10000");
        var preview = measure("preview", () -> lookup.loadMyDialogsPreview("cost-operator",policy));
        assertThat(preview.counts().get("new")).isEqualTo(1000);
        assertThat(preview.dialogs().newUnassigned()).hasSize(20);
        var navigation = measure("navigation", () -> lookup.loadNavigationWindow("cost-operator","COST-05000"));
        assertThat(navigation.total()).isEqualTo(10000);assertThat(navigation.position()).isEqualTo(5001);
        // Exact legacy date/offset semantics have a separate snapshot matrix.
        // Keep this cost fixture portable across the JVM time zones used by CI and Windows.
        assertThat(measure("number", () -> lookup.resolveRequestNumber("COST-05000")))
                .matches("20261215-[0-9]{3,}");
        var principal = new PanelUserPrincipal(900001,"cost-operator","fixture",true,
                AuthorityUtils.createAuthorityList("PAGE_SETTINGS","PAGE_DIALOGS","ROLE_ADMIN"));
        var actor = new UsernamePasswordAuthenticationToken(principal,"",principal.getAuthorities());
        var reports = new DialogRegisterReportService(jdbc,new BusinessAccessService(jdbc));
        var named = spy(new NamedParameterJdbcTemplate(jdbc));
        doAnswer(call -> {
            captured.put("report",new Statement(call.getArgument(0),null,call.getArgument(1)));
            return call.callRealMethod();
        }).when(named).query(anyString(),any(SqlParameterSource.class),any(RowMapper.class));
        ReflectionTestUtils.setField(reports,"jdbc",named);
        var register = measure("report", () -> reports.load(actor,
                new DialogRegisterReportService.Request(7,own,null),false,LocalDate.of(2026,12,17)));
        assertThat(register.total()).isEqualTo(80);assertThat(register.rows()).hasSize(80);
        assertThat(register.rows().get(0).number()).isEqualTo("20261215-080");
        assertThat(register.rows().get(79).number()).isEqualTo("20261215-001");
        Map<String,Long> aggregateLoops = new LinkedHashMap<>();
        Map<String,Object> plans = new LinkedHashMap<>();
        var explainNamed = new NamedParameterJdbcTemplate(jdbc);
        String baselinePath=System.getProperty("sql391.baseline.path");
        JsonNode baseline=baselinePath==null ? null : json.readTree(Files.readString(Path.of(baselinePath)));
        Map<String,Boolean> compared=new LinkedHashMap<>();
        for (var entry : captured.entrySet()) {
            var statement = entry.getValue();
            if(baseline!=null) {
                String previous=baseline.path("plans").path(entry.getKey()).path("sql").asText();
                assertThat(previous).as("Baseline statement "+entry.getKey()).isNotBlank();
                var previousRows=statement.named()==null ? jdbc.queryForList(previous,statement.args())
                        : explainNamed.queryForList(previous,statement.named());
                var currentRows=statement.named()==null ? jdbc.queryForList(statement.sql(),statement.args())
                        : explainNamed.queryForList(statement.sql(),statement.named());
                assertThat(currentRows).as("Same database SQL result "+entry.getKey()).isEqualTo(previousRows);
                compared.put(entry.getKey(),true);
            }
            String sql = "EXPLAIN (ANALYZE, BUFFERS, TIMING OFF, FORMAT JSON) "+statement.sql();
            String raw = statement.named()==null
                    ? jdbc.queryForObject(sql,String.class,statement.args())
                    : explainNamed.queryForObject(sql,statement.named(),String.class);
            JsonNode plan = json.readTree(raw);
            aggregateLoops.put(entry.getKey(),maximumAggregateLoops(plan));
            plans.put(entry.getKey(),Map.of("sql",statement.sql(),"plan",plan));
        }
        assertThat(captured).containsKeys("page-select","page-details","preview-select","navigation-select","number-count","report");
        evidence.put("plans",plans);evidence.put("maximum_aggregate_loops",aggregateLoops);
        evidence.put("same_database_baseline_comparison",compared);
        evidence.put("roots",10000);evidence.put("history_rows",30000);evidence.put("report_rows",80);
        Path output=Path.of("target/sql391-read-cost.json");
        Files.writeString(output,json.writerWithDefaultPrettyPrinter().writeValueAsString(evidence));
        System.out.println("SQL391_EVIDENCE "+json.writeValueAsString(aggregateLoops));
        assertAll(
                () -> assertThat(aggregateLoops.get("number-count"))
                        .as("Numbering must not execute a duplicate COUNT aggregate for every preceding root").isLessThanOrEqualTo(100L),
                () -> assertThat(aggregateLoops.get("report"))
                        .as("An 80-row register must not execute duplicate COUNT aggregates for 10000 roots").isLessThanOrEqualTo(200L));
    }

    private void capture(String sql,Object[] args) {
        String kind=sql.contains("source_rows AS NOT MATERIALIZED") ? "-select"
                :sql.contains("requested_tickets(ticket_id)") ? "-details"
                :sql.contains("message_dates") && sql.contains("SELECT COUNT(*)") ? "-count":null;
        if(kind!=null)captured.put(operation+kind,new Statement(sql,args.clone(),null));
    }
    private <T> T measure(String name,Callable<T> read) throws Exception {
        operation=name;List<Long> elapsed=new ArrayList<>();String expected=null;T result=null;
        for(int i=0;i<3;i++) {
            long start=System.nanoTime();result=read.call();elapsed.add((System.nanoTime()-start)/1_000_000);
            String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(result)));
            if(expected==null)expected=digest;else assertThat(digest).isEqualTo(expected);
        }
        evidence.put(name,Map.of("elapsed_ms",elapsed,"result_sha256",expected));return result;
    }
    private long maximumAggregateLoops(JsonNode node) {
        long result=node.path("Node Type").asText().contains("Aggregate") ? node.path("Actual Loops").asLong():0;
        if(node.isContainerNode())for(JsonNode child:node)result=Math.max(result,maximumAggregateLoops(child));
        return result;
    }
}
