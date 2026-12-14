package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class HookRegistryTest {

    private static HookContributor contributor(final String id, final boolean processExit) {
        return new HookContributor() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public Phase phase() {
                return Phase.RUNTIME_STARTED;
            }

            @Override
            public boolean closesOnProcessExit() {
                return processExit;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) {
                return () -> {};
            }
        };
    }

    @Test
    void closeAllClosesHandlesInReverseInstallOrder() {
        final HookRegistry registry = new HookRegistry();
        final List<String> closed = new ArrayList<>();
        registry.enroll(contributor("HOOK_A", false), () -> closed.add("A"));
        registry.enroll(contributor("HOOK_B", false), () -> closed.add("B"));
        registry.enroll(contributor("HOOK_C", true), () -> closed.add("C"));
        registry.closeAll(message -> {}, message -> {});
        assertEquals(List.of("C", "B", "A"), closed);
        assertFalse(registry.contains("HOOK_A"));
    }

    @Test
    void processExitPathClosesOnlyFlaggedHandles() {
        final HookRegistry registry = new HookRegistry();
        final List<String> closed = new ArrayList<>();
        registry.enroll(contributor("HOOK_A", false), () -> closed.add("A"));
        registry.enroll(contributor("HOOK_B", true), () -> closed.add("B"));
        registry.closeOnProcessExit(message -> {}, message -> {});
        assertEquals(List.of("B"), closed);
        assertTrue(registry.contains("HOOK_A"));
        assertFalse(registry.contains("HOOK_B"));
    }

    @Test
    void flaggedHandlesReportCleanupCompleteWithThePhaseTag() {
        final HookRegistry registry = new HookRegistry();
        final List<String> info = new ArrayList<>();
        registry.enroll(contributor("TURBOISM_PARAMETER_HOOK", true), () -> {});
        registry.enroll(contributor("HOOK_PLAIN", false), () -> {});
        registry.closeOnProcessExit(message -> {}, info::add);
        assertEquals(List.of("TURBOISM_PARAMETER_HOOK cleanup=COMPLETE phase=process-exit"), info);
        info.clear();
        registry.closeAll(message -> {}, info::add);
        assertTrue(info.isEmpty());
    }

    @Test
    void aFailingCloseDoesNotStopRemainingHandles() {
        final HookRegistry registry = new HookRegistry();
        final AtomicBoolean secondClosed = new AtomicBoolean(false);
        final List<String> warnings = new ArrayList<>();
        registry.enroll(contributor("HOOK_A", false), () -> secondClosed.set(true));
        registry.enroll(contributor("HOOK_B", false), () -> {
            throw new IllegalStateException("boom");
        });
        registry.closeAll(warnings::add, message -> {});
        assertTrue(secondClosed.get());
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("HOOK_B"));
    }

    @Test
    void failedCloseStaysRetryableWithoutCountingAsAnActiveBinding() {
        final HookRegistry registry = new HookRegistry();
        final AtomicInteger attempts = new AtomicInteger();
        final List<String> warnings = new ArrayList<>();
        registry.enroll(contributor("HOOK_RETRY", false), () -> {
            if (attempts.incrementAndGet() == 1) {
                throw new IllegalStateException("cleanup rejected");
            }
        });
        registry.closeHook("HOOK_RETRY", warnings::add, message -> {});
        assertEquals(1, attempts.get());
        assertFalse(registry.contains("HOOK_RETRY"), "a failed cleanup is not an active binding");
        assertEquals(1, warnings.size());

        registry.closeAll(warnings::add, message -> {});
        assertEquals(2, attempts.get(), "a later close pass must retry the failed handle");
        assertFalse(registry.contains("HOOK_RETRY"));

        registry.closeAll(warnings::add, message -> {});
        assertEquals(2, attempts.get(), "a settled handle must not close again");
    }

    @Test
    void concurrentClosePassesSkipAClaimedHandleAndNeverRepeatASettledClose() throws Exception {
        final HookRegistry registry = new HookRegistry();
        final AtomicInteger closes = new AtomicInteger();
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        registry.enroll(contributor("HOOK_RACE", false), () -> {
            closes.incrementAndGet();
            entered.countDown();
            release.await(5, TimeUnit.SECONDS);
        });
        final Thread first = new Thread(() -> registry.closeAll(message -> {}, message -> {}));
        first.start();
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        final Thread second = new Thread(() -> registry.closeAll(message -> {}, message -> {}));
        second.start();
        second.join(5_000);
        assertEquals(1, closes.get(), "a racing close pass must skip the claimed handle");
        release.countDown();
        first.join(5_000);
        registry.closeAll(message -> {}, message -> {});
        assertEquals(1, closes.get(), "a settled handle must not close again");
        assertFalse(registry.contains("HOOK_RACE"));
    }

    @Test
    void fatalClosePropagatesAndKeepsTheFailedHandleRetryable() {
        final HookRegistry registry = new HookRegistry();
        final OutOfMemoryError fatal = new OutOfMemoryError("synthetic fatal cleanup");
        registry.enroll(contributor("HOOK_FATAL", false), () -> {
            throw fatal;
        });
        final OutOfMemoryError thrown = assertThrows(
                OutOfMemoryError.class, () -> registry.closeAll(message -> {}, message -> {}));
        assertSame(fatal, thrown);
        assertFalse(registry.contains("HOOK_FATAL"), "a fatal cleanup failure is not an active binding");
    }

    @Test
    void enrollmentRacingTheProcessExitPassNeverCorruptsOrDoubleCloses() throws InterruptedException {
        for (int round = 0; round < 200; round++) {
            final HookRegistry registry = new HookRegistry();
            final List<AtomicInteger> closeCounts = new ArrayList<>();
            for (int index = 0; index < 6; index++) {
                final AtomicInteger closes = new AtomicInteger();
                closeCounts.add(closes);
                registry.enroll(contributor("HOOK_SEED_" + index, true), closes::incrementAndGet);
            }
            final CountDownLatch ready = new CountDownLatch(1);
            final ConcurrentLinkedQueue<Throwable> failures = new ConcurrentLinkedQueue<>();
            final Thread closer = new Thread(() -> {
                try {
                    ready.await(5, TimeUnit.SECONDS);
                    registry.closeOnProcessExit(message -> {}, message -> {});
                } catch (Throwable failure) {
                    failures.add(failure);
                }
            });
            closer.start();
            ready.countDown();
            for (int index = 0; index < 6; index++) {
                final AtomicInteger closes = new AtomicInteger();
                closeCounts.add(closes);
                try {
                    registry.enroll(contributor("HOOK_LATE_" + index, true), closes::incrementAndGet);
                } catch (Throwable failure) {
                    failures.add(failure);
                }
            }
            closer.join(TimeUnit.SECONDS.toMillis(5));
            assertNull(failures.peek(), "round " + round + " threw");
            for (final AtomicInteger closes : closeCounts) {
                assertTrue(closes.get() <= 1, "handle closed " + closes.get() + " times");
            }
        }
    }
}
