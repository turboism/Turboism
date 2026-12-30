package dev.turboism.adapter.cubism.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.edit.EditSessionDialogPrimitives.InvisibleModal;
import dev.turboism.adapter.cubism.edit.EditSessionDialogPrimitives.StatusDialog;
import dev.turboism.adapter.cubism.edit.EditSessionDialogPrimitives.TimerHandle;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Drives {@link EditSessionDialogLock} through fake {@link EditSessionDialogPrimitives} — no real
 * Swing dialog or timer is ever created, so the single 10000ms silent-pulse deadline and
 * disengagement cancellation are exercised deterministically.
 */
final class EditSessionDialogLockTest {

    @Test
    void nonSilentEngageShowsTheStatusDialogImmediatelyWithoutAModal() {
        final Primitives primitives = new Primitives();
        final EditSessionDialogLock lock = new EditSessionDialogLock(
                primitives, new EditSessionUiLockContext(Optional.of(new Object()), () -> {}));

        lock.engage(false);

        // Official: silent=false shows the status dialog at once and never creates the
        // invisible modal interceptor.
        assertEquals(List.of(false), primitives.windowEnabled);
        assertEquals(0, primitives.modalCount.get());
        assertTrue(primitives.status.shown);
        assertTrue(primitives.armedDelays.isEmpty());
    }

    @Test
    void silentEngageShowsTheInvisibleModalAtOnceAndArmsSingleTenSecondDeadline() {
        final Primitives primitives = new Primitives();
        final EditSessionDialogLock lock = new EditSessionDialogLock(
                primitives, new EditSessionUiLockContext(Optional.of(new Object()), () -> {}));

        lock.engage(true);

        assertEquals(List.of(false), primitives.windowEnabled);
        assertTrue(primitives.modal.shown);
        assertFalse(primitives.status.shown);
        assertEquals(List.of(EditSessionDialogLock.SILENT_PULSE_TIMEOUT_MS), primitives.armedDelays);

        // Once the single 10000ms deadline fires, the pulse releases the modal and reveals
        // the status dialog without re-arming any additional timer.
        primitives.fire(EditSessionDialogLock.SILENT_PULSE_TIMEOUT_MS);
        assertTrue(primitives.modal.hidden);
        assertTrue(primitives.modal.disposed);
        assertTrue(primitives.status.shown);
        assertEquals(1, primitives.armedDelays.size(), "deadline must not re-arm");
    }

    @Test
    void endPulseKeepsTheHideFailureAfterDisposeAndStatusShowWhenHideThrows() {
        final Primitives primitives = new Primitives();
        final EditSessionDialogLock lock = new EditSessionDialogLock(
                primitives, new EditSessionUiLockContext(Optional.of(new Object()), () -> {}));
        lock.engage(true);
        final IllegalStateException hideFailure = new IllegalStateException("hide failed");
        final IllegalStateException disposeFailure = new IllegalStateException("dispose failed");
        primitives.modal.hideFailure = hideFailure;
        primitives.modal.disposeFailure = disposeFailure;

        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class, () -> primitives.fire(EditSessionDialogLock.SILENT_PULSE_TIMEOUT_MS));

        assertSame(hideFailure, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(disposeFailure, thrown.getSuppressed()[0]);
        assertTrue(primitives.modal.hidden);
        assertTrue(primitives.modal.disposed);
        assertTrue(primitives.status.shown);
    }

    @Test
    void disengageDuringThePulseReleasesTheModalWithoutRevealingStatus() {
        final Primitives primitives = new Primitives();
        final EditSessionDialogLock lock = new EditSessionDialogLock(
                primitives, new EditSessionUiLockContext(Optional.of(new Object()), () -> {}));
        lock.engage(true);

        lock.disengage();

        assertEquals(List.of(false, true), primitives.windowEnabled);
        assertTrue(primitives.modal.disposed);
        assertFalse(primitives.status.shown);
        assertTrue(primitives.timers.stream().allMatch(FakeTimer::cancelled));

        // A late-firing deadline must not resurrect a disposed dialog.
        primitives.fireAll();
        assertEquals(1, primitives.modal.showCount);
        assertFalse(primitives.status.shown);
    }

    @Test
    void disengageReleasesRemainingResourcesWhenOneReleaseStepFails() {
        final Primitives primitives = new Primitives();
        final EditSessionDialogLock lock = new EditSessionDialogLock(
                primitives, new EditSessionUiLockContext(Optional.of(new Object()), () -> {}));
        lock.engage(true);
        final IllegalStateException disposeFailure = new IllegalStateException("status dispose failed");
        primitives.status.disposeFailure = disposeFailure;

        final RuntimeException thrown = assertThrows(RuntimeException.class, lock::disengage);

        assertSame(disposeFailure, thrown);
        assertTrue(primitives.timers.stream().allMatch(FakeTimer::cancelled));
        assertTrue(primitives.modal.disposed);
        assertEquals(List.of(false, true), primitives.windowEnabled);
    }

    @Test
    void engageIsIdempotentAndDisengageIsSafeWithoutEngage() {
        final Primitives primitives = new Primitives();
        final EditSessionDialogLock lock =
                new EditSessionDialogLock(primitives, new EditSessionUiLockContext(Optional.empty(), () -> {}));

        lock.disengage();
        lock.engage(true);
        lock.engage(true);

        assertEquals(1, primitives.modalCount.get());
        assertEquals(1, primitives.statusCount.get());
        // No window handle: nothing to enable or restore.
        assertTrue(primitives.windowEnabled.isEmpty());
    }

    @Test
    void cancelControlInvokesTheCancelRequest() {
        final Primitives primitives = new Primitives();
        final AtomicBoolean cancelRequested = new AtomicBoolean();
        final EditSessionDialogLock lock = new EditSessionDialogLock(
                primitives, new EditSessionUiLockContext(Optional.empty(), () -> cancelRequested.set(true)));
        lock.engage(false);

        primitives.context.cancelRequest().run();

        assertTrue(cancelRequested.get());
    }

    @Test
    void logAndProgressReachTheStatusDialogWhileEngaged() {
        final Primitives primitives = new Primitives();
        final EditSessionDialogLock lock =
                new EditSessionDialogLock(primitives, new EditSessionUiLockContext(Optional.empty(), () -> {}));

        lock.log("dropped");
        lock.engage(false);
        lock.log("kept");
        lock.progress(0.5);
        lock.disengage();
        lock.log("dropped-too");

        assertEquals(List.of("kept"), primitives.status.logs);
        assertEquals(List.of(0.5), primitives.status.progressValues);
    }

    private static final class Primitives implements EditSessionDialogPrimitives {
        final List<Boolean> windowEnabled = new ArrayList<>();
        final List<Integer> armedDelays = new ArrayList<>();
        final List<FakeTimer> timers = new ArrayList<>();
        final FakeModal modal = new FakeModal();
        final FakeStatus status = new FakeStatus();
        final AtomicInteger modalCount = new AtomicInteger();
        final AtomicInteger statusCount = new AtomicInteger();
        EditSessionUiLockContext context;

        @Override
        public InvisibleModal createInvisibleModal(final EditSessionUiLockContext context) {
            this.context = context;
            modalCount.incrementAndGet();
            return modal;
        }

        @Override
        public StatusDialog createStatusDialog(final EditSessionUiLockContext context) {
            this.context = context;
            statusCount.incrementAndGet();
            return status;
        }

        @Override
        public TimerHandle timer(final int delayMs, final Runnable action) {
            final FakeTimer timer = new FakeTimer(delayMs, action);
            armedDelays.add(delayMs);
            timers.add(timer);
            return timer;
        }

        @Override
        public void setWindowEnabled(final Object window, final boolean enabled) {
            windowEnabled.add(enabled);
        }

        void fire(final int delayMs) {
            // Snapshot: a pulse tick may re-arm the next 100ms timer while firing.
            List.copyOf(timers).stream()
                    .filter(timer -> timer.delayMs == delayMs && !timer.cancelled())
                    .forEach(FakeTimer::fire);
        }

        void fireAll() {
            List.copyOf(timers).forEach(FakeTimer::fire);
        }
    }

    private static final class FakeTimer implements TimerHandle {
        final int delayMs;
        private final Runnable action;
        private boolean cancelled;
        private boolean fired;

        FakeTimer(final int delayMs, final Runnable action) {
            this.delayMs = delayMs;
            this.action = action;
        }

        @Override
        public void cancel() {
            cancelled = true;
        }

        boolean cancelled() {
            return cancelled;
        }

        void fire() {
            if (!cancelled && !fired) {
                fired = true;
                action.run();
            }
        }
    }

    private static final class FakeModal implements InvisibleModal {
        boolean shown;
        boolean hidden;
        boolean disposed;
        int showCount;
        RuntimeException hideFailure;
        RuntimeException disposeFailure;

        @Override
        public void show() {
            shown = true;
            showCount++;
        }

        @Override
        public void hide() {
            hidden = true;
            if (hideFailure != null) {
                throw hideFailure;
            }
        }

        @Override
        public void dispose() {
            disposed = true;
            if (disposeFailure != null) {
                throw disposeFailure;
            }
        }
    }

    private static final class FakeStatus implements StatusDialog {
        boolean shown;
        boolean disposed;
        RuntimeException disposeFailure;
        final List<String> logs = new ArrayList<>();
        final List<Double> progressValues = new ArrayList<>();

        @Override
        public void show() {
            shown = true;
        }

        @Override
        public void log(final String message) {
            logs.add(message);
        }

        @Override
        public void progress(final double value) {
            progressValues.add(value);
        }

        @Override
        public void dispose() {
            disposed = true;
            if (disposeFailure != null) {
                throw disposeFailure;
            }
        }
    }
}
