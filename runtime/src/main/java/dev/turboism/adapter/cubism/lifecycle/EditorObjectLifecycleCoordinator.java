package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.adapter.cubism.editor.history.HistoryLifecycleEvents;
import dev.turboism.adapter.cubism.editor.ow.OwViewerLifecycleEvents;
import java.util.Objects;

/** Owns object-specific and shared semantic lifecycle coordinators for one host session. */
public final class EditorObjectLifecycleCoordinator implements AutoCloseable {
    private final DrawableLifecycleCoordinator drawable;
    private final DeformerLifecycleCoordinator deformer;
    private final SemanticOperationLifecycleCoordinator semantic;
    private final HistoryLifecycleEvents historyEvents = new HistoryLifecycleEvents();
    private final EditorClipboardLifecycleCoordinator clipboardEvents = new EditorClipboardLifecycleCoordinator();
    private final ExportLifecycleCoordinator exportLifecycle = new ExportLifecycleCoordinator();
    private final OwViewerLifecycleEvents owViewerEvents = new OwViewerLifecycleEvents();

    public EditorObjectLifecycleCoordinator() {
        this(
                new DrawableLifecycleCoordinator(),
                new DeformerLifecycleCoordinator(),
                new SemanticOperationLifecycleCoordinator());
    }

    public EditorObjectLifecycleCoordinator(
            final DrawableLifecycleCoordinator drawable, final DeformerLifecycleCoordinator deformer) {
        this(drawable, deformer, new SemanticOperationLifecycleCoordinator());
    }

    public EditorObjectLifecycleCoordinator(
            final DrawableLifecycleCoordinator drawable,
            final DeformerLifecycleCoordinator deformer,
            final SemanticOperationLifecycleCoordinator semantic) {
        this.drawable = Objects.requireNonNull(drawable, "drawable");
        this.deformer = Objects.requireNonNull(deformer, "deformer");
        this.semantic = Objects.requireNonNull(semantic, "semantic");
    }

    /** @return the ArtMesh write coordinator owned by this session. */
    public DrawableLifecycleCoordinator drawable() {
        return drawable;
    }
    /** @return the Warp and Rotation Deformer write coordinator owned by this session. */
    public DeformerLifecycleCoordinator deformer() {
        return deformer;
    }
    /** @return the coordinator for semantic operations shared across editor object kinds. */
    public SemanticOperationLifecycleCoordinator semantic() {
        return semantic;
    }

    /** @return the shared publisher for this editor session's history lifecycle. */
    public HistoryLifecycleEvents historyEvents() {
        return historyEvents;
    }

    /** @return the shared publisher for this editor session's native clipboard lifecycle. */
    public EditorClipboardLifecycleCoordinator clipboardEvents() {
        return clipboardEvents;
    }

    /** @return the shared coordinator for this editor session's export lifecycle. */
    public ExportLifecycleCoordinator exportLifecycle() {
        return exportLifecycle;
    }

    /** @return the shared publisher for this editor session's OW viewer lifecycle. */
    public OwViewerLifecycleEvents owViewerEvents() {
        return owViewerEvents;
    }

    /** Attaches the session event broker to every migrated editor-object family. */
    public void attachEventBroker(final dev.turboism.core.event.RuntimeEventBroker broker) {
        final dev.turboism.core.event.RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        drawable.attachEventBroker(value);
        deformer.attachEventBroker(value);
        semantic.attachEventBroker(value);
        historyEvents.attachEventBroker(value);
        clipboardEvents.attachEventBroker(value);
        exportLifecycle.attachEventBroker(value);
        owViewerEvents.attachEventBroker(value);
    }

    @Override
    public void close() {
        clipboardEvents.close();
        semantic.close();
        deformer.close();
        drawable.close();
    }
}
