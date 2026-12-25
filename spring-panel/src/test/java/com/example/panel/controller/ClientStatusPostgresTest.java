package com.example.panel.controller;

import com.example.panel.entity.ClientStatus;
import com.example.panel.repository.ClientStatusRepository;
import com.example.panel.service.NotificationService;
import com.example.panel.support.PostgresqlJdbcTestSupport;
import jakarta.persistence.EntityManagerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ClientStatusPostgresTest {
    static JdbcTemplate jdbc;
    static EntityManagerFactory emf;
    static ClientStatusRepository repository;
    static TransactionTemplate transaction;
    ClientProfileApiController controller;
    NotificationService notifications;

    @BeforeAll static void database() throws Exception {
        jdbc = PostgresqlJdbcTestSupport.freshJdbcTemplateDefaultStringType("client_status_mapping");
        String baseline = Files.readString(Path.of("src/main/resources/db/migration/postgresql/V1__baseline_schema.sql"));
        int start = baseline.indexOf("CREATE TABLE IF NOT EXISTS client_statuses (");
        jdbc.execute(baseline.substring(start, baseline.indexOf(");", start) + 2));
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(jdbc.getDataSource());
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setManagedTypes(PersistenceManagedTypes.of(ClientStatus.class.getName()));
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "none", "hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet(); emf = factory.getObject();
        var manager = new JpaTransactionManager(emf); manager.setDataSource(jdbc.getDataSource());
        transaction = new TransactionTemplate(manager);
        repository = new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(emf)).getRepository(ClientStatusRepository.class);
    }
    @AfterAll static void close() { if (emf != null) emf.close(); }
    @BeforeEach void fixture() {
        jdbc.execute("DELETE FROM client_statuses");
        notifications = mock(NotificationService.class);
        controller = new ClientProfileApiController(jdbc, repository, null, null, null, notifications, null);
    }
    Map<String,Object> update(String status) {
        return transaction.execute(ignored -> controller.updateStatus(42,
                java.util.Collections.singletonMap("client_status", status), new UsernamePasswordAuthenticationToken("operator", "")));
    }
    @Test void insertAndReplaceStatusUseTheNativeTimestampAndPreserveActor() {
        OffsetDateTime before = OffsetDateTime.now().minusSeconds(1);
        assertThat(update("  VIP  ")).containsEntry("ok", true).containsEntry("client_status", "VIP");
        assertThat(jdbc.queryForObject("SELECT status FROM client_statuses WHERE user_id=42", String.class)).isEqualTo("VIP");
        assertThat(update("Сотрудник")).containsEntry("client_status", "Сотрудник");
        var stored = transaction.execute(ignored -> repository.findById(42L).orElseThrow());
        assertThat(stored.getStatus()).isEqualTo("Сотрудник"); assertThat(stored.getUpdatedBy()).isEqualTo("operator");
        assertThat(stored.getUpdatedAt().toInstant()).isAfter(before.toInstant()).isBefore(OffsetDateTime.now().plusSeconds(1).toInstant());
        assertThat(jdbc.queryForObject("SELECT pg_typeof(updated_at)::text FROM client_statuses WHERE user_id=42", String.class))
                .isEqualTo("timestamp with time zone");
        verify(notifications, times(2)).notifyAllOperators(anyString(), eq("/clients?userId=42"), eq("operator"));
    }
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings = " \t ")
    void clearingStatusReturnsNullAndCommitsWithoutAnInternalError(String empty) {
        jdbc.update("INSERT INTO client_statuses(user_id,status,updated_at,updated_by) VALUES(42,'VIP',CURRENT_TIMESTAMP,'old')");
        assertThat(update(empty)).containsEntry("ok", true).containsEntry("client_status", null);
        assertThat(jdbc.queryForObject("SELECT status FROM client_statuses WHERE user_id=42", String.class)).isNull();
        assertThat(jdbc.queryForObject("SELECT updated_by FROM client_statuses WHERE user_id=42", String.class)).isEqualTo("operator");
    }
    @Test void readsPreviouslyStoredTimestampWithoutChangingItsInstant() {
        var date = OffsetDateTime.parse("2026-12-24T17:21:46+03:00");
        jdbc.update("INSERT INTO client_statuses(user_id,status,updated_at) VALUES(42,'VIP',?)", date);
        var stored = transaction.execute(ignored -> repository.findById(42L).orElseThrow());
        assertThat(stored.getUpdatedAt().toInstant()).isEqualTo(date.toInstant());
    }
}
