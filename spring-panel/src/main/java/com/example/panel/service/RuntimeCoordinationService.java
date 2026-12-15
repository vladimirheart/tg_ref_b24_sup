package com.example.panel.service;

import com.example.panel.config.RuntimeCoordinationProperties;
import java.time.Instant;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class RuntimeCoordinationService {

    private static final Logger log = LoggerFactory.getLogger(RuntimeCoordinationService.class);
    private static final DefaultRedisScript<Long> RELEASE_LEASE_SCRIPT = new DefaultRedisScript<>(
            """
            if redis.call('get', KEYS[1]) == ARGV[1] then
                return redis.call('del', KEYS[1])
            end
            return 0
            """,
            Long.class
    );

    private static final DefaultRedisScript<Long> RENEW_LEASE_SCRIPT = new DefaultRedisScript<>(
        "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('pexpire', KEYS[1], ARGV[2]) end return 0", Long.class);
    private final java.util.concurrent.ScheduledExecutorService leaseRenewals = java.util.concurrent.Executors.newScheduledThreadPool(2,
        Thread.ofPlatform().daemon().name("runtime-lease-renewal-",0).factory());
    private final ConcurrentHashMap<String,java.util.concurrent.locks.ReentrantLock> localLeases=new ConcurrentHashMap<>();
    private final AtomicBoolean stopping=new AtomicBoolean();
    private final ConcurrentHashMap<String,Runnable> activeCancellations=new ConcurrentHashMap<>();
    @jakarta.annotation.PreDestroy
    public void stopLeaseRenewals(){
        stopping.set(true);
        activeCancellations.values().forEach(Runnable::run);
        leaseRenewals.shutdownNow();
    }

    private final RuntimeCoordinationProperties properties;
    private final StringRedisTemplate stringRedisTemplate;
    private final ConcurrentHashMap<String, AtomicLong> localCounters = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Instant> localCooldowns = new ConcurrentHashMap<>();

    public RuntimeCoordinationService(RuntimeCoordinationProperties properties,
                                      StringRedisTemplate stringRedisTemplate) {
        this.properties = properties;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public void verifyReadyForPostgresql() {
        if (!properties.isRequiredForPostgresql()) {
            return;
        }
        verifyAvailable();
    }

    public void verifyAvailable() {
        if (!properties.isRedisMode()) {
            throw new IllegalStateException("Redis coordination requires app.coordination.mode=redis.");
        }
        try {
            String result = stringRedisTemplate.execute((RedisCallback<String>) connection -> connection.ping());
            if (!StringUtils.hasText(result)) {
                throw new IllegalStateException("Redis ping returned empty response.");
            }
        } catch (DataAccessException ex) {
            throw new IllegalStateException("Redis coordination backend is unavailable.", ex);
        }
    }

    public long nextCounterValue(String counterName) {
        String counterKey = buildCounterKey(counterName);
        if (!properties.isRedisMode()) {
            return nextLocalCounterValue(counterKey);
        }
        try {
            Long value = stringRedisTemplate.opsForValue().increment(counterKey);
            if (value == null) {
                return nextLocalCounterValue(counterKey);
            }
            return Math.max(0L, value - 1L);
        } catch (RuntimeException ex) {
            log.warn("Falling back to local counter {} because Redis coordination is unavailable: {}",
                counterName, ex.getMessage());
            return nextLocalCounterValue(counterKey);
        }
    }

    public boolean tryAcquireCooldown(String cooldownName, Duration ttl) {
        String cooldownKey = buildCooldownKey(cooldownName);
        Duration safeTtl = ttl == null || ttl.isNegative() || ttl.isZero() ? Duration.ofSeconds(30) : ttl;
        if (!properties.isRedisMode()) {
            return tryAcquireLocalCooldown(cooldownKey, safeTtl);
        }
        try {
            Boolean acquired = stringRedisTemplate.opsForValue()
                .setIfAbsent(cooldownKey, Long.toString(System.currentTimeMillis()), safeTtl);
            return Boolean.TRUE.equals(acquired);
        } catch (RuntimeException ex) {
            log.warn("Falling back to local cooldown {} because Redis coordination is unavailable: {}",
                cooldownName, ex.getMessage());
            return tryAcquireLocalCooldown(cooldownKey, safeTtl);
        }
    }

    public boolean isCooldownActive(String cooldownName) {
        String cooldownKey = buildCooldownKey(cooldownName);
        if (!properties.isRedisMode()) {
            return isLocalCooldownActive(cooldownKey, Instant.now());
        }
        try {
            return Boolean.TRUE.equals(stringRedisTemplate.hasKey(cooldownKey));
        } catch (RuntimeException ex) {
            log.warn("Falling back to local cooldown lookup {} because Redis coordination is unavailable: {}",
                cooldownName, ex.getMessage());
            return isLocalCooldownActive(cooldownKey, Instant.now());
        }
    }

    public void refreshCooldown(String cooldownName, Duration ttl) {
        String cooldownKey = buildCooldownKey(cooldownName);
        Duration safeTtl = ttl == null || ttl.isNegative() || ttl.isZero() ? Duration.ofSeconds(30) : ttl;
        if (!properties.isRedisMode()) {
            localCooldowns.put(cooldownKey, Instant.now().plus(safeTtl));
            return;
        }
        try {
            stringRedisTemplate.opsForValue().set(cooldownKey, Long.toString(System.currentTimeMillis()), safeTtl);
        } catch (RuntimeException ex) {
            log.warn("Falling back to local cooldown refresh {} because Redis coordination is unavailable: {}",
                cooldownName, ex.getMessage());
            localCooldowns.put(cooldownKey, Instant.now().plus(safeTtl));
        }
    }

    public long cooldownRemainingSeconds(String cooldownName) {
        String cooldownKey = buildCooldownKey(cooldownName);
        if (!properties.isRedisMode()) {
            return localCooldownRemainingSeconds(cooldownKey, Instant.now());
        }
        try {
            Long ttlSeconds = stringRedisTemplate.getExpire(cooldownKey, TimeUnit.SECONDS);
            return ttlSeconds == null || ttlSeconds <= 0L ? 0L : ttlSeconds;
        } catch (RuntimeException ex) {
            log.warn("Falling back to local cooldown TTL {} because Redis coordination is unavailable: {}",
                cooldownName, ex.getMessage());
            return localCooldownRemainingSeconds(cooldownKey, Instant.now());
        }
    }

    public void clearCooldown(String cooldownName) {
        String cooldownKey = buildCooldownKey(cooldownName);
        if (!properties.isRedisMode()) {
            localCooldowns.remove(cooldownKey);
            return;
        }
        try {
            stringRedisTemplate.delete(cooldownKey);
        } catch (RuntimeException ex) {
            log.warn("Falling back to local cooldown clear {} because Redis coordination is unavailable: {}",
                cooldownName, ex.getMessage());
            localCooldowns.remove(cooldownKey);
        }
    }

    public void runWithLease(String leaseName, Duration ttl, Runnable action) {
        if(action==null)return;
        if(stopping.get())throw new RuntimeLeaseGuard.Lost();
        RuntimeLeaseGuard.check();
        String key=buildLeaseKey(leaseName);
        if(!properties.isRedisMode()) {
            var lock=localLeases.computeIfAbsent(key,unused->new java.util.concurrent.locks.ReentrantLock());
            if(!lock.tryLock())return;
            try{action.run();}finally{lock.unlock();}
            return;
        }
        Duration lifetime=ttl==null||ttl.isNegative()||ttl.isZero()?Duration.ofSeconds(30):ttl;
        long millis=Math.max(3,lifetime.toMillis());
        String token=UUID.randomUUID().toString();
        long started=System.nanoTime();
        try {
            if(!Boolean.TRUE.equals(stringRedisTemplate.opsForValue().setIfAbsent(key,token,Duration.ofMillis(millis))))return;
        } catch(RuntimeException unavailable) {
            log.warn("Skipping leased action {} because Redis coordination is unavailable",leaseName);return;
        }
        Thread owner=Thread.currentThread();
        boolean wasInterrupted=owner.isInterrupted();
        Object lifecycle=new Object();
        AtomicBoolean finished=new AtomicBoolean();
        AtomicBoolean lost=new AtomicBoolean();
        AtomicBoolean interruptedByKeeper=new AtomicBoolean();
        AtomicLong safeUntil=new AtomicLong(started+TimeUnit.MILLISECONDS.toNanos(millis));
        Runnable cancel=()->{synchronized(lifecycle){if(!finished.get()&&lost.compareAndSet(false,true)){interruptedByKeeper.set(true);owner.interrupt();}}};
        Runnable check=()->{
            if(lost.get()||System.nanoTime()-safeUntil.get()>=0){cancel.run();throw new RuntimeLeaseGuard.Lost();}
            try {
                // Fresh proof at each checkpoint: a replacement token must stop I/O before the next renewal tick.
                if(!token.equals(stringRedisTemplate.opsForValue().get(key))||System.nanoTime()-safeUntil.get()>=0){
                    cancel.run();throw new RuntimeLeaseGuard.Lost();
                }
            }catch(RuntimeLeaseGuard.Lost stopped){throw stopped;}
            catch(RuntimeException unavailable){cancel.run();throw new RuntimeLeaseGuard.Lost();}
        };
        long every=Math.max(1,millis/3);
        activeCancellations.put(token,cancel);
        java.util.concurrent.ScheduledFuture<?> renewal=null;
        try {
        if(stopping.get()){cancel.run();throw new RuntimeLeaseGuard.Lost();}
        renewal=leaseRenewals.scheduleWithFixedDelay(()->{
            if(lost.get())return;
            long began=System.nanoTime();
            if(began-safeUntil.get()>=0){cancel.run();return;}
            try {
                Long renewed=stringRedisTemplate.execute(RENEW_LEASE_SCRIPT,java.util.List.of(key),token,Long.toString(millis));
                if(!Long.valueOf(1).equals(renewed)||System.nanoTime()-safeUntil.get()>=0){cancel.run();return;}
                safeUntil.set(began+TimeUnit.MILLISECONDS.toNanos(millis));
            }catch(RuntimeException unavailable){cancel.run();}
        },every,every,TimeUnit.MILLISECONDS);
        try(var scope=RuntimeLeaseGuard.enter(check)) {
            RuntimeLeaseGuard.check();action.run();RuntimeLeaseGuard.check();
        }
        } catch(java.util.concurrent.RejectedExecutionException stopped) {
            cancel.run();throw new RuntimeLeaseGuard.Lost();
        } finally {
            synchronized(lifecycle){finished.set(true);}
            activeCancellations.remove(token);
            if(renewal!=null)renewal.cancel(false);
            // Redis cleanup must run without the cancellation interrupt introduced by this keeper.
            if(interruptedByKeeper.get()&&!wasInterrupted)Thread.interrupted();
            try {stringRedisTemplate.execute(RELEASE_LEASE_SCRIPT,java.util.List.of(key),token);}
            catch(RuntimeException unavailable){log.debug("Unable to release background lease {}",leaseName);}
            // Do not leak our cancellation interrupt into the next scheduled job.
            if(interruptedByKeeper.get()&&!wasInterrupted)Thread.interrupted();
        }
    }

    private long nextLocalCounterValue(String counterKey) {
        return localCounters.computeIfAbsent(counterKey, key -> new AtomicLong(0L)).getAndIncrement();
    }

    private boolean tryAcquireLocalCooldown(String cooldownKey, Duration ttl) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(ttl);
        AtomicBoolean acquired = new AtomicBoolean(false);
        localCooldowns.compute(cooldownKey, (key, existing) -> {
            if (existing == null || !existing.isAfter(now)) {
                acquired.set(true);
                return expiresAt;
            }
            return existing;
        });
        return acquired.get();
    }

    private boolean isLocalCooldownActive(String cooldownKey, Instant now) {
        Instant expiresAt = localCooldowns.get(cooldownKey);
        if (expiresAt == null) {
            return false;
        }
        if (!expiresAt.isAfter(now)) {
            localCooldowns.remove(cooldownKey, expiresAt);
            return false;
        }
        return true;
    }

    private long localCooldownRemainingSeconds(String cooldownKey, Instant now) {
        Instant expiresAt = localCooldowns.get(cooldownKey);
        if (expiresAt == null) {
            return 0L;
        }
        if (!expiresAt.isAfter(now)) {
            localCooldowns.remove(cooldownKey, expiresAt);
            return 0L;
        }
        return Math.max(1L, Duration.between(now, expiresAt).getSeconds());
    }

    private String buildLeaseKey(String leaseName) {
        String namespace = StringUtils.hasText(properties.getLeaseNamespace())
                ? properties.getLeaseNamespace().trim()
                : "iguana";
        String suffix = StringUtils.hasText(leaseName) ? leaseName.trim() : "unnamed";
        return namespace + ":lease:" + suffix;
    }

    private String buildCounterKey(String counterName) {
        String namespace = StringUtils.hasText(properties.getLeaseNamespace())
            ? properties.getLeaseNamespace().trim()
            : "iguana";
        String suffix = StringUtils.hasText(counterName) ? counterName.trim() : "unnamed";
        return namespace + ":counter:" + suffix;
    }

    private String buildCooldownKey(String cooldownName) {
        String namespace = StringUtils.hasText(properties.getLeaseNamespace())
            ? properties.getLeaseNamespace().trim()
            : "iguana";
        String suffix = StringUtils.hasText(cooldownName) ? cooldownName.trim() : "unnamed";
        return namespace + ":cooldown:" + suffix;
    }
}
