package com.example.panel.service;

import com.example.panel.support.PostgresqlJdbcTestSupport;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class TaskCommentReadServiceTest {
    JdbcTemplate jdbc;
    SharedWorkAccessService access;
    TaskCommentReadService reads;
    Authentication anna = new UsernamePasswordAuthenticationToken("anna", "unused", List.of());

    @BeforeEach void setup() {
        jdbc = PostgresqlJdbcTestSupport.freshJdbcTemplate("comment_pages");
        jdbc.execute("CREATE TABLE task_comments(id BIGINT PRIMARY KEY,task_id BIGINT,author TEXT,html TEXT,created_at TIMESTAMPTZ)");
        for (long id=1; id<=65; id++) jdbc.update("INSERT INTO task_comments VALUES (?,41,?,?,'2026-12-08T08:00:00Z')",id,id%2==0?"anna":"victor","<p>Сообщение "+id+"</p>");
        jdbc.update("INSERT INTO task_comments VALUES (900,42,'other','Чужая задача',now())");
        access = mock(SharedWorkAccessService.class); reads = new TaskCommentReadService(jdbc,access);
    }
    @Test void boundedKeysetPagesKeepOrderAndDoNotDuplicateConcurrentInsertions() {
        var first = reads.read(41,null,anna);
        assertThat(first.items()).hasSize(20); assertThat(first.hasMore()).isTrue(); assertThat(first.beforeId()).isEqualTo("46");
        assertThat(ids(first)).containsExactlyElementsOf(java.util.stream.LongStream.rangeClosed(46,65).boxed().toList());
        jdbc.update("INSERT INTO task_comments VALUES (66,41,'anna','Новое сообщение',now())");
        jdbc.update("UPDATE task_comments SET html='Правка' WHERE id=30");
        var second = reads.read(41,Long.valueOf(first.beforeId()),anna);
        assertThat(ids(second)).containsExactlyElementsOf(java.util.stream.LongStream.rangeClosed(26,45).boxed().toList());
        assertThat(second.items().stream().filter(row -> row.get("id").equals(30L)).findFirst().orElseThrow().get("html")).isEqualTo("Правка");
        var third = reads.read(41,Long.valueOf(second.beforeId()),anna);
        var last = reads.read(41,Long.valueOf(third.beforeId()),anna);
        assertThat(last.items()).hasSize(5); assertThat(last.hasMore()).isFalse();
        List<Long> all = new ArrayList<>(); for (var page:List.of(first,second,third,last)) all.addAll(ids(page));
        assertThat(all).hasSize(65).doesNotHaveDuplicates().doesNotContain(66L,900L);
    }
    @Test void authorFlagsAndVerifiedSystemAdministratorAreConsistentAcrossPages() {
        var normal = reads.read(41,null,anna);
        for (var row:normal.items()) assertThat(row.get("can_edit")).isEqualTo(row.get("author").equals("anna"));
        when(access.isSystemAdministrator(anna)).thenReturn(true);
        assertThat(reads.read(41,46L,anna).items()).allSatisfy(row -> assertThat(row.get("can_edit")).isEqualTo(true));
    }
    @Test void deniedReadDoesNotQueryCommentsAndBadCursorsAreRejected() {
        var blockedJdbc=mock(JdbcTemplate.class);
        doThrow(new org.springframework.security.access.AccessDeniedException("revoked")).when(access).require(any(),eq(42L),any(),eq(anna));
        assertThatThrownBy(() -> new TaskCommentReadService(blockedJdbc,access).read(42,null,anna)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        verifyNoInteractions(blockedJdbc);
        assertThatThrownBy(() -> reads.read(41,0L,anna)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }
    private List<Long> ids(TaskCommentReadService.Window page) { return page.items().stream().map(row -> (Long)row.get("id")).toList(); }
}
