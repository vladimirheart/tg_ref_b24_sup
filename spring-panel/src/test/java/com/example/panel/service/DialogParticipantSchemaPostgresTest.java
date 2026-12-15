package com.example.panel.service;

import com.example.panel.support.PostgresqlJdbcTestSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DialogParticipantSchemaPostgresTest {
    @ParameterizedTest @ValueSource(strings={"operator","participant"})
    void legacyReadersUseOnlyTheResolvedUsersRelation(String reader) {
        var own=PostgresqlJdbcTestSupport.freshJdbcTemplate("participant_own_relation");
        var other=PostgresqlJdbcTestSupport.freshJdbcTemplate("participant_other_relation");
        own.execute("CREATE TABLE users(username TEXT,full_name TEXT,role_id BIGINT,enabled BOOLEAN,is_blocked BOOLEAN)");
        own.execute("CREATE TABLE roles(id BIGINT PRIMARY KEY,name TEXT)");
        own.execute("INSERT INTO roles VALUES(1,'Support');INSERT INTO users VALUES('worker','Own Staff',1,TRUE,FALSE)");
        other.execute("CREATE TABLE users(username TEXT,role TEXT,photo TEXT,department TEXT)");
        other.execute("INSERT INTO users VALUES('worker','Foreign role','private-photo','Foreign department')");
        own.execute("CREATE TABLE tickets(ticket_id TEXT,is_general BOOLEAN)");
        own.execute("INSERT INTO tickets VALUES('root',FALSE)");
        own.execute("CREATE TABLE ticket_participants(ticket_id TEXT,username TEXT,added_at TIMESTAMPTZ,added_by TEXT)");
        own.execute("INSERT INTO ticket_participants VALUES('root','worker',CURRENT_TIMESTAMP,'dispatcher')");
        var guard=mock(LegacyTicketIdJdbcGuard.class);
        when(guard.hasUniqueNonGeneralTicket("root")).thenReturn(true);
        var service=new DialogParticipantService(own,own,guard);
        if(reader.equals("operator")) {
            var result=service.findOperator("worker").orElseThrow();
            assertThat(result.displayName()).isEqualTo("Own Staff");
            assertThat(result.role()).isEqualTo("Support");
            assertThat(result.avatarUrl()).isNull();assertThat(result.department()).isNull();
        } else {
            assertThat(service.loadParticipants("root")).singleElement().satisfies(result->{
                assertThat(result.displayName()).isEqualTo("Own Staff");
                assertThat(result.role()).isEqualTo("Support");
                assertThat(result.avatarUrl()).isNull();assertThat(result.department()).isNull();
            });
        }
    }
}
