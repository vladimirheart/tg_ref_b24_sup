package com.example.panel.service;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.example.panel.entity.Channel;
import com.example.panel.repository.ChannelRepository;
import com.example.panel.service.integration.*;
import com.example.panel.support.PostgresqlJdbcTestSupport;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.*;
class RegistrationNoticePostgresTest {
 static JdbcTemplate db;static AtomicLong ids=new AtomicLong(9980000);
 long user,channelId;Long businessId;String raw,publicId;Channel channel;ChannelRepository channels;SharedConfigService config;
 BotRuntimeTicketReadService tickets;DialogReplyTransportService transport;RegistrationNoticeService service;TransactionTemplate tx;
 @BeforeAll static void migrate(){db=PostgresqlJdbcTestSupport.freshJdbcTemplateDefaultStringType("registration_notice");Flyway.configure().dataSource(db.getDataSource()).locations("classpath:db/migration/postgresql").load().migrate();}
 @BeforeEach void setup(){
  businessId=null;db.execute("TRUNCATE registration_notice_delivery");user=ids.incrementAndGet();raw="notice / Ю "+user;publicId=UUID.randomUUID().toString().replace("-","");
  channelId=db.queryForObject("INSERT INTO channels(token,channel_name,platform,is_active) VALUES(?,'notice','telegram',TRUE) RETURNING id",Long.class,"fake-"+user);
  channel=new Channel();channel.setId(channelId);channel.setPlatform("telegram");channel.setToken("fake-"+user);channel.setActive(true);channel.setSupportChatId("-100123");channel.setChannelName("test");
  channels=mock(ChannelRepository.class);config=mock(SharedConfigService.class);tickets=mock(BotRuntimeTicketReadService.class);transport=mock(DialogReplyTransportService.class);
  when(channels.findById(channelId)).thenReturn(Optional.of(channel));
  when(tickets.resolveRequestNumber(raw)).thenReturn(Optional.of(new BotRuntimeTicketReadService.RequestNumberLookup(raw,"20261211-001")));
  when(transport.sendRegistrationSupportText(any(),anyLong(),anyString(),any())).thenAnswer(call->{
   assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();assertThat(((BooleanSupplier)call.getArgument(3)).getAsBoolean()).isTrue();
   assertThat((String)call.getArgument(2)).contains("№20261211-001","body").doesNotContain(raw,"номер ожидается");
   return DialogReplyTransportService.DialogReplyTransportResult.success(71L,2L);
  });
  service=fresh();tx=new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
 }
 RegistrationNoticeService fresh(){return new RegistrationNoticeService(db,channels,config,tickets,transport,new RuntimeStageMetrics(new SimpleMeterRegistry()));}
 ConversationTicketCreatedEvent event(String prompt){return event(prompt,null);}
 ConversationTicketCreatedEvent event(String prompt,String selectionSource){
  return new ConversationTicketCreatedEvent(UUID.randomUUID().toString(),"ticket.created.initial_contact",channel.getPlatform(),channelId,raw,user,"guest","guest","Guest",
   null,null,null,null,"problem",OffsetDateTime.now(),List.of(),List.of(),businessId,null,selectionSource,null,null,null,"PARENT_V2",
   new RegistrationNotice("Новая заявка (номер ожидается)\nbody",prompt,channel.getSupportChatId(),RegistrationNoticeService.digest(channel.getToken()),OffsetDateTime.now(),prompt==null?null:user+100));
 }
 void root(){db.update("INSERT INTO messages(group_msg_id,user_id,ticket_id,channel_id) VALUES(?,?,?,?)",user,user,raw,channelId);db.update("INSERT INTO tickets(user_id,ticket_id,group_msg_id,channel_id,ticket_public_id,status,business_id) VALUES(?,?,?,?,?,'pending',?)",user,raw,user,channelId,publicId,businessId);}
 void queued(){tx.executeWithoutResult(s->{root();service.enqueue(event(null));});}
 String state(){return db.queryForObject("SELECT state FROM registration_notice_delivery WHERE ticket_public_id=? AND kind='SUPPORT_CHAT'",String.class,publicId);}
 @Test void registrationRollbackAlsoRemovesNotice(){tx.executeWithoutResult(s->{root();service.enqueue(event(null));s.setRollbackOnly();});assertThat(db.queryForObject("SELECT count(*) FROM registration_notice_delivery",Integer.class)).isZero();verifyNoInteractions(transport);}
 @Test void selectedFlowCannotEnableTheLegacySupportRelay(){
  assertThatThrownBy(()->tx.executeWithoutResult(s->{root();service.enqueue(event(null,"USER_SELECTION"));})).isInstanceOf(IllegalArgumentException.class);
  assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE ticket_public_id=?",Integer.class,publicId)).isZero();
  assertThat(db.queryForObject("SELECT count(*) FROM registration_notice_delivery",Integer.class)).isZero();verifyNoInteractions(transport);
 }
 @Test void canonicalSelectionCannotBeHiddenByStrippingEventProvenance(){
  businessId=db.queryForObject("SELECT id FROM businesses WHERE code='sushi'",Long.class);
  assertThatThrownBy(()->tx.executeWithoutResult(s->{
   db.update("INSERT INTO tickets(user_id,ticket_id,channel_id,ticket_public_id,business_id,business_selection_source,question_template_id,question_template_sha256,questionnaire_catalog_sha256) VALUES(?,?,?,?,?,'USER_SELECTION','fixture',?,?)",user,raw,channelId,publicId,businessId,"a".repeat(64),"b".repeat(64));
   service.enqueue(event(null));
  })).isInstanceOf(IllegalStateException.class);
  assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE ticket_public_id=?",Integer.class,publicId)).isZero();
  assertThat(db.queryForObject("SELECT count(*) FROM registration_notice_delivery",Integer.class)).isZero();verifyNoInteractions(transport);
 }
 @Test void successIsTerminalAndRepeatedEnqueueCannotDuplicate(){queued();assertThat(service.dispatch()).isEqualTo(1);assertThat(state()).isEqualTo("SENT");tx.executeWithoutResult(s->service.enqueue(event(null)));assertThat(fresh().dispatch()).isZero();verify(transport,times(1)).sendRegistrationSupportText(any(),anyLong(),anyString(),any());}
 @Test void proxyUnknownIsNotAutomaticallyReplayed(){queued();doReturn(new DialogReplyTransportService.DialogReplyTransportResult("HTTP 502 proxy",null)).when(transport).sendRegistrationSupportText(any(),anyLong(),anyString(),any());service.dispatch();assertThat(state()).isEqualTo("UNKNOWN");assertThat(fresh().dispatch()).isZero();}
 @Test void expiredInFlightClaimBecomesUnknownInsteadOfDuplicate(){queued();db.update("UPDATE registration_notice_delivery SET state='SENDING',claim_key=CAST(? AS UUID),claimed_at=CURRENT_TIMESTAMP-INTERVAL '3 minutes'",UUID.randomUUID().toString());assertThat(service.dispatch()).isZero();assertThat(state()).isEqualTo("UNKNOWN");verifyNoInteractions(transport);}
 @Test void canonicalNumberIsRequiredAndNeverUsesRawId(){queued();when(tickets.resolveRequestNumber(raw)).thenReturn(Optional.empty());service.dispatch();assertThat(state()).isEqualTo("RETRY");verifyNoInteractions(transport);}
 @Test void recipientOrCredentialRotationCannotRedirectFrozenIntent(){queued();channel.setSupportChatId("-100999");service.dispatch();assertThat(state()).isEqualTo("CANCELLED");verifyNoInteractions(transport);}
 @Test void changedCredentialCannotSend(){queued();channel.setToken("rotated");service.dispatch();assertThat(state()).isEqualTo("CANCELLED");verifyNoInteractions(transport);}
 @Test void fullOwnerAndRevisionAreRevalidated(){businessId=db.queryForObject("INSERT INTO businesses(code,display_name,status) VALUES(?,?,'active') RETURNING id",Long.class,"b"+user,"Fixture");queued();db.update("UPDATE tickets SET status='waiting_client' WHERE ticket_public_id=?",publicId);service.dispatch();assertThat(state()).isEqualTo("CANCELLED");verifyNoInteractions(transport);}
 @Test void concurrentWorkersCannotSendOneActiveClaimTwice()throws Exception{
  queued();var entered=new CountDownLatch(1);var finish=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
  doAnswer(call->{entered.countDown();assertThat(finish.await(10,TimeUnit.SECONDS)).isTrue();return DialogReplyTransportService.DialogReplyTransportResult.success(1L,1L);}).when(transport).sendRegistrationSupportText(any(),anyLong(),anyString(),any());
  try{var running=pool.submit(service::dispatch);assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();assertThat(fresh().dispatch()).isZero();finish.countDown();running.get(5,TimeUnit.SECONDS);assertThat(state()).isEqualTo("SENT");}finally{finish.countDown();pool.shutdownNow();}
 }
 @Test void unknownAndFrozenFieldsCannotBeRewritten(){queued();assertThatThrownBy(()->db.update("UPDATE registration_notice_delivery SET recipient='elsewhere' WHERE ticket_public_id=?",publicId)).isInstanceOf(RuntimeException.class);db.update("UPDATE registration_notice_delivery SET state='UNKNOWN' WHERE ticket_public_id=?",publicId);assertThatThrownBy(()->db.update("UPDATE registration_notice_delivery SET state='RETRY' WHERE ticket_public_id=?",publicId)).isInstanceOf(RuntimeException.class);}
 @Test void generalOwnerKeepsItsSeparateIdentity(){tx.executeWithoutResult(s->{root();db.update("UPDATE tickets SET is_general=TRUE,general_selection_source='GENERAL_CHANNEL' WHERE ticket_public_id=?",publicId);service.enqueue(event(null));});service.dispatch();assertThat(state()).isEqualTo("SENT");}
 @Test void legacyVkPromptRetainsOriginalPeerWithoutChangingTicketOwner(){
  channel.setPlatform("vk");channel.setSupportChatId("2000000123");db.update("UPDATE channels SET platform='vk',support_chat_id=? WHERE id=?",channel.getSupportChatId(),channelId);
  when(transport.sendReceiptText(any(),anyLong(),anyString(),any())).thenAnswer(call->{
   assertThat((Long)call.getArgument(1)).isEqualTo(user+100);assertThat((String)call.getArgument(2)).isEqualTo("Оцените 20261211-001");
   assertThat(((BooleanSupplier)call.getArgument(3)).getAsBoolean()).isTrue();return DialogReplyTransportService.DialogReplyTransportResult.success(2L,1L);
  });
  tx.executeWithoutResult(status->{root();service.enqueue(event("Оцените {ticket_id}"));});service.dispatch();service.dispatch();
  assertThat(db.queryForObject("SELECT count(*) FROM registration_notice_delivery WHERE ticket_user_id=? AND state='SENT'",Integer.class,user)).isEqualTo(2);
  verify(transport).sendReceiptText(any(),eq(user+100),eq("Оцените 20261211-001"),any());
 }
 @Test void newProducerIsDisabledUntilEveryWorkerIsUpgraded(){
  assertThat(service.available()).isFalse();
  org.springframework.test.util.ReflectionTestUtils.setField(service,"protocolEnabled",true);
  assertThat(service.available()).isTrue();
  org.springframework.test.util.ReflectionTestUtils.setField(service,"protocolEnabled",false);
  queued();service.dispatch();assertThat(state()).isEqualTo("SENT");
 }

}
