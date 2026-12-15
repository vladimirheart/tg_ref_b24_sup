package com.example.panel.service;
import static org.assertj.core.api.Assertions.*;
import com.example.panel.support.PostgresqlJdbcTestSupport;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;

class BackendOpsClaimLossPostgresTest {
 JdbcTemplate jdbc;BackendOpsCommandService commands;BackendOpsCommandExecutionContext context;
 @BeforeEach void setup()throws Exception{
  jdbc=PostgresqlJdbcTestSupport.freshJdbcTemplate("ops_claim_loss");
  for(String name:new String[]{"V40__backend_ops_command.sql","V41__backend_ops_execution_lanes.sql"})
   for(String statement:Files.readString(Path.of("src/main/resources/db/migration/postgresql/"+name)).split(";"))if(!statement.isBlank())jdbc.execute(statement);
  commands=new BackendOpsCommandService(jdbc,new ObjectMapper());context=new BackendOpsCommandExecutionContext(commands);
 }
 @AfterEach void close(){context.shutdownHeartbeatExecutor();}
 BackendOpsCommandService.CommandSnapshot claim(String owner){
  commands.enqueueExclusive(BackendOpsCommandTypes.IIKO_API_REFRESH,"all",Map.of(),"fixture");
  return commands.claimNextForLane(owner,BackendOpsCommandTypes.executionLane(BackendOpsCommandTypes.IIKO_API_REFRESH)).orElseThrow();
 }
 @Test void reclaimedAttemptCannotSendOrCompleteAndSuccessorRunsOnce()throws Exception{
  var old=claim("worker-a");var entered=new CountDownLatch(1);var continueWork=new CountDownLatch(1);var effect=new AtomicBoolean();
  try(var pool=Executors.newSingleThreadExecutor()){
   var running=pool.submit(()->context.run(old,()->{
    entered.countDown();try{assertThat(continueWork.await(10,TimeUnit.SECONDS)).isTrue();}catch(InterruptedException e){Thread.currentThread().interrupt();}
    RuntimeLeaseGuard.check();effect.set(true);return "old";
   }));
   assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
   jdbc.update("UPDATE backend_ops_command SET heartbeat_at=CURRENT_TIMESTAMP-INTERVAL '10 minutes' WHERE command_id=?",old.commandId());
   assertThat(commands.recoverStaleClaims(Duration.ofMinutes(5))).isEqualTo(1);
   var successor=commands.claimNextForLane("worker-b",BackendOpsCommandTypes.executionLane(BackendOpsCommandTypes.IIKO_API_REFRESH)).orElseThrow();
   assertThat(successor.attemptCount()).isEqualTo(old.attemptCount()+1);continueWork.countDown();
   assertThatThrownBy(()->running.get(5,TimeUnit.SECONDS)).hasCauseInstanceOf(RuntimeLeaseGuard.Lost.class);
   assertThat(effect).isFalse();assertThat(commands.markSucceeded(old,Map.of())).isFalse();
   var result=context.run(successor,()->Map.of("once",true));assertThat(commands.markSucceeded(successor,result)).isTrue();
   assertThat(jdbc.queryForObject("SELECT count(*) FROM backend_ops_command WHERE status='succeeded'",Integer.class)).isEqualTo(1);
   assertThat(pool.submit(()->Thread.currentThread().isInterrupted()).get()).isFalse();RuntimeLeaseGuard.check();
  }finally{continueWork.countDown();}
 }
 @Test void shutdownStopsSleepingOwnerBeforeItsNextSideEffect()throws Exception{
  var old=claim("worker-a");var entered=new CountDownLatch(1);var effect=new AtomicBoolean();
  try(var pool=Executors.newSingleThreadExecutor()){
   var running=pool.submit(()->context.run(old,()->{
    entered.countDown();try{Thread.sleep(10000);}catch(InterruptedException e){Thread.currentThread().interrupt();}
    RuntimeLeaseGuard.check();effect.set(true);return "old";
   }));
   assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();context.shutdownHeartbeatExecutor();
   assertThatThrownBy(()->running.get(5,TimeUnit.SECONDS)).hasCauseInstanceOf(RuntimeLeaseGuard.Lost.class);
   assertThat(effect).isFalse();assertThat(pool.submit(()->Thread.currentThread().isInterrupted()).get()).isFalse();
   assertThatThrownBy(()->context.run(old,()->"new")).isInstanceOf(RuntimeLeaseGuard.Lost.class);
  }
 }
}
