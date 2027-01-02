package dev.turboism.adapter.cubism.editor.object.rename;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorCurrentGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorObjectHierarchyEditSelectorContract;
import dev.turboism.sdk.cubism.model.rename.ObjectRename;
import dev.turboism.ui.host.HostReadEpoch;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;

/**
 * Executes conditional multi-object rename batches across Parts, Deformers, ArtMeshes, and
 * Parameters inside a single native Cubism Editor Undo step with coalesced palette refreshes.
 */
public final class EditorObjectBatchRenameAccess implements AutoCloseable {

    private static final String OPERATION_ID = "cubism.hierarchy.write";
    private static final String SET_NAME_ACTION = "Set Name: ";

    private final VerifiedMemberResolver resolver;
    private final EditorCurrentGuard currentGuard;
    private final EditorAuthoringWriter authoringWriter;
    private GeneratedEditorObjectRenameCallSites handles;

    /**
     * Creates a new multi-object batch rename executor.
     *
     * @param resolver the verified host member resolver
     * @param currentGuard guard verifying the model binding is still active
     * @param authoringWriter authoring transaction writer (may be {@code null} for read-only compositions)
     */
    public EditorObjectBatchRenameAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringWriter authoringWriter) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.currentGuard = Objects.requireNonNull(currentGuard, "currentGuard");
        this.authoringWriter = authoringWriter;
    }

    /**
     * One resolved multi-object rename target in a conditional cross-type batch.
     *
     * @param kind the target object family
     * @param id the stable object identifier
     * @param source the native host source object
     * @param expectedName the expected current name
     * @param replacementName the replacement name
     */
    public record ObjectRenameTarget(
            ObjectRename.Kind kind, String id, Object source, String expectedName, String replacementName) {

        /**
         * Validates that all target fields are non-null.
         *
         * @param kind the target object family
         * @param id the stable object identifier
         * @param source the native host source object
         * @param expectedName the expected current name
         * @param replacementName the replacement name
         */
        public ObjectRenameTarget {
            kind = Objects.requireNonNull(kind, "kind");
            id = Objects.requireNonNull(id, "id");
            source = Objects.requireNonNull(source, "source");
            expectedName = Objects.requireNonNull(expectedName, "expectedName");
            replacementName = Objects.requireNonNull(replacementName, "replacementName");
        }
    }

    /**
     * Applies one conditional multi-object rename batch across Parts, Deformers, ArtMeshes, and
     * Parameters inside a single native Editor Undo step with coalesced palette refreshes.
     *
     * <p>Every target's current name is validated against {@code expectedName} before any mutation.
     * Any mismatch refuses the entire batch with zero mutations and zero Undo entries.</p>
     *
     * @param identity the current model binding identity
     * @param modelSource the model source the objects belong to
     * @param model the model instance the objects belong to
     * @param renames the resolved targets to rename
     * @return how many objects were renamed; zero when every name already matched
     * @throws IllegalStateException when any expected name no longer matches
     */
    public int renameObjects(
            final String identity,
            final Object modelSource,
            final Object model,
            final List<ObjectRenameTarget> renames) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism multi-object rename", () -> renameObjects(identity, modelSource, model, renames));
        }
        if (authoringWriter == null) {
            throw new UnsupportedOperationException(
                    "Editor multi-object renaming requires an active authoring transaction writer.");
        }
        final List<ObjectRenameTarget> batch = List.copyOf(Objects.requireNonNull(renames, "renames"));
        if (batch.isEmpty()) return 0;

        boolean hasControllable = false;
        boolean hasPart = false;
        boolean hasParameter = false;
        for (ObjectRenameTarget target : batch) {
            switch (target.kind()) {
                case DEFORMER, ART_MESH -> hasControllable = true;
                case PART -> hasPart = true;
                case PARAMETER -> hasParameter = true;
            }
        }
        if (hasControllable) {
            requireRenameAuthorized();
        }
        if (hasPart) {
            handles().partSourceLocalName();
            handles().partSourceSetLocalName();
            handles().partSourceCreateUndoForBasicSettings();
            handles().modelSourceUpdateVisibleLockHierarchy();
        }
        if (hasParameter) {
            handles().parameterSourceName();
            handles().parameterSourceSetName();
            handles().simpleUndoCreate();
        }
        currentGuard.requireCurrent(identity, model);

        final ArrayList<ObjectRenameTarget> pending = new ArrayList<>(batch.size());
        for (ObjectRenameTarget target : batch) {
            final String actual = currentObjectName(target);
            if (!actual.equals(target.expectedName())) {
                throw new IllegalStateException(
                        "Editor " + kindLabel(target.kind()) + " name changed since the preview: " + target.id());
            }
            if (!target.replacementName().equals(actual)) {
                pending.add(target);
            }
        }
        if (pending.isEmpty()) return 0;

        boolean pendingControllable = false;
        boolean pendingPart = false;
        boolean pendingParameter = false;
        for (ObjectRenameTarget target : pending) {
            switch (target.kind()) {
                case DEFORMER, ART_MESH -> pendingControllable = true;
                case PART -> pendingPart = true;
                case PARAMETER -> pendingParameter = true;
            }
        }
        final boolean refreshPartsPalette = pendingControllable || pendingPart;
        final boolean updateVisibleLock = pendingPart;
        final boolean refreshParameterPalette = pendingParameter;
        final String action = SET_NAME_ACTION + "Object Batch";

        EditorHostThread.requireHostThread("Cubism multi-object rename");
        HostReadEpoch.noteHostWrite();

        final EnumSet<EditorRefreshRequirement> refreshRequirements = EnumSet.of(
                EditorRefreshRequirement.MODEL_INSTANCES,
                EditorRefreshRequirement.CANVAS,
                EditorRefreshRequirement.MARK_DIRTY);
        if (refreshPartsPalette) {
            refreshRequirements.add(EditorRefreshRequirement.PART_PALETTE);
        }
        if (refreshParameterPalette) {
            refreshRequirements.add(EditorRefreshRequirement.PARAMETER_STRUCTURE);
        }

        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, action)
                .subject("hierarchy:"
                        + Integer.toHexString(
                                System.identityHashCode(pending.get(0).source()))
                        + ":" + action)
                .refusalLabel(action)
                .admit((edit, transactionLabel) -> {
                    Object lastUndo = null;
                    for (ObjectRenameTarget target : pending) {
                        lastUndo = switch (target.kind()) {
                            case DEFORMER, ART_MESH ->
                                admitObjectUndoSnapshot(edit, target.source(), action, kindLabel(target.kind()));
                            case PART -> {
                                final Object partUndo = handles()
                                        .partSourceCreateUndoForBasicSettings()
                                        .invoke(target.source(), action);
                                requireUndoAccepted(edit, partUndo, "Part");
                                yield partUndo;
                            }
                            case PARAMETER -> {
                                final Object paramUndo =
                                        handles().simpleUndoCreate().construct(action, target.source(), null);
                                requireUndoAccepted(edit, paramUndo, "Parameter");
                                yield paramUndo;
                            }
                        };
                    }
                    final Object app = handles().appControllerInstance().invokeStatic();
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                if (updateVisibleLock) {
                                    handles()
                                            .modelSourceUpdateVisibleLockHierarchy()
                                            .invoke(modelSource);
                                }
                                handles().modelSourceUpdateInstances().invoke(modelSource);
                                if (refreshPartsPalette) {
                                    refreshPartPalette(app);
                                }
                                if (refreshParameterPalette) {
                                    final Object completePack = handles()
                                            .appControllerCompletePack()
                                            .invoke(app);
                                    if (completePack != null) {
                                        handles()
                                                .completePackUpdateParameterPalette()
                                                .invoke(completePack, Boolean.TRUE);
                                        if (!refreshPartsPalette) {
                                            handles()
                                                    .completePackRepaintCanvas()
                                                    .invoke(completePack, Boolean.TRUE);
                                        }
                                    }
                                }
                                return null;
                            });
                    handles().undoAddListener().invoke(lastUndo, listener);
                })
                .mutate(() -> {
                    for (ObjectRenameTarget target : pending) {
                        switch (target.kind()) {
                            case DEFORMER, ART_MESH ->
                                handles()
                                        .parameterControllableSourceSetLocalName()
                                        .invoke(target.source(), target.replacementName());
                            case PART ->
                                handles().partSourceSetLocalName().invoke(target.source(), target.replacementName());
                            case PARAMETER ->
                                handles().parameterSourceSetName().invoke(target.source(), target.replacementName());
                        }
                    }
                    if (updateVisibleLock) {
                        handles().modelSourceUpdateVisibleLockHierarchy().invoke(modelSource);
                    }
                })
                .verifyApplied(() -> {
                    for (ObjectRenameTarget target : pending) {
                        if (!target.replacementName().equals(currentObjectName(target))) {
                            return false;
                        }
                    }
                    return true;
                })
                .refresh(refreshRequirements)
                .build());
        return pending.size();
    }

    @Override
    public void close() {
        final GeneratedEditorObjectRenameCallSites bound = handles;
        handles = null;
        if (bound != null) {
            bound.close();
        }
    }

    private GeneratedEditorObjectRenameCallSites handles() {
        GeneratedEditorObjectRenameCallSites bound = handles;
        if (bound == null) {
            bound = GeneratedEditorObjectRenameCallSites.bind(resolver);
            handles = bound;
        }
        return bound;
    }

    private void requireRenameAuthorized() {
        if (!resolver.authorizesFeature(
                EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectHierarchyEditSelectorContract.RENAME_CAPABILITY_ID,
                EditorObjectHierarchyEditSelectorContract.RENAME_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor object renaming is unavailable without exact verified host evidence.");
        }
    }

    private Object admitObjectUndoSnapshot(
            final Object edit, final Object objectSource, final String transactionLabel, final String operation) {
        final Object handler = handles().parameterControllableSourceHandler().invoke(objectSource);
        if (!handles().parameterControllableHandlerClass().isInstance(handler)) {
            throw new IllegalStateException("Editor object Undo handler is unavailable.");
        }
        final Object objectUndo =
                handles().parameterControllableHandlerCreateUndoForAllEdit().invoke(handler, transactionLabel);
        requireUndoAccepted(edit, objectUndo, operation);
        return objectUndo;
    }

    private void requireUndoAccepted(final Object edit, final Object undo, final String operation) {
        final Object accepted = handles().undoAdd().invoke(edit, undo, Boolean.TRUE);
        if (!(accepted instanceof Boolean value) || !value) {
            throw new IllegalStateException("Cubism rejected the " + operation + " Undo entry.");
        }
    }

    private void refreshPartPalette(final Object app) {
        final Object completePack = handles().appControllerCompletePack().invoke(app);
        handles().completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE);
        handles().completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
    }

    private String currentObjectName(final ObjectRenameTarget target) {
        final Object raw =
                switch (target.kind()) {
                    case DEFORMER, ART_MESH ->
                        handles().parameterControllableSourceLocalName().invoke(target.source());
                    case PART -> handles().partSourceLocalName().invoke(target.source());
                    case PARAMETER -> handles().parameterSourceName().invoke(target.source());
                };
        if (raw == null) {
            return target.id();
        }
        if (!(raw instanceof String name)) {
            throw new IllegalStateException("Editor " + kindLabel(target.kind()) + " display name is invalid.");
        }
        return name.isBlank() ? target.id() : name;
    }

    private static String kindLabel(final ObjectRename.Kind kind) {
        return switch (kind) {
            case PART -> "Part";
            case DEFORMER -> "Deformer";
            case ART_MESH -> "Drawable";
            case PARAMETER -> "Parameter";
        };
    }
}
