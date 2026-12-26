package dev.turboism.sdk.cubism.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.event.CancellableEvent;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class BeforeVetoLifecycleEventTest {

    @Test
    void historyBeforeVetoEnforcesScopeCrossThreadAndFirstReason() throws Exception {
        final HistoryLifecycleEvent.BeforeVeto.Callback callback =
                HistoryLifecycleEvent.BeforeVeto.openCallback(HistoryLifecycleEvent.Kind.UNDO, Optional.of(3));
        final HistoryLifecycleEvent.BeforeVeto event = callback.event();
        assertTrue(event instanceof CancellableEvent);
        assertEquals(HistoryLifecycleEvent.Kind.UNDO, event.kind());
        assertEquals(Optional.of(3), event.targetPosition());
        assertFalse(event.isCancelled());
        assertEquals(Optional.empty(), event.cancellationReason());

        // Cross-thread cancellation must throw IllegalStateException.
        final AtomicReference<Throwable> crossThreadError = new AtomicReference<>();
        final Thread other = new Thread(() -> {
            try {
                event.cancel("wrong-thread");
            } catch (Throwable t) {
                crossThreadError.set(t);
            }
        });
        other.start();
        other.join();
        assertTrue(crossThreadError.get() instanceof IllegalStateException);
        assertFalse(event.isCancelled());

        // First reason wins.
        event.cancel("first-reason");
        event.cancel("second-reason");
        assertTrue(event.isCancelled());
        assertEquals(Optional.of("first-reason"), event.cancellationReason());

        // After closing the scope, cancel() must fail.
        callback.close();
        assertThrows(IllegalStateException.class, () -> event.cancel("late"));
        assertTrue(event.isCancelled());
        assertEquals(Optional.of("first-reason"), event.cancellationReason());
    }

    @Test
    void clipboardBeforeVetoEnforcesScopeCrossThreadAndFirstReason() throws Exception {
        final EditorClipboardLifecycleEvent.BeforeVeto.Callback callback =
                EditorClipboardLifecycleEvent.BeforeVeto.openCallback(EditorClipboardLifecycleEvent.Operation.PASTE);
        final EditorClipboardLifecycleEvent.BeforeVeto event = callback.event();
        assertTrue(event instanceof CancellableEvent);
        assertEquals(EditorClipboardLifecycleEvent.Operation.PASTE, event.operation());
        assertFalse(event.isCancelled());
        assertEquals(Optional.empty(), event.cancellationReason());

        final AtomicReference<Throwable> crossThreadError = new AtomicReference<>();
        final Thread other = new Thread(() -> {
            try {
                event.cancel("wrong-thread");
            } catch (Throwable t) {
                crossThreadError.set(t);
            }
        });
        other.start();
        other.join();
        assertTrue(crossThreadError.get() instanceof IllegalStateException);
        assertFalse(event.isCancelled());

        event.cancel("blocked-paste");
        event.cancel("ignored-second");
        assertTrue(event.isCancelled());
        assertEquals(Optional.of("blocked-paste"), event.cancellationReason());

        callback.close();
        assertThrows(IllegalStateException.class, () -> event.cancel("after-close"));
    }

    @Test
    void textureAtlasBeforeVetoEnforcesScopeCrossThreadAndFirstReason() throws Exception {
        final TextureAtlasLifecycleEvent.BeforeVeto.Callback callback =
                TextureAtlasLifecycleEvent.BeforeVeto.openCallback(
                        TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT, Optional.of("native"));
        final TextureAtlasLifecycleEvent.BeforeVeto event = callback.event();
        assertTrue(event instanceof CancellableEvent);
        assertEquals(TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT, event.operation());
        assertEquals(Optional.of("native"), event.algorithmId());
        assertFalse(event.isCancelled());
        assertEquals(Optional.empty(), event.cancellationReason());

        final AtomicReference<Throwable> crossThreadError = new AtomicReference<>();
        final Thread other = new Thread(() -> {
            try {
                event.cancel("wrong-thread");
            } catch (Throwable t) {
                crossThreadError.set(t);
            }
        });
        other.start();
        other.join();
        assertTrue(crossThreadError.get() instanceof IllegalStateException);
        assertFalse(event.isCancelled());

        event.cancel("locked-atlas");
        event.cancel("ignored-second");
        assertTrue(event.isCancelled());
        assertEquals(Optional.of("locked-atlas"), event.cancellationReason());

        callback.close();
        assertThrows(IllegalStateException.class, () -> event.cancel("after-close"));
    }
}
