package com.example.panel.service;

import com.example.panel.service.BotProcessService.BotProcessStatus;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.LongPredicate;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Local process ownership and requested state; it never retries a messenger send. */
final class BotProcessLifecycle {
    record Recovery(long channelId, long generation, long dueNanos) { }

    private static final class State {
        final ReentrantLock lock = new ReentrantLock();
        long generation;
        boolean requested;
        int failures;
        long retryAt;
    }

    private final ConcurrentHashMap<Long, State> channels = new ConcurrentHashMap<>();
    private final ReentrantReadWriteLock gate = new ReentrantReadWriteLock(true);
    private final LongSupplier clock;
    private final long initialBackoff;
    private final long maximumBackoff;
    private volatile boolean closed;
    private volatile boolean startupInProgress;

    BotProcessLifecycle(Duration initial, Duration maximum) {
        this(initial, maximum, System::nanoTime);
    }

    BotProcessLifecycle(Duration initial, Duration maximum, LongSupplier clock) {
        Duration first = positive(initial) ? initial : Duration.ofSeconds(15);
        Duration last = positive(maximum) ? maximum : Duration.ofMinutes(5);
        this.initialBackoff = first.toNanos();
        this.maximumBackoff = Math.max(initialBackoff, last.toNanos());
        this.clock = clock;
    }

    private static boolean positive(Duration value) {
        return value != null && !value.isZero() && !value.isNegative();
    }

    BotProcessStatus start(long channelId, Supplier<BotProcessStatus> action) {
        gate.readLock().lock();
        try {
            if (closed) return stoppedForShutdown();
            State state = channels.computeIfAbsent(channelId, ignored -> new State());
            state.lock.lock();
            try {
                if (closed) return stoppedForShutdown();
                state.generation++;
                state.requested = true;
                state.failures = 0;
                return attempt(state, action);
            } finally { state.lock.unlock(); }
        } finally { gate.readLock().unlock(); }
    }

    BotProcessStatus stop(long channelId, Supplier<BotProcessStatus> action) {
        gate.readLock().lock();
        try {
            State state = channels.computeIfAbsent(channelId, ignored -> new State());
            state.lock.lock();
            try {
                state.requested = false;
                state.generation++;
                return action.get();
            } finally { state.lock.unlock(); }
        } finally { gate.readLock().unlock(); }
    }

    List<Recovery> due(LongPredicate physicallyRunning, int limit) {
        gate.readLock().lock();
        try {
            if (closed || startupInProgress) return List.of();
            long now = clock.getAsLong();
            List<Recovery> due = new ArrayList<>();
            channels.forEach((id, state) -> {
                if (!state.lock.tryLock()) return;
                try {
                    if (state.requested && now - state.retryAt >= 0 && !physicallyRunning.test(id))
                        due.add(new Recovery(id, state.generation, state.retryAt));
                } finally { state.lock.unlock(); }
            });
            return due.stream().sorted(Comparator.comparingLong(Recovery::dueNanos))
                .limit(Math.max(0, limit)).toList();
        } finally { gate.readLock().unlock(); }
    }

    void cancel(Recovery expected) {
        gate.readLock().lock();
        try {
            State state = channels.get(expected.channelId());
            if (state == null) return;
            state.lock.lock();
            try {
                if (state.generation == expected.generation()) {
                    state.requested = false;
                    state.generation++;
                }
            } finally { state.lock.unlock(); }
        } finally { gate.readLock().unlock(); }
    }

    BotProcessStatus recover(Recovery expected, LongPredicate physicallyRunning,
                             Supplier<BotProcessStatus> action) {
        gate.readLock().lock();
        try {
            if (closed || startupInProgress) return BotProcessStatus.stopped();
            State state = channels.get(expected.channelId());
            if (state == null || !state.lock.tryLock()) return BotProcessStatus.stopped();
            try {
                if (closed || !state.requested || state.generation != expected.generation()
                        || clock.getAsLong() - state.retryAt < 0)
                    return BotProcessStatus.stopped();
                if (physicallyRunning.test(expected.channelId())) return BotProcessStatus.running(null);
                return attempt(state, action);
            } finally { state.lock.unlock(); }
        } finally { gate.readLock().unlock(); }
    }

    private BotProcessStatus attempt(State state, Supplier<BotProcessStatus> action) {
        try {
            BotProcessStatus result = action.get();
            if (result != null && result.running()) {
                state.failures = 0;
                state.retryAt = clock.getAsLong();
            } else {
                defer(state);
            }
            return result;
        } catch (RuntimeException failure) {
            defer(state);
            throw failure;
        }
    }

    private void defer(State state) {
        state.failures = Math.min(31, state.failures + 1);
        long delay = initialBackoff;
        for (int i = 1; i < state.failures && delay < maximumBackoff; i++)
            delay = delay > maximumBackoff / 2 ? maximumBackoff : Math.min(maximumBackoff, delay * 2);
        state.retryAt = clock.getAsLong() + delay;
    }

    void beginStartup(Runnable cleanup) {
        gate.writeLock().lock();
        try {
            if (closed) return;
            startupInProgress = true;
            invalidateAll();
            cleanup.run();
        } finally { gate.writeLock().unlock(); }
    }

    void completeStartup() { startupInProgress = false; }

    void shutdown(Runnable cleanup) {
        closed = true;
        gate.writeLock().lock();
        try {
            invalidateAll();
            cleanup.run();
        } finally { gate.writeLock().unlock(); }
    }

    private void invalidateAll() {
        channels.values().forEach(state -> { state.requested = false; state.generation++; });
    }

    private BotProcessStatus stoppedForShutdown() {
        return BotProcessStatus.error("Запуск бота отменён: runner завершает работу.");
    }
}
