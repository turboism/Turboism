package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Shared authoring transaction runtime for physics document mutations.
 *
 * <p>Bundles the verified {@link EditorAuthoringWriter}, {@link VerifiedMemberResolver}, and
 * post-commit semantic event publisher so both {@link NativePhysicsBridge} and
 * {@link NativePhysicsSimulatorBridge} admit native Cubism Undo entries, mark the document dirty,
 * refresh model instances, and emit semantic notifications through one contract.</p>
 */
final class PhysicsAuthoringRuntime {

    static final Set<EditorRefreshRequirement> PHYSICS_REFRESH_REQUIREMENTS = EnumSet.of(
            EditorRefreshRequirement.MODEL_INSTANCES,
            EditorRefreshRequirement.CANVAS,
            EditorRefreshRequirement.MARK_DIRTY);

    private static final String ALIAS_SIMPLE_UNDO_CREATE = "cubism.editor-model.simple-undo.create";
    private static final String ALIAS_UNDO_ADD = "cubism.editor-model.undo.add";
    private static final String ALIAS_UNDO_LISTENER_CLASS = "cubism.editor-model.undo-listener.class";
    private static final String ALIAS_UNDO_ADD_LISTENER = "cubism.editor-model.undo.add-listener";

    private final EditorAuthoringWriter authoringWriter;
    private final VerifiedMemberResolver resolver;
    private final BiConsumer<String, String> committedPublisher;

    PhysicsAuthoringRuntime(
            final EditorAuthoringWriter authoringWriter,
            final VerifiedMemberResolver resolver,
            final BiConsumer<String, String> committedPublisher) {
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.committedPublisher = committedPublisher == null ? (subject, label) -> {} : committedPublisher;
    }

    EditorAuthoringWriter authoringWriter() {
        return authoringWriter;
    }

    VerifiedMemberResolver resolver() {
        return resolver;
    }

    void notifyCommitted(final String subjectId, final String label) {
        committedPublisher.accept(subjectId, label);
    }

    /**
     * Admits one native Cubism {@code SimpleUndo} entry into the supplied root edit and attaches a
     * replay listener so Undo/Redo refreshes the physics runtime and model instances.
     */
    void admitSimpleUndo(final Object edit, final String label, final Object undoTarget, final Runnable onUndoReplay) {
        admitSimpleUndo(resolver, edit, label, undoTarget, onUndoReplay);
    }

    static void admitSimpleUndo(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final Object undoTarget,
            final Runnable onUndoReplay) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(edit, "edit");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(undoTarget, "undoTarget");
        Objects.requireNonNull(onUndoReplay, "onUndoReplay");
        final Object undo = resolver.construct(ALIAS_SIMPLE_UNDO_CREATE, label, undoTarget, null);
        EditorAuthoringWrite.requireUndoAccepted(resolver.invoke(ALIAS_UNDO_ADD, edit, undo, Boolean.TRUE), label);
        final Object listener = resolver.createFunctionalProxy(ALIAS_UNDO_LISTENER_CLASS, ignored -> {
            onUndoReplay.run();
            return null;
        });
        resolver.invoke(ALIAS_UNDO_ADD_LISTENER, undo, listener);
    }
}
