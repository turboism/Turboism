package dev.turboism.adapter.cubism.command;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.Objects;

/**
 * Shared low-level helpers for domain-scoped verified parameterized command executors:
 * pre-mutation selector verification, active modeling-context resolution, and Undo rollback readback.
 */
final class VerifiedCommandSupport {

    private final VerifiedMemberResolver resolver;
    private final String appInstanceAlias;

    VerifiedCommandSupport(final VerifiedMemberResolver resolver, final String appInstanceAlias) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.appInstanceAlias = Objects.requireNonNull(appInstanceAlias, "appInstanceAlias");
    }

    VerifiedMemberResolver resolver() {
        return resolver;
    }

    String appInstanceAlias() {
        return appInstanceAlias;
    }

    Object appInstance() {
        return resolver.invokeStatic(appInstanceAlias);
    }

    Object modelingDocument(final Object viewContext) {
        if (!resolver.isInstance(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW, viewContext)) {
            return null;
        }
        return resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC, viewContext);
    }

    int undoPosition(final Object editMode) {
        final Object undoManager =
                resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_UNDO_MANAGER, editMode);
        return (Integer) resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_UNDO_POS, undoManager);
    }

    /**
     * Closes the transaction and undoes the partial group, then verifies by readback that the
     * Undo position and the edit state are back to the observed originals. Any failure or
     * mismatch throws {@link VerifiedTypedEditorCommandOperations.RollbackFailed}; rollback is
     * never silently best-effort.
     */
    void rollbackEdit(final Object editMode, final int undoPosBefore) {
        Throwable failure = null;
        try {
            resolver.invokeStatic(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_END_EDIT_DEFAULT,
                    editMode,
                    false,
                    null,
                    1,
                    null);
        } catch (RuntimeException endFailure) {
            failure = endFailure;
        }
        try {
            final Object undoManager =
                    resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_UNDO_MANAGER, editMode);
            final int posAfter = (Integer)
                    resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_UNDO_POS, undoManager);
            if (posAfter > undoPosBefore) {
                resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_UNDO, undoManager);
            }
        } catch (RuntimeException undoFailure) {
            failure = failure == null ? undoFailure : failure;
        }
        final boolean posRestored;
        final boolean editingClosed;
        try {
            final Object undoManager =
                    resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_UNDO_MANAGER, editMode);
            posRestored =
                    (Integer) resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_UNDO_POS, undoManager)
                            == undoPosBefore;
            editingClosed = !(Boolean)
                    resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_IS_EDITING, editMode);
        } catch (RuntimeException readbackFailure) {
            failure = failure == null ? readbackFailure : failure;
            throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                    "edit rollback could not be read back", failure);
        }
        if (failure != null || !posRestored || !editingClosed) {
            throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                    "edit rollback unverified: failure=" + failure + " undoPos=" + posRestored + " editingClosed="
                            + editingClosed,
                    failure);
        }
    }

    /**
     * Resolves every selector the operation and its rollback may need BEFORE the first mutation.
     * A missing or drifted alias throws before any host state can change; the caller sanitizes
     * the failure to a closed result.
     */
    void requireResolvable(final String... aliases) {
        requireResolvable(resolver, aliases);
    }

    static void requireResolvable(final VerifiedMemberResolver owner, final String... aliases) {
        for (String alias : aliases) {
            final StaticSelector selector = owner.verifiedSelector(alias);
            switch (selector.kind()) {
                case METHOD -> {
                    if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) != 0) {
                        owner.bindStatic(alias);
                    } else {
                        owner.bind(alias);
                    }
                }
                case FIELD -> {
                    if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
                        throw new IllegalStateException(
                                "instance-field alias is not supported by typed editor commands: " + alias);
                    }
                    owner.readStaticField(alias);
                }
                case CONSTRUCTOR, CLASS -> {
                    try {
                        Class.forName(selector.ownerInternalName().replace('/', '.'), false, owner.hostClassLoader());
                    } catch (ClassNotFoundException | LinkageError failure) {
                        throw new IllegalStateException(
                                "verified host type cannot be loaded for alias " + alias, failure);
                    }
                }
            }
        }
    }

    ModelingContext openModelingContext() {
        final Object viewContext = resolver.invoke(
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT, appInstance());
        if (!resolver.isInstance(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW, viewContext)) {
            throw new VerifiedTypedEditorCommandOperations.InvalidState();
        }
        final Object document =
                resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC, viewContext);
        final Object editMode =
                resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_EDIT_MODE, document);
        if (!resolver.isInstance(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_EDIT_MODE_MAIN, editMode)) {
            throw new VerifiedTypedEditorCommandOperations.InvalidState();
        }
        final Object modelSource =
                resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE, document);
        final Object canvas = resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CANVAS, modelSource);
        final Object model = resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL, viewContext);
        return new ModelingContext(viewContext, document, editMode, modelSource, canvas, model);
    }

    record ModelingContext(
            Object viewContext, Object document, Object editMode, Object modelSource, Object canvas, Object model) {}
}
