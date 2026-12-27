package dev.turboism.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.diagnostics.PluginWorkBudgetEvent;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.ui.host.EdtDispatchException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Bounded synchronous UI call ({@code callOnUiThread}): inline reentrancy on the EDT, queued
 * execution off the EDT, accept timeout abandoning the task, interrupt preservation, and closed
 * scheduler rejection.
 */
class RuntimeUiSchedulerCallTest {

    private static final Duration SHORT_BOUND = Duration.ofMillis(150);
    private static final Duration GENEROUS_BOUND = Duration.ofSeconds(10);

    private RuntimeScheduler runtimeScheduler;
    private RuntimeUiScheduler uiScheduler;
    private final CountDownLatch releaseEdt = new CountDownLatch(1);

    @BeforeEach
    void setUp() {
        runtimeScheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(
                        500L, 1, 4, event -> {}, Clock.fixed(Instant.parse("2026-07-08T00:00:00Z"), ZoneOffset.UTC)),
                (PluginWorkBudgetEvent event) -> {});
        uiScheduler = new RuntimeUiScheduler(runtimeScheduler, "dev.turboism.plugin.demo");
    }

    @AfterEach
    void tearDown() throws Exception {
        releaseEdt.countDown();
        drainEdt();
        Thread.interrupted();
        uiScheduler.close();
        runtimeScheduler.shutdown();
    }

    @Test
    void runsInlineWhenCalledOnTheEdt() throws Exception {
        final AtomicReference<Thread> ranOn = new AtomicReference<>();
        final AtomicReference<String> result = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            result.set(uiScheduler.callOnUiThread(
                    () -> {
                        ranOn.set(Thread.currentThread());
                        return "inline-ok";
                    },
                    SHORT_BOUND));
            assertSame(Thread.currentThread(), ranOn.get(), "must run inline without self-deadlocking");
        });

        assertEquals("inline-ok", result.get());
    }

    @Test
    void runsOnTheEdtAndReturnsResultWhenCalledOffTheEdt() {
        final AtomicBoolean onEdt = new AtomicBoolean();
        final String result = uiScheduler.callOnUiThread(
                () -> {
                    onEdt.set(SwingUtilities.isEventDispatchThread());
                    return "off-edt-ok";
                },
                GENEROUS_BOUND);

        assertTrue(onEdt.get());
        assertEquals("off-edt-ok", result);
    }

    @Test
    void abandonsTaskOnAcceptTimeoutWhileEdtIsWedged() throws Exception {
        wedgeEdt();
        final AtomicInteger executions = new AtomicInteger();

        final EdtDispatchException failure = assertThrows(
                EdtDispatchException.class,
                () -> uiScheduler.callOnUiThread(
                        () -> {
                            executions.incrementAndGet();
                            return "unreachable";
                        },
                        SHORT_BOUND));
        assertEquals(EdtDispatchException.Reason.ACCEPT_TIMEOUT, failure.reason());

        releaseEdt.countDown();
        drainEdt();
        assertEquals(0, executions.get(), "abandoned task must never execute after accept timeout");
    }

    @Test
    void abandonsTaskAndRestoresInterruptWhenInterruptedWhileQueued() throws Exception {
        wedgeEdt();
        final AtomicInteger executions = new AtomicInteger();
        final AtomicReference<Throwable> thrown = new AtomicReference<>();
        final AtomicBoolean interruptRestored = new AtomicBoolean();
        final CountDownLatch callerDone = new CountDownLatch(1);
        final Thread caller = new Thread(
                () -> {
                    try {
                        uiScheduler.callOnUiThread(
                                () -> {
                                    executions.incrementAndGet();
                                    return "unreachable";
                                },
                                GENEROUS_BOUND);
                    } catch (Throwable failure) {
                        thrown.set(failure);
                    } finally {
                        interruptRestored.set(Thread.currentThread().isInterrupted());
                        callerDone.countDown();
                    }
                },
                "ui-call-interrupt-test");
        caller.setDaemon(true);
        caller.start();
        TimeUnit.MILLISECONDS.sleep(100);
        caller.interrupt();

        assertTrue(callerDone.await(5, TimeUnit.SECONDS), "interrupt must release the caller");
        assertTrue(thrown.get() instanceof EdtDispatchException);
        assertEquals(EdtDispatchException.Reason.INTERRUPTED, ((EdtDispatchException) thrown.get()).reason());
        assertTrue(interruptRestored.get(), "interrupt status must be preserved");

        releaseEdt.countDown();
        drainEdt();
        assertEquals(0, executions.get(), "abandoned task must never execute after interrupt");
    }

    @Test
    void rejectsCallAfterClose() {
        uiScheduler.close();
        assertThrows(IllegalStateException.class, () -> uiScheduler.callOnUiThread(() -> "x", SHORT_BOUND));
    }

    private void wedgeEdt() throws Exception {
        final CountDownLatch edtWedged = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            edtWedged.countDown();
            boolean interrupted = false;
            try {
                while (true) {
                    try {
                        releaseEdt.await();
                        return;
                    } catch (InterruptedException ignored) {
                        interrupted = true;
                    }
                }
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        assertTrue(edtWedged.await(5, TimeUnit.SECONDS), "EDT did not start wedge task");
    }

    private static void drainEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {});
    }
}
