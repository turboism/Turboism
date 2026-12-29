package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationResourceSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAnimationSceneOperationSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncBakeSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerGroupBlendSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerTimelineSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorTemporaryMotionSyncReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorTemporaryMotionSyncWriteSelectorContract;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationFrameIndexType;
import dev.turboism.sdk.cubism.model.AnimationTargetVersion;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Verified host plumbing shared by the animation timeline projection in
 * {@link EditorAnimationTimelineAccess}.
 *
 * <p>Read admission, host value decoding, live-scene resolution, and the native
 * {@code ACEditMode} undo envelope live here so the projection classes and the access that builds
 * them cannot drift apart: writes require the timeline edit capability and run as
 * {@code beginEdit} → {@code SimpleUndo} snapshot → {@code GroupUndo.addEdit} → mutation →
 * {@code endEdit}.</p>
 */
final class EditorTimelineAccessCore implements AutoCloseable {

    private static final String SCENE_DOCUMENT_CURRENT_EDIT_MODE =
            "cubism.editor-model.scene-document.current-edit-mode";
    private static final String SCENE_DOCUMENT_COMPLETE_PACK = "cubism.editor-model.scene-document.complete-pack";
    static final String EDIT_MODE_BASE_BEGIN = "cubism.editor-model.edit-mode-base.begin";
    private static final String EDIT_MODE_BASE_END = "cubism.editor-model.edit-mode-base.end";
    private static final String LAMBDA_UNDO_CREATE = "cubism.editor-model.lambda-undo.create";
    private static final String UNDO_ADD = "cubism.editor-model.undo.add";
    private static final String UNDO_ADD_LISTENER = "cubism.editor-model.undo.add-listener";
    private static final String UNDO_GROUP_UNDO = "cubism.editor-model.undo.group-undo";
    static final String UNDO_LISTENER_CLASS = "cubism.editor-model.undo-listener.class";
    private static final String COMPLETE_PACK_UPDATE_PROJECT = "cubism.editor-model.complete-pack.update-project";
    private static final String COMPLETE_PACK_REPAINT_CANVAS = "cubism.editor-model.complete-pack.repaint-canvas";
    private static final String SCENE_DOCUMENT_UPDATE_MODIFIED = "cubism.editor-model.scene-document.update-modified";
    private static final List<String> LAMBDA_UNDO_ENVELOPE_ALIASES = List.of(
            SCENE_DOCUMENT_CURRENT_EDIT_MODE,
            SCENE_DOCUMENT_COMPLETE_PACK,
            EDIT_MODE_BASE_BEGIN,
            EDIT_MODE_BASE_END,
            LAMBDA_UNDO_CREATE,
            UNDO_ADD,
            UNDO_ADD_LISTENER,
            UNDO_GROUP_UNDO,
            UNDO_LISTENER_CLASS,
            COMPLETE_PACK_UPDATE_PROJECT,
            COMPLETE_PACK_REPAINT_CANVAS,
            SCENE_DOCUMENT_UPDATE_MODIFIED);

    final VerifiedMemberResolver resolver;

    private final EditorModelGuard modelGuard;
    private final String identity;
    private final Object model;
    private final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
            authoringCoordinator;
    private final PhysicsAuthoringRuntime physicsAuthoringRuntime;
    private final Supplier<EditorTimelineCallSites> sharedHandles;
    private final ThreadLocal<EditorTimelineCallSites> undoCallbackHandles = new ThreadLocal<>();
    private volatile EditorTimelineCallSites callSites;
    private volatile boolean closed;

    EditorTimelineAccessCore(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                    authoringCoordinator) {
        this(resolver, modelGuard, identity, model, authoringCoordinator, null, null);
    }

    EditorTimelineAccessCore(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                    authoringCoordinator,
            final PhysicsAuthoringRuntime physicsAuthoringRuntime) {
        this(resolver, modelGuard, identity, model, authoringCoordinator, physicsAuthoringRuntime, null);
    }

    EditorTimelineAccessCore(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                    authoringCoordinator,
            final Supplier<EditorTimelineCallSites> sharedHandles) {
        this(resolver, modelGuard, identity, model, authoringCoordinator, null, sharedHandles);
    }

    EditorTimelineAccessCore(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                    authoringCoordinator,
            final PhysicsAuthoringRuntime physicsAuthoringRuntime,
            final Supplier<EditorTimelineCallSites> sharedHandles) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.identity = Objects.requireNonNull(identity, "identity");
        this.model = Objects.requireNonNull(model, "model");
        this.authoringCoordinator = authoringCoordinator;
        this.physicsAuthoringRuntime = physicsAuthoringRuntime;
        this.sharedHandles = sharedHandles;
    }

    EditorTimelineCallSites handles() {
        final EditorTimelineCallSites callbackHandles = undoCallbackHandles.get();
        if (callbackHandles != null) {
            return callbackHandles;
        }
        if (closed) {
            throw new IllegalStateException("EditorTimelineAccessCore is closed.");
        }
        if (sharedHandles != null) {
            return sharedHandles.get();
        }
        EditorTimelineCallSites current = callSites;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("EditorTimelineAccessCore is closed.");
            }
            current = callSites;
            if (current == null) {
                current = EditorTimelineCallSites.bind(resolver);
                callSites = current;
            }
            return current;
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        final EditorTimelineCallSites current = callSites;
        callSites = null;
        if (current != null) {
            current.close();
        }
    }

    EditorModelGuard modelGuard() {
        return modelGuard;
    }

    EditorModelGuard sceneDocumentGuard(final Object fileContent, final Object sceneSource) {
        Objects.requireNonNull(fileContent, "fileContent");
        Objects.requireNonNull(sceneSource, "sceneSource");
        return (expectedIdentity, expectedModel) -> {
            if (!identity.equals(expectedIdentity) || model != expectedModel) {
                throw new IllegalStateException(
                        "Cubism animation scene reference is stale for the bound Editor model.");
            }
            sceneDocument(fileContent, sceneSource);
        };
    }

    String identity() {
        return identity;
    }

    Object model() {
        return model;
    }

    dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator authoringCoordinator() {
        return authoringCoordinator;
    }

    PhysicsAuthoringRuntime physicsAuthoringRuntime() {
        return physicsAuthoringRuntime;
    }

    PhysicsAuthoringRuntime sceneParameterControllerRuntime(final Object fileContent, final Object sceneSource) {
        Objects.requireNonNull(fileContent, "fileContent");
        Objects.requireNonNull(sceneSource, "sceneSource");
        final SceneDocumentAuthoringWriter writer = new SceneDocumentAuthoringWriter(this, fileContent, sceneSource);
        return new PhysicsAuthoringRuntime(writer, resolver, (subjectId, label) -> {
            if (physicsAuthoringRuntime != null) {
                physicsAuthoringRuntime.notifyCommitted(subjectId, label);
            }
        });
    }

    void refreshCompletePack(final Object completePack) {
        if (completePack == null) {
            return;
        }
        handles().editLifecycle().completePackUpdateProject().invoke(completePack);
        handles().editLifecycle().completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
    }

    void refreshAndMarkSceneDocumentModified(final Object sceneDocument, final Object completePack) {
        refreshCompletePack(completePack);
        handles().editLifecycle().sceneDocumentUpdateModified().invoke(sceneDocument);
    }

    void refreshAndMarkSceneDocumentForSource(final Object fileContent, final Object sceneSource) {
        final Object sceneDocument = sceneDocument(fileContent, sceneSource);
        final Object completePack =
                handles().editLifecycle().sceneDocumentCompletePack().invoke(sceneDocument);
        refreshAndMarkSceneDocumentModified(sceneDocument, completePack);
    }

    void requireCurrent() {
        modelGuard.requireCurrent(identity, model);
    }

    boolean writeAuthorized() {
        return resolver.authorizesFeature(
                EditorAnimationTimelineEditSelectorContract.ADAPTER_SLICE_ID,
                EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID,
                EditorAnimationTimelineEditSelectorContract.WRITE_REQUIRED_ALIASES);
    }

    boolean setValueCurveFastPathAuthorized() {
        return resolver.authorizesFeature(
                EditorAnimationTimelineEditSelectorContract.ADAPTER_SLICE_ID,
                EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID,
                EditorAnimationTimelineEditSelectorContract.SET_VALUE_CURVE_EXTENSION_ALIASES);
    }

    static boolean hasLambdaUndoEnvelopeAliases(final VerifiedMemberResolver resolver) {
        if (resolver == null) {
            return false;
        }
        for (final String alias : LAMBDA_UNDO_ENVELOPE_ALIASES) {
            if (!resolver.hasAlias(alias)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Writes one float keyframe value and curve type inside the caller's active {@code ACEditMode}
     * undo envelope, using the single-call host fast path when verified and composing
     * {@code attr.set-value-auto} + {@code mutable-sequence.set-curve-type} otherwise.
     */
    void setFloatKeyframeWithCurveType(
            final Object attribute, final int frame, final double value, final Object curveConstant) {
        if (setValueCurveFastPathAuthorized()) {
            handles().trackCurve().attrFSetValueCurve().invoke(attribute, frame, value, curveConstant);
            return;
        }
        final Object sequence = mutableSequence(attribute);
        if (sequence == null) {
            throw new IllegalStateException("Editor animation attribute sequence is not mutable.");
        }
        handles().trackCurve().attrSetValueAuto().invoke(attribute, frame, value);
        handles().trackCurve().mutableSequenceSetCurveType().invoke(sequence, frame, curveConstant);
    }

    void requireWriteAuthorization() {
        if (!writeAuthorized()) {
            throw new UnsupportedOperationException(
                    "Animation timeline writing is unavailable without exact verified host evidence.");
        }
    }

    void requirePlaybackAuthorization() {
        if (!resolver.authorizesFeature(
                EditorAnimationSceneOperationSelectorContract.ADAPTER_SLICE_ID,
                EditorAnimationSceneOperationSelectorContract.PLAYBACK_CAPABILITY_ID,
                EditorAnimationSceneOperationSelectorContract.PLAYBACK_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Animation playback control is unavailable without exact verified host evidence.");
        }
    }

    void requireSceneEditAuthorization() {
        if (!resolver.authorizesFeature(
                EditorAnimationSceneOperationSelectorContract.ADAPTER_SLICE_ID,
                EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_CAPABILITY_ID,
                EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Animation scene management is unavailable without exact verified host evidence.");
        }
    }

    boolean loopMotionEditAssistAuthorized() {
        return resolver.authorizesFeature(
                        EditorAnimationSceneOperationSelectorContract.ADAPTER_SLICE_ID,
                        EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_CAPABILITY_ID,
                        EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_REQUIRED_ALIASES)
                && resolver.authorizesFeature(
                        EditorAnimationSceneOperationSelectorContract.ADAPTER_SLICE_ID,
                        EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_CAPABILITY_ID,
                        EditorAnimationSceneOperationSelectorContract.LOOP_MOTION_EDIT_ASSIST_EXTENSION_ALIASES);
    }

    void requireLoopMotionEditAssistAuthorization() {
        if (!loopMotionEditAssistAuthorized()) {
            throw new UnsupportedOperationException(
                    "Animation scene loop motion edit assist is unavailable on this Cubism Editor host.");
        }
    }

    boolean durationLockAuthorized() {
        return resolver.authorizesFeature(
                        EditorAnimationSceneOperationSelectorContract.ADAPTER_SLICE_ID,
                        EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_CAPABILITY_ID,
                        EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_REQUIRED_ALIASES)
                && resolver.authorizesFeature(
                        EditorAnimationSceneOperationSelectorContract.ADAPTER_SLICE_ID,
                        EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_CAPABILITY_ID,
                        EditorAnimationSceneOperationSelectorContract.DURATION_LOCK_EXTENSION_ALIASES);
    }

    void requireDurationLockAuthorization() {
        if (!durationLockAuthorized()) {
            throw new UnsupportedOperationException(
                    "Animation scene duration lock is unavailable on this Cubism Editor host.");
        }
    }

    void requireEvalAuthorization() {
        if (!resolver.authorizesFeature(
                EditorAnimationSceneOperationSelectorContract.ADAPTER_SLICE_ID,
                EditorAnimationSceneOperationSelectorContract.EVAL_CAPABILITY_ID,
                EditorAnimationSceneOperationSelectorContract.EVAL_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Animation evaluated writing is unavailable without exact verified host evidence.");
        }
    }

    void requireResourceReadAuthorization() {
        if (!resolver.authorizesFeature(
                EditorAnimationResourceSelectorContract.ADAPTER_SLICE_ID,
                EditorAnimationResourceSelectorContract.READ_CAPABILITY_ID,
                EditorAnimationResourceSelectorContract.READ_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Animation resource tree inspection is unavailable without exact verified host evidence.");
        }
    }

    void requireResourceWriteAuthorization() {
        if (!resolver.authorizesFeature(
                EditorAnimationResourceSelectorContract.ADAPTER_SLICE_ID,
                EditorAnimationResourceSelectorContract.WRITE_CAPABILITY_ID,
                EditorAnimationResourceSelectorContract.WRITE_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Animation resource management is unavailable without exact verified host evidence.");
        }
    }

    boolean temporaryMotionSyncReadAuthorized() {
        return resolver.authorizesFeature(
                        EditorTemporaryMotionSyncReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorTemporaryMotionSyncReadSelectorContract.CAPABILITY_ID,
                        EditorTemporaryMotionSyncReadSelectorContract.REQUIRED_ALIASES)
                && resolver.authorizesFeature(
                        EditorMotionSyncReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorMotionSyncReadSelectorContract.CAPABILITY_ID,
                        EditorMotionSyncReadSelectorContract.REQUIRED_ALIASES);
    }

    void requireTemporaryMotionSyncReadAuthorization() {
        if (!temporaryMotionSyncReadAuthorized()) {
            throw new UnsupportedOperationException(
                    "Animation track temporary MotionSync reads are unavailable without exact verified host evidence.");
        }
    }

    void requireTemporaryMotionSyncWriteAuthorization() {
        if (!writeAuthorized()
                || !temporaryMotionSyncReadAuthorized()
                || !resolver.authorizesFeature(
                        EditorTemporaryMotionSyncWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorTemporaryMotionSyncWriteSelectorContract.CAPABILITY_ID,
                        EditorTemporaryMotionSyncWriteSelectorContract.REQUIRED_ALIASES)
                || !resolver.authorizesFeature(
                        EditorMotionSyncWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorMotionSyncWriteSelectorContract.CAPABILITY_ID,
                        EditorMotionSyncWriteSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Animation track temporary MotionSync writes are unavailable without exact verified host evidence.");
        }
    }

    void requireTrackMotionSyncBakeAuthorization(final boolean commitToTrack) {
        if (!resolver.authorizesFeature(
                        EditorTemporaryMotionSyncReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorTemporaryMotionSyncReadSelectorContract.CAPABILITY_ID,
                        EditorTemporaryMotionSyncReadSelectorContract.REQUIRED_ALIASES)
                || !resolver.authorizesFeature(
                        EditorMotionSyncBakeSelectorContract.ADAPTER_SLICE_ID,
                        EditorMotionSyncBakeSelectorContract.CAPABILITY_ID,
                        EditorMotionSyncBakeSelectorContract.REQUIRED_ALIASES)
                || (commitToTrack && !writeAuthorized())) {
            throw new UnsupportedOperationException(
                    "Animation track MotionSync baking is unavailable without exact verified host evidence.");
        }
    }

    boolean parameterControllerReadAuthorized() {
        return resolver.authorizesFeature(
                EditorParameterControllerReadSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                EditorParameterControllerReadSelectorContract.REQUIRED_ALIASES);
    }

    boolean parameterControllerWriteAuthorized() {
        return resolver.authorizesFeature(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES)
                && resolver.authorizesFeature(
                        EditorAnimationTimelineEditSelectorContract.ADAPTER_SLICE_ID,
                        EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID,
                        EditorAnimationTimelineEditSelectorContract.ENVELOPE_ALIASES);
    }

    boolean parameterControllerTimelineAuthorized() {
        return resolver.authorizesFeature(
                EditorParameterControllerTimelineSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterControllerTimelineSelectorContract.CAPABILITY_ID,
                EditorParameterControllerTimelineSelectorContract.REQUIRED_ALIASES);
    }

    boolean parameterControllerGroupBlendAuthorized() {
        return resolver.authorizesFeature(
                EditorParameterControllerGroupBlendSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterControllerGroupBlendSelectorContract.CAPABILITY_ID,
                EditorParameterControllerGroupBlendSelectorContract.REQUIRED_ALIASES);
    }

    void requireParameterControllerReadAuthorization() {
        if (!parameterControllerReadAuthorized()) {
            throw new UnsupportedOperationException(
                    "Parameter Controller read access requires Cubism Editor 5.2.00+ verified selectors.");
        }
    }

    void requireParameterControllerWriteAuthorization() {
        if (!parameterControllerWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires Cubism Editor 5.2.00+ verified selectors.");
        }
    }

    // ------------------------------------------------------------------
    // scene document and write envelope
    // ------------------------------------------------------------------

    /** Resolves the live scene document owning {@code sceneSource}. */
    Object sceneDocument(final Object fileContent, final Object sceneSource) {
        requireInstance(
                "cubism.editor-model.animation-file-content.class",
                fileContent,
                "Editor animation file content is invalid.");
        for (Object candidate : list(
                handles().sceneMovie().animationFileContentSceneDocs().invoke(fileContent),
                "Editor animation scene documents")) {
            if (handles().sceneMovie().sceneDocumentClass().isInstance(candidate)
                    && handles().sceneMovie().sceneDocumentSceneSource().invoke(candidate) == sceneSource) {
                return candidate;
            }
        }
        throw unavailable("Editor animation scene document is stale.");
    }

    /** Resolves an active scene document for document-level animation edits (current doc or first open doc). */
    Object anySceneDocument(final Object fileContent) {
        requireInstance(
                "cubism.editor-model.animation-file-content.class",
                fileContent,
                "Editor animation file content is invalid.");
        final Object currentDoc =
                handles().sceneMovie().animationFileContentCurrentSceneDoc().invoke(fileContent);
        if (currentDoc != null && handles().sceneMovie().sceneDocumentClass().isInstance(currentDoc)) {
            return currentDoc;
        }
        for (Object candidate : list(
                handles().sceneMovie().animationFileContentSceneDocs().invoke(fileContent),
                "Editor animation scene documents")) {
            if (handles().sceneMovie().sceneDocumentClass().isInstance(candidate)) {
                return candidate;
            }
        }
        throw unavailable("Editor animation file has no open scene document.");
    }

    private void runUndoCallback(final Runnable action) {
        if (!closed) {
            action.run();
            return;
        }
        try (EditorTimelineCallSites temporary = EditorTimelineCallSites.bind(resolver)) {
            final EditorTimelineCallSites previous = undoCallbackHandles.get();
            undoCallbackHandles.set(temporary);
            try {
                action.run();
            } finally {
                if (previous == null) {
                    undoCallbackHandles.remove();
                } else {
                    undoCallbackHandles.set(previous);
                }
            }
        }
    }

    /**
     * Runs {@code mutation} inside one native {@code ACEditMode} undo step backed by {@code LambdaUndo}.
     */
    void writeWithLambdaUndo(
            final Object sceneDocument,
            final Object targetData,
            final String label,
            final Runnable undoAction,
            final Runnable redoAction,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        write(
                sceneDocument,
                label,
                () -> {
                    final Object undoFn =
                            resolver.createFunctionalConstructorArgumentProxy(LAMBDA_UNDO_CREATE, 2, ignored -> {
                                runUndoCallback(undoAction);
                                return null;
                            });
                    final Object redoFn =
                            resolver.createFunctionalConstructorArgumentProxy(LAMBDA_UNDO_CREATE, 3, ignored -> {
                                runUndoCallback(redoAction);
                                return null;
                            });
                    return handles().construct(LAMBDA_UNDO_CREATE, label, targetData, undoFn, redoFn, null);
                },
                mutation,
                verifyApplied);
    }

    /**
     * Runs {@code mutation} inside the scene handler's basic-data Undo envelope: the entry is the
     * handler's {@code SceneSourceBasicData_forUndo} DTO — the shape Cubism itself uses for scene
     * name/tag/curve-type edits, and why a whole-scene {@code SimpleUndo} deep copy (heavier and
     * unsafe here) is avoided. The snapshot is taken before the mutation runs, the entry joins the
     * edit group, and the scene edit mode commits it as one undo step.
     */
    void writeWithSceneBasicDataUndo(
            final Object sceneDocument,
            final Object sceneSource,
            final String label,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        write(
                sceneDocument,
                label,
                () -> handles()
                        .editLifecycle()
                        .sceneHandlerBasicUndo()
                        .invoke(handles().construct("cubism.editor-model.scene-handler.create", sceneSource), label),
                mutation,
                verifyApplied);
    }

    void write(
            final Object sceneDocument,
            final Object undoTarget,
            final String label,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        write(
                sceneDocument,
                label,
                () -> handles().construct("cubism.editor-model.simple-undo.create", label, undoTarget, null),
                mutation,
                verifyApplied);
    }

    void write(
            final Object sceneDocument,
            final String label,
            final java.util.function.Supplier<Object> undoFactory,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        Objects.requireNonNull(verifyApplied, "verifyApplied");
        EditorHostThread.requireHostThread("Cubism animation timeline write");
        if (authoringCoordinator != null) {
            authoringCoordinator.requireNoAmbientTransaction("Animation timeline write: " + label);
        }
        final Object editMode =
                handles().editLifecycle().sceneDocumentCurrentEditMode().invoke(sceneDocument);
        if (editMode == null) {
            throw unavailable("Editor animation scene edit mode is unavailable.");
        }
        final Object completePack =
                handles().editLifecycle().sceneDocumentCompletePack().invoke(sceneDocument);
        final Object edit = handles().editLifecycle().editModeBaseBegin().invoke(editMode, label);
        boolean undoAdmitted = false;
        boolean completed = false;
        Throwable primaryFailure = null;
        try {
            final Object undo = undoFactory.get();
            final Object accepted = handles().editLifecycle().undoAdd().invoke(edit, undo, Boolean.TRUE);
            if (!(accepted instanceof Boolean acceptedValue) || !acceptedValue) {
                throw new IllegalStateException("Cubism rejected the animation timeline Undo entry.");
            }
            undoAdmitted = true;
            final Object listener = resolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
                runUndoCallback(() -> {
                    handles().editLifecycle().completePackUpdateProject().invoke(completePack);
                    handles().editLifecycle().completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
                });
                return null;
            });
            handles().editLifecycle().undoAddListener().invoke(undo, listener);
            mutation.run();
            if (!verifyApplied.getAsBoolean()) {
                throw new IllegalStateException("Animation timeline postcondition failed: " + label);
            }
            handles().editLifecycle().completePackUpdateProject().invoke(completePack);
            handles().editLifecycle().completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
            handles().editLifecycle().sceneDocumentUpdateModified().invoke(sceneDocument);
            completed = true;
        } catch (Throwable failure) {
            primaryFailure = failure;
            throw failure;
        } finally {
            finishEdit(editMode, edit, label, completed, undoAdmitted, primaryFailure);
        }
    }

    /**
     * Runs {@code mutation} across multiple undoable timeline targets inside one native
     * {@code ACEditMode} group transaction: one {@code begin}/{@code end}, one group undo listener
     * on the {@code GroupUndo}, one {@code SimpleUndo} snapshot per target, and one post-commit
     * {@code updateProject()}, {@code repaintCanvas(true)}, and {@code updateModified()}.
     */
    void writeBatch(
            final Object sceneDocument,
            final List<?> undoTargets,
            final String label,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        Objects.requireNonNull(sceneDocument, "sceneDocument");
        Objects.requireNonNull(undoTargets, "undoTargets");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(mutation, "mutation");
        Objects.requireNonNull(verifyApplied, "verifyApplied");
        if (undoTargets.isEmpty()) {
            throw new IllegalArgumentException("Batch timeline write requires at least one undo target.");
        }
        EditorHostThread.requireHostThread("Cubism animation timeline write");
        if (authoringCoordinator != null) {
            authoringCoordinator.requireNoAmbientTransaction("Animation timeline write: " + label);
        }
        final Object editMode =
                handles().editLifecycle().sceneDocumentCurrentEditMode().invoke(sceneDocument);
        if (editMode == null) {
            throw unavailable("Editor animation scene edit mode is unavailable.");
        }
        final Object completePack =
                handles().editLifecycle().sceneDocumentCompletePack().invoke(sceneDocument);
        final Object edit = handles().editLifecycle().editModeBaseBegin().invoke(editMode, label);
        boolean undoAdmitted = false;
        boolean completed = false;
        Throwable primaryFailure = null;
        try {
            final Object listener = resolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
                runUndoCallback(() -> {
                    handles().editLifecycle().completePackUpdateProject().invoke(completePack);
                    handles().editLifecycle().completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
                });
                return null;
            });
            final Object listenerAccepted =
                    handles().editLifecycle().undoAddListener().invoke(edit, listener);
            if (!(listenerAccepted instanceof Boolean listenerValue) || !listenerValue) {
                throw new IllegalStateException("Cubism rejected the animation timeline group Undo listener.");
            }
            for (final Object undoTarget : undoTargets) {
                Objects.requireNonNull(undoTarget, "undoTarget");
                final Object undo =
                        handles().construct("cubism.editor-model.simple-undo.create", label, undoTarget, null);
                final Object accepted = handles().editLifecycle().undoAdd().invoke(edit, undo, Boolean.TRUE);
                if (!(accepted instanceof Boolean acceptedValue) || !acceptedValue) {
                    throw new IllegalStateException("Cubism rejected the animation timeline Undo entry.");
                }
                undoAdmitted = true;
            }
            mutation.run();
            if (!verifyApplied.getAsBoolean()) {
                throw new IllegalStateException("Animation timeline postcondition failed: " + label);
            }
            handles().editLifecycle().completePackUpdateProject().invoke(completePack);
            handles().editLifecycle().completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
            handles().editLifecycle().sceneDocumentUpdateModified().invoke(sceneDocument);
            completed = true;
        } catch (Throwable failure) {
            primaryFailure = failure;
            throw failure;
        } finally {
            finishEdit(editMode, edit, label, completed, undoAdmitted, primaryFailure);
        }
    }

    /**
     * Runs {@code mutation} inside one native {@code ACEditMode} group transaction admitting every
     * undo entry returned by {@code undoFactories} (for example a {@code SimpleUndo} paired with
     * {@code CTemporaryMotionSyncSettingMap.getTempoInfoListUndo()}).
     */
    void writeWithUndos(
            final Object sceneDocument,
            final String label,
            final List<Supplier<Object>> undoFactories,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        Objects.requireNonNull(sceneDocument, "sceneDocument");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(undoFactories, "undoFactories");
        Objects.requireNonNull(mutation, "mutation");
        Objects.requireNonNull(verifyApplied, "verifyApplied");
        if (undoFactories.isEmpty()) {
            throw new IllegalArgumentException("Multi-undo timeline write requires at least one undo factory.");
        }
        EditorHostThread.requireHostThread("Cubism animation timeline write");
        if (authoringCoordinator != null) {
            authoringCoordinator.requireNoAmbientTransaction("Animation timeline write: " + label);
        }
        final Object editMode =
                handles().editLifecycle().sceneDocumentCurrentEditMode().invoke(sceneDocument);
        if (editMode == null) {
            throw unavailable("Editor animation scene edit mode is unavailable.");
        }
        final Object completePack =
                handles().editLifecycle().sceneDocumentCompletePack().invoke(sceneDocument);
        final Object edit = handles().editLifecycle().editModeBaseBegin().invoke(editMode, label);
        boolean undoAdmitted = false;
        boolean completed = false;
        Throwable primaryFailure = null;
        try {
            final Object listener = resolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
                runUndoCallback(() -> {
                    handles().editLifecycle().completePackUpdateProject().invoke(completePack);
                    handles().editLifecycle().completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
                });
                return null;
            });
            final Object listenerAccepted =
                    handles().editLifecycle().undoAddListener().invoke(edit, listener);
            if (!(listenerAccepted instanceof Boolean listenerValue) || !listenerValue) {
                throw new IllegalStateException("Cubism rejected the animation timeline group Undo listener.");
            }
            for (final Supplier<Object> undoFactory : undoFactories) {
                Objects.requireNonNull(undoFactory, "undoFactory");
                final Object undo = Objects.requireNonNull(undoFactory.get(), "undo");
                final Object accepted = handles().editLifecycle().undoAdd().invoke(edit, undo, Boolean.TRUE);
                if (!(accepted instanceof Boolean acceptedValue) || !acceptedValue) {
                    throw new IllegalStateException("Cubism rejected the animation timeline Undo entry.");
                }
                undoAdmitted = true;
            }
            mutation.run();
            if (!verifyApplied.getAsBoolean()) {
                throw new IllegalStateException("Animation timeline postcondition failed: " + label);
            }
            handles().editLifecycle().completePackUpdateProject().invoke(completePack);
            handles().editLifecycle().completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
            handles().editLifecycle().sceneDocumentUpdateModified().invoke(sceneDocument);
            completed = true;
        } catch (Throwable failure) {
            primaryFailure = failure;
            throw failure;
        } finally {
            finishEdit(editMode, edit, label, completed, undoAdmitted, primaryFailure);
        }
    }

    private void finishEdit(
            final Object editMode,
            final Object edit,
            final String label,
            final boolean completed,
            final boolean undoAdmitted,
            final Throwable primaryFailure) {
        finishEdit(editMode, edit, label, completed, undoAdmitted, primaryFailure, null, null);
    }

    void finishEdit(
            final Object editMode,
            final Object edit,
            final String label,
            final boolean completed,
            final boolean undoAdmitted,
            final Throwable primaryFailure,
            final Runnable onGroupUndoApplied,
            final Runnable afterRollbackAbort) {
        Throwable cleanupFailure = null;
        if (!completed && undoAdmitted) {
            try {
                handles().editLifecycle().undoGroupUndo().invoke(edit);
                if (onGroupUndoApplied != null) {
                    onGroupUndoApplied.run();
                }
            } catch (Throwable rollbackFailure) {
                // @containment-exempt: edit-mode end must run before rethrowing with fatal error prioritized
                cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, rollbackFailure);
            }
        }
        try {
            handles().editLifecycle().editModeBaseEnd().invoke(editMode, Boolean.valueOf(!completed), null);
        } catch (Throwable endFailure) {
            // @containment-exempt: cleanup failure merged with fatal error prioritized before rethrow
            cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, endFailure);
        }
        if (!completed && undoAdmitted && afterRollbackAbort != null) {
            try {
                afterRollbackAbort.run();
            } catch (Throwable compensationFailure) {
                // @containment-exempt: rollback verification failure merged with fatal error prioritized before rethrow
                cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, compensationFailure);
            }
        }
        if (cleanupFailure != null) {
            if (primaryFailure != null) {
                final Throwable merged = FatalErrors.mergeForCleanup(primaryFailure, cleanupFailure);
                if (merged != primaryFailure) {
                    throw FatalErrors.propagate(merged);
                }
            } else if (cleanupFailure instanceof RuntimeException runtimeException) {
                throw runtimeException;
            } else if (cleanupFailure instanceof Error error) {
                throw error;
            } else {
                throw new IllegalStateException("Animation timeline rollback failed: " + label, cleanupFailure);
            }
        }
    }

    // ------------------------------------------------------------------
    // host value decoding
    // ------------------------------------------------------------------

    Object mutableSequence(final Object attribute) {
        final Object sequence = handles().trackCurve().attrFValueData().invoke(attribute);
        return sequence != null && handles().trackCurve().mutableSequenceClass().isInstance(sequence) ? sequence : null;
    }

    Object pointSequence(final Object attribute) {
        final Object sequence = handles().trackCurve().attrPtValueData().invoke(attribute);
        return sequence != null && handles().trackCurve().xyTnsSequenceClass().isInstance(sequence) ? sequence : null;
    }

    Object findPointTns(final Object sequence, final int frame) {
        for (final Object point : list(
                handles().trackCurve().xyTnsSequencePoints().invoke(sequence), "Editor animation point keyframes")) {
            if (point == null) {
                continue;
            }
            requireInstance("cubism.editor-model.pt-tns.class", point, "Editor animation point keyframe is invalid.");
            if (intValue(handles().trackCurve().ptTnsPos().invoke(point), "Editor animation point keyframe frame")
                    == frame) {
                return point;
            }
        }
        return null;
    }

    Map<Integer, Boolean> pointCornersByFrame(final Object sequence) {
        if (sequence == null) {
            return Map.of();
        }
        final List<?> points =
                list(handles().trackCurve().xyTnsSequencePoints().invoke(sequence), "Editor animation point keyframes");
        final Map<Integer, Boolean> corners = new HashMap<>(points.size());
        for (final Object point : points) {
            if (point == null) {
                continue;
            }
            requireInstance("cubism.editor-model.pt-tns.class", point, "Editor animation point keyframe is invalid.");
            final int pos =
                    intValue(handles().trackCurve().ptTnsPos().invoke(point), "Editor animation point keyframe frame");
            final boolean corner =
                    flag(handles().trackCurve().ptTnsCorner().invoke(point), "Editor animation point keyframe corner");
            corners.put(pos, corner);
        }
        return corners;
    }

    List<Integer> keyframeFrames(final Object attribute) {
        return intArray(
                handles().trackCurve().attrKeyFrames().invoke(attribute), "Editor animation attribute keyframes");
    }

    Object curveTypeConstant(final AnimationCurveType curveType) {
        return handles().curveTypeHandle(curveType).readStatic();
    }

    double scalarValue(final Object attribute, final int frame) {
        final Object rawValue = handles().trackCurve().attrValue().invoke(attribute, frame);
        if (rawValue instanceof Number number) {
            return number.doubleValue();
        }
        throw unavailable("Editor animation keyframe value is invalid.");
    }

    Point2 point2Value(final Object rawVector, final String label) {
        requireInstance("cubism.editor-model.vector2.class", rawVector, label + " is invalid.");
        final float x = floatValue(handles().sceneMovie().vector2X().invoke(rawVector), label + " X");
        final float y = floatValue(handles().sceneMovie().vector2Y().invoke(rawVector), label + " Y");
        return new Point2(x, y);
    }

    Object vector2(final Point2 point) {
        Objects.requireNonNull(point, "point");
        return handles().construct("cubism.editor-model.vector2.create", point.x(), point.y());
    }

    float[] pointValueOf(final Object attribute, final int frame) {
        final Object rawValue = handles().trackCurve().attrValue().invoke(attribute, frame);
        if (handles().sceneMovie().vector2Class().isInstance(rawValue)) {
            return new float[] {
                floatValue(handles().sceneMovie().vector2X().invoke(rawValue), "Editor point X"),
                floatValue(handles().sceneMovie().vector2Y().invoke(rawValue), "Editor point Y")
            };
        }
        throw unavailable("Editor animation keyframe point value is invalid.");
    }

    AnimationCurveType curveType(final Object rawType) {
        if (sameInstance(rawType, "cubism.editor-model.curve-type.linear")) {
            return AnimationCurveType.LINEAR;
        }
        if (sameInstance(rawType, "cubism.editor-model.curve-type.bezier")) {
            return AnimationCurveType.BEZIER;
        }
        if (sameInstance(rawType, "cubism.editor-model.curve-type.smooth")) {
            return AnimationCurveType.SMOOTH;
        }
        if (sameInstance(rawType, "cubism.editor-model.curve-type.step")) {
            return AnimationCurveType.STEP;
        }
        if (sameInstance(rawType, "cubism.editor-model.curve-type.inverse-step")) {
            return AnimationCurveType.INVERSE_STEP;
        }
        throw unavailable("Editor animation curve type is invalid.");
    }

    AnimationTargetVersion animationTargetVersion(final Object rawVersion) {
        if (sameInstance(rawVersion, "cubism.editor-model.anim-target-version.unselected")) {
            return AnimationTargetVersion.UNSELECTED;
        }
        if (sameInstance(rawVersion, "cubism.editor-model.anim-target-version.for-movie")) {
            return AnimationTargetVersion.FOR_MOVIE;
        }
        if (sameInstance(rawVersion, "cubism.editor-model.anim-target-version.for-unity-sdk")) {
            return AnimationTargetVersion.FOR_UNITY_SDK;
        }
        if (sameInstance(rawVersion, "cubism.editor-model.anim-target-version.for-sdk")) {
            return AnimationTargetVersion.FOR_SDK;
        }
        if (sameInstance(rawVersion, "cubism.editor-model.anim-target-version.for-ae-plugin")) {
            return AnimationTargetVersion.FOR_AE_PLUGIN;
        }
        throw unavailable("Editor animation target version is invalid.");
    }

    Object hostAnimationTargetVersion(final AnimationTargetVersion version) {
        Objects.requireNonNull(version, "targetVersion");
        return handles().animTargetVersionHandle(version).readStatic();
    }

    AnimationFrameIndexType frameIndexType(final Object rawType) {
        if (sameInstance(rawType, "cubism.editor-model.frame-index-type.zero-index")) {
            return AnimationFrameIndexType.ZERO_INDEX;
        }
        if (sameInstance(rawType, "cubism.editor-model.frame-index-type.one-index")) {
            return AnimationFrameIndexType.ONE_INDEX;
        }
        throw unavailable("Editor animation frame index type is invalid.");
    }

    Object hostFrameIndexType(final AnimationFrameIndexType frameIndexType) {
        Objects.requireNonNull(frameIndexType, "frameIndexType");
        return handles().frameIndexTypeHandle(frameIndexType).readStatic();
    }

    Color colorValue(final Object rawColor, final String label) {
        if (!handles().sceneMovie().colorClass().isInstance(rawColor)) {
            throw unavailable(label + " is invalid.");
        }
        final float red = floatValue(handles().sceneMovie().colorRed().invoke(rawColor), label + " red");
        final float green = floatValue(handles().sceneMovie().colorGreen().invoke(rawColor), label + " green");
        final float blue = floatValue(handles().sceneMovie().colorBlue().invoke(rawColor), label + " blue");
        final float alpha = floatValue(handles().sceneMovie().colorAlpha().invoke(rawColor), label + " alpha");
        return new Color(red, green, blue, alpha);
    }

    Object hostColor(final Color color) {
        validateUnitColor(color);
        return resolver.construct(
                "cubism.editor-model.color.create", color.red(), color.green(), color.blue(), color.alpha());
    }

    static void validateUnitColor(final Color color) {
        Objects.requireNonNull(color, "background");
        if (color.red() < 0.0f
                || color.red() > 1.0f
                || color.green() < 0.0f
                || color.green() > 1.0f
                || color.blue() < 0.0f
                || color.blue() > 1.0f
                || color.alpha() < 0.0f
                || color.alpha() > 1.0f) {
            throw new IllegalArgumentException("background color channels must be in [0.0, 1.0]");
        }
    }

    static boolean sameColor(final Color actual, final Color expected) {
        final float tolerance = 1.0f / 255.0f + 1.0e-4f;
        return Math.abs(actual.red() - expected.red()) <= tolerance
                && Math.abs(actual.green() - expected.green()) <= tolerance
                && Math.abs(actual.blue() - expected.blue()) <= tolerance
                && Math.abs(actual.alpha() - expected.alpha()) <= tolerance;
    }

    boolean sameInstance(final Object value, final String fieldAlias) {
        return value != null && value == handles().staticFieldHandle(fieldAlias).readStatic();
    }

    String guidValue(final Object rawGuid, final String label) {
        if (rawGuid == null) {
            throw unavailable(label + " is unavailable.");
        }
        return text(handles().sceneMovie().guidValue().invoke(rawGuid), label);
    }

    void requireInstance(final String classAlias, final Object value, final String message) {
        if (!handles().classCheck(classAlias).isInstance(value)) {
            throw unavailable(message);
        }
    }

    List<?> list(final Object value, final String label) {
        if (!(value instanceof List<?> list)) {
            throw unavailable(label + " is unavailable.");
        }
        return List.copyOf(list);
    }

    List<Object> objectArray(final Object value, final String label) {
        if (!(value instanceof Object[] array)) {
            throw unavailable("Editor animation value is unavailable: " + label);
        }
        return List.of(array);
    }

    List<Integer> intArray(final Object value, final String label) {
        final int[] frames = rawIntArray(value, label);
        final List<Integer> result = new ArrayList<>(frames.length);
        for (int frame : frames) {
            result.add(frame);
        }
        return List.copyOf(result);
    }

    int[] rawIntArray(final Object value, final String label) {
        if (!(value instanceof int[] array)) {
            throw unavailable(label + " is unavailable.");
        }
        return array;
    }

    String text(final Object value, final String label) {
        if (!(value instanceof String result) || result.isBlank()) {
            throw unavailable(label + " is invalid.");
        }
        return result;
    }

    boolean flag(final Object value, final String label) {
        if (!(value instanceof Boolean result)) {
            throw unavailable(label + " is invalid.");
        }
        return result;
    }

    int intValue(final Object value, final String label) {
        if (!(value instanceof Integer result)) {
            throw unavailable(label + " is invalid.");
        }
        return result;
    }

    float floatValue(final Object value, final String label) {
        if (!(value instanceof Float result) || !Float.isFinite(result)) {
            throw unavailable(label + " is invalid.");
        }
        return result;
    }

    double doubleValue(final Object value, final String label) {
        if (!(value instanceof Number result) || !Double.isFinite(result.doubleValue())) {
            throw unavailable(label + " is invalid.");
        }
        return result.doubleValue();
    }

    IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }
}
