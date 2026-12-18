package com.example.panel.service;

import com.example.panel.model.dialog.DialogListQuery;
import com.example.panel.support.PanelTimestampSqlSupport;
import com.example.panel.support.PostgresqlJdbcTestSupport;
import com.zaxxer.hikari.HikariDataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

/** Separate PostgreSQL schema. Exercises real snapshot boundaries and physical JDBC release. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DialogListReadSnapshotPostgresTest {
    private JdbcTemplate jdbc;
    private final DialogListPageSql.Policy policy =
            new DialogListPageSql.Policy(180, 60, 30, 24, true, false, false, System.currentTimeMillis());

    @BeforeAll void schema() {
        jdbc = PostgresqlJdbcTestSupport.freshJdbcTemplateDefaultStringType("dialog_read_snapshot");
        Flyway.configure().dataSource(jdbc.getDataSource()).locations("classpath:db/migration/postgresql").load().migrate();
    }

    @BeforeEach void seed() {
        jdbc.execute("TRUNCATE tickets,messages,channels,chat_history,ticket_responsibles,client_statuses,feedbacks,ticket_categories CASCADE");
        jdbc.update("DELETE FROM users WHERE username='snapshot-operator'");
        jdbc.update("INSERT INTO channels(id,token,channel_name) OVERRIDING SYSTEM VALUE VALUES (1,'fixture','Fixture')");
        jdbc.update("INSERT INTO tickets(user_id,ticket_id,status,channel_id,created_at) VALUES (100001,'snapshot-1','open',1,CURRENT_TIMESTAMP)");
        jdbc.update("""
                INSERT INTO messages(group_msg_id,user_id,ticket_id,channel_id,problem,created_at,created_date)
                VALUES(1,100001,'snapshot-1',1,'before',CURRENT_TIMESTAMP,'2026-12-15')
                """);
    }

    private DialogLookupReadService lookup(JdbcTemplate reads) {
        return new DialogLookupReadService(reads, reads, mock(PanelUserPhotoService.class),
                new PanelTimestampSqlSupport(), new LegacyTicketIdJdbcGuard(reads));
    }

    private HikariDataSource oneConnection() {
        var source = new HikariDataSource();
        source.setDataSource(jdbc.getDataSource());
        source.setMaximumPoolSize(1);
        source.setMinimumIdle(0);
        source.setConnectionTimeout(3000);
        return source;
    }

    @Test void boundedDetailsKeepTheSameSnapshotDuringAConcurrentCommit() throws Exception {
        var observed = spy(jdbc);
        var changed = new AtomicBoolean();
        var selections = new AtomicInteger();
        var details = new AtomicInteger();
        doAnswer(call -> {
            String sql = call.getArgument(0);
            Object result = call.callRealMethod();
            if (sql.contains("source_rows AS NOT MATERIALIZED")) {
                selections.incrementAndGet();
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
                // Bypass the transaction-bound JdbcTemplate: this is a genuinely separate writer.
                try (var connection = jdbc.getDataSource().getConnection();
                     var statement = connection.prepareStatement("UPDATE messages SET problem='after concurrent commit' WHERE group_msg_id=1")) {
                    assertThat(connection.getAutoCommit()).isTrue();
                    assertThat(statement.executeUpdate()).isEqualTo(1);
                    changed.set(true);
                }
            }
            if (sql.contains("requested_tickets(ticket_id)")) details.incrementAndGet();
            return result;
        }).when(observed).query(anyString(), any(RowMapper.class), any(Object[].class));
        var page = lookup(observed).loadDialogsPage("operator", DialogListQuery.defaults(), policy);
        assertThat(changed).isTrue();
        assertThat(selections.get()).isEqualTo(1);
        assertThat(details.get()).isEqualTo(1);
        assertThat(page.dialogs()).hasSize(1);
        assertThat(page.dialogs().get(0).problem()).isEqualTo("before");
        assertThat(jdbc.queryForObject("SELECT problem FROM messages WHERE group_msg_id=1", String.class))
                .isEqualTo("after concurrent commit");
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }

    @Test void concurrentReadsUseOneConnectionAndReturnItsIsolationAndReadOnlyState() throws Exception {
        try (var source = oneConnection()) {
            var reads = new JdbcTemplate(source);
            var service = lookup(reads);
            var executor = Executors.newFixedThreadPool(6);
            List<Future<?>> futures = new ArrayList<>();
            try {
                for (int i = 0; i < 12; i++) futures.add(executor.submit(() ->
                        assertThat(service.loadDialogsPage("operator", DialogListQuery.defaults(), policy).dialogs()).hasSize(1)));
                for (var future : futures) future.get(15, TimeUnit.SECONDS);
            } finally {
                executor.shutdownNow();
            }
            assertThat(source.getHikariPoolMXBean().getActiveConnections()).isZero();
            assertThat(source.getHikariPoolMXBean().getThreadsAwaitingConnection()).isZero();
            try (var connection = source.getConnection()) {
                assertThat(connection.isReadOnly()).isFalse();
                assertThat(connection.getTransactionIsolation()).isEqualTo(java.sql.Connection.TRANSACTION_READ_COMMITTED);
            }
        }
    }

    @Test void aDetailFailureRollsBackAndReleasesTheOnlyConnection() {
        try (var source = oneConnection()) {
            var observed = spy(new JdbcTemplate(source));
            doAnswer(call -> {
                if (((String) call.getArgument(0)).contains("requested_tickets(ticket_id)"))
                    throw new DataAccessResourceFailureException("owned fixture detail failure");
                return call.callRealMethod();
            }).when(observed).query(anyString(), any(RowMapper.class), any(Object[].class));
            assertThatThrownBy(() -> lookup(observed).loadDialogsPage("operator", DialogListQuery.defaults(), policy))
                    .isInstanceOf(DataAccessResourceFailureException.class).hasMessageContaining("owned fixture");
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(source.getHikariPoolMXBean().getActiveConnections()).isZero();
            assertThat(source.getHikariPoolMXBean().getThreadsAwaitingConnection()).isZero();
            assertThat(new JdbcTemplate(source).queryForObject("SELECT count(*) FROM tickets", Integer.class)).isEqualTo(1);
        }
    }

    @Test void existingWriteTransactionsRetainTheSingleStatementAndSeeTheirPendingChanges() {
        var observed = spy(jdbc);
        var details = new AtomicInteger();
        doAnswer(call -> {
            if (((String) call.getArgument(0)).contains("requested_tickets(ticket_id)")) details.incrementAndGet();
            return call.callRealMethod();
        }).when(observed).query(anyString(), any(RowMapper.class), any(Object[].class));
        new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource())).execute(status -> {
            jdbc.update("UPDATE messages SET problem='own pending write' WHERE group_msg_id=1");
            var page = lookup(observed).loadDialogsPage("operator", DialogListQuery.defaults(), policy);
            assertThat(page.dialogs().get(0).problem()).isEqualTo("own pending write");
            status.setRollbackOnly();
            return null;
        });
        assertThat(details.get()).isZero();
        assertThat(jdbc.queryForObject("SELECT problem FROM messages WHERE group_msg_id=1", String.class)).isEqualTo("before");
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }

    @Test void boundedProjectionMatchesAllFieldsOfTheSingleStatementForSearchAndPreview() {
        jdbc.update("""
                UPDATE messages SET username='fixture_user',client_name='Fixture name',
                    city='Fixture city',location_name='Fixture location',created_time='12:34:56'
                 WHERE group_msg_id=1
                """);
        jdbc.update("INSERT INTO client_statuses(user_id,status,updated_at) VALUES (100001,'VIP',CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO ticket_categories(ticket_id,category) VALUES ('snapshot-1','second'),('snapshot-1','first')");
        jdbc.update("INSERT INTO feedbacks(user_id,ticket_id,rating,timestamp) VALUES (100001,'snapshot-1',5,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO ticket_responsibles(ticket_id,responsible) VALUES ('snapshot-1','operator')");
        jdbc.update("INSERT INTO chat_history(ticket_id,sender,message,timestamp) VALUES ('snapshot-1','user','fixture history',CURRENT_TIMESTAMP)");
        var service = lookup(jdbc);
        var existing = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
        for (String search : List.of("", "VIP", "first", "Fixture location", "missing")) {
            var query = new DialogListQuery(1, 20, search, "", "all", null, "default", List.of());
            var single = existing.execute(status -> service.loadDialogsPage("operator", query, policy));
            var bounded = service.loadDialogsPage("operator", query, policy);
            assertThat(bounded).usingRecursiveComparison().isEqualTo(single);
        }
        var single = existing.execute(status -> service.loadMyDialogsPreview("operator", policy));
        assertThat(service.loadMyDialogsPreview("operator", policy)).usingRecursiveComparison().isEqualTo(single);
    }

    @Test void previewPruningPreservesUnreadDetailsClosedRowsAndLegacySenderClassification() {
        jdbc.update("""
                INSERT INTO tickets(user_id,ticket_id,status,channel_id,created_at)
                SELECT 100000+n,'snapshot-'||n,CASE WHEN n=3 THEN ' ReSoLvEd ' ELSE 'open' END,1,CURRENT_TIMESTAMP
                  FROM generate_series(2,4)n
                """);
        jdbc.update("""
                INSERT INTO messages(group_msg_id,user_id,ticket_id,channel_id,problem,created_at,created_date)
                SELECT n,100000+n,'snapshot-'||n,1,'fixture '||n,CURRENT_TIMESTAMP,'2026-12-15'
                  FROM generate_series(2,4)n
                """);
        jdbc.update("""
                INSERT INTO chat_history(ticket_id,sender,message,timestamp)
                SELECT 'snapshot-'||n,CASE WHEN n=4 THEN 'operator-fixture' ELSE 'user' END,'fixture',CURRENT_TIMESTAMP
                  FROM generate_series(1,4)n
                """);
        jdbc.update("INSERT INTO ticket_responsibles(ticket_id,responsible) VALUES ('snapshot-1','operator'),('snapshot-3','operator')");
        var service = lookup(jdbc);
        var existing = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
        for (String operator : List.of("operator", "", "other")) {
            var single = existing.execute(status -> service.loadMyDialogsPreview(operator, policy));
            assertThat(service.loadMyDialogsPreview(operator, policy)).usingRecursiveComparison().isEqualTo(single);
        }
        var preview = service.loadMyDialogsPreview("operator", policy);
        assertThat(preview.dialogs().newUnassigned()).singleElement().satisfies(item -> {
            assertThat(item.ticketId()).isEqualTo("snapshot-2");
            assertThat(item.unreadCount()).isEqualTo(1);
        });
        assertThat(preview.counts()).containsEntry("new", 1L).containsEntry("unanswered", 1L).containsEntry("in_work", 0L);
    }

    @Test void timestampOnlySelectionKeepsSenderSensitiveViewsAndTimestampTies() {
        jdbc.update("""
                INSERT INTO tickets(user_id,ticket_id,status,channel_id,created_at)
                SELECT 100000+n,'snapshot-'||n,CASE WHEN n=3 THEN ' ReSoLvEd ' ELSE 'open' END,1,CURRENT_TIMESTAMP
                  FROM generate_series(2,7)n
                """);
        jdbc.update("""
                INSERT INTO messages(group_msg_id,user_id,ticket_id,channel_id,problem,created_at,created_date)
                SELECT n,100000+n,'snapshot-'||n,1,'fixture '||n,CURRENT_TIMESTAMP,'2026-12-15'
                  FROM generate_series(2,7)n
                """);
        jdbc.update("""
                INSERT INTO chat_history(ticket_id,sender,message,timestamp,tg_message_id)
                VALUES ('snapshot-1','operator','tie',CURRENT_TIMESTAMP,1),
                       ('snapshot-1','user','tie',CURRENT_TIMESTAMP,2),
                       ('snapshot-2','operator','null',NULL,3),
                       ('snapshot-3','user','closed',CURRENT_TIMESTAMP,4),
                       ('snapshot-4','operator-fixture','legacy',CURRENT_TIMESTAMP,5),
                       ('snapshot-5','ai_agent','legacy AI',CURRENT_TIMESTAMP,6),
                       ('snapshot-6','system','system',CURRENT_TIMESTAMP,7)
                """);
        jdbc.update("INSERT INTO ticket_responsibles(ticket_id,responsible) VALUES ('snapshot-1','operator'),('snapshot-5','other')");
        var service=lookup(jdbc);
        var existing=new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
        for(String view:List.of("all","active","new","unassigned","overdue","sla_critical","escalation_required"))
            for(String sort:List.of("default","sla_priority"))
                for(String status:List.of("","ожидает ответа оператора")) {
                    var query=new DialogListQuery(1,20,"",status,view,null,sort,List.of("snapshot-6"));
                    var single=existing.execute(ignored->service.loadDialogsPage("operator",query,policy));
                    assertThat(service.loadDialogsPage("operator",query,policy))
                            .as("view=%s sort=%s status=%s",view,sort,status).usingRecursiveComparison().isEqualTo(single);
                }
    }

    @Test void avatarStorageResolutionStartsAfterTheReadTransactionAndJdbcResultHaveClosed() {
        jdbc.update("""
                INSERT INTO users(username,password,photo)
                VALUES('snapshot-operator','owned-fixture','fixture-avatar')
                """);
        jdbc.update("INSERT INTO ticket_responsibles(ticket_id,responsible) VALUES ('snapshot-1','snapshot-operator')");
        try (var source = oneConnection()) {
            var reads = new JdbcTemplate(source);
            var photos = mock(PanelUserPhotoService.class);
            var resolved = new AtomicBoolean();
            org.mockito.Mockito.when(photos.resolveUrl("fixture-avatar")).thenAnswer(call -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                assertThat(source.getHikariPoolMXBean().getActiveConnections()).isZero();
                assertThat(reads.queryForObject("SELECT 1", Integer.class)).isEqualTo(1);
                resolved.set(true);
                return "/fixture-avatar";
            });
            var service = new DialogLookupReadService(reads, reads, photos,
                    new PanelTimestampSqlSupport(), new LegacyTicketIdJdbcGuard(reads));
            assertThat(service.loadDialogsPage("operator", DialogListQuery.defaults(), policy).dialogs()).hasSize(1);
            assertThat(resolved).isTrue();
            assertThat(source.getHikariPoolMXBean().getActiveConnections()).isZero();
        }
    }
}
