package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.adapter.cubism.command.export.ImportLifecycleCoordinator;
import dev.turboism.adapter.cubism.editor.history.HistoryLifecycleEvents;
import dev.turboism.adapter.cubism.lifecycle.edit.DeformerShapeLifecycleEvents;
import dev.turboism.adapter.cubism.lifecycle.edit.KeyformEditLifecycleEvents;
import dev.turboism.adapter.cubism.lifecycle.edit.RotationParameterLifecycleEvents;
import java.util.Objects;

/** Owns object-specific and shared semantic lifecycle coordinators for one host session. */
public final class EditorObjectLifecycleCoordinator implements AutoCloseable {
    private final DrawableLifecycleCoordinator drawable;
    private final DeformerLifecycleCoordinator deformer;
    private final SemanticOperationLifecycleCoordinator semantic;
    private final HistoryLifecycleEvents historyEvents = new HistoryLifecycleEvents();
    private final EditorClipboardLifecycleCoordinator clipboardEvents = new EditorClipboardLifecycleCoordinator();
    private final ExportLifecycleCoordinator exportLifecycle = new ExportLifecycleCoordinator();
    private final ImportLifecycleCoordinator importLifecycle = new ImportLifecycleCoordinator();
    private final OwViewerLifecycleEvents owViewerEvents = new OwViewerLifecycleEvents();
    private final DeformerShapeLifecycleEvents deformerShapeEvents = new DeformerShapeLifecycleEvents();
    private final KeyformEditLifecycleEvents keyformEditEvents = new KeyformEditLifecycleEvents();
    private final RotationParameterLifecycleEvents rotationParameterEvents = new RotationParameterLifecycleEvents();

    /** Creates a new {@code EditorObjectLifecycleCoordinator} instance. */
    public EditorObjectLifecycleCoordinator() {
        this(
                new DrawableLifecycleCoordinator(),
                new DeformerLifecycleCoordinator(),
                new SemanticOperationLifecycleCoordinator());
    }

    /**
     * Creates a new {@code EditorObjectLifecycleCoordinator} instance.
     *
     * @param drawable the drawable
     * @param deformer the deformer
     */
    public EditorObjectLifecycleCoordinator(
            final DrawableLifecycleCoordinator drawable, final DeformerLifecycleCoordinator deformer) {
        this(drawable, deformer, new SemanticOperationLifecycleCoordinator());
    }

    /**
     * Creates a new {@code EditorObjectLifecycleCoordinator} instance.
     *
     * @param drawable the drawable
     * @param deformer the deformer
     * @param semantic the semantic
     */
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

    /** @return the shared coordinator for this editor session's import lifecycle. */
    public ImportLifecycleCoordinator importLifecycle() {
        return importLifecycle;
    }

    /** @return the shared publisher for this editor session's OW viewer lifecycle. */
    public OwViewerLifecycleEvents owViewerEvents() {
        return owViewerEvents;
    }

    /** @return the shared publisher for this editor session's deformer-shape lifecycle. */
    public DeformerShapeLifecycleEvents deformerShapeEvents() {
        return deformerShapeEvents;
    }

    /** @return the shared publisher for this editor session's ordinary keyform edit lifecycle. */
    public KeyformEditLifecycleEvents keyformEditEvents() {
        return keyformEditEvents;
    }

    /** @return the shared publisher for this editor session's rotation-parameter structure lifecycle. */
    public RotationParameterLifecycleEvents rotationParameterEvents() {
        return rotationParameterEvents;
    }

    /**
     * Attaches the session event broker to every migrated editor-object family.
     *
     * @param broker the broker
     */
    public void attachEventBroker(final dev.turboism.core.event.RuntimeEventBroker broker) {
        final dev.turboism.core.event.RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        drawable.attachEventBroker(value);
        deformer.attachEventBroker(value);
        semantic.attachEventBroker(value);
        historyEvents.attachEventBroker(value);
        clipboardEvents.attachEventBroker(value);
        exportLifecycle.attachEventBroker(value);
        importLifecycle.attachEventBroker(value);
        owViewerEvents.attachEventBroker(value);
        deformerShapeEvents.attachEventBroker(value);
        keyformEditEvents.attachEventBroker(value);
        rotationParameterEvents.attachEventBroker(value);
    }

    @Override
    public void close() {
        rotationParameterEvents.detachEventBroker();
        keyformEditEvents.detachEventBroker();
        deformerShapeEvents.detachEventBroker();
        importLifecycle.close();
        exportLifecycle.close();
        clipboardEvents.close();
        semantic.close();
        deformer.close();
        drawable.close();
    }
}
