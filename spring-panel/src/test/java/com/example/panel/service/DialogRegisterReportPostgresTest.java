package com.example.panel.service;

import com.example.panel.entity.Channel;
import com.example.panel.repository.ChannelRepository;
import com.example.panel.security.PanelUserPrincipal;
import com.example.panel.support.PostgresqlJdbcTestSupport;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.userdetails.UserDetailsService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DialogRegisterReportPostgresTest {
    JdbcTemplate jdbc;
    BusinessAccessService access;
    DialogRegisterReportService reports;
    long business, foreignBusiness;
    Authentication actor;
    com.zaxxer.hikari.HikariDataSource pool;
    @BeforeAll void schema() {
        jdbc=PostgresqlJdbcTestSupport.freshJdbcTemplateDefaultStringType("report_register_354");
        var source=(org.springframework.jdbc.datasource.DriverManagerDataSource)jdbc.getDataSource();
        pool=new com.zaxxer.hikari.HikariDataSource();pool.setJdbcUrl(source.getUrl());pool.setUsername(source.getUsername());pool.setPassword(source.getPassword());
        pool.setMaximumPoolSize(2);pool.setMinimumIdle(0);pool.setPoolName("report354-test");jdbc=new JdbcTemplate(pool);
        Flyway.configure().dataSource(jdbc.getDataSource()).locations("classpath:db/migration/postgresql").load().migrate();
        access=new BusinessAccessService(jdbc);reports=new DialogRegisterReportService(jdbc,access);
        business=jdbc.queryForObject("SELECT id FROM businesses WHERE code='sushi'",Long.class);
        foreignBusiness=jdbc.queryForObject("SELECT id FROM businesses WHERE code='bliny'",Long.class);
    }
    @AfterAll void close() { if(pool!=null)pool.close(); }
    @BeforeEach void reset() {
        jdbc.execute("TRUNCATE scheduled_dialog_register_delivery,ticket_responsibles,tickets,messages,channels,business_memberships,business_access_grants,client_statuses CASCADE");
        jdbc.update("DELETE FROM users WHERE id IN (700,701)");
        jdbc.execute("INSERT INTO users(id,username,password,enabled,is_blocked,full_name) OVERRIDING SYSTEM VALUE VALUES (700,'report-owner','test',true,false,'Автор отчёта'),(701,'employee','test',true,false,'Имя оператора')");
        jdbc.update("INSERT INTO business_memberships(user_id,business_id,role_code) VALUES(700,?,'VIEWER')",business);
        jdbc.execute("INSERT INTO channels(id,token,channel_name,platform,is_active) OVERRIDING SYSTEM VALUE VALUES(21,'test-only-token','Тестовый бот','telegram',true)");
        var principal=new PanelUserPrincipal(700,"report-owner","test",true,AuthorityUtils.createAuthorityList("PAGE_SETTINGS","PAGE_DIALOGS","ROLE_ADMIN"));
        actor=new UsernamePasswordAuthenticationToken(principal,"",principal.getAuthorities());
    }
    void seed(int count) {
        var date=LocalDate.now(DialogRegisterReportService.ZONE).minusDays(1);
        jdbc.update("""
                INSERT INTO tickets(user_id,ticket_id,group_msg_id,business_id,channel_id,status,created_at,business_categories)
                SELECT 10000+n,'REPORT-'||lpad(n::text,5,'0'),10000+n,?,21,'open',?::timestamptz+n*interval '1 second','["Категория"]'::jsonb
                  FROM generate_series(1,?) n
                """,business,Timestamp.from(date.atStartOfDay(DialogRegisterReportService.ZONE).toInstant().plusSeconds(3600)),count);
        jdbc.update("""
                INSERT INTO messages(group_msg_id,user_id,ticket_id,channel_id,client_name,username,business,city,location_name,problem,created_at,created_date)
                SELECT user_id,user_id,ticket_id,21,'Клиент','client','Суши','Город','Локация','=HYPERLINK("bad")',created_at,? FROM tickets
                """,date.toString());
        jdbc.update("INSERT INTO ticket_responsibles(ticket_id,responsible) SELECT ticket_id,'employee' FROM tickets");
    }
    @Test void scopeDatesNamesAndHumanNumbersMatchDialogListAndNeverExposeForeignBusiness() {
        seed(3);
        jdbc.update("UPDATE tickets SET business_id=? WHERE ticket_id='REPORT-00002'",foreignBusiness);
        var result=reports.load(actor,new DialogRegisterReportService.Request(7,null,null),false);
        assertThat(result.total()).isEqualTo(2);
        assertThat(result.rows()).extracting(DialogRegisterReportService.Row::number).containsExactly(
                LocalDate.now(DialogRegisterReportService.ZONE).minusDays(1).format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)+"-003",
                LocalDate.now(DialogRegisterReportService.ZONE).minusDays(1).format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)+"-001");
        assertThat(result.rows()).extracting(DialogRegisterReportService.Row::responsible).containsOnly("Имя оператора");
        assertThatThrownBy(()->reports.load(actor,new DialogRegisterReportService.Request(7,foreignBusiness,null),false)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(reports.load(actor,new DialogRegisterReportService.Request(1,null,null),false).rows()).isEmpty();
        var bytes=DialogRegisterReportService.csv(result);
        String csv=new String(bytes,StandardCharsets.UTF_8);
        assertThat(csv).startsWith("\uFEFFНомер обращения;").contains("\"'=HYPERLINK(\"\"bad\"\")\"").doesNotContain("REPORT-00001");
    }
    @Test void collisionsAndGeneralRootsAreExcludedBeforeGlobalNumbersAndBusinessFilter() {
        seed(5);
        jdbc.update("""
                INSERT INTO tickets(user_id,ticket_id,business_id,channel_id,is_general,general_selection_source,status,created_at)
                VALUES (900001,'REPORT-00002',NULL,NULL,true,'USER_SELECTION','open',CURRENT_TIMESTAMP),
                       (900002,'REPORT-00004',?,NULL,false,NULL,'open',CURRENT_TIMESTAMP),
                       (900003,'GENERAL-ONLY',NULL,NULL,true,'USER_SELECTION','open',CURRENT_TIMESTAMP)
                """,foreignBusiness);
        jdbc.update("UPDATE tickets SET business_id=? WHERE ticket_id='REPORT-00003'",foreignBusiness);
        var result=reports.load(actor,new DialogRegisterReportService.Request(7,business,null),false);
        String day=LocalDate.now(DialogRegisterReportService.ZONE).minusDays(1)
                .format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE);
        assertThat(result.total()).isEqualTo(2);
        assertThat(result.rows()).extracting(DialogRegisterReportService.Row::number).containsExactly(day+"-003",day+"-001");
    }

    @Test void previewIsBoundedAndOversizeExportIsRejectedInsteadOfTruncated() {
        seed(1001);
        var preview=reports.load(actor,new DialogRegisterReportService.Request(7,null,null),true);
        assertThat(preview.rows()).hasSize(20);assertThat(preview.total()).isEqualTo(1001);
        assertThatThrownBy(()->reports.load(actor,new DialogRegisterReportService.Request(7,null,null),false))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("1000");
    }
    @Test void revokedMembershipBlockedOrRenamedOwnerCannotReadRegister() {
        seed(1);
        jdbc.execute("UPDATE users SET is_blocked=true WHERE id=700");
        assertThat(reports.load(actor,new DialogRegisterReportService.Request(7,null,null),false).rows()).isEmpty();
        jdbc.execute("UPDATE users SET is_blocked=false,username='changed' WHERE id=700");
        assertThat(reports.load(actor,new DialogRegisterReportService.Request(7,null,null),false).rows()).isEmpty();
        jdbc.execute("DELETE FROM business_memberships WHERE user_id=700");
        assertThat(reports.load(actor,new DialogRegisterReportService.Request(7,null,null),false).rows()).isEmpty();
    }
    Map<String,Object> config() {
        Map<String,Object> raw=new LinkedHashMap<>();raw.put("enabled",true);raw.put("format",ReportScheduleConfig.FORMAT);
        raw.put("period_days",7);raw.put("frequency","daily");raw.put("send_at","09:00");raw.put("channel_id",21);raw.put("recipient_user","-100123");
        return ReportScheduleConfig.normalize(raw,actor);
    }
    DialogRegisterDeliveryService delivery(Map<String,Object> config,DialogReplyTransportService transport) {
        var shared=mock(SharedConfigService.class);when(shared.loadSettings()).thenReturn(Map.of("reporting_config",config));
        var channels=mock(ChannelRepository.class);var channel=new Channel();channel.setId(21L);channel.setPlatform("telegram");channel.setActive(true);
        when(channels.findById(21L)).thenReturn(Optional.of(channel));
        var users=mock(UserDetailsService.class);when(users.loadUserByUsername("report-owner")).thenReturn((PanelUserPrincipal)actor.getPrincipal());
        return new DialogRegisterDeliveryService(jdbc,shared,new ObjectMapper(),reports,channels,transport,users,access);
    }
    @Test void durableClaimsAreIdempotentAndNoTransactionSpansProviderCall() {
        seed(1);var config=config();var transport=mock(DialogReplyTransportService.class);var service=delivery(config,transport);
        when(transport.sendTelegramDocumentGuarded(any(),anyLong(),any(),anyString(),any())).thenAnswer(inv->{
            assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(((java.util.function.BooleanSupplier)inv.getArgument(4)).getAsBoolean()).isTrue();
            try(var connection=jdbc.getDataSource().getConnection()) { assertThat(connection.getAutoCommit()).isTrue(); }
            assertThat(jdbc.queryForObject("SELECT status FROM scheduled_dialog_register_delivery",String.class)).isEqualTo("sending");
            return DialogReplyTransportService.DialogReplyTransportResult.success(123L,1L);
        });
        Instant due=Instant.now();service.enqueue(config,due);service.enqueue(config,due);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scheduled_dialog_register_delivery",Long.class)).isEqualTo(1);
        assertThat(service.dispatchOne()).isTrue();assertThat(service.dispatchOne()).isFalse();
        assertThat(jdbc.queryForObject("SELECT status FROM scheduled_dialog_register_delivery",String.class)).isEqualTo("sent");
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
        verify(transport,times(1)).sendTelegramDocumentGuarded(any(),anyLong(),any(),anyString(),any());
    }
    @Test void rateLimitRetriesButUnknownProviderResultIsNeverAutomaticallyDuplicated() {
        seed(1);var config=config();var transport=mock(DialogReplyTransportService.class);var service=delivery(config,transport);
        when(transport.sendTelegramDocumentGuarded(any(),anyLong(),any(),anyString(),any())).thenReturn(
                new DialogReplyTransportService.DialogReplyTransportResult("Слишком часто",null,"rate_limit","warning","transient",429,"429","retry","",1L,60L),
                new DialogReplyTransportService.DialogReplyTransportResult("Результат не подтверждён",null));
        service.enqueue(config,Instant.now());service.dispatchOne();
        assertThat(jdbc.queryForObject("SELECT status FROM scheduled_dialog_register_delivery",String.class)).isEqualTo("pending");
        assertThat(service.dispatchOne()).isFalse();
        jdbc.execute("UPDATE scheduled_dialog_register_delivery SET next_attempt_at=CURRENT_TIMESTAMP-interval '1 second'");service.dispatchOne();
        assertThat(jdbc.queryForObject("SELECT status FROM scheduled_dialog_register_delivery",String.class)).isEqualTo("unknown");
        assertThat(service.dispatchOne()).isFalse();verify(transport,times(2)).sendTelegramDocumentGuarded(any(),anyLong(),any(),anyString(),any());
    }
    @Test void disabledChangedAndLegacyConfigurationsNeverSend() {
        seed(1);var config=config();var transport=mock(DialogReplyTransportService.class);var service=delivery(config,transport);
        service.enqueue(config,Instant.now());config.put("enabled",false);service.dispatchOne();verifyNoInteractions(transport);
        assertThat(jdbc.queryForObject("SELECT status FROM scheduled_dialog_register_delivery",String.class)).isEqualTo("cancelled");
        jdbc.execute("TRUNCATE scheduled_dialog_register_delivery");config.clear();config.put("enabled",true);service.tick();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scheduled_dialog_register_delivery",Long.class)).isZero();
    }
    @Test void staleSendIsUnknownWhileStaleGenerationCanBeClaimedAgain() {
        seed(1);var config=config();var transport=mock(DialogReplyTransportService.class);var service=delivery(config,transport);
        service.enqueue(config,Instant.now());jdbc.execute("UPDATE scheduled_dialog_register_delivery SET status='sending',claimed_at=CURRENT_TIMESTAMP-interval '16 minutes'");
        service.tick();verifyNoInteractions(transport);assertThat(jdbc.queryForObject("SELECT status FROM scheduled_dialog_register_delivery",String.class)).isEqualTo("unknown");
    }
    @Test void serverOwnsIdentityAndScheduleUsesMoscowWithNoHistoricalActivation() {
        var raw=config();raw.put("owner_id",99999);raw.put("owner_username","foreign");
        var normalized=ReportScheduleConfig.normalize(raw,actor);
        assertThat(normalized.get("owner_id")).isEqualTo(700L);assertThat(normalized.get("owner_username")).isEqualTo("report-owner");
        assertThat(ReportScheduleConfig.due(normalized,Instant.parse("2026-12-08T06:00:00Z"))).isEqualTo(Instant.parse("2026-12-08T06:00:00Z"));
        assertThat(ReportScheduleConfig.due(normalized,Instant.parse("2026-12-08T05:59:59Z"))).isEqualTo(Instant.parse("2026-12-07T06:00:00Z"));
        raw.put("frequency","weekly");raw.put("weekday",1);
        assertThat(ReportScheduleConfig.due(raw,Instant.parse("2026-12-08T06:00:00Z"))).isEqualTo(Instant.parse("2026-12-07T06:00:00Z"));
        raw.put("frequency","monthly");raw.put("monthday",28);
        assertThat(ReportScheduleConfig.due(raw,Instant.parse("2026-12-08T06:00:00Z"))).isEqualTo(Instant.parse("2026-11-28T06:00:00Z"));
    }
    @Test void concurrentWorkersCannotClaimTheSameDelivery() throws Exception {
        seed(1);var config=config();var transport=mock(DialogReplyTransportService.class);var service=delivery(config,transport);
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        when(transport.sendTelegramDocumentGuarded(any(),anyLong(),any(),anyString(),any())).thenAnswer(inv->{
            assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();entered.countDown();
            assertThat(release.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            return DialogReplyTransportService.DialogReplyTransportResult.success(123L,1L);
        });
        service.enqueue(config,Instant.now());
        try(var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first=executor.submit(service::dispatchOne);
            try { assertThat(entered.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                assertThat(service.dispatchOne()).isFalse();
            } finally { release.countDown(); }
            assertThat(first.get(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        }
        verify(transport,times(1)).sendTelegramDocumentGuarded(any(),anyLong(),any(),anyString(),any());
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
    }
    @Test void rollbackDoesNotLeaveACommittedDeliveryOrBorrowedConnection() {
        var config=config();var transport=mock(DialogReplyTransportService.class);var service=delivery(config,transport);
        var transaction=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.support.JdbcTransactionManager(pool));
        transaction.executeWithoutResult(tx->{service.enqueue(config,Instant.now());tx.setRollbackOnly();});
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scheduled_dialog_register_delivery",Long.class)).isZero();
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();verifyNoInteractions(transport);
    }
    @Test void permissionRevocationIsRecheckedAtTheProviderBoundary() {
        seed(1);var config=config();var transport=mock(DialogReplyTransportService.class);var service=delivery(config,transport);
        when(transport.sendTelegramDocumentGuarded(any(),anyLong(),any(),anyString(),any())).thenAnswer(inv->{
            jdbc.execute("DELETE FROM business_memberships WHERE user_id=700");
            assertThat(((java.util.function.BooleanSupplier)inv.getArgument(4)).getAsBoolean()).isFalse();
            return new DialogReplyTransportService.DialogReplyTransportResult("Доступ отозван",null,"scope_denied","warning","none",403,"403","","",1L);
        });
        service.enqueue(config,Instant.now());service.dispatchOne();
        assertThat(jdbc.queryForObject("SELECT status FROM scheduled_dialog_register_delivery",String.class)).isEqualTo("failed");
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
    }
}
