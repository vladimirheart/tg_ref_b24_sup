package com.example.panel.service;

import com.example.panel.support.PostgresqlJdbcTestSupport;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

class WorkspaceTelemetryBatchPostgresqlTest {
    @Test void oneReadPreservesAllSevenBreakdownsWindowExperimentAndReasonNormalization() {
        var source = new IncidentSummaryBatchPostgresqlTest.TracedSource(
            PostgresqlJdbcTestSupport.freshJdbcTemplate("telemetry343").getDataSource());
        var jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE workspace_telemetry_audit(event_type text,reason text,ticket_id text,created_at timestamptz,experiment_name text)");
        var service = new DialogWorkspaceTelemetryDataService(jdbc);
        Map<String,String> types = new LinkedHashMap<>();
        types.put("workspace_context_profile_gap","profile"); types.put("workspace_context_source_gap","source");
        types.put("workspace_context_attribute_policy_gap","attribute_policy"); types.put("workspace_context_block_gap","block");
        types.put("workspace_context_contract_gap","contract"); types.put("workspace_sla_policy_gap","sla_policy");
        types.put("workspace_parity_gap","parity");
        Instant from=Instant.parse("2026-01-01T00:00:00Z"), to=from.plusSeconds(86400);
        for (String type:types.keySet()) {
            jdbc.update("INSERT INTO workspace_telemetry_audit VALUES(?,?,?,?,'exp-a')",type,"[\"reason one\",\"reason two\"]"," exact-ticket ",Timestamp.from(from));
            jdbc.update("INSERT INTO workspace_telemetry_audit VALUES(?,?,?,?,'exp-a')",type,"reason one","ticket-2",Timestamp.from(from.plusSeconds(20)));
            jdbc.update("INSERT INTO workspace_telemetry_audit VALUES(?,?,?,?,'exp-b')",type,"other experiment","ticket-3",Timestamp.from(from.plusSeconds(30)));
            jdbc.update("INSERT INTO workspace_telemetry_audit VALUES(?,?,?,?,'exp-a')",type,"outside window","ticket-4",Timestamp.from(to));
        }
        for(String experiment:Arrays.asList(" exp-a ",null)) {
            Map<String,Object> expected=new LinkedHashMap<>();
            types.forEach((type,key)-> {
                var rows=jdbc.query("SELECT reason,ticket_id,created_at FROM workspace_telemetry_audit WHERE created_at>=? AND created_at<? AND event_type=? AND (CAST(? AS text) IS NULL OR experiment_name=?) ORDER BY created_at DESC",
                    (rs,n)-> { Map<String,Object> row=new LinkedHashMap<>(); row.put("reason",rs.getString(1));row.put("ticket_id",rs.getString(2));row.put("created_at",rs.getTimestamp(3).toInstant());return row; },
                    Timestamp.from(from),Timestamp.from(to),type,experiment==null?null:experiment.trim(),experiment==null?null:experiment.trim());
                expected.put(key,service.aggregateWorkspaceGapReasons(rows));
            });
            source.reads.clear();
            assertThat(service.loadWorkspaceGapBreakdown(from,to,experiment)).isEqualTo(expected);
            assertThat(source.reads).hasSize(1);
        }
    }
}
