package com.example.panel.service;

import com.example.panel.entity.*;
import com.example.panel.repository.*;
import com.example.panel.support.PostgresqlJdbcTestSupport;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.*;
import java.sql.*;
import java.util.*;
import javax.sql.DataSource;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class IncidentSummaryBatchPostgresqlTest {
    static final class Read {
        final String sql; int rows;
        Read(String sql) { this.sql = sql; }
    }
    static final class TracedSource extends DelegatingDataSource {
        final List<Read> reads = new ArrayList<>();
        TracedSource(DataSource source) { super(source); }
        static Object invoke(Object target, Method method, Object[] args) throws Throwable {
            try { return method.invoke(target, args); } catch (InvocationTargetException error) { throw error.getCause(); }
        }
        @Override public Connection getConnection() throws SQLException {
            Connection target = super.getConnection();
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                Object value = invoke(target, method, args);
                if (!method.getName().equals("prepareStatement")) return value;
                String sql = (String) args[0];
                PreparedStatement statement = (PreparedStatement) value;
                return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{PreparedStatement.class}, (p, m, a) -> {
                    Object result = invoke(statement, m, a);
                    if (!m.getName().equals("executeQuery")) return result;
                    Read read = new Read(sql); reads.add(read);
                    ResultSet rs = (ResultSet) result;
                    return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{ResultSet.class}, (rp, rm, ra) -> {
                        Object rv = invoke(rs, rm, ra);
                        if (rm.getName().equals("next") && Boolean.TRUE.equals(rv)) read.rows++;
                        return rv;
                    });
                });
            });
        }
    }
    static class Fixture implements AutoCloseable {
        final TracedSource source = new TracedSource(PostgresqlJdbcTestSupport.freshJdbcTemplate("summary343").getDataSource());
        final JdbcTemplate jdbc = new JdbcTemplate(source);
        final StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
            .applySetting("hibernate.connection.datasource",source).applySetting("hibernate.hbm2ddl.auto","create-drop").build();
        final SessionFactory factory = new MetadataSources(registry).addAnnotatedClass(Incident.class).addAnnotatedClass(IncidentEvent.class)
            .addAnnotatedClass(IncidentRelation.class).addAnnotatedClass(IncidentWatcher.class).addAnnotatedClass(IncidentRoute.class)
            .buildMetadata().buildSessionFactory();
        final JpaRepositoryFactory repos = new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(factory));
        final IncidentRepository incidents = repos.getRepository(IncidentRepository.class);
        final IncidentEventRepository events = repos.getRepository(IncidentEventRepository.class);
        final IncidentRouteRepository routes = repos.getRepository(IncidentRouteRepository.class);
        final ObjectMapper json = new ObjectMapper();
        final IncidentService service;
        Fixture() {
            jdbc.execute("CREATE TABLE incident_route_delivery_outbox(event_id text PRIMARY KEY,incident_id bigint,route_id bigint,status text,attempt_count int,last_error text,updated_at timestamptz,delivered_at timestamptz,created_at timestamptz)");
            var deliveries = new IncidentRouteDeliveryOutboxService(jdbc,json,routes,mock(RuntimeCoordinationService.class),mock(IncidentRouteDeliveryService.class));
            service = new IncidentService(incidents,events,repos.getRepository(IncidentRelationRepository.class),
                repos.getRepository(IncidentWatcherRepository.class),routes,mock(TicketRepository.class),mock(TaskRepository.class),
                jdbc,json,mock(NotificationRoutingService.class),deliveries,mock(IncidentRelatedObjectService.class));
        }
        void incident(long id, String family) {
            jdbc.update("INSERT INTO incidents(id,incident_key,title,severity,status,signal_type,signal_key,created_at,updated_at) VALUES(?,?,'Title','high','open',?,'key',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",id,"INC-"+id,family);
        }
        void event(long id, long incident, String type, String payload, String at) {
            jdbc.update("INSERT INTO incident_events(id,incident_id,event_type,payload_json,created_at) VALUES(?,?,?,?,CAST(? AS timestamptz))",id,incident,type,payload,at);
        }
        @SuppressWarnings("unchecked") Map<String,Object> details(long id) { return (Map<String,Object>) service.getIncident(id).get("incident"); }
        public void close() { factory.close(); StandardServiceRegistryBuilder.destroy(registry); }
    }

    @Test void summaryMatchesDetailsForMalformedLegacyJsonPriorityAndNullTimestampOrder() {
        try (Fixture f = new Fixture()) {
            f.incident(1,"integration_transport"); f.incident(2,"integration_transport"); f.incident(3,"integration_transport");
            f.event(1,1,"snapshot","{\"signal_family\":\"integration_transport\",\"incident_reason\":\"canonical\"}","2020-01-01T00:00:00Z");
            for (int i=2;i<70;i++) f.event(i,1,"comment",i==30?"{\"incident_reason\":\"compatibility\"}":"not-json","2021-01-01T00:00:00Z");
            f.event(80,1,"priority_override","{\"severity\":\"low\"}","2019-01-01T00:00:00Z");
            f.event(81,1,"priority_override","{\"severity\":null}","2018-01-01T00:00:00Z");
            f.event(100,2,"snapshot","{\"incident_reason\":\"dated\"}","2025-01-01T00:00:00Z");
            f.event(101,2,"snapshot","{\"incident_reason\":\"null timestamp wins old reverse order\"}",null);
            f.event(102,2,"priority_override","{\"severity\":\"low\"}","2018-01-01T00:00:00Z");
            f.event(200,3,"snapshot","{\"signal_family\":\" INTEGRATION_TRANSPORT \",\"incident_reason\":\"latest-family\",\"incident_escalates_to_workbench\":false}",null);
            f.event(201,3,"comment","[1,2,3]","2025-01-01T00:00:00Z");
            f.jdbc.update("INSERT INTO incident_relations(id,incident_id,relation_type,relation_key,primary_relation,created_at) VALUES(1,1,'ticket',' exact-key ',TRUE,CURRENT_TIMESTAMP)");
            f.jdbc.update("INSERT INTO incident_watchers(id,incident_id,watcher_identity) VALUES(1,1,' Exact Employee ')");
            f.jdbc.update("INSERT INTO incident_routes(id,incident_id,route_type,route_target,route_status) VALUES(1,1,'user',' Exact Employee ','enabled')");
            f.jdbc.update("INSERT INTO incident_route_delivery_outbox(event_id,incident_id,route_id,status,attempt_count,created_at) VALUES('a',1,1,'failed',2,NULL),('z',1,1,'delivered',1,CURRENT_TIMESTAMP)");
            Map<Long,Map<String,Object>> references = new HashMap<>();
            for (long id=1;id<=3;id++) references.put(id,f.details(id));
            var summaries=f.service.listIncidentSummariesForSignalType("integration_transport");
            assertThat(summaries).hasSize(3);
            for (var summary:summaries) {
                var reference=references.get(((Number)summary.get("id")).longValue());
                summary.forEach((key,value)->assertThat(value).as(key).isEqualTo(reference.get(key)));
            }
            assertThat(references.get(1L).get("severity_mode")).isEqualTo("automatic");
            assertThat(references.get(2L).get("severity_mode")).isEqualTo("manual");
            assertThat(references.get(1L).get("failed_route_count")).isEqualTo(1L);
        }
    }

    @Test void largeSummaryReadsOneContextRowPerIncidentInsteadOfFullHistories() {
        try (Fixture f = new Fixture()) {
            f.jdbc.update("INSERT INTO incidents(id,incident_key,title,severity,status,signal_type,signal_key,created_at,updated_at) SELECT n,'INC-'||n,'Title','high','open','integration_transport','key',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP FROM generate_series(1,143)n");
            f.jdbc.update("INSERT INTO incident_events(id,incident_id,event_type,payload_json,created_at) SELECT n*10000+e,n,'snapshot',json_build_object('signal_family','integration_transport','incident_reason','current')::text,'2026-01-01'::timestamptz+e*interval '1 second' FROM generate_series(1,143)n CROSS JOIN generate_series(1,1000)e");
            f.source.reads.clear();
            var summaries=f.service.listIncidentSummariesForSignalType("integration_transport");
            assertThat(summaries).hasSize(143);
            assertThat(summaries).allSatisfy(row->assertThat(row.get("event_count")).isEqualTo(1000));
            assertThat(f.source.reads.size()).isLessThanOrEqualTo(12);
            assertThat(f.source.reads.stream().filter(x->x.sql.startsWith("WITH wanted")).mapToInt(x->x.rows).sum()).isEqualTo(143);
            assertThat(f.source.reads).noneSatisfy(x->assertThat(x.sql).contains("order by ie1_0.created_at"));
            System.out.println("R343 summary: incidents=143 history_rows=143000 SQL_reads="+f.source.reads.size()+" context_rows=143");
        }
    }
}
