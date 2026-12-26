package dev.turboism.sdk.cubism.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.event.CancellableEvent;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Locks the synchronous veto contract of the history, clipboard and texture-atlas hook families.
 *
 * <p>Each family publishes one {@code BeforeVeto} state that is a {@link CancellableEvent}: the
 * first non-blank reason wins, later calls are ignored, and any cancellation attempted outside the
 * Runtime-owned callback scope — after it closed or from another thread — fails loudly instead of
 * silently mutating a retained event.</p>
 */
final class HookFamilyBeforeVetoContractTest {

    @Test
    void historyBeforeVetoKeepsTheFirstReasonAndExposesItsKind() {
        try (HistoryLifecycleEvent.BeforeVeto.Callback callback =
                HistoryLifecycleEvent.BeforeVeto.openCallback(HistoryLifecycleEvent.Kind.MOVE_TO, Optional.of(2))) {
            final HistoryLifecycleEvent.BeforeVeto event = callback.event();
            assertTrue(event instanceof CancellableEvent);
            assertEquals(HistoryLifecycleEvent.Kind.MOVE_TO, event.kind());
            assertEquals(Optional.of(2), event.targetPosition());
            assertFalse(event.isCancelled());

            event.cancel("first");
            event.cancel("second");

            assertTrue(event.isCancelled());
            assertEquals(Optional.of("first"), event.cancellationReason());
        }
    }

    @Test
    void clipboardBeforeVetoKeepsTheFirstReasonAndExposesItsOperation() {
        try (EditorClipboardLifecycleEvent.BeforeVeto.Callback callback =
                EditorClipboardLifecycleEvent.BeforeVeto.openCallback(EditorClipboardLifecycleEvent.Operation.PASTE)) {
            final EditorClipboardLifecycleEvent.BeforeVeto event = callback.event();
            assertTrue(event instanceof CancellableEvent);
            assertEquals(EditorClipboardLifecycleEvent.Operation.PASTE, event.operation());

            event.cancel("first");
            event.cancel("second");

            assertEquals(Optional.of("first"), event.cancellationReason());
        }
    }

    @Test
    void textureAtlasBeforeVetoKeepsTheFirstReasonAndExposesItsAlgorithm() {
        try (TextureAtlasLifecycleEvent.BeforeVeto.Callback callback =
                TextureAtlasLifecycleEvent.BeforeVeto.openCallback(
                        TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, Optional.of("polygon"))) {
            final TextureAtlasLifecycleEvent.BeforeVeto event = callback.event();
            assertTrue(event instanceof CancellableEvent);
            assertEquals(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, event.operation());
            assertEquals(Optional.of("polygon"), event.algorithmId());

            event.cancel("first");

            assertEquals(Optional.of("first"), event.cancellationReason());
        }
    }

    @Test
    void cancellationOutsideTheCallbackScopeFailsLoudly() {
        final HistoryLifecycleEvent.BeforeVeto.Callback history =
                HistoryLifecycleEvent.BeforeVeto.openCallback(HistoryLifecycleEvent.Kind.UNDO, Optional.empty());
        final HistoryLifecycleEvent.BeforeVeto historyEvent = history.event();
        history.close();

        assertThrows(IllegalStateException.class, () -> historyEvent.cancel("too late"));
        assertThrows(IllegalStateException.class, history::event);

        final EditorClipboardLifecycleEvent.BeforeVeto.Callback clipboard =
                EditorClipboardLifecycleEvent.BeforeVeto.openCallback(EditorClipboardLifecycleEvent.Operation.CUT);
        final EditorClipboardLifecycleEvent.BeforeVeto clipboardEvent = clipboard.event();
        clipboard.close();
        assertThrows(IllegalStateException.class, () -> clipboardEvent.cancel("too late"));

        final TextureAtlasLifecycleEvent.BeforeVeto.Callback atlas = TextureAtlasLifecycleEvent.BeforeVeto.openCallback(
                TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT, Optional.empty());
        final TextureAtlasLifecycleEvent.BeforeVeto atlasEvent = atlas.event();
        atlas.close();
        assertThrows(IllegalStateException.class, () -> atlasEvent.cancel("too late"));
    }

    @Test
    void cancellationFromAnotherThreadFailsLoudly() {
        try (EditorClipboardLifecycleEvent.BeforeVeto.Callback callback =
                EditorClipboardLifecycleEvent.BeforeVeto.openCallback(EditorClipboardLifecycleEvent.Operation.COPY)) {
            final EditorClipboardLifecycleEvent.BeforeVeto event = callback.event();
            final IllegalStateException[] failure = new IllegalStateException[1];
            final Thread other = new Thread(() -> {
                try {
                    event.cancel("cross-thread");
                } catch (final IllegalStateException expected) {
                    failure[0] = expected;
                }
            });
            other.start();
            try {
                other.join();
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }

            assertTrue(failure[0] != null, "a cross-thread cancel must be rejected");
            assertFalse(event.isCancelled());
        }
    }

    @Test
    void aBlankReasonIsRejectedWithoutRetainingACancellation() {
        try (TextureAtlasLifecycleEvent.BeforeVeto.Callback callback =
                TextureAtlasLifecycleEvent.BeforeVeto.openCallback(
                        TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT, Optional.empty())) {
            final TextureAtlasLifecycleEvent.BeforeVeto event = callback.event();

            assertThrows(IllegalArgumentException.class, () -> event.cancel("   "));
            assertThrows(NullPointerException.class, () -> event.cancel(null));
            assertFalse(event.isCancelled());

            event.cancel("locked");
            assertTrue(event.isCancelled());
        }
    }
}
