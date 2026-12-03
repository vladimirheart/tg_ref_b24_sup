package com.example.panel.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Durable close intents; task and completion commit together on one connection. No provider I/O. */
@Service
public class DialogAutoCloseFollowUpQueueService {
    private static final Logger log = LoggerFactory.getLogger(DialogAutoCloseFollowUpQueueService.class);
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final TransactionTemplate transaction;

    public DialogAutoCloseFollowUpQueueService(JdbcTemplate jdbc, ObjectMapper mapper, PlatformTransactionManager manager) {
        this.jdbc=jdbc; this.mapper=mapper; transaction=new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    public void enqueue(PanelTaskService.TaskPayload payload, UiEventTicketScope scope, Long channelId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Auto-close intent requires its close transaction");
        if (scope==null || !scope.isValid() || channelId==null) throw new IllegalArgumentException("Missing auto-close owner");
        String encoded;
        try { encoded=mapper.writeValueAsString(payload); }
        catch (Exception failure) { throw new IllegalStateException("Cannot encode auto-close task",failure); }
        int inserted=jdbc.update("""
            INSERT INTO dialog_auto_close_follow_up_queue(ticket_user_id,ticket_id,ticket_public_id,ticket_scope_kind,ticket_business_id,
                channel_id,closure_number,closed_at,feedback_context_epoch,owner_user_id,owner_username,payload)
            SELECT owner.user_id,owner.ticket_id,owner.ticket_public_id,?,owner.business_id,owner.channel_id,
                owner.closed_count,owner.resolved_at,owner.feedback_context_epoch,account.id,account.username,?::jsonb
            FROM tickets owner JOIN users account ON account.username=?
            WHERE owner.user_id=? AND owner.ticket_id=? AND owner.ticket_public_id=? AND owner.channel_id=?
                AND owner.business_id IS NOT DISTINCT FROM CAST(? AS BIGINT) AND owner.is_general=FALSE
                AND owner.status='closed' AND owner.resolved_by='auto_close' AND owner.closed_count>0 AND owner.resolved_at IS NOT NULL
                AND 1=(SELECT count(*) FROM tickets collision WHERE collision.ticket_id=owner.ticket_id)
                AND 1=(SELECT count(*) FROM users collision WHERE lower(collision.username)=lower(account.username))
            ON CONFLICT(ticket_public_id,closure_number) DO NOTHING
            """,scope.scopeKind(),encoded,payload.assignee(),scope.ticketUserId(),scope.ticketId(),scope.ticketPublicId(),channelId,scope.businessId());
        if (inserted==0 && !Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM dialog_auto_close_follow_up_queue q JOIN tickets t
                ON t.user_id=q.ticket_user_id AND t.ticket_id=q.ticket_id AND t.ticket_public_id=q.ticket_public_id
            WHERE t.user_id=? AND t.ticket_id=? AND t.ticket_public_id=? AND q.channel_id=? AND q.closure_number=t.closed_count
                AND q.feedback_context_epoch=t.feedback_context_epoch AND q.ticket_business_id IS NOT DISTINCT FROM CAST(? AS BIGINT))
            """,Boolean.class,scope.ticketUserId(),scope.ticketId(),scope.ticketPublicId(),channelId,scope.businessId())))
            throw new IllegalStateException("Auto-close intent owner unavailable");
    }
    public int dispatch(TaskCreator creator) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Dispatch must start after the close transaction commits");
        int processed=0;
        for (int n=0;n<5;n++) {
            long[] attempted={0};
            try {
                Boolean found=transaction.execute(status -> {
                    // Bound lock waits for this background unit only; no pool/constraint changes.
                    jdbc.execute("SET LOCAL lock_timeout='5s'; SET LOCAL statement_timeout='30s'");
                    List<Intent> rows=jdbc.query("""
                        SELECT * FROM dialog_auto_close_follow_up_queue WHERE state='PENDING' AND available_at<=CURRENT_TIMESTAMP
                        ORDER BY available_at,id FOR UPDATE SKIP LOCKED LIMIT 1
                        """,(rs,row)->new Intent(rs.getLong("id"),new UiEventTicketScope(rs.getLong("ticket_user_id"),rs.getString("ticket_id"),
                            rs.getString("ticket_public_id"),rs.getString("ticket_scope_kind"),rs.getObject("ticket_business_id",Long.class)),
                            rs.getLong("owner_user_id"),rs.getString("owner_username"),rs.getString("payload"),rs.getLong("channel_id"),rs.getString("feedback_context_epoch")));
                    if (rows.isEmpty()) return false;
                    Intent intent=rows.get(0); attempted[0]=intent.id();
                    if (!Boolean.TRUE.equals(jdbc.queryForObject("""
                        SELECT EXISTS(SELECT 1 FROM tickets t JOIN users account ON account.id=? AND account.username=?
                         WHERE t.user_id=? AND t.ticket_id=? AND t.ticket_public_id=? AND t.channel_id=?
                           AND t.feedback_context_epoch=CAST(? AS UUID) AND t.business_id IS NOT DISTINCT FROM CAST(? AS BIGINT)
                           AND t.is_general=FALSE AND 1=(SELECT count(*) FROM tickets c WHERE c.ticket_id=t.ticket_id))
                        """,Boolean.class,intent.ownerId(),intent.ownerName(),intent.scope().ticketUserId(),intent.scope().ticketId(),intent.scope().ticketPublicId(),
                        intent.channelId(),intent.epoch(),intent.scope().businessId()))) throw new IllegalStateException("Stored auto-close owner or provenance changed");
                    PanelTaskService.TaskPayload payload;
                    try { payload=mapper.readValue(intent.payload(),PanelTaskService.TaskPayload.class); }
                    catch (Exception failure) { throw new IllegalStateException("Cannot read auto-close task",failure); }
                    if (!intent.ownerName().equals(payload.assignee())) throw new IllegalStateException("Auto-close assignee changed");
                    long taskId=creator.create(payload,intent.scope(),intent.ownerId());
                    jdbc.update("UPDATE dialog_auto_close_follow_up_queue SET state='DONE',task_id=?,completed_at=CURRENT_TIMESTAMP,attempt_count=attempt_count+1,last_error=NULL WHERE id=? AND state='PENDING'",taskId,intent.id());
                    return true;
                });
                if (!Boolean.TRUE.equals(found)) break;
                processed++;
            } catch (RuntimeException failure) {
                if (attempted[0]==0) throw failure;
                // The failed task/links/members and DONE marker have all rolled back before retry metadata.
                transaction.executeWithoutResult(status -> jdbc.update("""
                    UPDATE dialog_auto_close_follow_up_queue SET attempt_count=attempt_count+1,
                        available_at=CURRENT_TIMESTAMP+(LEAST(900,5*power(2,LEAST(attempt_count,8))) * INTERVAL '1 second'),
                        last_error='Создание задачи отложено; проверьте доступ ответственного и журнал сервера'
                    WHERE id=? AND state='PENDING'
                    """,attempted[0]));
                log.warn("Auto-close follow-up intent {} remains pending: {}",attempted[0],failure.getClass().getSimpleName());
                processed++;
            }
        }
        return processed;
    }
    @FunctionalInterface public interface TaskCreator {
        long create(PanelTaskService.TaskPayload payload, UiEventTicketScope scope, long expectedOwnerId);
    }
    private record Intent(long id,UiEventTicketScope scope,long ownerId,String ownerName,String payload,long channelId,String epoch) { }
}
