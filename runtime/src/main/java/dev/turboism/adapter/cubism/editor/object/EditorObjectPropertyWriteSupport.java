package dev.turboism.adapter.cubism.editor.object;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.bridge.NativeWarpBezierBridge;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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

    /** Clip-mask batch envelope after the caller's dedicated capability admission. */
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
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Runnable update = () -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refresh(app, Kind.WARP, true);
        };
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":warp:" + core.objectId(objectSource),
                        label,
                        (edit, transactionLabel) -> {
                            final Object handler = resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-source.handler", objectSource);
                            final Object undo = resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit",
                                    handler,
                                    transactionLabel);
                            if (!Boolean.TRUE.equals(
                                    resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE)))
                                throw new IllegalStateException("Warp Undo admission failed");
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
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
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Runnable update = () -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refresh(app, Kind.ROTATION, true);
        };
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":rotation:" + core.objectId(objectSource),
                        label,
                        (edit, transactionLabel) -> {
                            final Object handler = resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-source.handler", objectSource);
                            final Object undo = resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit",
                                    handler,
                                    transactionLabel);
                            if (!Boolean.TRUE.equals(
                                    resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE)))
                                throw new IllegalStateException("Rotation Undo admission failed");
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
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

    public void refresh(final Object app, final Kind kind, final boolean inspector) {
        final Object completePack = resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
        resolver.invoke(
                kind == Kind.ART_MESH
                        ? "cubism.editor-model.complete-pack.update-part-palette"
                        : "cubism.editor-model.complete-pack.update-deformer-palette",
                completePack,
                Boolean.TRUE);
        if (inspector) {
            resolver.invoke("cubism.editor-model.complete-pack.update-deformer-palette", completePack, Boolean.TRUE);
        }
        resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
    }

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
        write(
                kind,
                modelSource,
                objectSource,
                action,
                () -> resolver.invoke(writeAlias, objectSource, Boolean.valueOf(value)),
                () -> core.sourceFlag(readAlias, objectSource, action) == value);
    }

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
        final float original = number(resolver.invoke(readAlias, form), action);
        if (Float.compare(original, value) == 0) return;
        if (kind == Kind.ART_MESH) {
            writeArtMeshProperty(
                    UndoKind.ALL_EDIT,
                    modelSource,
                    objectSource,
                    form,
                    OPACITY_PROPERTY,
                    action,
                    () -> resolver.invoke(writeAlias, form, Float.valueOf(value)),
                    () -> Float.compare(number(resolver.invoke(readAlias, form), action), value) == 0,
                    () -> resolver.invoke(writeAlias, form, Float.valueOf(original)),
                    () -> Float.compare(number(resolver.invoke(readAlias, form), action), original) == 0);
        } else {
            write(
                    kind,
                    modelSource,
                    objectSource,
                    action,
                    () -> resolver.invoke(writeAlias, form, Float.valueOf(value)),
                    () -> Float.compare(number(resolver.invoke(readAlias, form), action), value) == 0);
        }
    }

    int targetVersionNumber(final Object modelSource) {
        final Object version = resolver.invoke("cubism.editor-model.model-source.target-version", modelSource);
        return integer(
                resolver.invoke("cubism.editor-model.target-version.number", version), "Editor model target version");
    }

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
        final Object modelHandler = resolver.invoke("cubism.editor-model.model-source.handler", modelSource);
        final Object idMap = resolver.invoke("cubism.editor-model.model-handler.id-map", modelHandler);
        final Object duplicate = resolver.invoke("cubism.editor-model.id-map.contains", idMap, id);
        if (duplicate instanceof Boolean used && used) {
            throw new IllegalArgumentException("id is already used by another model object: " + id);
        }
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                "Set ArtMesh ID",
                () -> {
                    final Object drawableId = resolver.construct("cubism.editor-model.drawable-id.create", id);
                    resolver.invoke("cubism.editor-model.drawable-source.set-id", objectSource, drawableId);
                    resolver.invokeStatic(
                            "cubism.editor-model.model-source.verify",
                            modelSource,
                            Boolean.TRUE,
                            null,
                            Integer.valueOf(2),
                            null);
                    final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
                    final Object completePack =
                            resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
                    final Object updateManager =
                            resolver.invoke("cubism.editor-model.complete-pack.update-manager", completePack);
                    resolver.invoke("cubism.editor-model.update-manager.update-part", updateManager, Boolean.TRUE);
                    resolver.invoke("cubism.editor-model.update-manager.update-deformer", updateManager, Boolean.TRUE);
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
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Runnable update = () -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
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
                            final Object handler = resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-source.handler", source);
                            if (!resolver.isInstance(
                                    "cubism.editor-model.parameter-controllable-handler.class", handler)) {
                                throw unavailable("Editor object Undo handler is unavailable.");
                            }
                            // These factories eagerly mutate parent and local coordinates. The
                            // coordinator registers compensation before admission, including when
                            // undo.add rejects.
                            final Object undo = target == null
                                    ? resolver.invoke(
                                            "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid",
                                            handler,
                                            model,
                                            resolver.invoke(
                                                    "cubism.editor-model.deformer-guid.root",
                                                    resolver.readStaticField(
                                                            "cubism.editor-model.deformer-guid.companion")),
                                            Boolean.FALSE)
                                    : resolver.invoke(
                                            "cubism.editor-model.parameter-controllable-handler.change-target-deformer",
                                            handler,
                                            model,
                                            target);
                            if (!Boolean.TRUE.equals(
                                    resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE))) {
                                throw new IllegalStateException("ArtMesh parent Undo admission failed");
                            }
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
                        },
                        // Parent conversion needs current native instances for the next
                        // write/readback. Palettes and repaint can wait for the root commit.
                        () -> resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource),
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
            final Object object =
                    resolver.invoke("cubism.editor-model.model-source.get-object", modelSource, maskId.value());
            if (object == null
                    || !resolver.isInstance(
                            "cubism.editor-model.drawable-guid.class",
                            resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", object))) {
                throw new IllegalArgumentException(
                        "clipping mask ID does not resolve to a Drawable: " + maskId.value());
            }
            resolved.add(resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", object));
        }
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                current.source(),
                "Set ArtMesh clipping masks",
                () -> {
                    final Object clipList =
                            resolver.invoke("cubism.editor-model.art-mesh-source.clip-guid-list", current.source());
                    resolver.invoke("cubism.editor-model.id-list.clear", clipList);
                    if (!resolved.isEmpty()) {
                        resolver.invoke("cubism.editor-model.id-list.add-all", clipList, resolved);
                    }
                },
                () -> {
                    final Object clipList =
                            resolver.invoke("cubism.editor-model.art-mesh-source.clip-guid-list", current.source());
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
                () -> resolver.invoke(
                        "cubism.editor-model.art-mesh-source.set-invert-clipping-mask",
                        objectSource,
                        Boolean.valueOf(value)),
                () -> core.sourceFlag(
                                "cubism.editor-model.art-mesh-source.inverted-mask",
                                objectSource,
                                "ArtMesh inverted-mask state")
                        == value);
    }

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
        final int original =
                integer(resolver.invoke("cubism.editor-model.drawable-form.draw-order", form), "draw order");
        if (original == clamped) return;
        writeArtMeshProperty(
                UndoKind.KEYFORM_EDIT,
                modelSource,
                objectSource,
                form,
                "drawOrder",
                "Set ArtMesh draw order",
                () -> resolver.invoke(
                        "cubism.editor-model.drawable-form.set-draw-order", form, Integer.valueOf(clamped)),
                () -> integer(resolver.invoke("cubism.editor-model.drawable-form.draw-order", form), "draw order")
                        == clamped,
                () -> resolver.invoke(
                        "cubism.editor-model.drawable-form.set-draw-order", form, Integer.valueOf(original)),
                () -> integer(resolver.invoke("cubism.editor-model.drawable-form.draw-order", form), "draw order")
                        == original);
    }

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
                            resolver.invoke(
                                    "cubism.editor-model.drawable-form.set-draw-order",
                                    target.form(),
                                    Integer.valueOf(target.targetDrawOrder()));
                        }
                    } catch (RuntimeException failure) {
                        compensate(
                                "ArtMesh batch draw order",
                                failure,
                                () -> {
                                    for (final DrawOrderShiftTarget target : changed) {
                                        resolver.invoke(
                                                "cubism.editor-model.drawable-form.set-draw-order",
                                                target.form(),
                                                Integer.valueOf(target.originalDrawOrder()));
                                    }
                                },
                                () -> {
                                    for (final DrawOrderShiftTarget target : changed) {
                                        if (integer(
                                                        resolver.invoke(
                                                                "cubism.editor-model.drawable-form.draw-order",
                                                                target.form()),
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
                        if (integer(
                                        resolver.invoke("cubism.editor-model.drawable-form.draw-order", target.form()),
                                        "draw order")
                                != target.targetDrawOrder()) {
                            return false;
                        }
                    }
                    return true;
                },
                true);
    }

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
        final Object hostColor = resolver.invoke(colorAlias, form);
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
        resolver.invoke("cubism.editor-model.float-color.set-red", hostColor, Float.valueOf(color.red()));
        resolver.invoke("cubism.editor-model.float-color.set-green", hostColor, Float.valueOf(color.green()));
        resolver.invoke("cubism.editor-model.float-color.set-blue", hostColor, Float.valueOf(color.blue()));
        resolver.invoke("cubism.editor-model.float-color.set-alpha", hostColor, Float.valueOf(color.alpha()));
    }

    boolean equalsColor(final Object hostColor, final Color color) {
        final float red =
                number(resolver.invoke("cubism.editor-model.float-color.red", hostColor), "ArtMesh color red");
        final float green =
                number(resolver.invoke("cubism.editor-model.float-color.green", hostColor), "ArtMesh color green");
        final float blue =
                number(resolver.invoke("cubism.editor-model.float-color.blue", hostColor), "ArtMesh color blue");
        final float alpha =
                number(resolver.invoke("cubism.editor-model.float-color.alpha", hostColor), "ArtMesh color alpha");
        return Float.compare(red, color.red()) == 0
                && Float.compare(green, color.green()) == 0
                && Float.compare(blue, color.blue()) == 0
                && Float.compare(alpha, color.alpha()) == 0;
    }

    public void setColorComposition(
            final Object modelSource, final Object objectSource, final ColorComposition composition) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setColorComposition(modelSource, objectSource, composition);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        final Object hostValue =
                hostEnumValue("cubism.editor-model.color-composition.values", "Color composition", composition.name());
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                "Set ArtMesh color composition",
                () -> resolver.invoke(
                        "cubism.editor-model.art-mesh-source.set-color-composition", objectSource, hostValue),
                () -> resolver.invoke("cubism.editor-model.art-mesh-source.color-composition", objectSource)
                        == hostValue);
    }

    public void setAlphaComposition(
            final Object modelSource, final Object objectSource, final AlphaComposition composition) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setAlphaComposition(modelSource, objectSource, composition);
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
                hostEnumValue("cubism.editor-model.alpha-composition.values", "Alpha composition", composition.name());
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                "Set ArtMesh alpha composition",
                () -> resolver.invoke(
                        "cubism.editor-model.art-mesh-source.set-alpha-composition", objectSource, hostValue),
                () -> resolver.invoke("cubism.editor-model.art-mesh-source.alpha-composition", objectSource)
                        == hostValue);
    }

    Object hostEnumValue(final String valuesAlias, final String label, final String name) {
        final Object values = resolver.invokeStatic(valuesAlias);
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
                    resolver.invoke(
                            "cubism.editor-model.art-mesh-source.set-culling", objectSource, Boolean.valueOf(value));
                    resolver.invoke("cubism.editor-model.art-mesh.setup-shader", artMesh, new Object[] {null});
                },
                () -> core.sourceFlag(
                                "cubism.editor-model.art-mesh-source.culling", objectSource, "ArtMesh culling state")
                        == value,
                () -> {
                    resolver.invoke(
                            "cubism.editor-model.art-mesh-source.set-culling", objectSource, Boolean.valueOf(original));
                    resolver.invoke("cubism.editor-model.art-mesh.setup-shader", artMesh, new Object[] {null});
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
                () -> resolver.invoke("cubism.editor-model.art-mesh-source.set-user-data", objectSource, userData),
                () -> userData.equals(resolver.invoke("cubism.editor-model.art-mesh-source.user-data", objectSource)));
    }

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
