package com.example.panel.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

import com.example.panel.config.MultibusinessFeatureFlags;
import com.example.panel.entity.*;
import com.example.panel.repository.*;
import com.example.panel.support.PostgresqlJdbcTestSupport;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

/** Real PostgreSQL constraints and production follow-up/PanelTaskService; repository writes use JDBC. */
class DialogAutoCloseTransactionPostgresTest {
    static JdbcTemplate observer;
    static final AtomicLong ids = new AtomicLong(9939000);
    HikariDataSource pool;
    JdbcTemplate jdbc;
    TransactionTemplate closeTransaction;
    DialogAutoCloseFollowUpTaskService service;
    SharedWorkAccessService sharedAccess;
    UiEventTicketAccessService access;
    Channel channel;
    long channelId;
    long ownerId;
    String raw, publicId, app;

    @BeforeAll static void migrate() {
        observer = PostgresqlJdbcTestSupport.freshJdbcTemplateDefaultStringType("auto_close_transaction");
        Flyway.configure().dataSource(observer.getDataSource()).locations("filesystem:src/main/resources/db/migration/postgresql").load().migrate();
    }
    @BeforeEach void fixture() {
        raw = "close / Ю " + ids.incrementAndGet(); publicId = UUID.randomUUID().toString().replace("-", "");
        app = "r339-" + publicId;
        pool = new HikariDataSource(); pool.setDataSource(observer.getDataSource());
        pool.setMaximumPoolSize(2); pool.setMinimumIdle(0); pool.setConnectionTimeout(1000);
        pool.setConnectionInitSql("SET application_name='" + app + "'; SET statement_timeout='10s'");
        jdbc = new JdbcTemplate(pool);
        jdbc.execute("TRUNCATE dialog_auto_close_follow_up_queue");
        jdbc.update("DELETE FROM tasks WHERE source='dialog_auto_close'");
        jdbc.update("DELETE FROM users WHERE username IN ('owner','renamed')");
        ownerId=jdbc.queryForObject("INSERT INTO users(username,password) VALUES('owner','fixture-only') RETURNING id",Long.class);
        channelId = jdbc.queryForObject("INSERT INTO channels(token,channel_name,platform,is_active) VALUES(?,'close','telegram',TRUE) RETURNING id", Long.class, raw);
        long messageGroup=ids.incrementAndGet();
        jdbc.update("INSERT INTO messages(group_msg_id,user_id,ticket_id,channel_id) VALUES(?,42,?,?)", messageGroup,raw,channelId);
        jdbc.update("INSERT INTO tickets(user_id,ticket_id,group_msg_id,channel_id,ticket_public_id,status) VALUES(42,?,?,?,?, 'pending')", raw,messageGroup,channelId,publicId);
        channel = new Channel(); channel.setId(channelId);
        var manager = new DataSourceTransactionManager(pool); closeTransaction = new TransactionTemplate(manager);
        access = new UiEventTicketAccessService(jdbc, new MultibusinessFeatureFlags());
        sharedAccess = mock(SharedWorkAccessService.class);
        doAnswer(call -> { jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended('shared-work-mutations',0))", (rs,n)->true); return null; }).when(sharedAccess).beginMutation();
        when(sharedAccess.eligibleReader(anyString())).thenAnswer(call -> new SharedWorkAccessService.Person(Long.toString(ownerId),call.getArgument(0)));
        when(sharedAccess.nextTaskSequence()).thenAnswer(call -> ids.incrementAndGet());
        when(sharedAccess.taskParticipantAccount(anyString())).thenReturn(null);
        service = freshService(manager);
    }
    DialogAutoCloseFollowUpTaskService freshService(DataSourceTransactionManager manager) {
        var taskRepository = mock(TaskRepository.class);
        when(taskRepository.saveAndFlush(any(Task.class))).thenAnswer(call -> {
            Task task = call.getArgument(0);
            task.setId(jdbc.queryForObject("INSERT INTO tasks(seq,title,creator,assignee,source,created_at) VALUES(?,?,?,?,?,?) RETURNING id", Long.class,
                task.getSeq(), task.getTitle(), task.getCreator(), task.getAssignee(), task.getSource(), task.getCreatedAt()));
            return task;
        });
        var links = mock(TaskLinkRepository.class);
        when(links.save(any(TaskLink.class))).thenAnswer(call -> {
            TaskLink link = call.getArgument(0);
            jdbc.update("INSERT INTO task_links(task_id,user_id,ticket_id) VALUES(?,?,?)", link.getId().getTaskId(), link.getId().getUserId(), link.getId().getTicketId());
            return link;
        });
        var tasks = new PanelTaskService(taskRepository, mock(TaskSequenceRepository.class), mock(TaskPersonRepository.class),
            mock(TaskHistoryRepository.class), links, mock(NotificationRepository.class), mock(TicketRepository.class), mock(TaskDomainFoundationService.class));
        ReflectionTestUtils.setField(tasks, "sharedAccess", sharedAccess);
        var taskAccess = mock(UiEventTicketAccessService.class);
        when(taskAccess.canReadTicketForRecipient(any(), any())).thenReturn(true);
        ReflectionTestUtils.setField(tasks, "ticketAccess", taskAccess);
        var responsible = mock(TicketResponsibleRepository.class);
        when(responsible.findById(raw)).thenAnswer(call -> {
            TicketResponsible result = new TicketResponsible(); result.setTicketId(raw); result.setResponsible("owner"); return Optional.of(result);
        });
        var messages = mock(MessageRepository.class); when(messages.findByTicketId(raw)).thenReturn(Optional.empty());
        var display = mock(DialogLookupReadService.class); when(display.resolveRequestNumber(raw)).thenReturn("20261203-001");
        var result = new DialogAutoCloseFollowUpTaskService(tasks, responsible, messages, mock(ProjectRepository.class),
            new DialogTaskDisplayService(display), new ObjectMapper(), jdbc, manager, new LegacyTicketIdJdbcGuard(jdbc));
        ReflectionTestUtils.setField(result, "ticketAccess", access);
        ReflectionTestUtils.setField(result, "followUpQueue", new DialogAutoCloseFollowUpQueueService(jdbc,new ObjectMapper(),manager));
        return result;
    }
    void close() {
        // Hibernate includes channel_id in its entity UPDATE; that column belongs to a unique key.
        jdbc.update("UPDATE tickets SET channel_id=channel_id,status='closed',resolved_by='auto_close',resolved_at=CURRENT_TIMESTAMP,closed_count=COALESCE(closed_count,0)+1 WHERE ticket_id=?", raw);
        // Keep the real feedback provenance trigger and its FOR SHARE unchanged.
        jdbc.update("INSERT INTO pending_feedback_requests(user_id,channel_id,ticket_id,source,created_at,expires_at) VALUES(42,?,?,'auto_close',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP+INTERVAL '1 day') ON CONFLICT(user_id,channel_id,ticket_id,source) DO UPDATE SET expires_at=EXCLUDED.expires_at", channelId, raw);
        service.createTaskForAutoClosedDialog(raw, channel);
    }
    long tasks() { return observer.queryForObject("SELECT count(*) FROM task_links WHERE ticket_id=?", Long.class, raw); }

    @Test void followUpIsDeferredUntilCloseCommits() throws Exception {
        var executor = Executors.newSingleThreadExecutor();
        Future<Boolean> closing = executor.submit(() -> closeTransaction.execute(status -> { close(); return true; }));
        try {
            assertThat(closing.get(2, TimeUnit.SECONDS)).isTrue();
            assertThat(tasks()).as("Task creation must wait for a committed close intent").isZero();
            assertThat(queueState()).isEqualTo("PENDING");
        } finally {
            var blocked = observer.queryForList("SELECT pid,state,wait_event_type,wait_event,pg_blocking_pids(pid) AS blocked_by FROM pg_stat_activity WHERE application_name=? AND wait_event_type='Lock'", app);
            if (!blocked.isEmpty()) {
                System.out.println("R339_BASELINE_BLOCK=" + blocked + "; HIKARI_ACTIVE=" + pool.getHikariPoolMXBean().getActiveConnections());
                // Only this disposable cluster/application. Never a production PID.
                observer.query("SELECT pg_cancel_backend(pid) FROM pg_stat_activity WHERE application_name=? AND wait_event_type='Lock'", (rs,n)->rs.getBoolean(1), app);
            }
            try { closing.get(12,TimeUnit.SECONDS); } catch (ExecutionException ignored) { }
            executor.shutdownNow(); assertThat(executor.awaitTermination(3,TimeUnit.SECONDS)).isTrue();
            assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
        }
    }
    String queueState() { return observer.queryForObject("SELECT state FROM dialog_auto_close_follow_up_queue WHERE ticket_public_id=? ORDER BY id DESC LIMIT 1",String.class,publicId); }
    void committedClose() { closeTransaction.executeWithoutResult(status -> close()); }
    void due() { jdbc.update("UPDATE dialog_auto_close_follow_up_queue SET available_at=CURRENT_TIMESTAMP WHERE ticket_public_id=? AND state='PENDING'",publicId); }
    @Test void rollbackRemovesCloseFeedbackAndIntent() {
        closeTransaction.executeWithoutResult(status -> { close(); status.setRollbackOnly(); });
        assertThat(observer.queryForObject("SELECT status FROM tickets WHERE ticket_id=?",String.class,raw)).isEqualTo("pending");
        assertThat(observer.queryForObject("SELECT count(*) FROM pending_feedback_requests WHERE ticket_id=?",Long.class,raw)).isZero();
        assertThat(observer.queryForObject("SELECT count(*) FROM dialog_auto_close_follow_up_queue WHERE ticket_public_id=?",Long.class,publicId)).isZero();
        assertThat(service.dispatchPendingTasks()).isZero(); assertThat(tasks()).isZero();
    }
    @Test void restartRepeatAndReenqueueCreateExactlyOneTaskPerClose() {
        committedClose();
        service=freshService(new DataSourceTransactionManager(pool));
        assertThat(service.dispatchPendingTasks()).isEqualTo(1); assertThat(tasks()).isEqualTo(1); assertThat(queueState()).isEqualTo("DONE");
        closeTransaction.executeWithoutResult(status -> service.createTaskForAutoClosedDialog(raw,channel));
        assertThat(service.dispatchPendingTasks()).isZero(); assertThat(tasks()).isEqualTo(1);
        // A later real close is a distinct event, not an idempotency collision.
        committedClose(); assertThat(service.dispatchPendingTasks()).isEqualTo(1); assertThat(tasks()).isEqualTo(2);
    }
    @Test void taskFailureRollsBackPartialTaskAndRetriesAfterRestart() {
        committedClose();
        doThrow(new IllegalStateException("fixture failure after task INSERT")).when(sharedAccess).registerSystemCreated(anyLong(),anyLong(),anyString());
        service.dispatchPendingTasks(); assertThat(tasks()).isZero(); assertThat(queueState()).isEqualTo("PENDING");
        assertThat(observer.queryForObject("SELECT count(*) FROM tasks WHERE source='dialog_auto_close'",Long.class)).isZero();
        assertThat(observer.queryForObject("SELECT status FROM tickets WHERE ticket_id=?",String.class,raw)).isEqualTo("closed");
        assertThat(observer.queryForObject("SELECT ticket_context_epoch=t.feedback_context_epoch AND p.ticket_public_id=t.ticket_public_id FROM pending_feedback_requests p JOIN tickets t ON t.ticket_id=p.ticket_id WHERE p.ticket_id=?",Boolean.class,raw)).isTrue();
        doNothing().when(sharedAccess).registerSystemCreated(anyLong(),anyLong(),anyString()); due();
        freshService(new DataSourceTransactionManager(pool)).dispatchPendingTasks(); assertThat(queueState()).isEqualTo("DONE"); assertThat(tasks()).isEqualTo(1);
    }
    @Test void completionFailureRollsBackTaskAndMarkerTogether() {
        committedClose();
        jdbc.execute("CREATE FUNCTION r339_fail_done() RETURNS TRIGGER LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'fixture DONE failure'; END; $$; CREATE TRIGGER r339_fail_done BEFORE UPDATE ON dialog_auto_close_follow_up_queue FOR EACH ROW WHEN(NEW.state='DONE') EXECUTE FUNCTION r339_fail_done()");
        try { service.dispatchPendingTasks(); assertThat(tasks()).isZero(); assertThat(queueState()).isEqualTo("PENDING"); }
        finally { jdbc.execute("DROP TRIGGER r339_fail_done ON dialog_auto_close_follow_up_queue; DROP FUNCTION r339_fail_done()"); }
        due(); service.dispatchPendingTasks(); assertThat(tasks()).isEqualTo(1); assertThat(queueState()).isEqualTo("DONE");
    }
    @Test void concurrentWorkersCannotCreateDuplicateTasks() throws Exception {
        committedClose(); var executor=Executors.newFixedThreadPool(2);
        try {
            var start=new CountDownLatch(1);
            var one=executor.submit(()->{start.await();return service.dispatchPendingTasks();});
            var two=executor.submit(()->{start.await();return freshService(new DataSourceTransactionManager(pool)).dispatchPendingTasks();});
            start.countDown(); assertThat(one.get(15,TimeUnit.SECONDS)+two.get(15,TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(tasks()).isEqualTo(1); assertThat(queueState()).isEqualTo("DONE");
        } finally { executor.shutdownNow(); executor.awaitTermination(3,TimeUnit.SECONDS); }
    }
    @Test void currentRightsAndFrozenAccountAreRequired() {
        committedClose(); when(sharedAccess.eligibleReader("owner")).thenReturn(null);
        service.dispatchPendingTasks(); assertThat(tasks()).isZero(); assertThat(queueState()).isEqualTo("PENDING");
        when(sharedAccess.eligibleReader("owner")).thenReturn(new SharedWorkAccessService.Person(Long.toString(ownerId+1),"owner")); due();
        service.dispatchPendingTasks(); assertThat(tasks()).isZero();
        when(sharedAccess.eligibleReader("owner")).thenReturn(new SharedWorkAccessService.Person(Long.toString(ownerId),"owner")); due();
        service.dispatchPendingTasks(); assertThat(tasks()).isEqualTo(1);
    }
    @Test void scopeChangeCannotDeliverAnObsoleteIntent() {
        committedClose();
        long other=jdbc.queryForObject("INSERT INTO channels(token,channel_name,platform) VALUES(?,'other','telegram') RETURNING id",Long.class,raw+"other");
        jdbc.update("UPDATE tickets SET channel_id=? WHERE ticket_id=?",other,raw);
        service.dispatchPendingTasks(); assertThat(tasks()).isZero(); assertThat(queueState()).isEqualTo("PENDING");
    }
    @Test void intentAndCompletedResultAreImmutable() {
        committedClose();
        assertThatThrownBy(()->jdbc.update("UPDATE dialog_auto_close_follow_up_queue SET owner_user_id=owner_user_id+1 WHERE ticket_public_id=?",publicId)).isInstanceOf(RuntimeException.class);
        service.dispatchPendingTasks();
        assertThatThrownBy(()->jdbc.update("UPDATE dialog_auto_close_follow_up_queue SET state='PENDING',task_id=NULL,completed_at=NULL WHERE ticket_public_id=?",publicId)).isInstanceOf(RuntimeException.class);
    }
    @Test void dispatchCannotSuspendAnUncommittedClose() {
        closeTransaction.executeWithoutResult(status -> {
            close(); assertThatThrownBy(()->service.dispatchPendingTasks()).isInstanceOf(IllegalStateException.class);
            assertThat(tasks()).isZero();
        });
        service.dispatchPendingTasks(); assertThat(tasks()).isEqualTo(1);
    }
    @Test void actualJpaSchedulerAndTaskRepositoriesUseSeparateCommittedPhases() {
        var factory=new org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(pool); factory.setPackagesToScan("com.example.panel.entity");
        factory.setJpaVendorAdapter(new org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","none","hibernate.connection.handling_mode","DELAYED_ACQUISITION_AND_HOLD",
            "hibernate.physical_naming_strategy","org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet();
        try {
            var manager=new org.springframework.orm.jpa.JpaTransactionManager(factory.getObject()); manager.setDataSource(pool);
            var entityManager=org.springframework.orm.jpa.SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
            var repositories=new org.springframework.data.jpa.repository.support.JpaRepositoryFactory(entityManager);
            var taskRepository=repositories.getRepository(TaskRepository.class);
            var tasks=new PanelTaskService(taskRepository,repositories.getRepository(TaskSequenceRepository.class),
                repositories.getRepository(TaskPersonRepository.class),repositories.getRepository(TaskHistoryRepository.class),
                repositories.getRepository(TaskLinkRepository.class),repositories.getRepository(NotificationRepository.class),
                repositories.getRepository(TicketRepository.class),mock(TaskDomainFoundationService.class));
            ReflectionTestUtils.setField(tasks,"sharedAccess",sharedAccess);
            var taskAccess=mock(UiEventTicketAccessService.class); when(taskAccess.canReadTicketForRecipient(any(),any())).thenReturn(true);
            ReflectionTestUtils.setField(tasks,"ticketAccess",taskAccess);
            var responsible=mock(TicketResponsibleRepository.class);
            TicketResponsible assigned=new TicketResponsible(); assigned.setTicketId(raw); assigned.setResponsible("owner");
            when(responsible.findById(raw)).thenReturn(Optional.of(assigned));
            var followUp=new DialogAutoCloseFollowUpTaskService(tasks,responsible,repositories.getRepository(MessageRepository.class),
                repositories.getRepository(ProjectRepository.class),mock(DialogTaskDisplayService.class),new ObjectMapper(),jdbc,manager,new LegacyTicketIdJdbcGuard(jdbc));
            ReflectionTestUtils.setField(followUp,"ticketAccess",access);
            ReflectionTestUtils.setField(followUp,"followUpQueue",new DialogAutoCloseFollowUpQueueService(jdbc,new ObjectMapper(),manager));
            jdbc.update("INSERT INTO ticket_active(ticket_id,user_identity,last_seen) VALUES(?,'42',CURRENT_TIMESTAMP-INTERVAL '48 hours')",raw);
            jdbc.update("INSERT INTO chat_history(user_id,sender,message,timestamp,ticket_id,message_type,channel_id,ticket_owner_user_id) VALUES(42,'operator','Answered',CURRENT_TIMESTAMP-INTERVAL '48 hours',?,'operator_message',?,42)",raw,channelId);
            var scheduler=new DialogAutoCloseSchedulerService(repositories.getRepository(TicketActiveRepository.class),
                repositories.getRepository(TicketRepository.class),repositories.getRepository(TicketSpanRepository.class),
                repositories.getRepository(ChatHistoryRepository.class),mock(SharedConfigService.class),
                new UiEventOutboxAppendService(jdbc,new LegacyTicketIdJdbcGuard(jdbc)),followUp,
                new com.example.panel.config.PanelIntegrationTransportMode(new org.springframework.mock.env.MockEnvironment()
                    .withProperty("app.integration.transport.mode","rabbitmq")),jdbc,mock(RuntimeCoordinationService.class));
            new TransactionTemplate(manager).executeWithoutResult(status -> {
                assertThat(scheduler.runAutoCloseSweep(Map.of()).closedTickets()).isEqualTo(1); status.setRollbackOnly();
            });
            assertThat(observer.queryForObject("SELECT status FROM tickets WHERE ticket_id=?",String.class,raw)).isEqualTo("pending");
            assertThat(observer.queryForObject("SELECT count(*) FROM ticket_active WHERE ticket_id=?",Long.class,raw)).isEqualTo(1);
            assertThat(observer.queryForObject("SELECT count(*) FROM chat_history WHERE ticket_id=?",Long.class,raw)).isEqualTo(1);
            assertThat(observer.queryForObject("SELECT count(*) FROM pending_feedback_requests WHERE ticket_id=?",Long.class,raw)).isZero();
            assertThat(observer.queryForObject("SELECT count(*) FROM dialog_auto_close_follow_up_queue WHERE ticket_public_id=?",Long.class,publicId)).isZero();
            new TransactionTemplate(manager).executeWithoutResult(status -> assertThat(scheduler.runAutoCloseSweep(Map.of()).closedTickets()).isEqualTo(1));
            assertThat(tasks()).isZero(); assertThat(queueState()).isEqualTo("PENDING");
            assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
            assertThat(observer.queryForObject("SELECT count(*) FROM ticket_active WHERE ticket_id=?",Long.class,raw)).isZero();
            assertThat(observer.queryForObject("SELECT count(*) FROM chat_history WHERE ticket_id=? AND ticket_owner_user_id=42 AND sender='system'",Long.class,raw)).isEqualTo(1);
            assertThat(observer.queryForObject("SELECT source FROM pending_feedback_requests WHERE ticket_id=?",String.class,raw)).isEqualTo("auto_close");
            assertThat(followUp.dispatchPendingTasks()).isEqualTo(1); assertThat(tasks()).isEqualTo(1); assertThat(queueState()).isEqualTo("DONE");
            assertThat(followUp.dispatchPendingTasks()).isZero();
            assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
        } finally { factory.destroy(); }
    }
    void connectionsReturned() {
        if(pool!=null) assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
        assertThat(observer.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE application_name=? AND state='idle in transaction'",Long.class,app)).isZero();
    }
    @AfterEach void release() { if (pool != null) { try { connectionsReturned(); } finally { pool.close(); } } }
}
