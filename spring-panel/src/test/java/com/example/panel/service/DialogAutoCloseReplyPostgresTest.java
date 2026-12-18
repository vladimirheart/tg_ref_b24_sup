package com.example.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.example.panel.config.PanelIntegrationTransportMode;
import com.example.panel.repository.*;
import com.example.panel.support.PostgresqlJdbcTestSupport;
import com.zaxxer.hikari.HikariDataSource;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.transaction.support.TransactionTemplate;

class DialogAutoCloseReplyPostgresTest {
    static HikariDataSource pool;
    static JdbcTemplate jdbc;
    static LocalContainerEntityManagerFactoryBean factory;
    static JpaRepositoryFactory repositories;
    static TransactionTemplate transaction;
    DialogAutoCloseSchedulerService scheduler;
    DialogAutoCloseFollowUpTaskService followUp;
    String raw, publicId;
    long channelId;
    final OffsetDateTime old = OffsetDateTime.now().minusDays(3);

    @BeforeAll static void database() {
        var source = PostgresqlJdbcTestSupport.freshJdbcTemplateDefaultStringType("auto_close_reply");
        Flyway.configure().dataSource(source.getDataSource())
            .locations("filesystem:src/main/resources/db/migration/postgresql").load().migrate();
        pool = new HikariDataSource(); pool.setDataSource(source.getDataSource());
        pool.setMaximumPoolSize(2); pool.setMinimumIdle(0); pool.setConnectionTimeout(1500);
        jdbc = new JdbcTemplate(pool);
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(pool); factory.setPackagesToScan("com.example.panel.entity");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "none", "hibernate.physical_naming_strategy",
            "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet();
        var manager = new JpaTransactionManager(factory.getObject()); manager.setDataSource(pool);
        transaction = new TransactionTemplate(manager);
        repositories = new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(factory.getObject()));
    }

    @BeforeEach void fixture() {
        jdbc.update("DELETE FROM ticket_active");
        raw = "reply-" + UUID.randomUUID(); publicId = UUID.randomUUID().toString().replace("-", "");
        channelId = jdbc.queryForObject("INSERT INTO channels(token,channel_name,platform,is_active) VALUES(?,'reply','telegram',TRUE) RETURNING id", Long.class, raw);
        long group = channelId;
        jdbc.update("INSERT INTO messages(group_msg_id,user_id,ticket_id,channel_id) VALUES(?,42,?,?)", group, raw, channelId);
        jdbc.update("INSERT INTO tickets(user_id,ticket_id,group_msg_id,channel_id,ticket_public_id,status) VALUES(42,?,?,?,?, 'pending')", raw, group, channelId, publicId);
        jdbc.update("INSERT INTO ticket_active(ticket_id,user_identity,last_seen) VALUES(?,'42',?)", raw, old);
        followUp = mock(DialogAutoCloseFollowUpTaskService.class);
        scheduler = new DialogAutoCloseSchedulerService(repositories.getRepository(TicketActiveRepository.class),
            repositories.getRepository(TicketRepository.class), repositories.getRepository(TicketSpanRepository.class),
            repositories.getRepository(ChatHistoryRepository.class), mock(SharedConfigService.class),
            new UiEventOutboxAppendService(jdbc, new LegacyTicketIdJdbcGuard(jdbc)), followUp,
            new PanelIntegrationTransportMode(new MockEnvironment().withProperty("app.integration.transport.mode", "rabbitmq")),
            jdbc, mock(RuntimeCoordinationService.class));
    }

    void message(String sender, String type, OffsetDateTime at) {
        jdbc.update("INSERT INTO chat_history(user_id,sender,message,timestamp,ticket_id,message_type,channel_id,ticket_owner_user_id,ticket_public_id) VALUES(42,?,'fixture',?,?,?, ?,42,?)",
            sender, at, raw, type, channelId, publicId);
    }

    int sweep() { return transaction.execute(status -> scheduler.runAutoCloseSweep(Map.of()).closedTickets()); }

    void remainsOpen() {
        assertThat(sweep()).isZero();
        assertThat(sweep()).as("a repeated sweep must also preserve the unanswered ticket").isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM tickets WHERE ticket_id=?", String.class, raw)).isEqualTo("pending");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ticket_active WHERE ticket_id=?", Long.class, raw)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_history WHERE ticket_id=? AND sender='system' AND message_type='system_event'", Long.class, raw)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pending_feedback_requests WHERE ticket_id=?", Long.class, raw)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ui_event_outbox WHERE ticket_id=?", Long.class, raw)).isZero();
        verifyNoInteractions(followUp);
    }

    @Test void noHistoryDoesNotMeanTheClientWasAnswered() { remainsOpen(); }

    @ParameterizedTest @ValueSource(strings = {"text", "document", "questionnaire_choice"})
    void clientMessageWithoutAnyStaffReplyStaysOpen(String type) {
        message("client", type, old); remainsOpen();
    }

    @ParameterizedTest @ValueSource(strings = {"text", "document"})
    void anotherClientMessageRequiresAnotherStaffReply(String type) {
        message("operator", "operator_message", old.minusHours(1));
        message("client", type, old); remainsOpen();
    }

    @Test void aiReplyAloneDoesNotAllowAutoClose() {
        message("client", "text", old.minusHours(1)); message("ai_agent", "operator_message", old); remainsOpen();
    }

    @Test void aiReplyDoesNotAnswerANewClientMessageAfterStaffReply() {
        message("operator", "operator_message", old.minusHours(2));
        message("client", "text", old.minusHours(1)); message("ai_agent", "operator_message", old); remainsOpen();
    }

    @Test void reopeningNeedsANewStaffReply() {
        message("operator", "operator_message", old.minusHours(1));
        jdbc.update("UPDATE tickets SET reopen_count=1,last_reopen_at=? WHERE ticket_id=?", old, raw); remainsOpen();
    }

    @Test void missingReplyTimeFailsClosed() {
        message("operator", "operator_message", null); remainsOpen();
    }

    @ParameterizedTest @ValueSource(strings = {"operator", "support", "admin"})
    void deliveredStaffReplyAllowsClosureAndCreatesFeedbackOnce(String sender) {
        message("client", "text", old.minusHours(1)); message(sender, "operator_message", old);
        assertThat(sweep()).isEqualTo(1); assertThat(sweep()).isZero();
        assertThat(jdbc.queryForObject("SELECT resolved_by FROM tickets WHERE ticket_id=?", String.class, raw)).isEqualTo("auto_close");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pending_feedback_requests WHERE ticket_id=?", Long.class, raw)).isEqualTo(1);
        verify(followUp).createTaskForAutoClosedDialog(eq(raw), any());
    }

    @Test void recentStaffReplyStillWaitsForConfiguredTimeout() {
        message("operator", "operator_message", OffsetDateTime.now().minusHours(1)); remainsOpen();
    }

    @Test void staffFileWithoutCaptionAlsoAllowsClosure() {
        message("operator", "document", old);
        jdbc.update("UPDATE chat_history SET message='',attachment='fixture-file' WHERE ticket_id=?", raw);
        assertThat(sweep()).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings = {"deleted", "user", "channel", "public"})
    void untrustedHistoryCannotSupplyAStaffReply(String problem) {
        message("operator", "operator_message", old);
        switch (problem) {
            case "deleted" -> jdbc.update("UPDATE chat_history SET deleted_at=? WHERE ticket_id=?", old, raw);
            case "user" -> jdbc.update("UPDATE chat_history SET user_id=43 WHERE ticket_id=?", raw);
            case "channel" -> {
                long other = jdbc.queryForObject("INSERT INTO channels(token,channel_name,platform) VALUES(?,'other','telegram') RETURNING id", Long.class, raw + "-other");
                jdbc.update("UPDATE chat_history SET channel_id=? WHERE ticket_id=?", other, raw);
            }
            case "public" -> jdbc.update("UPDATE chat_history SET ticket_public_id=? WHERE ticket_id=?", UUID.randomUUID().toString().replace("-", ""), raw);
        }
        remainsOpen();
    }

    @Test void emptyStaffEntryDoesNotMeanAReplyWasDelivered() {
        message("operator", "operator_message", old);
        jdbc.update("UPDATE chat_history SET message='' WHERE ticket_id=?", raw); remainsOpen();
    }

    @Test void questionnairePromptsDoNotAnswerTheClient() {
        message("client", "questionnaire_choice", old.minusHours(1));
        message("system", "questionnaire_prompt", old); remainsOpen();
    }

    @AfterEach void returnsConnections() { assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero(); }
    @AfterAll static void release() { if (factory != null) factory.destroy(); if (pool != null) pool.close(); }
}
