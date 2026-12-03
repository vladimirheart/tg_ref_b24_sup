package com.example.panel.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.example.panel.entity.Channel;
import com.example.panel.repository.ChannelRepository;
import com.example.panel.support.PostgresqlJdbcTestSupport;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.*;

class ClientTicketReceiptPostgresTest {
 static JdbcTemplate jdbc;
 static AtomicLong ids=new AtomicLong(9930000);
 ClientTicketReceiptService receipts;
 ChannelRepository channels;
 BotRuntimeTicketReadService tickets;
 DialogReplyTransportService transport;
 TransactionTemplate tx;
 Channel channel;
 long user,channelId;
 String raw,publicId;
 @BeforeAll static void migrate(){
  jdbc=PostgresqlJdbcTestSupport.freshJdbcTemplateDefaultStringType("client_receipt");
  Flyway.configure().dataSource(jdbc.getDataSource()).locations("filesystem:src/main/resources/db/migration/postgresql").load().migrate();
 }
 @BeforeEach void setup(){
  jdbc.execute("TRUNCATE client_ticket_receipt_delivery");
  user=ids.incrementAndGet();raw="receipt / Ю "+user;publicId=UUID.randomUUID().toString().replace("-","");
  channelId=jdbc.queryForObject("INSERT INTO channels(token,channel_name,platform,is_active) VALUES(?,'receipt','telegram',TRUE) RETURNING id",Long.class,"receipt-"+user);
  channels=mock(ChannelRepository.class);tickets=mock(BotRuntimeTicketReadService.class);transport=mock(DialogReplyTransportService.class);
  channel=new Channel();channel.setId(channelId);channel.setPlatform("telegram");channel.setToken("fake");channel.setActive(true);
  when(channels.findById(channelId)).thenReturn(Optional.of(channel));
  when(tickets.resolveRequestNumber(raw)).thenReturn(Optional.of(new BotRuntimeTicketReadService.RequestNumberLookup(raw,"20261202-001")));
  when(transport.sendReceiptText(eq(channel),eq(user),anyString(),any())).thenAnswer(call->{
   assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
   assertThat(((BooleanSupplier)call.getArgument(3)).getAsBoolean()).isTrue();
   assertThat((String)call.getArgument(2)).contains("№20261202-001").doesNotContain(raw);
   return DialogReplyTransportService.DialogReplyTransportResult.success(77L,1L);
  });
  tx=new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
  receipts=fresh();
 }
 ClientTicketReceiptService fresh(){return new ClientTicketReceiptService(jdbc,channels,tickets,transport);}
 void root(){
  jdbc.update("INSERT INTO messages(group_msg_id,user_id,ticket_id,channel_id) VALUES(?,?,?,?)",user,user,raw,channelId);
  jdbc.update("INSERT INTO tickets(user_id,ticket_id,group_msg_id,channel_id,ticket_public_id,status) VALUES(?,?,?,?,?,'pending')",user,raw,user,channelId,publicId);
 }
 void queued(){tx.executeWithoutResult(s->{root();receipts.enqueue(user,raw,channelId,"telegram");});}
 String state(){return jdbc.queryForObject("SELECT state FROM client_ticket_receipt_delivery WHERE ticket_public_id=?",String.class,publicId);}
 void due(){jdbc.update("UPDATE client_ticket_receipt_delivery SET available_at=CURRENT_TIMESTAMP WHERE ticket_public_id=?",publicId);}
 @Test void registrationAndReceiptRollbackTogether(){
  tx.executeWithoutResult(s->{root();receipts.enqueue(user,raw,channelId,"telegram");s.setRollbackOnly();});
  assertThat(jdbc.queryForObject("SELECT count(*) FROM client_ticket_receipt_delivery WHERE ticket_public_id=?",Integer.class,publicId)).isZero();
  verifyNoInteractions(transport);
 }
 @Test void successfulReceiptIsIdempotentAndTerminal(){
  queued();assertThat(receipts.dispatch()).isEqualTo(1);assertThat(state()).isEqualTo("SENT");assertThat(fresh().dispatch()).isZero();
  tx.executeWithoutResult(s->receipts.enqueue(user,raw,channelId,"telegram"));assertThat(receipts.dispatch()).isZero();
  verify(transport,times(1)).sendReceiptText(any(),anyLong(),anyString(),any());
  assertThatThrownBy(()->jdbc.update("UPDATE client_ticket_receipt_delivery SET state='RETRY' WHERE ticket_public_id=?",publicId)).isInstanceOf(RuntimeException.class);
 }
 @Test void proxyFailureSurvivesProcessRestartAndFreezesCanonicalNumber(){
  queued();doReturn(new DialogReplyTransportService.DialogReplyTransportResult("Telegram: HTTP 502 nginx; token=private https://private.test",null))
   .when(transport).sendReceiptText(any(),anyLong(),anyString(),any());
  receipts.dispatch();assertThat(state()).isEqualTo("RETRY");
  String error=jdbc.queryForObject("SELECT last_error FROM client_ticket_receipt_delivery WHERE ticket_public_id=?",String.class,publicId);
  assertThat(error).contains("502","nginx").doesNotContain("private");
  when(tickets.resolveRequestNumber(raw)).thenReturn(Optional.of(new BotRuntimeTicketReadService.RequestNumberLookup(raw,"changed")));
  doAnswer(call->{assertThat((String)call.getArgument(2)).contains("20261202-001");return DialogReplyTransportService.DialogReplyTransportResult.success(88L,1L);})
   .when(transport).sendReceiptText(any(),anyLong(),anyString(),any());
  due();fresh().dispatch();assertThat(state()).isEqualTo("SENT");
  verify(tickets,times(1)).resolveRequestNumber(raw);
 }
 @Test void missingNumberCannotProduceTechnicalIdAndRemainsPending(){
  queued();when(tickets.resolveRequestNumber(raw)).thenReturn(Optional.empty());receipts.dispatch();assertThat(state()).isEqualTo("RETRY");verifyNoInteractions(transport);
 }
 @Test void providerRetryAfterIsRespectedBeyondTheLocalBackoff(){
  queued();doReturn(new DialogReplyTransportService.DialogReplyTransportResult("rate limited",null,"rate_limited","warning","transient",429,"429",null,null,null,1800L))
   .when(transport).sendReceiptText(any(),anyLong(),anyString(),any());
  receipts.dispatch();assertThat(state()).isEqualTo("RETRY");
  assertThat(jdbc.queryForObject("SELECT EXTRACT(EPOCH FROM available_at-CURRENT_TIMESTAMP) FROM client_ticket_receipt_delivery WHERE ticket_public_id=?",Double.class,publicId)).isGreaterThan(1790.0);
 }
 @Test void staleInFlightLeaseIsRecoveredAfterCrash(){
  queued();jdbc.update("UPDATE client_ticket_receipt_delivery SET state='SENDING',claim_key=?,claimed_at=CURRENT_TIMESTAMP-INTERVAL '3 minutes' WHERE ticket_public_id=?",UUID.randomUUID().toString(),publicId);
  fresh().dispatch();assertThat(state()).isEqualTo("SENT");
 }
 @Test void changedCanonicalOwnerCannotRedirectAReceipt(){
  queued();jdbc.update("UPDATE tickets SET channel_id=NULL WHERE ticket_public_id=?",publicId);receipts.dispatch();assertThat(state()).isEqualTo("RETRY");verifyNoInteractions(transport);
  assertThatThrownBy(()->jdbc.update("UPDATE client_ticket_receipt_delivery SET ticket_user_id=ticket_user_id+1 WHERE ticket_public_id=?",publicId)).isInstanceOf(RuntimeException.class);
 }
 @Test void enqueueNeedsOwningRegistrationTransaction(){
  assertThatThrownBy(()->receipts.enqueue(user,raw,channelId,"telegram")).isInstanceOf(IllegalStateException.class);verifyNoInteractions(transport);
 }
 @Test void concurrentWorkersCannotSendOneActiveLeaseTwice()throws Exception{
  queued();var entered=new CountDownLatch(1);var finish=new CountDownLatch(1);
  doAnswer(call->{entered.countDown();assertThat(finish.await(10,TimeUnit.SECONDS)).isTrue();return DialogReplyTransportService.DialogReplyTransportResult.success(77L,1L);})
   .when(transport).sendReceiptText(any(),anyLong(),anyString(),any());
  var pool=Executors.newSingleThreadExecutor();
  try{var running=pool.submit(()->receipts.dispatch());assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();assertThat(fresh().dispatch()).isZero();finish.countDown();running.get(15,TimeUnit.SECONDS);}
  finally{finish.countDown();pool.shutdownNow();}
  verify(transport,times(1)).sendReceiptText(any(),anyLong(),anyString(),any());assertThat(state()).isEqualTo("SENT");
 }
}
