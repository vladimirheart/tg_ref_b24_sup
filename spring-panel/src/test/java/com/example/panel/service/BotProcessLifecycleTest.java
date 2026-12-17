package com.example.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.panel.service.BotProcessService.BotProcessStatus;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class BotProcessLifecycleTest {
    private final AtomicLong now = new AtomicLong();
    private final BotProcessLifecycle lifecycle = new BotProcessLifecycle(
        Duration.ofNanos(10), Duration.ofNanos(40), now::get);
    private final AtomicBoolean alive = new AtomicBoolean();

    @Test
    void firstStopAndFirstStartAreSerializedOnTheSameChannel() throws Exception {
        CountDownLatch stopping = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean launched = new AtomicBoolean();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var stopped = pool.submit(() -> lifecycle.stop(9, () -> {
                stopping.countDown();
                try { assertThat(release.await(5, TimeUnit.SECONDS)).isTrue(); }
                catch (InterruptedException ex) { throw new IllegalStateException(ex); }
                return BotProcessStatus.stopped();
            }));
            assertThat(stopping.await(5, TimeUnit.SECONDS)).isTrue();
            var started = pool.submit(() -> lifecycle.start(9, () -> {
                launched.set(true);
                return BotProcessStatus.running(null);
            }));
            try {
                assertThatThrownBy(() -> started.get(100, TimeUnit.MILLISECONDS))
                    .isInstanceOf(java.util.concurrent.TimeoutException.class);
                assertThat(launched).isFalse();
            } finally { release.countDown(); }
            assertThat(stopped.get(5, TimeUnit.SECONDS).running()).isFalse();
            assertThat(started.get(5, TimeUnit.SECONDS).running()).isTrue();
        }
    }

    @Test
    void recoversAfterMoreThanTwoFailuresWithCappedBackoff() {
        AtomicInteger launches = new AtomicInteger();
        lifecycle.start(1, () -> { launches.incrementAndGet(); return failed(); });
        for (long delay : new long[]{10, 20, 40, 40}) {
            now.addAndGet(delay - 1);
            assertThat(lifecycle.due(id -> alive.get(), 1)).isEmpty();
            now.incrementAndGet();
            var request = lifecycle.due(id -> alive.get(), 1).getFirst();
            lifecycle.recover(request, id -> alive.get(), () -> {
                if (launches.incrementAndGet() == 5) {
                    alive.set(true);
                    return BotProcessStatus.running(null);
                }
                return failed();
            });
        }
        assertThat(launches).hasValue(5);
        now.addAndGet(1000);
        assertThat(lifecycle.due(id -> alive.get(), 10)).isEmpty();
    }

    @Test
    void manualStopFencesCapturedRecoveryAndLaterStartHasNewIntent() {
        lifecycle.start(1, BotProcessLifecycleTest::failed);
        now.set(10);
        var old = lifecycle.due(id -> false, 1).getFirst();
        lifecycle.stop(1, BotProcessStatus::stopped);
        AtomicInteger launches = new AtomicInteger();
        lifecycle.recover(old, id -> false, () -> { launches.incrementAndGet(); return failed(); });
        assertThat(lifecycle.due(id -> false, 1)).isEmpty();
        lifecycle.start(1, BotProcessLifecycleTest::failed);
        now.set(20);
        var current = lifecycle.due(id -> false, 1).getFirst();
        assertThat(current.generation()).isNotEqualTo(old.generation());
        lifecycle.recover(old, id -> false, () -> { launches.incrementAndGet(); return failed(); });
        assertThat(launches).hasValue(0);
        lifecycle.recover(current, id -> false, () -> { launches.incrementAndGet(); return failed(); });
        assertThat(launches).hasValue(1);
    }

    @Test
    void physicalProcessSuppressesDuplicateAndLaterDeathBecomesRecoverable() {
        lifecycle.start(1, BotProcessLifecycleTest::failed);
        now.set(10);
        var queued = lifecycle.due(id -> false, 1).getFirst();
        AtomicInteger launches = new AtomicInteger();
        alive.set(true);
        lifecycle.recover(queued, id -> alive.get(), () -> { launches.incrementAndGet(); return failed(); });
        assertThat(launches).hasValue(0);
        assertThat(lifecycle.due(id -> alive.get(), 1)).isEmpty();
        alive.set(false);
        assertThat(lifecycle.due(id -> alive.get(), 1)).hasSize(1);
    }

    @Test
    void concurrentRecoveryIsSingleOwnerAndManualStopWinsAfterInFlightLaunch() throws Exception {
        lifecycle.start(1, BotProcessLifecycleTest::failed);
        now.set(10);
        var request = lifecycle.due(id -> false, 1).getFirst();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        AtomicInteger launches = new AtomicInteger();
        var pool = Executors.newFixedThreadPool(3);
        try {
            var first = pool.submit(() -> lifecycle.recover(request, id -> alive.get(), () -> {
                launches.incrementAndGet(); entered.countDown(); await(release); alive.set(true);
                return BotProcessStatus.running(null);
            }));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            var duplicate = pool.submit(() -> lifecycle.recover(request, id -> alive.get(), () -> {
                launches.incrementAndGet(); return failed();
            }));
            assertThat(duplicate.get(5, TimeUnit.SECONDS).running()).isFalse();
            var stopped = pool.submit(() -> lifecycle.stop(1, () -> {
                alive.set(false); return BotProcessStatus.stopped();
            }));
            release.countDown();
            first.get(5, TimeUnit.SECONDS); stopped.get(5, TimeUnit.SECONDS);
            assertThat(launches).hasValue(1);
            assertThat(alive).isFalse();
            now.set(1000);
            assertThat(lifecycle.due(id -> alive.get(), 1)).isEmpty();
        } finally {
            release.countDown(); pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void slowChannelDoesNotBlockManualStartOfAnotherChannel() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var slow = pool.submit(() -> lifecycle.start(1, () -> {
                entered.countDown(); await(release); return failed();
            }));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            var other = pool.submit(() -> lifecycle.start(2, () -> BotProcessStatus.running(null)));
            assertThat(other.get(5, TimeUnit.SECONDS).running()).isTrue();
            release.countDown(); slow.get(5, TimeUnit.SECONDS);
        } finally {
            release.countDown(); pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void shutdownFencesCapturedQueueAndAllFutureStarts() {
        lifecycle.start(1, BotProcessLifecycleTest::failed);
        now.set(10);
        var request = lifecycle.due(id -> false, 1).getFirst();
        AtomicInteger calls = new AtomicInteger();
        lifecycle.shutdown(calls::incrementAndGet);
        lifecycle.completeStartup();
        assertThat(lifecycle.start(1, () -> { calls.incrementAndGet(); return failed(); }).running()).isFalse();
        lifecycle.recover(request, id -> false, () -> { calls.incrementAndGet(); return failed(); });
        assertThat(calls).hasValue(1);
        assertThat(lifecycle.due(id -> false, 10)).isEmpty();
    }

    @Test
    void recoveryWaitsUntilInitialAutoStartPassHasCompleted() {
        lifecycle.beginStartup(() -> {});
        lifecycle.start(1, BotProcessLifecycleTest::failed);
        now.set(100);
        assertThat(lifecycle.due(id -> false, 1)).isEmpty();
        lifecycle.completeStartup();
        assertThat(lifecycle.due(id -> false, 1)).hasSize(1);
    }

    @Test
    void exceptionsAreBackedOffAndDoNotCreateHotLoop() {
        assertThatThrownBy(() -> lifecycle.start(1, () -> { throw new IllegalStateException("fixture"); }))
            .isInstanceOf(IllegalStateException.class);
        assertThat(lifecycle.due(id -> false, 1)).isEmpty();
        now.set(10);
        var request = lifecycle.due(id -> false, 1).getFirst();
        assertThatThrownBy(() -> lifecycle.recover(request, id -> false,
            () -> { throw new IllegalStateException("fixture"); })).isInstanceOf(IllegalStateException.class);
        now.set(29);
        assertThat(lifecycle.due(id -> false, 1)).isEmpty();
        now.set(30);
        assertThat(lifecycle.due(id -> false, 1)).hasSize(1);
    }

    @Test
    void boundedPassSelectsOldestDueChannelAndCancelledChannelStaysStopped() {
        lifecycle.start(1, BotProcessLifecycleTest::failed);
        now.set(1); lifecycle.start(2, BotProcessLifecycleTest::failed);
        now.set(11);
        var first = lifecycle.due(id -> false, 1).getFirst();
        assertThat(first.channelId()).isEqualTo(1);
        lifecycle.cancel(first);
        assertThat(lifecycle.due(id -> false, 1).getFirst().channelId()).isEqualTo(2);
    }

    private static BotProcessStatus failed() { return BotProcessStatus.error("fixture HTML 502"); }
    private static void await(CountDownLatch latch) {
        try { if (!latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("fixture latch timeout"); }
        catch (InterruptedException stopped) { Thread.currentThread().interrupt(); throw new AssertionError(stopped); }
    }
}
