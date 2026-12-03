package com.example.panel.service;

import com.example.panel.repository.ChannelRepository;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.*;

/** Durable, at-least-once acceptance receipts. Operator replies keep their no-retry policy. */
@Service
public class ClientTicketReceiptService {
 private static final Logger log=LoggerFactory.getLogger(ClientTicketReceiptService.class);
 private final NamedParameterJdbcTemplate sql;
 private final ChannelRepository channels;
 private final BotRuntimeTicketReadService tickets;
 private final DialogReplyTransportService transport;
 private final TransactionTemplate transaction;
 public ClientTicketReceiptService(JdbcTemplate jdbc,ChannelRepository channels,BotRuntimeTicketReadService tickets,DialogReplyTransportService transport){
  this.sql=new NamedParameterJdbcTemplate(jdbc);this.channels=channels;this.tickets=tickets;this.transport=transport;
  transaction=new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
  transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
 }
 /** Caller flushes the canonical root in its existing registration transaction. */
 public void enqueue(long user,String ticketId,long channel,String platform){
  if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Receipt enqueue requires the registration transaction");
  var p=new MapSqlParameterSource("user",user).addValue("ticket",ticketId).addValue("channel",channel).addValue("platform",platform);
  int changed=sql.update("""
   INSERT INTO client_ticket_receipt_delivery(ticket_public_id,ticket_user_id,ticket_id,channel_id,platform)
   SELECT root.ticket_public_id,root.user_id,root.ticket_id,root.channel_id,c.platform
   FROM tickets root JOIN channels c ON c.id=root.channel_id
   JOIN messages message ON message.group_msg_id=root.group_msg_id AND message.ticket_id=root.ticket_id
    AND message.user_id=root.user_id AND message.channel_id=root.channel_id
   WHERE root.user_id=:user AND root.ticket_id=:ticket AND root.channel_id=:channel AND c.platform=:platform
    AND root.ticket_public_id ~ '^[0-9a-f]{32}$'
    AND 1=(SELECT count(*) FROM tickets collision WHERE collision.ticket_id=root.ticket_id)
   ON CONFLICT(ticket_public_id) DO NOTHING
   """,p);
  if(changed==0&&!Boolean.TRUE.equals(sql.queryForObject("""
   SELECT EXISTS(SELECT 1 FROM client_ticket_receipt_delivery WHERE ticket_user_id=:user AND ticket_id=:ticket AND channel_id=:channel AND platform=:platform)
   """,p,Boolean.class)))throw new IllegalStateException("Receipt canonical owner unavailable");
 }
 public int dispatch(){
  if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Receipt HTTP must run outside a database transaction");
  int count=0;
  for(int n=0;n<5;n++){
   String claim=UUID.randomUUID().toString();
   List<Attempt> rows=transaction.execute(tx->sql.query("""
    WITH picked AS (
     SELECT ticket_public_id FROM client_ticket_receipt_delivery
     WHERE (state IN ('PENDING','RETRY') AND available_at<=CURRENT_TIMESTAMP)
       OR (state='SENDING' AND claimed_at<CURRENT_TIMESTAMP-INTERVAL '2 minutes')
     ORDER BY available_at,created_at FOR UPDATE SKIP LOCKED LIMIT 1
    )
    UPDATE client_ticket_receipt_delivery delivery SET state='SENDING',claim_key=:claim,claimed_at=CURRENT_TIMESTAMP,
      attempt_count=delivery.attempt_count+1,updated_at=CURRENT_TIMESTAMP
    FROM picked WHERE delivery.ticket_public_id=picked.ticket_public_id RETURNING delivery.*
    """,new MapSqlParameterSource("claim",claim),(rs,row)->new Attempt(rs.getString("ticket_public_id"),rs.getLong("ticket_user_id"),
      rs.getString("ticket_id"),rs.getLong("channel_id"),rs.getString("platform"),rs.getString("request_number"),rs.getInt("attempt_count"),claim)));
   if(rows==null||rows.isEmpty())break;
   count++;deliver(rows.get(0));
  }
  return count;
 }
 private void deliver(Attempt a){
  String error="Не получено подтверждение доставки";
  try{
   var channel=channels.findById(a.channel()).orElse(null);
   if(channel==null||!Boolean.TRUE.equals(channel.getActive())||!a.platform().equals(channel.getPlatform())||!owned(a)){
    retry(a,"Канал или исходное обращение временно недоступны");return;
   }
   String number=a.number();
   if(number==null){
    number=tickets.resolveRequestNumber(a.ticket()).map(BotRuntimeTicketReadService.RequestNumberLookup::requestNumber)
      .filter(s->s!=null&&!s.isBlank()&&!a.ticket().equals(s)).orElse(null);
    if(number==null){retry(a,"Ожидание регистрации номера обращения");return;}
    if(sql.update("UPDATE client_ticket_receipt_delivery SET request_number=:number WHERE ticket_public_id=:publicId AND claim_key=:claim AND state='SENDING' AND request_number IS NULL",
      params(a).addValue("number",number))!=1)return;
   }
   var result=transport.sendReceiptText(channel,a.user(),"Спасибо! Ваше обращение №"+number+" принято и передано оператору.",()->owned(a));
   if(result!=null&&result.success()){
    sql.update("""
     UPDATE client_ticket_receipt_delivery SET state='SENT',sent_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP,
      provider_message_id=:provider,last_error=NULL,claim_key=NULL WHERE ticket_public_id=:publicId AND claim_key=:claim AND state='SENDING'
     """,params(a).addValue("provider",result.telegramMessageId(),java.sql.Types.BIGINT));
    return;
   }
   if(result!=null){retry(a,result.error(),result.retryAfterSeconds());return;}
  }catch(RuntimeException failure){error="Сбой доставки подтверждения; результат требует проверки";}
  retry(a,error);
 }
 private boolean owned(Attempt a){
  return Boolean.TRUE.equals(sql.queryForObject("""
   SELECT EXISTS(SELECT 1 FROM client_ticket_receipt_delivery d
    JOIN tickets root ON root.ticket_public_id=d.ticket_public_id AND root.user_id=d.ticket_user_id AND root.ticket_id=d.ticket_id AND root.channel_id=d.channel_id
    JOIN channels c ON c.id=root.channel_id AND c.platform=d.platform AND c.is_active=TRUE
    WHERE d.ticket_public_id=:publicId AND d.claim_key=:claim AND d.state='SENDING'
     AND 1=(SELECT count(*) FROM tickets collision WHERE collision.ticket_id=root.ticket_id))
   """,params(a),Boolean.class));
 }
 private void retry(Attempt a,String error){
  retry(a,error,null);
 }
 private void retry(Attempt a,String error,Long providerDelay){
  String safe=MessagingErrorParser.safe(error);
  long seconds=Math.min(900L,5L<<Math.min(8,Math.max(0,a.attempt()-1)));
  if(providerDelay!=null&&providerDelay>seconds)seconds=providerDelay;
  sql.update("""
   UPDATE client_ticket_receipt_delivery SET state='RETRY',available_at=CURRENT_TIMESTAMP+(:seconds * INTERVAL '1 second'),
    last_error=:error,updated_at=CURRENT_TIMESTAMP,claim_key=NULL WHERE ticket_public_id=:publicId AND claim_key=:claim AND state='SENDING'
   """,params(a).addValue("seconds",seconds).addValue("error",safe));
  log.warn("Client acceptance receipt {} remains queued (attempt {}): {}",a.publicId(),a.attempt(),safe);
 }
 private MapSqlParameterSource params(Attempt a){return new MapSqlParameterSource("publicId",a.publicId()).addValue("claim",a.claim());}
 private record Attempt(String publicId,long user,String ticket,long channel,String platform,String number,int attempt,String claim){}
}
