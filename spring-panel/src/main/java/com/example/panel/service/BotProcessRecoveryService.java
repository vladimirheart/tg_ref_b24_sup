package com.example.panel.service;

import com.example.panel.config.BotProcessProperties;
import com.example.panel.entity.Channel;
import com.example.panel.repository.ChannelRepository;
import com.example.panel.runtime.RuntimeReplicaPolicy;
import com.example.panel.runtime.RuntimeRole;
import com.example.panel.runtime.RuntimeWorkload;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@RuntimeWorkload(id = "local-bot-process-recovery", roles = {RuntimeRole.BOT_RUNNER},
    replicaPolicy = RuntimeReplicaPolicy.PROCESS_LOCAL)
public class BotProcessRecoveryService {
    private static final Logger log = LoggerFactory.getLogger(BotProcessRecoveryService.class);
    private final ChannelRepository channels;
    private final BotProcessService processes;
    private final BotProcessProperties properties;
    private final AtomicBoolean pending = new AtomicBoolean();
    private volatile boolean closed;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(action -> {
        Thread thread = new Thread(action, "bot-process-recovery");
        thread.setDaemon(true);
        return thread;
    });

    public BotProcessRecoveryService(ChannelRepository channels, BotProcessService processes,
                                      BotProcessProperties properties) {
        this.channels = channels;
        this.processes = processes;
        this.properties = properties;
    }

    @Scheduled(initialDelayString = "${app.bots.recovery-interval-ms:10000}",
        fixedDelayString = "${app.bots.recovery-interval-ms:10000}")
    public void dispatch() {
        if (closed || !properties.isRecoveryEnabled() || !pending.compareAndSet(false, true)) return;
        try {
            executor.submit(() -> {
                try { recoverOne(); }
                finally { pending.set(false); }
            });
        } catch (RejectedExecutionException stopped) {
            pending.set(false);
            if (!closed) throw stopped;
        }
    }

    private void recoverOne() {
        if (closed) return;
        // A slow provider occupies only this executor, never the shared scheduler.
        for (BotProcessLifecycle.Recovery request : processes.recoverableStarts(1)) {
            if (closed || Thread.currentThread().isInterrupted()) return;
            try {
                Channel channel = channels.findById(request.channelId()).orElse(null);
                // Repository transaction has returned before any process or network operation.
                if (channel == null) {
                    processes.cancelRecovery(request);
                    continue;
                }
                BotProcessService.BotProcessStatus result = processes.recover(channel, request);
                if (result != null && result.running())
                    log.info("Recovered requested bot process for channel {}", request.channelId());
                else
                    log.debug("Bot process recovery remains pending for channel {}", request.channelId());
            } catch (RuntimeException failure) {
                // Admission failures may contain credentials; retain only a bounded safe diagnostic.
                log.warn("Bot process recovery deferred for channel {} ({})", request.channelId(),
                    failure.getClass().getSimpleName());
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        closed = true;
        executor.shutdownNow();
    }
}
