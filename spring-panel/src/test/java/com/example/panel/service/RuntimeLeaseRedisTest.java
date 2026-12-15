package com.example.panel.service;

import static org.assertj.core.api.Assertions.*;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import com.example.panel.config.RuntimeCoordinationProperties;

class RuntimeLeaseRedisTest {
    static GenericContainer<?> redis;
    static LettuceConnectionFactory connections;
    static StringRedisTemplate template;
    RuntimeCoordinationService first,second;
    String namespace;
    @BeforeAll static void start(){
        redis=new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);redis.start();
        connections=new LettuceConnectionFactory(redis.getHost(),redis.getMappedPort(6379));connections.afterPropertiesSet();connections.start();
        template=new StringRedisTemplate(connections);template.afterPropertiesSet();
    }
    @AfterAll static void stop(){connections.destroy();redis.stop();}
    @BeforeEach void setup(){
        namespace="lease-test-"+UUID.randomUUID();template.opsForValue().get(namespace+":warm");var props=new RuntimeCoordinationProperties();props.setLeaseNamespace(namespace);
        first=new RuntimeCoordinationService(props,template);second=new RuntimeCoordinationService(props,template);
    }
    @AfterEach void close(){first.stopLeaseRenewals();second.stopLeaseRenewals();}
    @Test void longJobRenewsBeyondOriginalTtlAndNextReplicaRunsAfterRelease()throws Exception{
        var entered=new CountDownLatch(1);var finish=new CountDownLatch(1);var called=new AtomicInteger();
        var pool=Executors.newSingleThreadExecutor();try{
            var running=pool.submit(()->first.runWithLease("work",Duration.ofMillis(600),()->{
                entered.countDown();while(finish.getCount()>0){RuntimeLeaseGuard.check();try{Thread.sleep(10);}catch(InterruptedException e){Thread.currentThread().interrupt();RuntimeLeaseGuard.check();throw new IllegalStateException(e);}}
            }));
            assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();Thread.sleep(1800);
            second.runWithLease("work",Duration.ofMillis(600),called::incrementAndGet);assertThat(called).hasValue(0);
            finish.countDown();running.get(5,TimeUnit.SECONDS);second.runWithLease("work",Duration.ofMillis(600),called::incrementAndGet);assertThat(called).hasValue(1);
        }finally{finish.countDown();pool.shutdownNow();pool.awaitTermination(5,TimeUnit.SECONDS);}
    }
    @Test void lostOwnershipInterruptsOldJobCannotDeleteSuccessorAndDoesNotPoisonNextJob()throws Exception{
        var entered=new CountDownLatch(1);var sideEffect=new AtomicBoolean();
        try(var pool=Executors.newSingleThreadExecutor()){
            var running=pool.submit(()->first.runWithLease("work",Duration.ofSeconds(3),()->{
                entered.countDown();try{Thread.sleep(5000);}catch(InterruptedException expected){Thread.currentThread().interrupt();}
                RuntimeLeaseGuard.check();sideEffect.set(true);
            }));
            assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
            long lostAt=System.nanoTime();
            template.opsForValue().set(namespace+":lease:work","successor",Duration.ofSeconds(10));
            assertThatThrownBy(()->running.get(5,TimeUnit.SECONDS)).hasCauseInstanceOf(RuntimeLeaseGuard.Lost.class);
            assertThat(Duration.ofNanos(System.nanoTime()-lostAt)).isLessThan(Duration.ofMillis(2500));
            assertThat(sideEffect).isFalse();assertThat(template.opsForValue().get(namespace+":lease:work")).isEqualTo("successor");
            assertThat(pool.submit(()->Thread.currentThread().isInterrupted()).get()).isFalse();
        }
    }
    @Test void exceptionReleasesLeaseAndNestedJobsRetainOuterGuard(){
        assertThatThrownBy(()->first.runWithLease("work",Duration.ofSeconds(3),()->{throw new IllegalArgumentException("expected");})).isInstanceOf(IllegalArgumentException.class);
        var called=new AtomicInteger();second.runWithLease("work",Duration.ofSeconds(3),()->second.runWithLease("inner",Duration.ofSeconds(3),called::incrementAndGet));assertThat(called).hasValue(1);
        RuntimeLeaseGuard.check();
    }
    @Test void freshCheckpointDeniesHandoffBeforeNextRenewalTick(){
        var effect=new AtomicBoolean();
        assertThatThrownBy(()->first.runWithLease("handoff",Duration.ofSeconds(30),()->{
            template.opsForValue().set(namespace+":lease:handoff","successor",Duration.ofMinutes(1));
            RuntimeLeaseGuard.check();effect.set(true);
        })).isInstanceOf(RuntimeLeaseGuard.Lost.class);
        assertThat(effect).isFalse();
        assertThat(template.opsForValue().get(namespace+":lease:handoff")).isEqualTo("successor");
        assertThat(Thread.currentThread().isInterrupted()).isFalse();
    }
    @Test void shutdownCancelsActiveOwnerAndRejectsNewWork()throws Exception{
        var entered=new CountDownLatch(1);var effect=new AtomicBoolean();
        try(var pool=Executors.newSingleThreadExecutor()){
            var running=pool.submit(()->first.runWithLease("shutdown",Duration.ofSeconds(30),()->{
                entered.countDown();try{Thread.sleep(10000);}catch(InterruptedException stopped){Thread.currentThread().interrupt();}
                RuntimeLeaseGuard.check();effect.set(true);
            }));
            assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();first.stopLeaseRenewals();
            assertThatThrownBy(()->running.get(5,TimeUnit.SECONDS)).hasCauseInstanceOf(RuntimeLeaseGuard.Lost.class);
            assertThat(effect).isFalse();assertThat(template.hasKey(namespace+":lease:shutdown")).isFalse();
            assertThat(pool.submit(()->Thread.currentThread().isInterrupted()).get()).isFalse();
        }
        assertThatThrownBy(()->first.runWithLease("new",Duration.ofSeconds(30),()->effect.set(true))).isInstanceOf(RuntimeLeaseGuard.Lost.class);
        assertThat(effect).isFalse();
    }

}
