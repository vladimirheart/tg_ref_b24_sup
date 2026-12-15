package com.example.panel.service;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

@Component
public class BackendOpsCommandExecutionContext {

    private static final long HEARTBEAT_INTERVAL_SECONDS = 15L;

    private final BackendOpsCommandService commandService;
    private final ThreadLocal<BackendOpsCommandService.CommandSnapshot>
        currentClaim = new ThreadLocal<>();
    private final ScheduledExecutorService heartbeatExecutor =
        Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(
                runnable,
                "backend-ops-heartbeat"
            );
            thread.setDaemon(true);
            return thread;
        });

    public BackendOpsCommandExecutionContext(
        BackendOpsCommandService commandService
    ) {
        this.commandService = commandService;
    }

    private final java.util.concurrent.ConcurrentHashMap<String,Runnable> cancellations=new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicBoolean stopping=new java.util.concurrent.atomic.AtomicBoolean();

    public <T> T run(BackendOpsCommandService.CommandSnapshot command, Supplier<T> action) {
        if(command==null)return action.get();
        if(stopping.get())throw new RuntimeLeaseGuard.Lost();
        Thread owner=Thread.currentThread();boolean wasInterrupted=owner.isInterrupted();
        Object lifecycle=new Object();
        var lost=new java.util.concurrent.atomic.AtomicBoolean();
        var finished=new java.util.concurrent.atomic.AtomicBoolean();
        var introducedInterrupt=new java.util.concurrent.atomic.AtomicBoolean();
        Runnable cancel=()->{synchronized(lifecycle){if(!finished.get()&&lost.compareAndSet(false,true)){introducedInterrupt.set(true);owner.interrupt();}}};
        Runnable check=()->{
            if(lost.get()||stopping.get()){cancel.run();throw new RuntimeLeaseGuard.Lost();}
            try {
                // The same SQL claim tuple fences both heartbeat and every external handoff.
                if(!commandService.heartbeat(command)){cancel.run();throw new RuntimeLeaseGuard.Lost();}
            }catch(RuntimeLeaseGuard.Lost stopped){throw stopped;}
            catch(RuntimeException unavailable){cancel.run();throw new RuntimeLeaseGuard.Lost();}
        };
        String key=java.util.UUID.randomUUID().toString();
        cancellations.put(key,cancel);
        var previous=currentClaim.get();currentClaim.set(command);
        ScheduledFuture<?> heartbeatFuture=null;
        try(var scope=RuntimeLeaseGuard.enter(check)) {
            RuntimeLeaseGuard.check();
            heartbeatFuture=heartbeatExecutor.scheduleAtFixedRate(()->{
                try{check.run();}catch(RuntimeLeaseGuard.Lost stopped){ /* owner was interrupted by cancel */ }
            },HEARTBEAT_INTERVAL_SECONDS,HEARTBEAT_INTERVAL_SECONDS,TimeUnit.SECONDS);
            T result=action.get();RuntimeLeaseGuard.check();return result;
        }catch(java.util.concurrent.RejectedExecutionException stopped){cancel.run();throw new RuntimeLeaseGuard.Lost();}
        finally {
            synchronized(lifecycle){finished.set(true);}
            cancellations.remove(key);
            if(heartbeatFuture!=null)heartbeatFuture.cancel(false);
            if(previous==null)currentClaim.remove();else currentClaim.set(previous);
            if(introducedInterrupt.get()&&!wasInterrupted)Thread.interrupted();
        }
    }

    public void reportProgress(int progressPercent,
                               String message) {
        BackendOpsCommandService.CommandSnapshot claim =
            currentClaim.get();
        if (claim != null
            && !commandService.updateProgress(
                claim,
                progressPercent,
                message
            )) {
            throw new IllegalStateException(
                "Backend ops command claim was lost: "
                    + claim.commandId()
            );
        }
    }

    public void heartbeat() {
        BackendOpsCommandService.CommandSnapshot claim =
            currentClaim.get();
        if (claim != null && !commandService.heartbeat(claim)) {
            throw new IllegalStateException(
                "Backend ops command claim was lost: "
                    + claim.commandId()
            );
        }
    }

    public boolean active() {
        return currentClaim.get() != null;
    }

    @PreDestroy
    void shutdownHeartbeatExecutor() {
        stopping.set(true);
        cancellations.values().forEach(Runnable::run);
        heartbeatExecutor.shutdownNow();
    }
}
