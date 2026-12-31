package dev.turboism.adapter.cubism.editor.physics;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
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
public final class PhysicsAuthoringRuntime {

    /** Default refresh requirements for physics authoring mutations. */
    public static final Set<EditorRefreshRequirement> PHYSICS_REFRESH_REQUIREMENTS = EnumSet.of(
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
    private final EditorModelGuard modelGuard;

    /**
     * Creates a physics authoring transaction runtime.
     *
     * @param authoringWriter verified authoring transaction writer
     * @param resolver verified member resolver for the editor model slice
     * @param committedPublisher optional post-commit semantic event publisher
     */
    public PhysicsAuthoringRuntime(
            final EditorAuthoringWriter authoringWriter,
            final VerifiedMemberResolver resolver,
            final BiConsumer<String, String> committedPublisher) {
        this(authoringWriter, resolver, committedPublisher, null);
    }

    /**
     * Creates a physics authoring transaction runtime with an optional active-model guard.
     *
     * @param authoringWriter verified authoring transaction writer
     * @param resolver verified member resolver for the editor model slice
     * @param committedPublisher optional post-commit semantic event publisher
     * @param modelGuard optional guard verifying the target model is still active
     */
    public PhysicsAuthoringRuntime(
            final EditorAuthoringWriter authoringWriter,
            final VerifiedMemberResolver resolver,
            final BiConsumer<String, String> committedPublisher,
            final EditorModelGuard modelGuard) {
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.committedPublisher = committedPublisher == null ? (subject, label) -> {} : committedPublisher;
        this.modelGuard = modelGuard;
    }

    /**
     * Asserts that {@code expectedModel} is still the active model for {@code expectedIdentity}
     * when a model guard is attached.
     *
     * @param expectedIdentity expected logical model identity
     * @param expectedModel expected native model instance
     */
    public void requireCurrentModel(final String expectedIdentity, final Object expectedModel) {
        if (modelGuard != null) {
            modelGuard.requireCurrent(expectedIdentity, expectedModel);
        }
    }

    /**
     * Returns the underlying authoring writer.
     *
     * @return the authoring writer
     */
    public EditorAuthoringWriter authoringWriter() {
        return authoringWriter;
    }

    /**
     * Returns the verified member resolver.
     *
     * @return the verified member resolver
     */
    public VerifiedMemberResolver resolver() {
        return resolver;
    }

    /**
     * Publishes a post-commit semantic notification.
     *
     * @param subjectId semantic subject identifier
     * @param label committed action label
     */
    public void notifyCommitted(final String subjectId, final String label) {
        committedPublisher.accept(subjectId, label);
    }

    /**
     * Admits one native Cubism {@code SimpleUndo} entry into the supplied root edit and attaches a
     * replay listener so Undo/Redo refreshes the physics runtime and model instances.
     *
     * @param edit native root undo edit object
     * @param label human-readable undo label
     * @param undoTarget native undo target object
     * @param onUndoReplay callback invoked on Undo/Redo replay
     */
    public void admitSimpleUndo(
            final Object edit, final String label, final Object undoTarget, final Runnable onUndoReplay) {
        admitSimpleUndo(resolver, edit, label, undoTarget, onUndoReplay);
    }

    /**
     * Admits one native Cubism {@code SimpleUndo} entry using an explicit resolver.
     *
     * @param resolver verified member resolver
     * @param edit native root undo edit object
     * @param label human-readable undo label
     * @param undoTarget native undo target object
     * @param onUndoReplay callback invoked on Undo/Redo replay
     */
    public static void admitSimpleUndo(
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
        try (GeneratedEditorPhysicsCallSites handles = GeneratedEditorPhysicsCallSites.bind(resolver)) {
            final Object undo = handles.simpleUndoCreate().construct(label, undoTarget, null);
            EditorAuthoringWrite.requireUndoAccepted(handles.undoAdd().invoke(edit, undo, Boolean.TRUE), label);
            final Object listener = resolver.createFunctionalProxy(ALIAS_UNDO_LISTENER_CLASS, ignored -> {
                onUndoReplay.run();
                return null;
            });
            handles.undoAddListener().invoke(undo, listener);
        }
    }
}
