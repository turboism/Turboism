package dev.turboism.plugin.pasteinplace.service;

import dev.turboism.plugin.pasteinplace.model.PaletteTree;
import dev.turboism.sdk.cubism.event.EditorClipboardLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Event-driven interceptor for native Cubism Copy/Paste of same-project multi-selections.
 *
 * <p>Subscribes to the SDK's typed {@link EditorClipboardLifecycleEvent} lifecycle: records source
 * positions on {@code Before(COPY)}, clears armed state on {@code Before(CUT)}, arms a pre-paste
 * snapshot on {@code Before(PASTE)}, and repositions every copy when {@code After(PASTE, true)}
 * announces that the native paste settled. Single-object copies, text-field edits, and
 * cross-project pastes pass through untouched.</p>
 */
public final class NativeCopyPasteInterceptor implements Registration {

    private record PendingPaste(
            InPlacePasteService.CopySnapshot snapshot, PaletteTree beforePaste, HistorySnapshot beforeHistory) {}

    private final InPlacePasteService service;
    private final EventBus eventBus;
    private final PluginLogger logger;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicReference<PendingPaste> pendingPaste = new AtomicReference<>();

    private volatile InPlacePasteService.CopySnapshot lastCopySnapshot;
    private volatile Registration beforeSubscription;
    private volatile Registration afterSubscription;

    /**
     * Creates a native copy/paste interceptor.
     *
     * @param service in-place paste service
     * @param eventBus host event bus for clipboard lifecycle events
     * @param logger plugin logger
     */
    public NativeCopyPasteInterceptor(
            final InPlacePasteService service, final EventBus eventBus, final PluginLogger logger) {
        this.service = Objects.requireNonNull(service, "service");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /** Subscribes to runtime-owned native clipboard lifecycle events. */
    public void attach() {
        if (closed.get()) {
            return;
        }
        beforeSubscription = eventBus.subscribe(EditorClipboardLifecycleEvent.Before.class, this::onClipboardBefore);
        afterSubscription = eventBus.subscribe(EditorClipboardLifecycleEvent.After.class, this::onClipboardAfter);
        logger.info("Paste in Place event-driven Copy/Paste interceptor attached");
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        lastCopySnapshot = null;
        pendingPaste.set(null);
        final Registration before = beforeSubscription;
        beforeSubscription = null;
        if (before != null) {
            before.close();
        }
        final Registration after = afterSubscription;
        afterSubscription = null;
        if (after != null) {
            after.close();
        }
    }

    private void onClipboardBefore(final EditorClipboardLifecycleEvent.Before event) {
        if (closed.get() || service.isInternalOperation() || event == null) {
            return;
        }
        switch (event.operation()) {
            case COPY -> onBeforeNativeCopy();
            case CUT -> onBeforeNativeCut();
            case PASTE -> onBeforeNativePaste();
        }
    }

    private void onClipboardAfter(final EditorClipboardLifecycleEvent.After event) {
        if (closed.get() || service.isInternalOperation() || event == null) {
            return;
        }
        if (event.operation() != EditorClipboardLifecycleEvent.Operation.PASTE) {
            return;
        }
        final PendingPaste armed = pendingPaste.getAndSet(null);
        if (armed == null || !event.succeeded()) {
            return;
        }
        service.tryFinishNativePaste(armed.snapshot(), armed.beforePaste(), armed.beforeHistory());
    }

    private void onBeforeNativeCopy() {
        pendingPaste.set(null);
        lastCopySnapshot = service.captureNativeCopy().orElse(null);
    }

    private void onBeforeNativeCut() {
        pendingPaste.set(null);
        lastCopySnapshot = null;
    }

    private void onBeforeNativePaste() {
        final InPlacePasteService.CopySnapshot snapshot = lastCopySnapshot;
        if (snapshot == null) {
            return;
        }
        final Optional<PaletteTree> beforePaste = service.captureBeforeNativePaste(snapshot);
        if (beforePaste.isEmpty()) {
            pendingPaste.set(null);
            return;
        }
        pendingPaste.set(new PendingPaste(snapshot, beforePaste.get(), service.captureHistorySnapshot()));
        logger.info("Paste in Place armed native paste: sources="
                + snapshot.selectedIds().size());
    }
}
