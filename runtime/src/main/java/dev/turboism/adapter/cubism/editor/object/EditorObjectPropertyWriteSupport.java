package dev.turboism.adapter.cubism.editor.object;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.bridge.NativeWarpBezierBridge;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.object.composition.EditorCompositionCodec;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Property, draw-order, clip-mask, and validation write helpers for {@link EditorObjectWriteAccess}. */
abstract class EditorObjectPropertyWriteSupport {

    static final String OPACITY_PROPERTY = "opacity";

    static final String WARP_HISTORY_TARGET_TYPE = "WARP_DEFORMER";

    VerifiedMemberResolver resolver;

    EditorObjectReadCore core;

    EditorObjectHierarchyEditAccess hierarchyEditAccess;

    EditorAuthoringTransactionCoordinator authoringCoordinator;

    Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding;

    EditorAuthoringWriter authoringWriter;

    volatile EditorObjectWriteCallSites callSites;

    volatile boolean closed;

    EditorObjectWriteCallSites handles() {
        if (closed) {
            throw new IllegalStateException("EditorObjectWriteAccess is closed.");
        }
        EditorObjectWriteCallSites current = callSites;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("EditorObjectWriteAccess is closed.");
            }
            current = callSites;
            if (current == null) {
                current = EditorObjectWriteCallSites.bind(resolver);
                callSites = current;
            }
            return current;
        }
    }

    /** Releases any prebound native call-site handles held by this write adapter. */
    public synchronized void close() {
        closed = true;
        final EditorObjectWriteCallSites current = callSites;
        callSites = null;
        if (current != null) {
            current.close();
        }
    }

    /**
     * The ArtMesh alpha-composition write members this path needs.
     *
     * <p>Their presence in a verified record is the reviewed marker for the newer Inspector
     * drawable generation. The remaining alpha-composition constants belong to the Part family
     * and are not required here.</p>
     */
    static final java.util.Set<String> ART_MESH_ALPHA_COMPOSITION_ALIASES = java.util.Set.of(
            "cubism.editor-model.alpha-composition.values",
            "cubism.editor-model.art-mesh-source.set-alpha-composition");

    static final String BEZIER_EDIT = "Replace Warp Bezier divisions";

    static final String EXTENSION_UNDO = "cubism.editor-model.simple-undo.create";

    static final java.util.regex.Pattern ID_FORBIDDEN_START = java.util.regex.Pattern.compile("^[0-9]");

    static final java.util.regex.Pattern ID_ALLOWED = java.util.regex.Pattern.compile("^[0-9a-zA-Z_@]+$");

    static final int ID_MAX_LENGTH = 64;

    static final int TARGET_VERSION_SDK40 = 400_000;

    static final int TARGET_VERSION_SDK42 = 4_020_000;

    /** Undo envelope family mirrored from the Inspector prepareUndo routing. */
    public enum UndoKind {
        ALL_EDIT,
        BASIC_SETTING,
        KEYFORM_EDIT
    }

    record WarpFormResize(Object form, float[] originalPositions, float[] nextPositions) {}

    public record DrawOrderShiftTarget(Object objectSource, Object form, int originalDrawOrder, int targetDrawOrder) {}

    /**
     * Level.
     *
     * @param level the level
     * @param source the source
     * @return the bezier grid
     */
    public Optional<dev.turboism.sdk.cubism.model.WarpDeformer.BezierGrid> bezierGrid(Object source, int level) {
        return NativeWarpBezierBridge.read(resolver, source, level);
    }

    static void compensate(
            final String label,
            final RuntimeException failure,
            final Runnable restore,
            final java.util.function.BooleanSupplier restored) {
        try {
            restore.run();
            if (!restored.getAsBoolean()) {
                throw new IllegalStateException(label + " rollback verification failed.");
            }
        } catch (RuntimeException rollbackFailure) {
            final IllegalStateException combined =
                    new IllegalStateException(label + " mutation failed and rollback did not complete.", failure);
            combined.addSuppressed(rollbackFailure);
            throw combined;
        }
        throw failure;
    }

    /**
     * Write.
     *
     * @param verifyApplied the verify applied
     * @param objectSource the object source
     * @param mutation the mutation
     * @param action the action
     * @param kind the kind
     * @param modelSource the model source
     */
    public void write(
            final Kind kind,
            final Object modelSource,
            final Object objectSource,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                write(kind, modelSource, objectSource, action, mutation, verifyApplied);
                return null;
            });
            return;
        }
        requireWriteAuthorized(kind);
        writeEnvelope(
                UndoKind.ALL_EDIT, kind, modelSource, List.of(objectSource), action, mutation, verifyApplied, false);
    }

    /**
     * Clip-mask batch envelope after the caller's dedicated capability admission.
     *
     * @param action the action
     * @param mutation the mutation
     * @param verifyApplied the verify applied
     * @param undoSources the undo sources
     * @param modelSource the model source
     */
    public void writeClipMaskBatch(
            final Object modelSource,
            final List<Object> undoSources,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                writeClipMaskBatch(modelSource, undoSources, action, mutation, verifyApplied);
                return null;
            });
            return;
        }
        writeEnvelope(
                UndoKind.ALL_EDIT, Kind.ART_MESH, modelSource, undoSources, action, mutation, verifyApplied, false);
    }

    /** Inspector-write envelope: requires the dedicated inspector capability and mirrors the Inspector undo kinds. */
    void writeInspector(
            final UndoKind undoKind,
            final Object modelSource,
            final Object objectSource,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        requireInspectorWriteAuthorized();
        writeEnvelope(
                undoKind, Kind.ART_MESH, modelSource, List.of(objectSource), action, mutation, verifyApplied, true);
    }

    /**
     * Write warp keyforms.
     *
     * @param mutation the mutation
     * @param applied the applied
     * @param modelSource the model source
     * @param compensation the compensation
     * @param label the label
     * @param restored the restored
     * @param objectSource the object source
     */
    public void writeWarpKeyforms(
            final Object modelSource,
            final Object objectSource,
            final String label,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        EditorHostThread.requireHostThread("Cubism Warp keyform write");
        if (authoringCoordinator == null)
            throw new UnsupportedOperationException("Warp stored edits require authoring coordinator");
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final String operationId = "cubism.warp-deformer.keyforms.set-positions";
        final HistoryOrigin origin = HistoryOrigin.turboism(binding.pluginId(), operationId);
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                origin,
                List.of(warpHistoryTarget(objectSource)),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("keyformPositionsBatch"),
                        Optional.empty(),
                        Optional.empty())),
                Optional.empty(),
                Optional.of("history.capture.warp-keyforms-summary"));
        final Object app = handles().appControllerInstance().invokeStatic();
        final Runnable update = () -> {
            handles().modelSourceUpdateInstances().invoke(modelSource);
            refresh(app, Kind.WARP, true);
        };
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":warp:" + core.objectId(objectSource),
                        label,
                        (edit, transactionLabel) -> {
                            final Object handler = handles()
                                    .parameterControllableSourceHandler()
                                    .invoke(objectSource);
                            final Object undo = handles()
                                    .parameterControllableHandlerCreateUndoForKeyformEdit()
                                    .invoke(handler, transactionLabel);
                            if (!Boolean.TRUE.equals(handles().undoAdd().invoke(edit, undo, Boolean.TRUE)))
                                throw new IllegalStateException("Warp Undo admission failed");
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            handles().undoAddListener().invoke(undo, listener);
                        },
                        () -> {
                            mutation.run();
                            update.run();
                        },
                        applied,
                        () -> {
                            compensation.run();
                            update.run();
                        },
                        () -> authoringCoordinator.isCreatedTargetRestored(binding, objectSource)
                                || restored.getAsBoolean(),
                        EnumSet.of(EditorRefreshRequirement.MARK_DIRTY),
                        detail));
    }

    /** Captures an optional history name without imposing a new requirement on geometry writes. */
    HistoryTarget warpHistoryTarget(final Object source) {
        final Optional<String> id = Optional.of(core.objectId(source));
        try {
            return new HistoryTarget(WARP_HISTORY_TARGET_TYPE, id, core.localObjectName(source));
        } catch (RuntimeException unavailable) {
            return new HistoryTarget(WARP_HISTORY_TARGET_TYPE, id, Optional.empty());
        }
    }

    /**
     * Write rotation keyforms.
     *
     * @param label the label
     * @param objectSource the object source
     * @param mutation the mutation
     * @param restored the restored
     * @param applied the applied
     * @param modelSource the model source
     * @param compensation the compensation
     */
    public void writeRotationKeyforms(
            final Object modelSource,
            final Object objectSource,
            final String label,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        EditorHostThread.requireHostThread("Cubism Rotation keyform write");
        if (authoringCoordinator == null)
            throw new UnsupportedOperationException("Rotation stored edits require authoring coordinator");
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final String operationId = "cubism.rotation-deformer.keyforms.set-forms";
        final HistoryOrigin origin = HistoryOrigin.turboism(binding.pluginId(), operationId);
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                origin,
                List.of(new HistoryTarget(
                        "ROTATION_DEFORMER", Optional.of(core.objectId(objectSource)), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("keyformFormsBatch"),
                        Optional.empty(),
                        Optional.empty())),
                Optional.empty(),
                Optional.of("history.capture.rotation-keyforms-summary"));
        final Object app = handles().appControllerInstance().invokeStatic();
        final Runnable update = () -> {
            handles().modelSourceUpdateInstances().invoke(modelSource);
            refresh(app, Kind.ROTATION, true);
        };
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":rotation:" + core.objectId(objectSource),
                        label,
                        (edit, transactionLabel) -> {
                            final Object handler = handles()
                                    .parameterControllableSourceHandler()
                                    .invoke(objectSource);
                            final Object undo = handles()
                                    .parameterControllableHandlerCreateUndoForKeyformEdit()
                                    .invoke(handler, transactionLabel);
                            if (!Boolean.TRUE.equals(handles().undoAdd().invoke(edit, undo, Boolean.TRUE)))
                                throw new IllegalStateException("Rotation Undo admission failed");
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            handles().undoAddListener().invoke(undo, listener);
                        },
                        () -> {
                            mutation.run();
                            update.run();
                        },
                        applied,
                        () -> {
                            compensation.run();
                            update.run();
                        },
                        () -> authoringCoordinator.isCreatedTargetRestored(binding, objectSource)
                                || restored.getAsBoolean(),
                        EnumSet.of(EditorRefreshRequirement.MARK_DIRTY),
                        detail));
    }

    static String undoAlias(final UndoKind kind) {
        return switch (kind) {
            case ALL_EDIT -> "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit";
            case BASIC_SETTING -> "cubism.editor-model.parameter-controllable-handler.create-undo-for-basic-setting";
            case KEYFORM_EDIT -> "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit";
        };
    }

    void refresh(final Object app, final Kind kind) {
        refresh(app, kind, false);
    }

    /**
     * Inspector.
     *
     * @param app the app
     * @param kind the kind
     * @param inspector the inspector
     */
    public void refresh(final Object app, final Kind kind, final boolean inspector) {
        final Object completePack = handles().appControllerCompletePack().invoke(app);
        (kind == Kind.ART_MESH
                        ? handles().completePackUpdatePartPalette()
                        : handles().completePackUpdateDeformerPalette())
                .invoke(completePack, Boolean.TRUE);
        if (inspector) {
            handles().completePackUpdateDeformerPalette().invoke(completePack, Boolean.TRUE);
        }
        handles().completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
    }

    /**
     * Set source flag.
     *
     * @param value the value
     * @param objectSource the object source
     * @param writeAlias the write alias
     * @param readAlias the read alias
     * @param action the action
     * @param kind the kind
     * @param modelSource the model source
     */
    public void setSourceFlag(
            final Kind kind,
            final Object modelSource,
            final Object objectSource,
            final String readAlias,
            final String writeAlias,
            final boolean value,
            final String action) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setSourceFlag(kind, modelSource, objectSource, readAlias, writeAlias, value, action);
                return null;
            });
            return;
        }
        requireWriteAuthorized(kind);
        if (core.sourceFlag(readAlias, objectSource, action) == value) return;
        final VerifiedMethodCallSite writeSite = handles().sourceFlagWriteSite(writeAlias);
        write(
                kind,
                modelSource,
                objectSource,
                action,
                () -> writeSite.invoke(objectSource, Boolean.valueOf(value)),
                () -> core.sourceFlag(readAlias, objectSource, action) == value);
    }

    /**
     * Set opacity.
     *
     * @param form the form
     * @param action the action
     * @param kind the kind
     * @param modelSource the model source
     * @param value the value
     * @param objectSource the object source
     * @param writeAlias the write alias
     * @param readAlias the read alias
     */
    public void setOpacity(
            final Kind kind,
            final Object modelSource,
            final Object objectSource,
            final Object form,
            final String readAlias,
            final String writeAlias,
            final float value,
            final String action) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setOpacity(kind, modelSource, objectSource, form, readAlias, writeAlias, value, action);
                return null;
            });
            return;
        }
        if (!Float.isFinite(value)) throw new IllegalArgumentException("opacity must be finite");
        requireWriteAuthorized(kind);
        final VerifiedMethodCallSite readSite = handles().opacitySite(readAlias);
        final VerifiedMethodCallSite writeSite = handles().opacitySite(writeAlias);
        final float original = number(readSite.invoke(form), action);
        if (Float.compare(original, value) == 0) return;
        if (kind == Kind.ART_MESH) {
            writeArtMeshProperty(
                    UndoKind.ALL_EDIT,
                    modelSource,
                    objectSource,
                    form,
                    OPACITY_PROPERTY,
                    action,
                    () -> writeSite.invoke(form, Float.valueOf(value)),
                    () -> Float.compare(number(readSite.invoke(form), action), value) == 0,
                    () -> writeSite.invoke(form, Float.valueOf(original)),
                    () -> Float.compare(number(readSite.invoke(form), action), original) == 0);
        } else {
            write(
                    kind,
                    modelSource,
                    objectSource,
                    action,
                    () -> writeSite.invoke(form, Float.valueOf(value)),
                    () -> Float.compare(number(readSite.invoke(form), action), value) == 0);
        }
    }

    int targetVersionNumber(final Object modelSource) {
        final Object version = handles().modelSourceTargetVersion().invoke(modelSource);
        return integer(handles().targetVersionNumber().invoke(version), "Editor model target version");
    }

    /**
     * Id.
     *
     * @param modelSource the model source
     * @param id the id
     * @param objectSource the object source
     */
    public void setId(final Object modelSource, final Object objectSource, final String id) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setId(modelSource, objectSource, id);
                return null;
            });
            return;
        }
        if (id == null) throw new IllegalArgumentException("id must not be null");
        final String current = core.objectId(objectSource);
        if (id.equals(current)) return;
        if (id.trim().isEmpty()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        if (ID_FORBIDDEN_START.matcher(id).find()
                || !ID_ALLOWED.matcher(id).matches()
                || id.length() >= ID_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "id must not start with a digit, must match [0-9a-zA-Z_@]+, and must be shorter than 64"
                            + " characters");
        }
        final Object modelHandler = handles().modelSourceHandler().invoke(modelSource);
        final Object idMap = handles().modelHandlerIdMap().invoke(modelHandler);
        final Object duplicate = handles().idMapContains().invoke(idMap, id);
        if (duplicate instanceof Boolean used && used) {
            throw new IllegalArgumentException("id is already used by another model object: " + id);
        }
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                "Set ArtMesh ID",
                () -> {
                    final Object drawableId = handles().construct("cubism.editor-model.drawable-id.create", id);
                    handles().drawableSourceSetId().invoke(objectSource, drawableId);
                    handles()
                            .modelSourceVerify()
                            .invokeStatic(modelSource, Boolean.TRUE, null, Integer.valueOf(2), null);
                    final Object app = handles().appControllerInstance().invokeStatic();
                    final Object completePack =
                            handles().appControllerCompletePack().invoke(app);
                    final Object updateManager =
                            handles().completePackUpdateManager().invoke(completePack);
                    handles().updateManagerUpdatePart().invoke(updateManager, Boolean.TRUE);
                    handles().updateManagerUpdateDeformer().invoke(updateManager, Boolean.TRUE);
                },
                () -> id.equals(core.objectId(objectSource)));
    }

    void setTargetDeformerCooperatively(
            final Object modelSource,
            final Object model,
            final Object source,
            final Object target,
            final Object targetSource) {
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final var before = new EditorArtMeshParentSnapshot(resolver, new ArtMeshId(core.objectId(source)), source);
        final String operationId = "cubism.art-mesh.set-target-deformer";
        final String label = "Set ArtMesh target Deformer";
        final Object app = handles().appControllerInstance().invokeStatic();
        final Runnable update = () -> {
            handles().modelSourceUpdateInstances().invoke(modelSource);
            refresh(app, Kind.ART_MESH, true);
        };
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.turboism(binding.pluginId(), operationId),
                List.of(new HistoryTarget("ART_MESH", Optional.of(core.objectId(source)), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("targetDeformer"),
                        Optional.empty(),
                        Optional.empty())),
                Optional.empty(),
                Optional.of("history.capture.parent-summary"));
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":artmesh:" + core.objectId(source),
                        label,
                        (edit, transactionLabel) -> {
                            final Object handler = handles()
                                    .parameterControllableSourceHandler()
                                    .invoke(source);
                            if (!handles().parameterControllableHandlerClass().isInstance(handler)) {
                                throw unavailable("Editor object Undo handler is unavailable.");
                            }
                            // These factories eagerly mutate parent and local coordinates. The
                            // coordinator registers compensation before admission, including when
                            // undo.add rejects.
                            final Object undo = target == null
                                    ? handles()
                                            .parameterControllableHandlerChangeTargetDeformerGuid()
                                            .invoke(
                                                    handler,
                                                    model,
                                                    handles()
                                                            .deformerGuidRoot()
                                                            .invoke(handles()
                                                                    .deformerGuidCompanion()
                                                                    .readStatic()),
                                                    Boolean.FALSE)
                                    : handles()
                                            .parameterControllableHandlerChangeTargetDeformer()
                                            .invoke(handler, model, target);
                            if (!Boolean.TRUE.equals(handles().undoAdd().invoke(edit, undo, Boolean.TRUE))) {
                                throw new IllegalStateException("ArtMesh parent Undo admission failed");
                            }
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            handles().undoAddListener().invoke(undo, listener);
                        },
                        // Parent conversion needs current native instances for the next
                        // write/readback. Palettes and repaint can wait for the root commit.
                        () -> handles().modelSourceUpdateInstances().invoke(modelSource),
                        () -> before.applied(targetSource),
                        () -> {
                            if (!authoringCoordinator.isCreatedTargetRestored(binding, source)) {
                                before.restore();
                                update.run();
                            }
                        },
                        () -> authoringCoordinator.isCreatedTargetRestored(binding, source) || before.restored(),
                        EnumSet.of(
                                EditorRefreshRequirement.PART_PALETTE,
                                EditorRefreshRequirement.DEFORMER_PALETTE,
                                EditorRefreshRequirement.CANVAS,
                                EditorRefreshRequirement.MARK_DIRTY),
                        detail));
    }

    /**
     * Set clipping mask ids.
     *
     * @param current the current
     * @param maskIds the mask ids
     * @param identity the identity
     * @param model the model
     * @param modelSource the model source
     */
    public void setClippingMaskIds(
            final String identity,
            final Object modelSource,
            final Object model,
            final ObjectRef current,
            final List<ArtMeshId> maskIds) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setClippingMaskIds(identity, modelSource, model, current, maskIds);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        final ArrayList<Object> resolved = new ArrayList<>(maskIds.size());
        for (ArtMeshId maskId : maskIds) {
            if (maskId == null) throw new IllegalArgumentException("mask IDs must not contain null");
            final Object object = handles().modelSourceGetObject().invoke(modelSource, maskId.value());
            if (object == null
                    || !handles()
                            .drawableGuidClass()
                            .isInstance(
                                    handles().parameterControllableSourceGuid().invoke(object))) {
                throw new IllegalArgumentException(
                        "clipping mask ID does not resolve to a Drawable: " + maskId.value());
            }
            resolved.add(handles().parameterControllableSourceGuid().invoke(object));
        }
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                current.source(),
                "Set ArtMesh clipping masks",
                () -> {
                    final Object clipList =
                            handles().artMeshSourceClipGuidList().invoke(current.source());
                    handles().idListClear().invoke(clipList);
                    if (!resolved.isEmpty()) {
                        handles().idListAddAll().invoke(clipList, resolved);
                    }
                },
                () -> {
                    final Object clipList =
                            handles().artMeshSourceClipGuidList().invoke(current.source());
                    if (!(clipList instanceof List<?> actual) || actual.size() != resolved.size()) {
                        return false;
                    }
                    for (int i = 0; i < resolved.size(); i++) {
                        if (!Objects.equals(actual.get(i), resolved.get(i))) {
                            return false;
                        }
                    }
                    return true;
                });
    }

    /**
     * Value.
     *
     * @param modelSource the model source
     * @param value the value
     * @param objectSource the object source
     */
    public void setInvertedMask(final Object modelSource, final Object objectSource, final boolean value) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setInvertedMask(modelSource, objectSource, value);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        if (core.sourceFlag(
                        "cubism.editor-model.art-mesh-source.inverted-mask",
                        objectSource,
                        "ArtMesh inverted-mask state")
                == value) {
            return;
        }
        if (value && targetVersionNumber(modelSource) < TARGET_VERSION_SDK40) {
            throw new UnsupportedOperationException(
                    "Inverted clipping masks require a Cubism 4.0+ model target (CUB3-2528).");
        }
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                "Set ArtMesh inverted mask",
                () -> handles().artMeshSourceSetInvertClippingMask().invoke(objectSource, Boolean.valueOf(value)),
                () -> core.sourceFlag(
                                "cubism.editor-model.art-mesh-source.inverted-mask",
                                objectSource,
                                "ArtMesh inverted-mask state")
                        == value);
    }

    /**
     * Value.
     *
     * @param value the value
     * @param objectSource the object source
     * @param form the form
     * @param modelSource the model source
     */
    public void setDrawOrder(final Object modelSource, final Object objectSource, final Object form, final int value) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setDrawOrder(modelSource, objectSource, form, value);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        final int clamped = Math.max(0, Math.min(1000, value));
        final int original = integer(handles().drawableFormDrawOrder().invoke(form), "draw order");
        if (original == clamped) return;
        writeArtMeshProperty(
                UndoKind.KEYFORM_EDIT,
                modelSource,
                objectSource,
                form,
                "drawOrder",
                "Set ArtMesh draw order",
                () -> handles().drawableFormSetDrawOrder().invoke(form, Integer.valueOf(clamped)),
                () -> integer(handles().drawableFormDrawOrder().invoke(form), "draw order") == clamped,
                () -> handles().drawableFormSetDrawOrder().invoke(form, Integer.valueOf(original)),
                () -> integer(handles().drawableFormDrawOrder().invoke(form), "draw order") == original);
    }

    /**
     * Targets.
     *
     * @param targets the targets
     * @param modelSource the model source
     */
    public void shiftDrawOrders(final Object modelSource, final List<DrawOrderShiftTarget> targets) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism shift draw orders", () -> {
                shiftDrawOrders(modelSource, targets);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        final java.util.ArrayList<DrawOrderShiftTarget> changed = new java.util.ArrayList<>();
        final java.util.ArrayList<Object> undoSources = new java.util.ArrayList<>();
        for (final DrawOrderShiftTarget target : targets) {
            if (target.originalDrawOrder() != target.targetDrawOrder()) {
                changed.add(target);
                undoSources.add(target.objectSource());
            }
        }
        if (changed.isEmpty()) {
            return;
        }
        writeEnvelope(
                UndoKind.KEYFORM_EDIT,
                Kind.ART_MESH,
                modelSource,
                undoSources,
                "Shift ArtMesh draw orders",
                () -> {
                    try {
                        for (final DrawOrderShiftTarget target : changed) {
                            handles()
                                    .drawableFormSetDrawOrder()
                                    .invoke(target.form(), Integer.valueOf(target.targetDrawOrder()));
                        }
                    } catch (RuntimeException failure) {
                        compensate(
                                "ArtMesh batch draw order",
                                failure,
                                () -> {
                                    for (final DrawOrderShiftTarget target : changed) {
                                        handles()
                                                .drawableFormSetDrawOrder()
                                                .invoke(target.form(), Integer.valueOf(target.originalDrawOrder()));
                                    }
                                },
                                () -> {
                                    for (final DrawOrderShiftTarget target : changed) {
                                        if (integer(
                                                        handles()
                                                                .drawableFormDrawOrder()
                                                                .invoke(target.form()),
                                                        "draw order")
                                                != target.originalDrawOrder()) {
                                            return false;
                                        }
                                    }
                                    return true;
                                });
                    }
                },
                () -> {
                    for (final DrawOrderShiftTarget target : changed) {
                        if (integer(handles().drawableFormDrawOrder().invoke(target.form()), "draw order")
                                != target.targetDrawOrder()) {
                            return false;
                        }
                    }
                    return true;
                },
                true);
    }

    /**
     * Set color.
     *
     * @param objectSource the object source
     * @param colorAlias the color alias
     * @param form the form
     * @param action the action
     * @param modelSource the model source
     * @param color the color
     */
    public void setColor(
            final Object modelSource,
            final Object objectSource,
            final Object form,
            final String colorAlias,
            final Color color,
            final String action) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setColor(modelSource, objectSource, form, colorAlias, color, action);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        if (targetVersionNumber(modelSource) < TARGET_VERSION_SDK42) {
            throw new UnsupportedOperationException(
                    action + " requires a Cubism 4.2+ model target (CUB3-3264/CUB3-3265).");
        }
        final Object hostColor = handles().colorSite(colorAlias).invoke(form);
        if (hostColor == null) {
            throw unavailable("Editor drawable color is unavailable.");
        }
        if (equalsColor(hostColor, color)) return;
        final Color original = core.readColor(hostColor);
        final String property =
                colorAlias.equals("cubism.editor-model.drawable-form.multiply-color") ? "multiplyColor" : "screenColor";
        writeArtMeshProperty(
                UndoKind.KEYFORM_EDIT,
                modelSource,
                objectSource,
                form,
                property,
                action,
                () -> setCapturedHostColor(hostColor, color),
                () -> equalsColor(hostColor, color),
                () -> setCapturedHostColor(hostColor, original),
                () -> equalsColor(hostColor, original));
    }

    void setCapturedHostColor(final Object hostColor, final Color color) {
        handles().floatColorSetRed().invoke(hostColor, Float.valueOf(color.red()));
        handles().floatColorSetGreen().invoke(hostColor, Float.valueOf(color.green()));
        handles().floatColorSetBlue().invoke(hostColor, Float.valueOf(color.blue()));
        handles().floatColorSetAlpha().invoke(hostColor, Float.valueOf(color.alpha()));
    }

    boolean equalsColor(final Object hostColor, final Color color) {
        final float red = number(handles().floatColorRed().invoke(hostColor), "ArtMesh color red");
        final float green = number(handles().floatColorGreen().invoke(hostColor), "ArtMesh color green");
        final float blue = number(handles().floatColorBlue().invoke(hostColor), "ArtMesh color blue");
        final float alpha = number(handles().floatColorAlpha().invoke(hostColor), "ArtMesh color alpha");
        return Float.compare(red, color.red()) == 0
                && Float.compare(green, color.green()) == 0
                && Float.compare(blue, color.blue()) == 0
                && Float.compare(alpha, color.alpha()) == 0;
    }

    /**
     * Set color composition.
     *
     * @param objectSource the object source
     * @param modelSource the model source
     * @param composition the composition
     */
    public void setColorComposition(
            final Object modelSource, final Object objectSource, final ColorComposition composition) {
        final ColorComposition requested = EditorCompositionCodec.requireWritableColorComposition(composition);
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setColorComposition(modelSource, objectSource, requested);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        final Object hostValue =
                hostEnumValue(handles().colorCompositionValues(), "Color composition", requested.name());
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                "Set ArtMesh color composition",
                () -> handles().artMeshSourceSetColorComposition().invoke(objectSource, hostValue),
                () -> handles().artMeshSourceColorComposition().invoke(objectSource) == hostValue);
    }

    /**
     * Set alpha composition.
     *
     * @param modelSource the model source
     * @param composition the composition
     * @param objectSource the object source
     */
    public void setAlphaComposition(
            final Object modelSource, final Object objectSource, final AlphaComposition composition) {
        final AlphaComposition requested = EditorCompositionCodec.requireWritableAlphaComposition(composition);
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setAlphaComposition(modelSource, objectSource, requested);
                return null;
            });
            return;
        }
        if (!supportsAlphaComposition()) {
            throw new UnsupportedOperationException(
                    "ArtMesh alpha composition is unavailable on this Cubism host (its verified record carries no"
                            + " AlphaComposition member family).");
        }
        requireInspectorWriteAuthorized();
        final Object hostValue =
                hostEnumValue(handles().alphaCompositionValues(), "Alpha composition", requested.name());
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                "Set ArtMesh alpha composition",
                () -> handles().artMeshSourceSetAlphaComposition().invoke(objectSource, hostValue),
                () -> handles().artMeshSourceAlphaComposition().invoke(objectSource) == hostValue);
    }

    Object hostEnumValue(final VerifiedMethodCallSite valuesSite, final String label, final String name) {
        final Object values = valuesSite.invokeStatic();
        if (!(values instanceof Object[] hostValues)) {
            throw unavailable("Editor " + label + " host values are unavailable.");
        }
        for (Object hostValue : hostValues) {
            if (hostValue instanceof Enum<?> mode && name.equals(mode.name())) {
                return hostValue;
            }
        }
        throw new UnsupportedOperationException(label + " " + name + " is not supported by this Cubism host.");
    }

    /**
     * Set culling.
     *
     * @param objectSource the object source
     * @param modelSource the model source
     * @param artMesh the art mesh
     * @param value the value
     */
    public void setCulling(
            final Object modelSource, final Object objectSource, final Object artMesh, final boolean value) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setCulling(modelSource, objectSource, artMesh, value);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        final boolean original =
                core.sourceFlag("cubism.editor-model.art-mesh-source.culling", objectSource, "ArtMesh culling state");
        if (original == value) {
            return;
        }
        writeArtMeshProperty(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                objectSource,
                "culling",
                "Set ArtMesh culling",
                () -> {
                    handles().artMeshSourceSetCulling().invoke(objectSource, Boolean.valueOf(value));
                    handles().artMeshSetupShader().invoke(artMesh, new Object[] {null});
                },
                () -> core.sourceFlag(
                                "cubism.editor-model.art-mesh-source.culling", objectSource, "ArtMesh culling state")
                        == value,
                () -> {
                    handles().artMeshSourceSetCulling().invoke(objectSource, Boolean.valueOf(original));
                    handles().artMeshSetupShader().invoke(artMesh, new Object[] {null});
                },
                () -> (authoringCoordinator != null
                                && authoringBinding.get() != null
                                && authoringCoordinator.isCreatedTargetRestored(authoringBinding.get(), objectSource))
                        || core.sourceFlag(
                                        "cubism.editor-model.art-mesh-source.culling",
                                        objectSource,
                                        "ArtMesh culling state")
                                == original);
    }

    /**
     * User data.
     *
     * @param objectSource the object source
     * @param modelSource the model source
     * @param userData the user data
     */
    public void setUserData(final Object modelSource, final Object objectSource, final String userData) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setUserData(modelSource, objectSource, userData);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        if (userData == null) throw new IllegalArgumentException("userData must not be null");
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                "Set ArtMesh user data",
                () -> handles().artMeshSourceSetUserData().invoke(objectSource, userData),
                () -> userData.equals(handles().artMeshSourceUserData().invoke(objectSource)));
    }

    /**
     * Write art mesh property.
     *
     * @param modelSource the model source
     * @param compensation the compensation
     * @param label the label
     * @param undoKind the undo kind
     * @param restored the restored
     * @param objectSource the object source
     * @param mutation the mutation
     * @param applied the applied
     * @param property the property
     * @param form the form
     */
    public abstract void writeArtMeshProperty(
            final UndoKind undoKind,
            final Object modelSource,
            final Object objectSource,
            final Object form,
            final String property,
            final String label,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored);

    /**
     * Kind.
     *
     * @param kind the kind
     */
    public abstract void requireWriteAuthorized(final Kind kind);

    abstract boolean supportsAlphaComposition();

    abstract void requireInspectorWriteAuthorized();

    abstract void writeEnvelope(
            final UndoKind undoKind,
            final Kind kind,
            final Object modelSource,
            final List<Object> undoObjectSources,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied,
            final boolean inspectorRefresh);
}
