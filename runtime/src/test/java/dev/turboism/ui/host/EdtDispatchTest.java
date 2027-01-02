package dev.turboism.ui.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.GraphicsEnvironment;
import java.lang.reflect.InvocationTargetException;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Deterministic coverage of {@link EdtDispatch}: inline EDT execution, bounded acceptance
 * with abandon, interruption semantics, started-but-unfinished waits, the unresponsive
 * circuit breaker, process-exit mode, and deferred cleanup execution.
 */
@SwingUiTest
class EdtDispatchTest {

    private static final Duration SHORT_ACCEPT = Duration.ofMillis(150);

    @AfterEach
    void resetDispatchState() {
        EdtDispatch.resetStateForTesting();
    }

    @Test
    void callRunsInlineOnTheEdt() throws Exception {
        final AtomicReference<Thread> edt = new AtomicReference<>();
        final AtomicReference<Thread> taskThread = new AtomicReference<>();
        final String[] result = new String[1];
        SwingUtilities.invokeAndWait(() -> {
            edt.set(Thread.currentThread());
            result[0] = EdtDispatch.call("inline", () -> {
                taskThread.set(Thread.currentThread());
                return "ok";
            });
        });
        assertEquals("ok", result[0]);
        assertSame(edt.get(), taskThread.get(), "call on the EDT must run inline");
    }

    @Test
    void callDeliversResultFromWorkerThread() {
        assertEquals(7, EdtDispatch.call("result", () -> 7));
    }

    @Test
    void dispatchedBodiesRunInsideAHostReadEpoch() throws Exception {
        final AtomicLong outerEpoch = new AtomicLong();
        final AtomicLong innerEpoch = new AtomicLong();
        final AtomicLong writesAfterNested = new AtomicLong(-1L);
        SwingUtilities.invokeAndWait(() -> EdtDispatch.call("outer-epoch", () -> {
            outerEpoch.set(HostReadEpoch.current());
            EdtDispatch.call("inner-epoch", () -> {
                innerEpoch.set(HostReadEpoch.current());
                return null;
            });
            writesAfterNested.set(HostReadEpoch.writes());
            return null;
        }));
        assertTrue(outerEpoch.get() != 0L, "a dispatched body must run inside a host-read epoch");
        assertTrue(
                innerEpoch.get() != 0L && innerEpoch.get() != outerEpoch.get(),
                "a nested dispatch must open a fresh epoch");
        assertEquals(
                1L, writesAfterNested.get(), "closing a nested body must mark the enclosing epoch as possibly mutated");
        assertEquals(0L, HostReadEpoch.current(), "no epoch may leak onto the caller thread");
    }

    @Test
    void queuedBodiesRunInsideAHostReadEpoch() {
        assertTrue(
                EdtDispatch.call("queued-epoch", () -> HostReadEpoch.current() != 0L),
                "a queued body must run inside a host-read epoch");
    }

    @Test
    void postedBodiesRunInsideAHostReadEpoch() throws Exception {
        final AtomicBoolean inEpoch = new AtomicBoolean();
        SwingUtilities.invokeAndWait(
                () -> EdtDispatch.post("posted-epoch", () -> inEpoch.set(HostReadEpoch.current() != 0L)));
        assertTrue(inEpoch.get(), "a posted task must run inside a host-read epoch");
    }

    @Test
    void hostReadEpochAttachmentsAreScopedClearedOnWriteAndDroppedOnExit() {
        final Object key = new Object();
        final AtomicInteger factoryCalls = new AtomicInteger();

        // Outside an epoch, attachment returns null without invoking the factory.
        assertEquals(null, HostReadEpoch.attachment(key, StringBuilder.class, () -> {
            factoryCalls.incrementAndGet();
            return new StringBuilder("outside");
        }));
        assertEquals(0, factoryCalls.get());

        final long sequenceBefore = HostReadEpoch.writeSequence();
        HostReadEpoch.enter();
        try {
            final StringBuilder first = HostReadEpoch.attachment(key, StringBuilder.class, () -> {
                factoryCalls.incrementAndGet();
                return new StringBuilder("first");
            });
            final StringBuilder again = HostReadEpoch.attachment(key, StringBuilder.class, () -> {
                factoryCalls.incrementAndGet();
                return new StringBuilder("unexpected");
            });
            assertSame(first, again);
            assertEquals(1, factoryCalls.get());

            // A host write increments writeSequence and clears attachments in the active frame.
            HostReadEpoch.noteHostWrite();
            assertTrue(HostReadEpoch.writeSequence() > sequenceBefore);
            final StringBuilder afterWrite = HostReadEpoch.attachment(key, StringBuilder.class, () -> {
                factoryCalls.incrementAndGet();
                return new StringBuilder("after-write");
            });
            assertFalse(first == afterWrite);
            assertEquals(2, factoryCalls.get());

            // A nested epoch gets its own attachments and clears parent attachments on exit.
            HostReadEpoch.enter();
            try {
                final StringBuilder nested = HostReadEpoch.attachment(key, StringBuilder.class, () -> {
                    factoryCalls.incrementAndGet();
                    return new StringBuilder("nested");
                });
                assertFalse(afterWrite == nested);
                assertEquals(3, factoryCalls.get());
            } finally {
                HostReadEpoch.exit();
            }

            final StringBuilder afterNestedExit = HostReadEpoch.attachment(key, StringBuilder.class, () -> {
                factoryCalls.incrementAndGet();
                return new StringBuilder("after-nested");
            });
            assertFalse(afterWrite == afterNestedExit);
            assertEquals(4, factoryCalls.get());
        } finally {
            HostReadEpoch.exit();
        }

        // After outer exit, no epoch or attachment leaks onto the thread.
        assertEquals(0L, HostReadEpoch.current());
        assertEquals(null, HostReadEpoch.attachment(key, StringBuilder.class, () -> {
            factoryCalls.incrementAndGet();
            return new StringBuilder("leaked");
        }));
        assertEquals(4, factoryCalls.get());
    }

    @Test
    void acceptTimeoutAbandonsAndSkipsTheQueuedBody() throws Exception {
        final CountDownLatch wedged = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            wedged.countDown();
            await(release);
        });
        assertTrue(wedged.await(5, TimeUnit.SECONDS));
        try {
            final AtomicBoolean ran = new AtomicBoolean();
            final EdtDispatchException failure = assertThrows(
                    EdtDispatchException.class,
                    () -> EdtDispatch.call("abandon", SHORT_ACCEPT, () -> {
                        ran.set(true);
                        return null;
                    }));
            assertEquals(EdtDispatchException.Reason.ACCEPT_TIMEOUT, failure.reason());
            assertEquals("abandon", failure.label());
            release.countDown();
            drainEdt();
            assertFalse(ran.get(), "abandoned task must skip its body");
        } finally {
            release.countDown();
        }
    }

    @Test
    void interruptBeforeStartAbandonsAndSkipsTheBody() throws Exception {
        final CountDownLatch wedged = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            wedged.countDown();
            await(release);
        });
        assertTrue(wedged.await(5, TimeUnit.SECONDS));
        try {
            final AtomicBoolean ran = new AtomicBoolean();
            final CountDownLatch callerDone = new CountDownLatch(1);
            final AtomicReference<Throwable> outcome = new AtomicReference<>();
            final Thread caller = new Thread(
                    () -> {
                        try {
                            EdtDispatch.call("interrupted", Duration.ofSeconds(30), () -> {
                                ran.set(true);
                                return null;
                            });
                        } catch (Throwable failure) {
                            outcome.set(failure);
                        } finally {
                            callerDone.countDown();
                        }
                    },
                    "edt-dispatch-test-caller");
            caller.setDaemon(true);
            caller.start();
            // Interrupting before or during the acceptance wait is equivalent:
            // the await observes the pending interrupt either way.
            caller.interrupt();
            assertTrue(callerDone.await(5, TimeUnit.SECONDS));
            final Throwable failure = outcome.get();
            assertTrue(failure instanceof EdtDispatchException);
            assertEquals(EdtDispatchException.Reason.INTERRUPTED, ((EdtDispatchException) failure).reason());
            release.countDown();
            drainEdt();
            assertFalse(ran.get(), "interrupted caller's queued task must skip its body");
        } finally {
            release.countDown();
        }
    }

    @Test
    void startedTaskIsAwaitedBeyondTheAcceptBound() throws Exception {
        final CountDownLatch bodyStarted = new CountDownLatch(1);
        final CountDownLatch releaseBody = new CountDownLatch(1);
        final CountDownLatch callerDone = new CountDownLatch(1);
        final AtomicReference<Object> outcome = new AtomicReference<>();
        final Thread caller = new Thread(
                () -> {
                    try {
                        outcome.set(EdtDispatch.call("slow-body", SHORT_ACCEPT, () -> {
                            bodyStarted.countDown();
                            await(releaseBody);
                            return "finished";
                        }));
                    } finally {
                        callerDone.countDown();
                    }
                },
                "edt-dispatch-test-slow");
        caller.setDaemon(true);
        caller.start();
        try {
            assertTrue(bodyStarted.await(5, TimeUnit.SECONDS));
            // The accept bound has long expired but the caller must keep waiting once the
            // body has started: no timeout is legal after RUNNING.
            assertFalse(
                    callerDone.await(4 * SHORT_ACCEPT.toMillis(), TimeUnit.MILLISECONDS),
                    "caller must not time out after the task started");
            releaseBody.countDown();
            assertTrue(callerDone.await(5, TimeUnit.SECONDS));
            assertEquals("finished", outcome.get());
        } finally {
            releaseBody.countDown();
        }
    }

    @Test
    void postStartInterruptWithoutCompensationIsDeferredUntilCompletion() throws Exception {
        final CountDownLatch bodyStarted = new CountDownLatch(1);
        final CountDownLatch releaseBody = new CountDownLatch(1);
        final CountDownLatch callerDone = new CountDownLatch(1);
        final AtomicReference<Object> outcome = new AtomicReference<>();
        final AtomicBoolean interruptRestored = new AtomicBoolean();
        final Thread caller = new Thread(
                () -> {
                    try {
                        outcome.set(EdtDispatch.call("deferred-interrupt", Duration.ofSeconds(30), () -> {
                            bodyStarted.countDown();
                            await(releaseBody);
                            return "delivered";
                        }));
                    } finally {
                        interruptRestored.set(Thread.currentThread().isInterrupted());
                        callerDone.countDown();
                    }
                },
                "edt-dispatch-test-defer");
        caller.setDaemon(true);
        caller.start();
        try {
            assertTrue(bodyStarted.await(5, TimeUnit.SECONDS));
            caller.interrupt();
            assertFalse(
                    callerDone.await(300, TimeUnit.MILLISECONDS),
                    "post-start interrupt must not abandon a running task");
            releaseBody.countDown();
            assertTrue(callerDone.await(5, TimeUnit.SECONDS));
            assertEquals("delivered", outcome.get());
            assertTrue(interruptRestored.get(), "the deferred interrupt must be restored on the caller thread");
        } finally {
            releaseBody.countDown();
        }
    }

    @Test
    void postStartInterruptWithCompensationReleasesTheCaller() throws Exception {
        Assumptions.assumeFalse(
                GraphicsEnvironment.isHeadless(), "modal dialog handoff requires a visible AWT display");
        // A real modal Dialog blocks the EDT in a nested event pump that still dispatches
        // invokeLater work — the faithful stand-in for RuntimeChoiceDialogs.show(). A raw
        // latch wait would block the pump too and is the documented unrecoverable case.
        final AtomicReference<java.awt.Dialog> dialog = new AtomicReference<>();
        final CountDownLatch bodyStarted = new CountDownLatch(1);
        final CountDownLatch callerDone = new CountDownLatch(1);
        final AtomicReference<Thread> compensationThread = new AtomicReference<>();
        final AtomicReference<Throwable> outcome = new AtomicReference<>();
        final Runnable compensation = new Runnable() {
            @Override
            public void run() {
                compensationThread.set(Thread.currentThread());
                final java.awt.Dialog showing = dialog.get();
                if (showing != null && showing.isVisible()) {
                    showing.dispose();
                } else {
                    // The interrupt may land between task start and setVisible: repost so the
                    // modal pump retries once the dialog is actually up.
                    SwingUtilities.invokeLater(this);
                }
            }
        };
        final Thread caller = new Thread(
                () -> {
                    try {
                        EdtDispatch.call(
                                "modal",
                                Duration.ofSeconds(30),
                                (Callable<Object>) () -> {
                                    final java.awt.Dialog modal = new java.awt.Dialog((java.awt.Frame) null, true);
                                    dialog.set(modal);
                                    bodyStarted.countDown();
                                    modal.setVisible(true);
                                    return "answer";
                                },
                                compensation);
                    } catch (Throwable failure) {
                        outcome.set(failure);
                    } finally {
                        callerDone.countDown();
                    }
                },
                "edt-dispatch-test-modal");
        caller.setDaemon(true);
        caller.start();
        try {
            assertTrue(bodyStarted.await(5, TimeUnit.SECONDS));
            caller.interrupt();
            assertTrue(callerDone.await(10, TimeUnit.SECONDS));
            final Throwable failure = outcome.get();
            assertTrue(failure instanceof EdtDispatchException);
            assertEquals(EdtDispatchException.Reason.INTERRUPTED, ((EdtDispatchException) failure).reason());
            assertTrue(
                    compensationThread.get().getName().contains("AWT-EventQueue"), "compensation must run on the EDT");
        } finally {
            final java.awt.Dialog modal = dialog.get();
            if (modal != null) {
                SwingUtilities.invokeLater(modal::dispose);
            }
        }
    }

    @Test
    void interruptBeforeStartWaitCompensatesAnAlreadyRunningTask() throws Exception {
        final CountDownLatch bodyStarted = new CountDownLatch(1);
        final CountDownLatch callerDone = new CountDownLatch(1);
        final AtomicReference<Thread> caller = new AtomicReference<>();
        final AtomicReference<Throwable> outcome = new AtomicReference<>();
        final AtomicBoolean interruptRestored = new AtomicBoolean();
        final AtomicInteger compensations = new AtomicInteger();
        final AtomicBoolean handedOff = new AtomicBoolean();
        class HandoffQueue extends java.awt.EventQueue {
            @Override
            public void postEvent(final java.awt.AWTEvent event) {
                super.postEvent(event);
                if (Thread.currentThread() == caller.get() && handedOff.compareAndSet(false, true)) {
                    // Hold invokeLater's return until the body is running, then interrupt
                    // before dispatch can enter its acceptance wait.
                    await(bodyStarted);
                    Thread.currentThread().interrupt();
                }
            }

            void remove() {
                super.pop();
            }
        }
        final HandoffQueue queue = new HandoffQueue();
        SwingUtilities.invokeAndWait(
                () -> java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().push(queue));
        final java.awt.SecondaryLoop loop = queue.createSecondaryLoop();
        final Thread worker = new Thread(
                () -> {
                    try {
                        EdtDispatch.call(
                                "interrupted-handoff",
                                Duration.ofSeconds(30),
                                () -> {
                                    bodyStarted.countDown();
                                    loop.enter();
                                    return null;
                                },
                                () -> {
                                    assertTrue(SwingUtilities.isEventDispatchThread());
                                    compensations.incrementAndGet();
                                    loop.exit();
                                });
                    } catch (Throwable failure) {
                        outcome.set(failure);
                    } finally {
                        interruptRestored.set(Thread.currentThread().isInterrupted());
                        callerDone.countDown();
                    }
                },
                "edt-dispatch-test-handoff");
        worker.setDaemon(true);
        caller.set(worker);
        try {
            worker.start();
            assertTrue(callerDone.await(5, TimeUnit.SECONDS));
            assertTrue(outcome.get() instanceof EdtDispatchException);
            assertEquals(EdtDispatchException.Reason.INTERRUPTED, ((EdtDispatchException) outcome.get()).reason());
            assertEquals(1, compensations.get());
            assertTrue(interruptRestored.get());
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                loop.exit();
                queue.remove();
            });
            worker.join(5000);
        }
    }

    @Test
    void taskFailuresPropagateUnchanged() {
        final IllegalArgumentException runtime = new IllegalArgumentException("boom");
        final IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class,
                () -> EdtDispatch.call("runtime-failure", () -> {
                    throw runtime;
                }));
        assertSame(runtime, thrown);
        final AssertionError error = new AssertionError("broken");
        assertThrows(
                AssertionError.class,
                () -> EdtDispatch.call("error-failure", () -> {
                    throw error;
                }));
        assertThrows(
                IllegalStateException.class,
                () -> EdtDispatch.call("checked-failure", () -> {
                    throw new Exception("checked");
                }));
    }

    @Test
    void fatalEdtErrorStillSurfacesToTheCaller() {
        // A VirtualMachineError on the EDT must reach the caller as that Error — recording it
        // before rethrowing keeps outcome() from reporting a phantom null success that would
        // surface as an unboxing NPE (or a silently "succeeded" write) downstream.
        final StackOverflowError fatal = new StackOverflowError("simulated fatal");
        final StackOverflowError thrown = assertThrows(
                StackOverflowError.class,
                () -> EdtDispatch.call("fatal-error", () -> {
                    throw fatal;
                }));
        assertSame(fatal, thrown);
    }

    @Test
    void acceptTimeoutTripsTheUnresponsiveCircuitUntilTheProbeRuns() throws Exception {
        // The breaker only trips on caller bounds at or above the default; lowering the trip
        // bound keeps this test deterministic instead of parking on the real 30s bound.
        EdtDispatch.breakerTripBoundForTesting(SHORT_ACCEPT);
        final CountDownLatch wedged = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            wedged.countDown();
            await(release);
        });
        assertTrue(wedged.await(5, TimeUnit.SECONDS));
        try {
            assertThrows(EdtDispatchException.class, () -> EdtDispatch.call("first-timeout", SHORT_ACCEPT, () -> null));
            assertTrue(EdtDispatch.edtUnresponsiveForTesting(), "circuit must be tripped");
            // A second call while the EDT is still wedged uses the short unresponsive bound
            // and reports a distinguishable reason.
            final EdtDispatchException second = assertThrows(
                    EdtDispatchException.class,
                    () -> EdtDispatch.call("second-timeout", Duration.ofSeconds(30), () -> null));
            assertEquals(EdtDispatchException.Reason.EDT_UNRESPONSIVE, second.reason());
            release.countDown();
            drainEdt(); // lets the probe runnable execute and clear the circuit
            assertFalse(EdtDispatch.edtUnresponsiveForTesting(), "probe must restore normal bounds");
            assertEquals("back", EdtDispatch.call("recovered", () -> "back"));
        } finally {
            release.countDown();
        }
    }

    @Test
    void scopedDefaultAcceptTimeoutBypassesTheUnresponsiveCircuit() throws Exception {
        EdtDispatch.breakerTripBoundForTesting(SHORT_ACCEPT);
        final CountDownLatch wedged = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            wedged.countDown();
            await(release);
        });
        assertTrue(wedged.await(5, TimeUnit.SECONDS));
        try {
            assertThrows(EdtDispatchException.class, () -> EdtDispatch.call("trip-circuit", SHORT_ACCEPT, () -> null));
            assertTrue(EdtDispatch.edtUnresponsiveForTesting(), "the circuit must be tripped");

            // Inside the scope the default call owns a patient bound instead of inheriting the
            // 1s unresponsive bound, and its timeout must not be blamed on the EDT breaker.
            try (var ignored = EdtDispatch.defaultAcceptTimeoutScope(SHORT_ACCEPT)) {
                final EdtDispatchException scoped =
                        assertThrows(EdtDispatchException.class, () -> EdtDispatch.call("scoped-default", () -> null));
                assertEquals(EdtDispatchException.Reason.ACCEPT_TIMEOUT, scoped.reason());
            }
        } finally {
            release.countDown();
            drainEdt();
        }
    }

    @Test
    void shortAcceptTimeoutsNeverTripTheUnresponsiveCircuit() throws Exception {
        // A caller racing its own short bound only proves the EDT was busy for that long;
        // it must not degrade every other dispatch onto the unresponsive bound.
        final CountDownLatch wedged = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            wedged.countDown();
            await(release);
        });
        assertTrue(wedged.await(5, TimeUnit.SECONDS));
        try {
            final EdtDispatchException first = assertThrows(
                    EdtDispatchException.class,
                    () -> EdtDispatch.call("short-bound-timeout", SHORT_ACCEPT, () -> null));
            assertEquals(EdtDispatchException.Reason.ACCEPT_TIMEOUT, first.reason());
            assertFalse(EdtDispatch.edtUnresponsiveForTesting(), "a short-bounded timeout must not trip the breaker");

            final AtomicBoolean cleanupRan = new AtomicBoolean();
            EdtDispatch.runEventually("short-bound-cleanup", SHORT_ACCEPT, () -> cleanupRan.set(true));
            assertFalse(
                    EdtDispatch.edtUnresponsiveForTesting(),
                    "a short-bounded runEventually deferral must not trip the breaker");

            // Later dispatches keep their own bounds instead of the unresponsive bound.
            final EdtDispatchException second = assertThrows(
                    EdtDispatchException.class, () -> EdtDispatch.call("still-bounded", SHORT_ACCEPT, () -> null));
            assertEquals(EdtDispatchException.Reason.ACCEPT_TIMEOUT, second.reason());

            release.countDown();
            drainEdt();
            assertTrue(cleanupRan.get(), "the deferred cleanup still runs when the EDT drains");
        } finally {
            release.countDown();
        }
    }

    @Test
    void exitModeShortensBoundsAndLetsCleanupReturnImmediately() throws Exception {
        final CountDownLatch wedged = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            wedged.countDown();
            await(release);
        });
        assertTrue(wedged.await(5, TimeUnit.SECONDS));
        try {
            EdtDispatch.enterExitModeForTesting();
            final AtomicBoolean cleanupRan = new AtomicBoolean();
            final CountDownLatch cleanupCallerDone = new CountDownLatch(1);
            final Thread cleaner = new Thread(
                    () -> {
                        EdtDispatch.runEventually("exit-cleanup", () -> cleanupRan.set(true));
                        cleanupCallerDone.countDown();
                    },
                    "edt-dispatch-test-exit-cleanup");
            cleaner.setDaemon(true);
            cleaner.start();
            assertTrue(
                    cleanupCallerDone.await(5, TimeUnit.SECONDS),
                    "cleanup dispatch must not block during process exit");
            final EdtDispatchException failure = assertThrows(
                    EdtDispatchException.class,
                    () -> EdtDispatch.call("exit-call", Duration.ofSeconds(30), () -> null));
            assertEquals(EdtDispatchException.Reason.EDT_UNRESPONSIVE, failure.reason());
            release.countDown();
            drainEdt();
            assertTrue(cleanupRan.get(), "deferred cleanup must still execute once the EDT drains");
        } finally {
            release.countDown();
        }
    }

    @Test
    void runEventuallyDefersInsteadOfAbandoningOnAcceptTimeout() throws Exception {
        final CountDownLatch wedged = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            wedged.countDown();
            await(release);
        });
        assertTrue(wedged.await(5, TimeUnit.SECONDS));
        try {
            final AtomicInteger executions = new AtomicInteger();
            final CountDownLatch callerDone = new CountDownLatch(1);
            final Thread caller = new Thread(
                    () -> {
                        EdtDispatch.runEventually("cleanup", SHORT_ACCEPT, executions::incrementAndGet);
                        callerDone.countDown();
                    },
                    "edt-dispatch-test-eventual");
            caller.setDaemon(true);
            caller.start();
            assertTrue(callerDone.await(5, TimeUnit.SECONDS), "caller must return on timeout");
            assertEquals(0, executions.get(), "body must not run while the EDT is wedged");
            release.countDown();
            drainEdt();
            assertEquals(1, executions.get(), "deferred cleanup must run exactly once");
        } finally {
            release.countDown();
        }
    }

    @Test
    void runEventuallyPropagatesFailuresWhenTheCallerStillWaits() {
        final IllegalStateException failure = new IllegalStateException("cleanup broke");
        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> EdtDispatch.runEventually("failing-cleanup", () -> {
                    throw failure;
                }));
        assertSame(failure, thrown);
    }

    @Test
    void callExactRethrowsCheckedTaskFailuresUnwrapped() throws Exception {
        final Exception checked = new java.io.IOException("checked-boom");
        final Exception thrown = assertThrows(
                java.io.IOException.class,
                () -> EdtDispatch.callExact("exact-checked", SHORT_ACCEPT, () -> {
                    throw checked;
                }));
        assertSame(checked, thrown, "callExact must deliver the task's checked failure unchanged");
    }

    @Test
    void callExactRunsInlineOnTheEdtAndStillRethrowsChecked() throws Exception {
        final AtomicReference<Throwable> thrown = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                EdtDispatch.callExact("exact-inline", SHORT_ACCEPT, () -> {
                    throw new java.io.IOException("inline-checked");
                });
            } catch (Throwable failure) {
                thrown.set(failure);
            }
        });
        assertTrue(thrown.get() instanceof java.io.IOException);
    }

    @Test
    void postRunsInlineOnTheEdtAndQueuesWithoutBlocking() throws Exception {
        final AtomicBoolean inlineRan = new AtomicBoolean();
        SwingUtilities.invokeAndWait(() -> EdtDispatch.post("inline-post", () -> inlineRan.set(true)));
        assertTrue(inlineRan.get(), "post on the EDT must run inline");

        final CountDownLatch wedged = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            wedged.countDown();
            await(release);
        });
        assertTrue(wedged.await(5, TimeUnit.SECONDS));
        try {
            final AtomicBoolean ran = new AtomicBoolean();
            // The EDT is wedged; post must return immediately and still deliver the task.
            EdtDispatch.post("deferred-post", () -> ran.set(true));
            assertFalse(ran.get());
            release.countDown();
            drainEdt();
            assertTrue(ran.get(), "a posted task must run when the EDT drains");
        } finally {
            release.countDown();
        }
    }

    @Test
    void abandonedTransitionOnlyAppliesToQueuedTasks() {
        final java.util.concurrent.atomic.AtomicInteger state =
                new java.util.concurrent.atomic.AtomicInteger(EdtDispatch.QUEUED);
        assertTrue(EdtDispatch.tryAbandon(state));
        assertEquals(EdtDispatch.ABANDONED, state.get());

        final java.util.concurrent.atomic.AtomicInteger running =
                new java.util.concurrent.atomic.AtomicInteger(EdtDispatch.RUNNING);
        assertFalse(EdtDispatch.tryAbandon(running), "a running task can never be abandoned");
        assertEquals(EdtDispatch.RUNNING, running.get());

        final java.util.concurrent.atomic.AtomicInteger done =
                new java.util.concurrent.atomic.AtomicInteger(EdtDispatch.DONE);
        assertFalse(EdtDispatch.tryAbandon(done));
        assertEquals(EdtDispatch.DONE, done.get());
    }

    @Test
    void callAndCallExactPropagateDeferredSemanticScopeFromWorkerThreadToEdt() throws Exception {
        assertFalse(SwingUtilities.isEventDispatchThread());
        final AtomicInteger callRunnerInvocations = new AtomicInteger();
        final AtomicBoolean callConfirmed = new AtomicBoolean();
        final AtomicBoolean callRanOnEdt = new AtomicBoolean();

        final String callResult = DeferredSemanticLifecycleScope.withDeferredSemantic(
                outcome -> {
                    callRunnerInvocations.incrementAndGet();
                    callConfirmed.set(outcome.getAsBoolean());
                },
                () -> EdtDispatch.call("propagated-call", () -> {
                    callRanOnEdt.set(SwingUtilities.isEventDispatchThread());
                    return DeferredSemanticLifecycleScope.enterIfPresent(() -> "ok", "ok"::equals);
                }));

        assertEquals("ok", callResult);
        assertTrue(callRanOnEdt.get(), "call must execute on the EDT");
        assertEquals(1, callRunnerInvocations.get(), "EdtDispatch.call must propagate deferred semantic scope");
        assertTrue(callConfirmed.get());

        // Verify no scope leaked onto the EDT after call completed.
        final AtomicBoolean leakedOnEdt = new AtomicBoolean(false);
        SwingUtilities.invokeAndWait(() -> {
            final AtomicInteger unexpected = new AtomicInteger();
            DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        unexpected.incrementAndGet();
                        return "probe";
                    },
                    value -> true);
            assertEquals(1, unexpected.get());
            // Capture on EDT should be empty.
            leakedOnEdt.set(DeferredSemanticLifecycleScope.capture() != DeferredSemanticLifecycleScope.emptySnapshot());
        });
        assertFalse(leakedOnEdt.get(), "Deferred semantic scope must not leak onto the EDT after call completes");

        final AtomicInteger exactRunnerInvocations = new AtomicInteger();
        final AtomicBoolean exactConfirmed = new AtomicBoolean();
        final String exactResult = DeferredSemanticLifecycleScope.withDeferredSemantic(
                outcome -> {
                    exactRunnerInvocations.incrementAndGet();
                    exactConfirmed.set(outcome.getAsBoolean());
                },
                () -> {
                    try {
                        return EdtDispatch.callExact(
                                "propagated-call-exact",
                                Duration.ofSeconds(5),
                                () -> DeferredSemanticLifecycleScope.enterIfPresent(() -> "exact", "exact"::equals));
                    } catch (Exception failure) {
                        throw new AssertionError(failure);
                    }
                });
        assertEquals("exact", exactResult);
        assertEquals(1, exactRunnerInvocations.get(), "EdtDispatch.callExact must propagate deferred semantic scope");
        assertTrue(exactConfirmed.get());
    }

    @Test
    void postAndRunEventuallyDoNotInheritDeferredSemanticScope() throws Exception {
        assertFalse(SwingUtilities.isEventDispatchThread());
        final AtomicInteger postRunnerInvocations = new AtomicInteger();
        final CountDownLatch postDone = new CountDownLatch(1);
        final AtomicBoolean postExecuted = new AtomicBoolean();

        DeferredSemanticLifecycleScope.withDeferredSemantic(
                outcome -> {
                    postRunnerInvocations.incrementAndGet();
                    outcome.getAsBoolean();
                },
                () -> {
                    EdtDispatch.post("non-inheriting-post", () -> {
                        DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> postExecuted.set(true));
                        postDone.countDown();
                    });
                    return null;
                });
        assertTrue(postDone.await(5, TimeUnit.SECONDS));
        assertTrue(postExecuted.get());
        assertEquals(0, postRunnerInvocations.get(), "EdtDispatch.post must never inherit deferred semantic scope");

        final AtomicInteger eventuallyRunnerInvocations = new AtomicInteger();
        final AtomicBoolean eventuallyExecuted = new AtomicBoolean();
        DeferredSemanticLifecycleScope.withDeferredSemantic(
                outcome -> {
                    eventuallyRunnerInvocations.incrementAndGet();
                    outcome.getAsBoolean();
                },
                () -> {
                    EdtDispatch.runEventually("non-inheriting-eventually", () -> {
                        DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> eventuallyExecuted.set(true));
                    });
                    return null;
                });
        drainEdt();
        assertTrue(eventuallyExecuted.get());
        assertEquals(
                0,
                eventuallyRunnerInvocations.get(),
                "EdtDispatch.runEventually must never inherit deferred semantic scope");
    }

    @Test
    void synchronousDispatchFromWorkerPreservesPreExistingEdtDeferredSemanticScope() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires a Swing dialog nested event pump");
        final AtomicInteger edtScopeClaims = new AtomicInteger();
        final AtomicInteger workerScopeClaims = new AtomicInteger();
        final CountDownLatch modalOpen = new CountDownLatch(1);
        final AtomicReference<javax.swing.JDialog> dialogRef = new AtomicReference<>();
        final AtomicReference<Throwable> edtFailure = new AtomicReference<>();
        final CountDownLatch edtFinished = new CountDownLatch(1);

        SwingUtilities.invokeLater(() -> {
            try {
                DeferredSemanticLifecycleScope.withDeferredSemantic(
                        outcome -> {
                            edtScopeClaims.incrementAndGet();
                            outcome.getAsBoolean();
                        },
                        () -> {
                            final javax.swing.JDialog dialog = new javax.swing.JDialog();
                            dialog.setModal(true);
                            dialog.setSize(1, 1);
                            dialogRef.set(dialog);
                            SwingUtilities.invokeLater(modalOpen::countDown);
                            dialog.setVisible(true);
                            // After nested pump exits, EDT's original deferred scope must still be intact.
                            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                            return null;
                        });
            } catch (Throwable failure) {
                edtFailure.set(failure);
            } finally {
                edtFinished.countDown();
            }
        });

        assertTrue(modalOpen.await(5, TimeUnit.SECONDS), "Modal dialog nested pump should be running");
        try {
            // 1. Worker thread WITH its own scope dispatches synchronously into the nested EDT pump.
            DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        workerScopeClaims.incrementAndGet();
                        outcome.getAsBoolean();
                    },
                    () -> EdtDispatch.call("worker-with-scope-during-modal", () -> {
                        DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                        return null;
                    }));
            assertEquals(1, workerScopeClaims.get(), "Worker scope must be claimed on EDT");
            assertEquals(0, edtScopeClaims.get(), "EDT outer scope must not be claimed by worker dispatch");

            // 2. Worker thread WITHOUT a scope dispatches synchronously into the nested EDT pump.
            EdtDispatch.call("worker-without-scope-during-modal", () -> {
                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                return null;
            });
            assertEquals(0, edtScopeClaims.get(), "Worker dispatch without scope must not claim EDT outer scope");
        } finally {
            EdtDispatch.call("dispose-modal", () -> {
                final javax.swing.JDialog dialog = dialogRef.get();
                if (dialog != null) {
                    dialog.dispose();
                }
                return null;
            });
        }

        assertTrue(edtFinished.await(5, TimeUnit.SECONDS), "EDT outer scope should finish after modal closes");
        assertEquals(null, edtFailure.get(), "EDT outer scope should complete without error");
        assertEquals(1, edtScopeClaims.get(), "EDT outer scope must be restored and claimable after nested dispatches");
    }

    @Test
    void postDeferredAlwaysDefersOnEdtWithCleanEpochAndEmptySemanticScope() throws Exception {
        final AtomicBoolean ranBeforeReturn = new AtomicBoolean();
        final AtomicBoolean ranOnEdt = new AtomicBoolean();
        final AtomicBoolean inEpoch = new AtomicBoolean();
        final AtomicInteger inheritedScopeClaims = new AtomicInteger();
        final CountDownLatch deferredDone = new CountDownLatch(1);
        final java.util.List<String> order = new java.util.concurrent.CopyOnWriteArrayList<>();

        SwingUtilities.invokeAndWait(() -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                outcome -> {
                    inheritedScopeClaims.incrementAndGet();
                    outcome.getAsBoolean();
                },
                () -> {
                    order.add("before-post");
                    EdtDispatch.postDeferred("deferred-on-edt", () -> {
                        order.add("deferred-body");
                        ranOnEdt.set(SwingUtilities.isEventDispatchThread());
                        inEpoch.set(HostReadEpoch.current() != 0L);
                        DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                        deferredDone.countDown();
                    });
                    ranBeforeReturn.set(order.contains("deferred-body"));
                    order.add("after-post");
                    return null;
                }));

        assertTrue(deferredDone.await(5, TimeUnit.SECONDS), "deferred task must run on a subsequent EDT turn");
        assertFalse(ranBeforeReturn.get(), "postDeferred must never execute inline on the EDT");
        assertEquals(java.util.List.of("before-post", "after-post", "deferred-body"), order);
        assertTrue(ranOnEdt.get(), "postDeferred body must execute on the EDT");
        assertTrue(inEpoch.get(), "postDeferred body must run inside a HostReadEpoch");
        assertEquals(0, inheritedScopeClaims.get(), "postDeferred must not inherit outer deferred semantic scope");

        final AtomicLong leakedEpoch = new AtomicLong(-1L);
        SwingUtilities.invokeAndWait(() -> leakedEpoch.set(HostReadEpoch.current()));
        assertEquals(0L, leakedEpoch.get(), "HostReadEpoch must not leak onto the EDT after postDeferred");
    }

    @Test
    void postDeferredRunsOffEdtContainedAndEnqueueScheduledRunsOnEdt() throws Exception {
        assertFalse(SwingUtilities.isEventDispatchThread());
        final CountDownLatch failingDone = new CountDownLatch(1);
        final CountDownLatch subsequentDone = new CountDownLatch(1);
        final AtomicBoolean subsequentRanOnEdt = new AtomicBoolean();

        EdtDispatch.postDeferred("failing-deferred", () -> {
            failingDone.countDown();
            throw new IllegalStateException("expected non-fatal test failure");
        });
        EdtDispatch.enqueueScheduled(() -> {
            subsequentRanOnEdt.set(SwingUtilities.isEventDispatchThread());
            subsequentDone.countDown();
        });

        assertTrue(failingDone.await(5, TimeUnit.SECONDS));
        assertTrue(subsequentDone.await(5, TimeUnit.SECONDS));
        assertTrue(subsequentRanOnEdt.get(), "enqueueScheduled must run on the EDT");
    }

    private static void drainEdt() throws InterruptedException, InvocationTargetException {
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static void await(final CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
