package com.example.panel.service;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class IncidentPaginationPostgresqlTest {
    @SuppressWarnings("unchecked")
    private static List<Map<String,Object>> items(Map<String,Object> page) {
        return (List<Map<String,Object>>) page.get("items");
    }

    @Test
    void defaultPageDoesNotMaterializeTheWholeFilteredArchive() {
        try (var f = new IncidentSummaryBatchPostgresqlTest.Fixture()) {
            f.jdbc.execute("ALTER TABLE incidents ALTER COLUMN description TYPE text");
            f.jdbc.update("""
                INSERT INTO incidents(id,incident_key,title,description,severity,status,signal_type,created_at,updated_at)
                SELECT n,'INC-'||n,'Title',repeat('x',2048),'high','open','alertmanager',
                    '2026-01-01'::timestamptz,'2026-01-01'::timestamptz FROM generate_series(1,1500)n
                """);
            f.source.reads.clear();
            long start = System.nanoTime();
            var response = f.service.listIncidents("open", null, null, null, null, null, null);
            long entityRows = f.source.reads.stream()
                    .filter(r -> r.sql.toLowerCase().startsWith("select") && r.sql.contains(" from incidents "))
                    .mapToLong(r -> r.rows).sum();
            System.out.printf("Incident pagination: archive=1500 entityRows=%d returned=%d elapsedMs=%.1f%n",
                    entityRows, ((List<?>) response.get("items")).size(), (System.nanoTime()-start)/1_000_000.0);
            assertThat(entityRows).isLessThanOrEqualTo(20);
            assertThat((List<?>) response.get("items")).hasSize(20);
            assertThat(((Number) response.get("total")).longValue()).isEqualTo(1500);
        }
    }

    @Test
    void filtersApplyBeforeLimitAndLastPageIsClamped() {
        try (var f = new IncidentSummaryBatchPostgresqlTest.Fixture()) {
            f.jdbc.update("""
                INSERT INTO incidents(id,incident_key,title,severity,status,signal_type,created_at,updated_at)
                SELECT n,'INC-'||n,'Title',CASE WHEN n<=7 THEN 'critical' ELSE 'high' END,'open','alertmanager',
                    '2026-01-01'::timestamptz,'2026-01-01'::timestamptz FROM generate_series(1,350)n
                """);
            var first = f.service.listIncidents("open", "critical", null, null, null, "ALERTMANAGER", null, 1, 3);
            assertThat(items(first)).extracting(i->((Number)i.get("id")).longValue()).containsExactly(7L,6L,5L);
            assertThat(first.get("total")).isEqualTo(7L);
            var last = f.service.listIncidents("open", "critical", null, null, null, null, null, Integer.MAX_VALUE, 3);
            assertThat(items(last)).extracting(i->((Number)i.get("id")).longValue()).containsExactly(1L);
            assertThat(((Map<?,?>)last.get("pagination")).get("page")).isEqualTo(3L);
            f.jdbc.update("DELETE FROM incidents WHERE id<=7");
            var empty = f.service.listIncidents("open", "critical", null, null, null, null, null, 3, 3);
            assertThat(items(empty)).isEmpty();assertThat(empty.get("total")).isEqualTo(0L);
            assertThat(((Map<?,?>)empty.get("pagination")).get("page")).isEqualTo(1L);
        }
    }

    @Test
    void searchIsLiteralAndRelationKeysRemainExact() {
        try (var f = new IncidentSummaryBatchPostgresqlTest.Fixture()) {
            f.incident(1,"alertmanager");f.incident(2,"alertmanager");f.incident(3,"alertmanager");
            f.jdbc.update("UPDATE incidents SET title=? WHERE id=1", "Касса %_!\\ literal");
            f.jdbc.update("UPDATE incidents SET title=? WHERE id=2", "Касса XX!\\ literal");
            for (String query : List.of("%_!\\", "КАССА %", "INC-1")) {
                var result=f.service.listIncidents(null,null,null,null,query,null,null,1,20);
                assertThat(items(result)).singleElement().satisfies(i->assertThat(i.get("id")).isEqualTo(1L));
                assertThat(result.get("total")).isEqualTo(1L);
            }
            f.jdbc.update("INSERT INTO incident_relations(id,incident_id,relation_type,relation_key,primary_relation) VALUES(1,1,'ticket',' T/1 ',TRUE),(2,2,'ticket','T/1',TRUE),(3,3,'task','15',TRUE)");
            for (var entry : Map.of(" T/1 ",1L,"T/1",2L).entrySet()) {
                var result=f.service.listIncidents(null,null," ticket ",entry.getKey(),null,null,null,1,20);
                assertThat(items(result)).singleElement().satisfies(i->assertThat(i.get("id")).isEqualTo(entry.getValue()));
            }
            assertThat(items(f.service.listIncidents(null,null,"task"," 15 ",null,null,null,1,20)))
                    .singleElement().satisfies(i->assertThat(i.get("id")).isEqualTo(3L));
        }
    }

    @Test
    void pageBoundsAndLegacyLimitStayBoundedWithoutDuplicateRows() {
        try (var f = new IncidentSummaryBatchPostgresqlTest.Fixture()) {
            for(int id=1;id<=5;id++) f.incident(id,"alertmanager");
            f.jdbc.update("UPDATE incidents SET updated_at='2026-01-01'::timestamptz");
            f.jdbc.update("UPDATE incidents SET updated_at=NULL WHERE id=1");
            var reader=new IncidentListPageReader(f.jdbc);
            assertThat(reader.load(null,null,null,null,null,null,2,1,null).ids()).containsExactly(1L,5L);
            assertThat(reader.load(null,null,null,null,null,null,2,2,null).ids()).containsExactly(4L,3L);
            assertThat(reader.load(null,null,null,null,null,null,2,3,null).ids()).containsExactly(2L);
            assertThat(reader.load(null,null,null,null,null,null,2,-1,null).page()).isEqualTo(1);
            assertThat(reader.load(null,null,null,null,null,null,-1,null,null).pageSize()).isEqualTo(20);
            assertThat(reader.load(null,null,null,null,null,null,999,null,null).pageSize()).isEqualTo(200);
            assertThat(reader.load(null,null,null,null,null,null,200,1,3).pageSize()).isEqualTo(3);
        }
    }
}
