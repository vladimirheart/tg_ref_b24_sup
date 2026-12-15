package com.example.panel.service;

import com.example.panel.entity.Channel;
import com.example.panel.repository.ChannelRepository;
import com.example.panel.service.integration.ConversationTicketCreatedEvent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.*;

/** Durable new-registration notices. Unknown provider outcomes are terminal and never silently replayed. */
@Service
public class RegistrationNoticeService {
 private final NamedParameterJdbcTemplate sql;
 private final TransactionTemplate tx;
 private final ChannelRepository channels;
 private final SharedConfigService config;
 private final BotRuntimeTicketReadService tickets;
 private final DialogReplyTransportService transport;
 private final RuntimeStageMetrics metrics;
 @org.springframework.beans.factory.annotation.Value("${app.registration-notices.protocol-v2-enabled:false}")
 private boolean protocolEnabled;
 public RegistrationNoticeService(JdbcTemplate jdbc,ChannelRepository channels,SharedConfigService config,
   BotRuntimeTicketReadService tickets,DialogReplyTransportService transport,RuntimeStageMetrics metrics){
  sql=new NamedParameterJdbcTemplate(jdbc);tx=new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
  tx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  this.channels=channels;this.config=config;this.tickets=tickets;this.transport=transport;this.metrics=metrics;
 }
 public boolean available(){return protocolEnabled&&Boolean.TRUE.equals(sql.queryForObject("SELECT to_regclass('registration_notice_delivery') IS NOT NULL",Map.of(),Boolean.class));}
 public void enqueue(ConversationTicketCreatedEvent e){
  if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Notice enqueue needs registration transaction");
  var n=e.registrationNotice();
  if(n==null||"USER_SELECTION".equals(e.scopeSelectionSource())||n.summaryBody()==null||!n.summaryBody().startsWith("Новая заявка (номер ожидается)")
    ||n.tokenSha256()==null||!n.tokenSha256().matches("[a-f0-9]{64}")||n.queuedAt()==null
    ||n.legacyVkPrompt()!=null&&(!"vk".equals(e.platform())||"USER_SELECTION".equals(e.scopeSelectionSource())||n.legacyVkRecipient()==null||n.legacyVkRecipient()<=0||n.legacyVkRecipient()>Integer.MAX_VALUE))
   throw new IllegalArgumentException("Invalid V2 registration notice");
  Channel c=channels.findById(e.channelId()).orElseThrow();
  if(n.supportChatId()!=null&&!n.supportChatId().isBlank()&&!"0".equals(n.supportChatId()))
   insert(e,c,"SUPPORT_CHAT",n.supportChatId(),n.summaryBody());
  if(n.legacyVkPrompt()!=null)insert(e,c,"LEGACY_VK_RATING",Long.toString(n.legacyVkRecipient()),n.legacyVkPrompt());
  metrics.record("registration_queue_age",e.platform(),"accepted",Duration.between(n.queuedAt(),OffsetDateTime.now()));
 }
 private void insert(ConversationTicketCreatedEvent e,Channel c,String kind,String recipient,String text){
  var p=new MapSqlParameterSource("user",e.userId()).addValue("ticket",e.ticketId()).addValue("channel",e.channelId())
   .addValue("platform",e.platform()).addValue("kind",kind).addValue("recipient",recipient).addValue("payload",text)
   .addValue("token",e.registrationNotice().tokenSha256()).addValue("network",network(c)).addValue("credential",c.getCredentialId(),java.sql.Types.BIGINT);
  int count=sql.update("""
   INSERT INTO registration_notice_delivery(ticket_public_id,kind,ticket_user_id,ticket_id,channel_id,platform,business_id,is_general,
     business_work_revision,recipient,token_sha256,network_sha256,credential_id,payload)
   SELECT r.ticket_public_id,:kind,r.user_id,r.ticket_id,r.channel_id,:platform,r.business_id,r.is_general,r.business_work_revision,
     :recipient,:token,:network,:credential,:payload FROM tickets r
   WHERE r.user_id=:user AND r.ticket_id=:ticket AND r.channel_id=:channel
    AND r.business_selection_source IS DISTINCT FROM 'USER_SELECTION'
    AND r.general_selection_source IS DISTINCT FROM 'USER_SELECTION'
    AND 1=(SELECT count(*) FROM tickets collision WHERE collision.ticket_id=r.ticket_id)
   ON CONFLICT(ticket_public_id,kind) DO NOTHING
   """,p);
  if(count==0&&!Boolean.TRUE.equals(sql.queryForObject("""
   SELECT EXISTS(SELECT 1 FROM registration_notice_delivery WHERE ticket_user_id=:user AND ticket_id=:ticket AND channel_id=:channel
    AND kind=:kind AND platform=:platform AND recipient=:recipient AND token_sha256=:token AND payload=:payload)
   """,p,Boolean.class)))throw new IllegalStateException("Canonical notice owner or immutable payload mismatch");
 }
 public int dispatch(){
  if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Notice HTTP cannot hold JDBC transaction");
  RuntimeLeaseGuard.check();
  sql.update("UPDATE registration_notice_delivery SET state='UNKNOWN',last_error='Отправка прервана; результат неизвестен',updated_at=CURRENT_TIMESTAMP WHERE state='SENDING' AND claimed_at<CURRENT_TIMESTAMP-INTERVAL '2 minutes'",Map.of());
  int sent=0;long deadline=System.nanoTime()+Duration.ofSeconds(2).toNanos();
  for(int i=0;i<5 && (i==0||System.nanoTime()<deadline);i++){
   RuntimeLeaseGuard.check();String claim=UUID.randomUUID().toString();
   var rows=tx.execute(status->sql.query("""
    WITH next AS (SELECT ticket_public_id,kind FROM registration_notice_delivery WHERE state IN ('PENDING','RETRY')
      AND available_at<=CURRENT_TIMESTAMP ORDER BY available_at,created_at FOR UPDATE SKIP LOCKED LIMIT 1)
    UPDATE registration_notice_delivery d SET state='SENDING',claim_key=CAST(:claim AS UUID),claimed_at=CURRENT_TIMESTAMP,
      attempt_count=d.attempt_count+1,updated_at=CURRENT_TIMESTAMP FROM next n
    WHERE d.ticket_public_id=n.ticket_public_id AND d.kind=n.kind RETURNING d.*
    """,Map.of("claim",claim),(rs,row)->new Attempt(rs.getString("ticket_public_id"),rs.getString("kind"),rs.getLong("ticket_user_id"),
      rs.getString("ticket_id"),rs.getLong("channel_id"),rs.getString("platform"),rs.getString("recipient"),rs.getString("token_sha256"),
      rs.getString("network_sha256"),rs.getObject("credential_id",Long.class),rs.getString("payload"),rs.getString("request_number"),claim)));
   if(rows==null||rows.isEmpty())break;deliver(rows.get(0));sent++;
  }return sent;
 }
 private void deliver(Attempt a){
  long start=System.nanoTime();String outcome="unknown";
  try{
   Channel c=current(a);if(c==null){finish(a,"CANCELLED","Канал, получатель, права или владелец изменились",null,0);outcome="cancelled";return;}
   String number=a.number();
   if(number==null){number=tickets.resolveRequestNumber(a.raw()).map(BotRuntimeTicketReadService.RequestNumberLookup::requestNumber)
     .filter(v->v!=null&&v.matches("\\d{8}-\\d{3,}")).orElse(null);
    if(number==null){finish(a,"RETRY","Ожидание номера обращения",null,2);outcome="waiting_number";return;}
    if(sql.update("UPDATE registration_notice_delivery SET request_number=:number WHERE ticket_public_id=:publicId AND kind=:kind AND claim_key=CAST(:claim AS UUID) AND state='SENDING' AND request_number IS NULL",params(a).addValue("number",number))!=1)return;
   }
   String text=a.kind().equals("SUPPORT_CHAT")?"Новая заявка №"+number+a.payload().substring("Новая заявка (номер ожидается)".length())
     :a.payload().replace("{ticket_id}",number);
   var guard=(java.util.function.BooleanSupplier)()->{RuntimeLeaseGuard.check();return current(a)!=null;};
   var result=a.kind().equals("SUPPORT_CHAT")?transport.sendRegistrationSupportText(c,Long.parseLong(a.recipient()),
     DialogNotificationService.formatSupportChatText("Диалоги",c,text),guard):transport.sendReceiptText(c,Long.parseLong(a.recipient()),text,guard);
   RuntimeLeaseGuard.check();
   if(result!=null&&result.success()){finish(a,"SENT",null,result.telegramMessageId(),0);outcome="sent";}
   else if(result!=null&&Integer.valueOf(429).equals(result.httpStatus())){finish(a,"RETRY",result.error(),null,Math.max(5,Objects.requireNonNullElse(result.retryAfterSeconds(),5L)));outcome="rate_limited";}
   else if(result!=null&&"scope_denied".equals(result.classification())){finish(a,"CANCELLED",result.error(),null,0);outcome="cancelled";}
   else if(result!=null&&result.httpStatus()!=null&&result.httpStatus()>=400&&result.httpStatus()<500){finish(a,"FAILED",result.error(),null,0);outcome="rejected";}
   else finish(a,"UNKNOWN",result==null?"Результат отправки неизвестен":result.error(),null,0);
  }catch(RuntimeLeaseGuard.Lost lost){throw lost;}
  catch(RuntimeException failure){finish(a,"UNKNOWN","Результат отправки неизвестен; автоматический повтор остановлен",null,0);}
  finally{metrics.record("registration_notice_provider",a.platform(),outcome,Duration.ofNanos(System.nanoTime()-start));}
 }
 private Channel current(Attempt a){
  boolean owned=Boolean.TRUE.equals(sql.queryForObject("""
   SELECT EXISTS(SELECT 1 FROM registration_notice_delivery d JOIN tickets r ON r.ticket_public_id=d.ticket_public_id
    AND r.user_id=d.ticket_user_id AND r.ticket_id=d.ticket_id AND r.channel_id=d.channel_id
    AND r.business_id IS NOT DISTINCT FROM d.business_id AND r.is_general=d.is_general AND r.business_work_revision=d.business_work_revision
   WHERE d.ticket_public_id=:publicId AND d.kind=:kind AND d.claim_key=CAST(:claim AS UUID) AND d.state='SENDING'
    AND d.claimed_at>CURRENT_TIMESTAMP-INTERVAL '2 minutes'
    AND r.business_selection_source IS DISTINCT FROM 'USER_SELECTION'
    AND r.general_selection_source IS DISTINCT FROM 'USER_SELECTION'
    AND 1=(SELECT count(*) FROM tickets collision WHERE collision.ticket_id=r.ticket_id)
    AND (r.business_id IS NULL OR EXISTS(SELECT 1 FROM businesses b WHERE b.id=r.business_id AND b.status='active')))
   """,params(a),Boolean.class));
  if(!owned)return null;
  Channel c=channels.findById(a.channel()).orElse(null);if(c==null||!Boolean.TRUE.equals(c.getActive())||!a.platform().equals(c.getPlatform())
    ||!Objects.equals(a.credential(),c.getCredentialId())||!a.network().equals(network(c))
    ||a.kind().equals("SUPPORT_CHAT")&&!a.recipient().equals(c.getSupportChatId()))return null;
  var credential=BotChannelCredentialResolver.resolve(c,config);if(credential==null||!a.token().equals(digest(credential.token())))return null;
  Channel copy=new Channel();copy.setId(c.getId());copy.setActive(true);copy.setToken(credential.token());copy.setCredentialId(c.getCredentialId());
  copy.setPlatform(c.getPlatform());copy.setSupportChatId(c.getSupportChatId());copy.setChannelName(c.getChannelName());
  copy.setPlatformConfig(c.getPlatformConfig());copy.setDeliverySettings(c.getDeliverySettings());return copy;
 }
 private void finish(Attempt a,String state,String error,Long provider,long delay){
  sql.update("""
   UPDATE registration_notice_delivery SET state=:state,last_error=:error,provider_message_id=:provider,
     available_at=CURRENT_TIMESTAMP+(:delay*INTERVAL '1 second'),updated_at=CURRENT_TIMESTAMP,claim_key=NULL
   WHERE ticket_public_id=:publicId AND kind=:kind AND claim_key=CAST(:claim AS UUID) AND state='SENDING'
   """,params(a).addValue("state",state).addValue("error",error==null?null:MessagingErrorParser.safe(error)).addValue("provider",provider,java.sql.Types.BIGINT).addValue("delay",delay));
 }
 private MapSqlParameterSource params(Attempt a){return new MapSqlParameterSource("publicId",a.publicId()).addValue("kind",a.kind()).addValue("claim",a.claim());}
 static String network(Channel c){return digest(Objects.toString(c.getPlatformConfig(),"")+"\n"+Objects.toString(c.getDeliverySettings(),""));}
 static String digest(String text){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
 private record Attempt(String publicId,String kind,long user,String raw,long channel,String platform,String recipient,String token,String network,Long credential,String payload,String number,String claim){}
}
