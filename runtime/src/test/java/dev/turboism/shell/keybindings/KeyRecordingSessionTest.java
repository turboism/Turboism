package dev.turboism.shell.keybindings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.KeybindingService;
import dev.turboism.sdk.plugin.Registration;
import java.awt.DefaultKeyboardFocusManager;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JLabel;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link KeyRecordingSession} lifecycle, active-window gating, and idempotent cleanup. */
class KeyRecordingSessionTest {

    @Test
    void activeWindowDispatchesToDelegateAndCloseIsIdempotent() {
        final RecordingFocusManager focusManager = new RecordingFocusManager();
        final TrackingKeybindingService keybindings = new TrackingKeybindingService();
        final AtomicInteger delegated = new AtomicInteger();
        final AtomicInteger closeCallbacks = new AtomicInteger();
        final AtomicBoolean active = new AtomicBoolean(true);

        final KeyRecordingSession session = KeyRecordingSession.start(
                focusManager,
                active::get,
                keybindings,
                event -> {
                    delegated.incrementAndGet();
                    return true;
                },
                closeCallbacks::incrementAndGet);

        assertFalse(session.isClosed());
        assertEquals(1, keybindings.activeSuspensions.get());
        assertEquals(1, focusManager.dispatchers.size());

        final KeyEvent key = new KeyEvent(new JLabel(), KeyEvent.KEY_PRESSED, 0L, 0, KeyEvent.VK_A, 'a');
        assertTrue(session.dispatcher().dispatchKeyEvent(key));
        assertEquals(1, delegated.get());

        // Closing multiple times must release suspension, dispatcher, and callback exactly once
        session.close();
        session.close();
        session.close();

        assertTrue(session.isClosed());
        assertEquals(0, keybindings.activeSuspensions.get());
        assertEquals(1, keybindings.closeCalls.get());
        assertEquals(0, focusManager.dispatchers.size());
        assertEquals(1, focusManager.removals.get());
        assertEquals(1, closeCallbacks.get());

        // Subsequent events dispatched after close pass through untouched
        assertFalse(session.dispatcher().dispatchKeyEvent(key));
        assertEquals(1, delegated.get());
    }

    @Test
    void inactiveTargetWindowPassesEventThroughAndAutoTerminatesSession() {
        final RecordingFocusManager focusManager = new RecordingFocusManager();
        final TrackingKeybindingService keybindings = new TrackingKeybindingService();
        final AtomicInteger delegated = new AtomicInteger();
        final AtomicInteger closeCallbacks = new AtomicInteger();
        final AtomicBoolean active = new AtomicBoolean(true);

        final KeyRecordingSession session = KeyRecordingSession.start(
                focusManager,
                active::get,
                keybindings,
                event -> {
                    delegated.incrementAndGet();
                    return true;
                },
                closeCallbacks::incrementAndGet);

        active.set(false);
        final KeyEvent key = new KeyEvent(new JLabel(), KeyEvent.KEY_PRESSED, 0L, 0, KeyEvent.VK_B, 'b');

        assertFalse(session.dispatcher().dispatchKeyEvent(key), "inactive window must pass key event through");
        assertEquals(0, delegated.get(), "delegate must not run when target window is inactive");
        assertTrue(session.isClosed(), "inactive dispatch must auto-terminate the session");
        assertEquals(0, keybindings.activeSuspensions.get(), "suspension must be released on auto-termination");
        assertEquals(0, focusManager.dispatchers.size(), "dispatcher must be removed on auto-termination");
        assertEquals(1, closeCallbacks.get(), "onClose callback must run once on auto-termination");

        // Explicit close after auto-termination is a no-op
        session.close();
        assertEquals(1, keybindings.closeCalls.get());
        assertEquals(1, closeCallbacks.get());
    }

    @Test
    void dispatcherRegistrationFailureReleasesSuspensionImmediately() {
        final KeyboardFocusManager failingFocusManager = new DefaultKeyboardFocusManager() {
            @Override
            public void addKeyEventDispatcher(final KeyEventDispatcher dispatcher) {
                throw new IllegalStateException("simulated registration failure");
            }
        };
        final TrackingKeybindingService keybindings = new TrackingKeybindingService();

        assertThrows(
                IllegalStateException.class,
                () -> KeyRecordingSession.start(failingFocusManager, () -> true, keybindings, event -> true, null));
        assertEquals(0, keybindings.activeSuspensions.get(), "suspension must not leak if registration fails");
        assertEquals(1, keybindings.closeCalls.get());
    }

    private static final class RecordingFocusManager extends DefaultKeyboardFocusManager {
        final List<KeyEventDispatcher> dispatchers = new ArrayList<>();
        final AtomicInteger removals = new AtomicInteger();

        @Override
        public void addKeyEventDispatcher(final KeyEventDispatcher dispatcher) {
            dispatchers.add(dispatcher);
        }

        @Override
        public void removeKeyEventDispatcher(final KeyEventDispatcher dispatcher) {
            if (dispatchers.remove(dispatcher)) {
                removals.incrementAndGet();
            }
        }
    }

    private static final class TrackingKeybindingService implements KeybindingService {
        final AtomicInteger activeSuspensions = new AtomicInteger();
        final AtomicInteger closeCalls = new AtomicInteger();

        @Override
        public List<Row> snapshot() {
            return List.of();
        }

        @Override
        public void bind(final String rowId, final String keystroke) {}

        @Override
        public void disable(final String rowId) {}

        @Override
        public void reset(final String rowId) {}

        @Override
        public void setNativeStroke(final String rowId, final String nativeStroke) {}

        @Override
        public String addNativeCommand(final String label, final String nativeStroke) {
            return "";
        }

        @Override
        public void removeRow(final String rowId) {}

        @Override
        public void resetAll() {}

        @Override
        public String exportProfileJson() {
            return "{}";
        }

        @Override
        public ProfileImportPreview previewImportProfileJson(final String json) {
            return ProfileImportPreview.empty();
        }

        @Override
        public void importProfileJson(final String json) {}

        @Override
        public Registration suspendInterception() {
            activeSuspensions.incrementAndGet();
            return () -> {
                closeCalls.incrementAndGet();
                activeSuspensions.decrementAndGet();
            };
        }
    }
}
