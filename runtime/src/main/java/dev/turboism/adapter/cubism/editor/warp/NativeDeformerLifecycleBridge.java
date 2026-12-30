package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.DeformerLifecycleSliceLoader;
import dev.turboism.mapping.verification.DeformerLifecycleVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoCreateDeformersResult;
import dev.turboism.sdk.cubism.model.AutoDeformerSlot;
import dev.turboism.sdk.cubism.model.DeformerDeleteAndReflectResult;
import dev.turboism.sdk.cubism.model.DeformerOriginalShape;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Point2;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Selection-free host adapter for Cubism deformer lifecycle operations:
 *
 * <ul>
 *   <li>Auto-create deformers ({@code 5.1.00+})</li>
 *   <li>Smart warp expansion ({@code 5.3.00+})</li>
 *   <li>Warp reshaping ({@code 5.0.00+})</li>
 *   <li>Deformer original-shape inspect/restore/update/delete ({@code 5.2.00+})</li>
 *   <li>Rotation deformer parameter addition ({@code 5.0.00+})</li>
 *   <li>Deformer delete and reflect to children ({@code 5.0.00+})</li>
 * </ul>
 *
 * <p>All obfuscated Cubism class, method, and field names are externalized in the
 * {@code deformer-lifecycle} verification family. Unsupported Cubism versions fail closed with
 * {@link UnsupportedOperationException} before opening any authoring transaction or mutating model
 * state or Undo history.</p>
 */
final class NativeDeformerLifecycleBridge {

    private static final String ALIAS_APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    private static final String ALIAS_CURRENT_DOCUMENT = "cubism.editor-model.app-controller.current-document";
    private static final String ALIAS_MODELING_DOCUMENT_CLASS = "cubism.editor-model.modeling-document.class";
    private static final String ALIAS_MODELING_EDIT_MODE = "cubism.editor-model.modeling-document.edit-mode";
    private static final String ALIAS_MODELING_LAST_ACTIVE_VIEW =
            "cubism.editor-model.modeling-document.last-active-view";
    private static final String ALIAS_VIEW_COMPLETE_PACK = "cubism.editor-model.view.complete-pack";
    private static final String ALIAS_UPDATE_INSTANCES = "cubism.editor-model.model-source.update-instances";
    private static final String ALIAS_UNDO_ADD = "cubism.editor-model.undo.add";
    private static final String ALIAS_MODEL_ALL_ART_MESHES = "cubism.editor-model.model.all-art-meshes";
    private static final String ALIAS_DRAWABLE_SOURCE = "cubism.editor-model.art-mesh.source";
    private static final String ALIAS_DRAWABLE_SOURCE_GUID = "cubism.editor-model.art-mesh-source.guid";
    private static final String ALIAS_SOURCE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String ALIAS_ID_VALUE = "cubism.editor-model.id.value";
    private static final String ALIAS_DEFORMER_SOURCE = "cubism.editor-model.deformer.source";
    private static final String ALIAS_WARP_SOURCE_ROW = "cubism.editor-model.warp-source.row";
    private static final String ALIAS_WARP_SOURCE_COL = "cubism.editor-model.warp-source.col";
    private static final String ALIAS_WARP_FORM_POSITIONS = "cubism.editor-model.warp-form.positions";
    private static final String ALIAS_MODEL_PARAMETER_SET = "cubism.editor-model.model.parameter-set";
    private static final String ALIAS_PARAMETER_SET_PARAMETERS = "cubism.editor-model.parameter-set.parameters";
    private static final String ALIAS_PARAMETER_SOURCE = "cubism.editor-model.parameter.source";
    private static final String ALIAS_PARAMETER_SOURCE_ID = "cubism.editor-model.parameter-source.id";
    private static final String ALIAS_MODEL_SOURCE_HANDLER = "cubism.editor-model.model-source.handler";
    private static final String ALIAS_MODEL_SOURCE_ALL_DEFORMERS = "cubism.editor-model.model-source.all-deformers";
    private static final String ALIAS_MODEL_SOURCE_ALL_OBJECTS = "cubism.editor-model.model-source.all-objects";
    private static final String ALIAS_SOURCE_GUID = "cubism.editor-model.parameter-controllable-source.guid";
    private static final String ALIAS_LOCKED_IN_HIERARCHY =
            "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy";
    private static final String ALIAS_TARGET_DEFORMER_SOURCE =
            "cubism.editor-model.parameter-controllable-source.target-deformer-source";
    private static final String ALIAS_GUID_VALUE = "cubism.editor-model.guid.value";
    private static final String ALIAS_ART_MESH_SOURCE_CLASS = "cubism.editor-model.art-mesh-source.class";
    private static final String ALIAS_WARP_SOURCE_CLASS = "cubism.editor-model.warp-source.class";
    private static final String ALIAS_ROTATION_SOURCE_CLASS = "cubism.editor-model.rotation-source.class";
    private static final String ALIAS_ART_PATH_SOURCE_CLASS = "cubism.editor-model.art-path-source.class";

    private static final String ALIAS_WARP_CURRENT_KEYFORM = "cubism.deformer-lifecycle.warp-deformer.current-keyform";
    private static final String ALIAS_WARP_BEZIER_CACHE =
            "cubism.deformer-lifecycle.warp-deformer.bezier-controller-cache";
    private static final String ALIAS_WARP_HANDLER = "cubism.deformer-lifecycle.warp-deformer.handler";
    private static final String ALIAS_WARP_HANDLER_CREATE_UNDO =
            "cubism.deformer-lifecycle.warp-deformer-handler.create-undo-keyform";
    private static final String ALIAS_WARP_RESHAPE_INSTANCE = "cubism.deformer-lifecycle.warp-reshape.helper.instance";
    private static final String ALIAS_WARP_RESHAPE_EXECUTE = "cubism.deformer-lifecycle.warp-reshape.helper.reshape";

    private static final String ALIAS_PARAM_UTILS_INSTANCE = "cubism.deformer-lifecycle.param-utils.instance";
    private static final String ALIAS_PARAM_UTILS_ADD_V50 =
            "cubism.deformer-lifecycle.param-utils.add-rotation-param-v50";
    private static final String ALIAS_PARAM_UTILS_ADD_V53 =
            "cubism.deformer-lifecycle.param-utils.add-rotation-param-v53";

    private static final String ALIAS_AUTO_CREATE_INIT = "cubism.deformer-lifecycle.auto-create.creator.init";
    private static final String ALIAS_AUTO_CREATE_EXECUTE = "cubism.deformer-lifecycle.auto-create.creator.execute";
    private static final String ALIAS_AUTO_CREATE_SLOT_CLASS = "cubism.deformer-lifecycle.auto-create.slot.class";
    private static final String ALIAS_AUTO_CREATE_SLOT_VALUE_OF = "cubism.deformer-lifecycle.auto-create.slot.value-of";

    private static final String ALIAS_ORIGINAL_SHAPE_INSTANCE =
            "cubism.deformer-lifecycle.original-shape.helper.instance";
    private static final String ALIAS_ORIGINAL_SHAPE_FIND = "cubism.deformer-lifecycle.original-shape.helper.find";
    private static final String ALIAS_ORIGINAL_SHAPE_UPDATE = "cubism.deformer-lifecycle.original-shape.helper.update";
    private static final String ALIAS_ORIGINAL_SHAPE_DELETE = "cubism.deformer-lifecycle.original-shape.helper.delete";
    private static final String ALIAS_ORIGINAL_SHAPE_RESTORE =
            "cubism.deformer-lifecycle.original-shape.helper.restore";
    private static final String ALIAS_ORIGINAL_SHAPE_POSITIONS =
            "cubism.deformer-lifecycle.original-shape.base.positions";
    private static final String ALIAS_ORIGINAL_SHAPE_LAST_UPDATED_TIME =
            "cubism.deformer-lifecycle.original-shape.base.last-updated-time";
    private static final String ALIAS_ORIGINAL_SHAPE_AUTO_REFRESH =
            "cubism.deformer-lifecycle.original-shape.base.auto-refresh";
    private static final String ALIAS_ORIGINAL_SHAPE_SET_AUTO_REFRESH =
            "cubism.deformer-lifecycle.original-shape.base.set-auto-refresh";
    private static final String ALIAS_ORIGINAL_SHAPE_LOCK_AUTO_REFRESH =
            "cubism.deformer-lifecycle.original-shape.base.lock-auto-refresh";
    private static final String ALIAS_ORIGINAL_SHAPE_CREATION_METHOD =
            "cubism.deformer-lifecycle.original-shape.base.creation-method";
    private static final String ALIAS_ORIGINAL_SHAPE_IS_AVAILABLE =
            "cubism.deformer-lifecycle.original-shape.base.is-available";
    private static final String ALIAS_ORIGINAL_SHAPE_WARP_CLASS = "cubism.deformer-lifecycle.original-shape.warp.class";
    private static final String ALIAS_ORIGINAL_SHAPE_WARP_COL = "cubism.deformer-lifecycle.original-shape.warp.col";
    private static final String ALIAS_ORIGINAL_SHAPE_WARP_ROW = "cubism.deformer-lifecycle.original-shape.warp.row";
    private static final String ALIAS_ORIGINAL_SHAPE_ROTATION_CLASS =
            "cubism.deformer-lifecycle.original-shape.rotation.class";
    private static final String ALIAS_ORIGINAL_SHAPE_ROTATION_BASE_ANGLE =
            "cubism.deformer-lifecycle.original-shape.rotation.base-angle";
    private static final String ALIAS_ORIGINAL_SHAPE_ROTATION_GLOBAL_ANGLE =
            "cubism.deformer-lifecycle.original-shape.rotation.global-angle";
    private static final String ALIAS_ORIGINAL_SHAPE_ROTATION_GLOBAL_SCALE =
            "cubism.deformer-lifecycle.original-shape.rotation.global-scale";
    private static final String ALIAS_ORIGINAL_SHAPE_ROTATION_CIRCLE_RADIUS_TIMES_SCALE =
            "cubism.deformer-lifecycle.original-shape.rotation.circle-radius-times-scale";
    private static final String ALIAS_ORIGINAL_SHAPE_ROTATION_HANDLE_LENGTH =
            "cubism.deformer-lifecycle.original-shape.rotation.handle-length";
    private static final String ALIAS_ORIGINAL_SHAPE_ROTATION_REFLECT_X =
            "cubism.deformer-lifecycle.original-shape.rotation.reflect-x";
    private static final String ALIAS_ORIGINAL_SHAPE_ROTATION_REFLECT_Y =
            "cubism.deformer-lifecycle.original-shape.rotation.reflect-y";
    private static final String ALIAS_ORIGINAL_SHAPE_UNDO_INIT = "cubism.deformer-lifecycle.original-shape.undo.init";

    private static final String ALIAS_SMART_EXPAND_INSTANCE = "cubism.deformer-lifecycle.smart-expand.helper.instance";
    private static final String ALIAS_SMART_EXPAND_EXECUTE = "cubism.deformer-lifecycle.smart-expand.helper.expand";

    private static final String ALIAS_MODEL_HANDLER_CLASS = "cubism.deformer-lifecycle.model-handler.class";
    private static final String ALIAS_MODEL_HANDLER_DELETE_AND_REFLECT =
            "cubism.deformer-lifecycle.model-handler.delete-and-reflect";

    private static final int DEFAULT_PARAMETER_GROUP_INDEX = -1;
    private static final Set<EditorRefreshRequirement> LIFECYCLE_REFRESH =
            EnumSet.of(EditorRefreshRequirement.MARK_DIRTY);

    private NativeDeformerLifecycleBridge() {}

    static AutoCreateDeformersResult autoCreate(
            final VerifiedMemberResolver editorResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final Map<ArtMeshId, AutoDeformerSlot> assignments) {
        return autoCreate(
                editorResolver,
                DeformerLifecycleSliceLoader.resolveFor(editorResolver).orElse(null),
                currentGuard,
                coordinator,
                binding,
                identity,
                modelSource,
                model,
                assignments);
    }

    static AutoCreateDeformersResult autoCreate(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final Map<ArtMeshId, AutoDeformerSlot> assignments) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        if (assignments == null || assignments.isEmpty()) {
            throw new IllegalArgumentException("assignments must not be null or empty");
        }
        requireLifecycleAliases(
                lifecycleResolver,
                DeformerLifecycleVerificationManifest.AUTO_CREATE_ALIASES,
                "Auto-create deformers requires Cubism Editor 5.1.00 or later.");
        requireCoordinator(coordinator, binding, "Auto-create deformers");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        return EditorHostThread.dispatch("Auto-create deformers", () -> {
            currentGuard.requireCurrent(identity, model);
            final ModelingContext ctx = resolveModelingContext(editorResolver);
            final Map<String, Object> drawableGuidsById = collectDrawableGuids(editorResolver, model);
            final Map<Object, Object> nativeAssignments = new LinkedHashMap<>();
            for (final Map.Entry<ArtMeshId, AutoDeformerSlot> entry : assignments.entrySet()) {
                final ArtMeshId meshId = Objects.requireNonNull(entry.getKey(), "artMeshId");
                final AutoDeformerSlot slot = Objects.requireNonNull(entry.getValue(), "slot");
                final Object drawableGuid = drawableGuidsById.get(meshId.value());
                if (drawableGuid == null) {
                    throw new NoSuchElementException("Cubism ArtMesh is absent: " + meshId.value());
                }
                final Object nativeSlot = lifecycleResolver.invokeStatic(ALIAS_AUTO_CREATE_SLOT_VALUE_OF, slot.name());
                if (nativeSlot == null || !lifecycleResolver.isInstance(ALIAS_AUTO_CREATE_SLOT_CLASS, nativeSlot)) {
                    throw new IllegalStateException("Native auto-create deformer slot is unavailable: " + slot);
                }
                nativeAssignments.put(drawableGuid, nativeSlot);
            }

            final Object creator =
                    lifecycleResolver.construct(ALIAS_AUTO_CREATE_INIT, model, ctx.completePack(), ctx.editMode());
            final Map<Object, Object> createdBySlot = new LinkedHashMap<>();
            final String subjectId = identity + ":deformers:auto-create";

            writer.apply(EditorAuthoringWrite.of("cubism.deformer.auto-create", "Turboism: Auto-Create Deformers")
                    .subject(subjectId)
                    .refusalLabel("Deformers.autoCreate")
                    .admit((edit, label) -> {
                        lifecycleResolver.invoke(
                                ALIAS_AUTO_CREATE_EXECUTE, creator, nativeAssignments, createdBySlot, edit);
                        refreshModel(editorResolver, modelSource);
                    })
                    .mutate(() -> refreshModel(editorResolver, modelSource))
                    .verifyApplied(() -> verifyAutoCreatedDeformers(editorResolver, createdBySlot))
                    .refresh(LIFECYCLE_REFRESH)
                    .build());

            currentGuard.requireCurrent(identity, model);
            final Map<AutoDeformerSlot, DeformerId> createdMap = new LinkedHashMap<>();
            for (final Map.Entry<Object, Object> entry : createdBySlot.entrySet()) {
                if (entry.getKey() instanceof Enum<?> slotEnum && entry.getValue() != null) {
                    final Object idObj = editorResolver.invoke(ALIAS_SOURCE_ID, entry.getValue());
                    final Object idVal = idObj == null ? null : editorResolver.invoke(ALIAS_ID_VALUE, idObj);
                    if (idVal instanceof String idText && !idText.isBlank()) {
                        createdMap.put(AutoDeformerSlot.valueOf(slotEnum.name()), new DeformerId(idText));
                    }
                }
            }
            return new AutoCreateDeformersResult(createdMap);
        });
    }

    static void smartExpand(
            final VerifiedMemberResolver editorResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object warpSource) {
        smartExpand(
                editorResolver,
                DeformerLifecycleSliceLoader.resolveFor(editorResolver).orElse(null),
                currentGuard,
                coordinator,
                binding,
                identity,
                modelSource,
                model,
                deformerId,
                warpSource);
    }

    static void smartExpand(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object warpSource) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(warpSource, "warpSource");
        requireLifecycleAliases(
                lifecycleResolver,
                DeformerLifecycleVerificationManifest.SMART_EXPAND_ALIASES,
                "Smart warp expansion requires Cubism Editor 5.3.00 or later.");
        requireCoordinator(coordinator, binding, "Smart warp expansion");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        EditorHostThread.dispatch("Smart-expand Warp Deformer", () -> {
            currentGuard.requireCurrent(identity, model);
            final Object helper = lifecycleResolver.readStaticField(ALIAS_SMART_EXPAND_INSTANCE);
            final String subjectId = identity + ":deformer:" + deformerId;
            writer.apply(EditorAuthoringWrite.of("cubism.deformer.smart-expand", "Turboism: Smart Expand Warp Deformer")
                    .subject(subjectId)
                    .refusalLabel("WarpDeformer.smartExpand")
                    .admit((edit, label) -> {
                        lifecycleResolver.invoke(ALIAS_SMART_EXPAND_EXECUTE, helper, List.of(warpSource), edit);
                        refreshModel(editorResolver, modelSource);
                    })
                    .mutate(() -> refreshModel(editorResolver, modelSource))
                    .verifyApplied(() -> verifyWarpSourceReadable(editorResolver, deformerId, warpSource))
                    .refresh(LIFECYCLE_REFRESH)
                    .build());
            return null;
        });
    }

    static void reshape(
            final VerifiedMemberResolver editorResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object warpInstance,
            final int editLevel) {
        reshape(
                editorResolver,
                DeformerLifecycleSliceLoader.resolveFor(editorResolver).orElse(null),
                currentGuard,
                coordinator,
                binding,
                identity,
                modelSource,
                model,
                deformerId,
                warpInstance,
                editLevel);
    }

    static void reshape(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object warpInstance,
            final int editLevel) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(warpInstance, "warpInstance");
        if (editLevel < 1 || editLevel > 3) {
            throw new IllegalArgumentException("editLevel must be between 1 and 3: " + editLevel);
        }
        requireLifecycleAliases(
                lifecycleResolver,
                DeformerLifecycleVerificationManifest.REQUIRED_ALIASES,
                "Warp reshape is unavailable on this Cubism Editor build.");
        requireCoordinator(coordinator, binding, "Warp reshape");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        EditorHostThread.dispatch("Reshape Warp Deformer", () -> {
            currentGuard.requireCurrent(identity, model);
            final Object helper = lifecycleResolver.readStaticField(ALIAS_WARP_RESHAPE_INSTANCE);
            final Object keyform = lifecycleResolver.invoke(ALIAS_WARP_CURRENT_KEYFORM, warpInstance);
            final Object bezierCache =
                    lifecycleResolver.invoke(ALIAS_WARP_BEZIER_CACHE, warpInstance, Integer.valueOf(editLevel));
            final Object handler = lifecycleResolver.invoke(ALIAS_WARP_HANDLER, warpInstance);
            final String subjectId = identity + ":deformer:" + deformerId;

            writer.apply(EditorAuthoringWrite.of("cubism.deformer.reshape", "Turboism: Reshape Warp Deformer")
                    .subject(subjectId)
                    .refusalLabel("WarpDeformer.reshape")
                    .admit((edit, label) -> {
                        final Object undo = lifecycleResolver.invoke(ALIAS_WARP_HANDLER_CREATE_UNDO, handler, label);
                        if (!Boolean.TRUE.equals(editorResolver.invoke(ALIAS_UNDO_ADD, edit, undo, Boolean.TRUE))) {
                            throw new IllegalStateException("Warp reshape Undo admission failed.");
                        }
                    })
                    .mutate(() -> {
                        lifecycleResolver.invoke(ALIAS_WARP_RESHAPE_EXECUTE, helper, model, keyform, bezierCache);
                        refreshModel(editorResolver, modelSource);
                    })
                    .verifyApplied(
                            () -> verifyWarpKeyformPositionsPresent(editorResolver, lifecycleResolver, warpInstance))
                    .refresh(LIFECYCLE_REFRESH)
                    .build());
            return null;
        });
    }

    static boolean hasOriginalShape(final VerifiedMemberResolver editorResolver, final Object deformerSource) {
        return hasOriginalShapeWithLifecycle(
                DeformerLifecycleSliceLoader.resolveFor(editorResolver).orElse(null), deformerSource);
    }

    static boolean hasOriginalShapeWithLifecycle(
            final VerifiedMemberResolver lifecycleResolver, final Object deformerSource) {
        Objects.requireNonNull(deformerSource, "deformerSource");
        requireLifecycleAliases(
                lifecycleResolver,
                DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES,
                "Deformer original shape requires Cubism Editor 5.2.00 or later.");
        final Object helper = lifecycleResolver.readStaticField(ALIAS_ORIGINAL_SHAPE_INSTANCE);
        final Object shape = lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_FIND, helper, deformerSource);
        return isOriginalShapeAvailable(lifecycleResolver, shape);
    }

    static Optional<DeformerOriginalShape> originalShape(
            final VerifiedMemberResolver editorResolver, final Object deformerSource) {
        return originalShapeWithLifecycle(
                DeformerLifecycleSliceLoader.resolveFor(editorResolver).orElse(null), deformerSource);
    }

    static Optional<DeformerOriginalShape> originalShapeWithLifecycle(
            final VerifiedMemberResolver lifecycleResolver, final Object deformerSource) {
        Objects.requireNonNull(deformerSource, "deformerSource");
        requireLifecycleAliases(
                lifecycleResolver,
                DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES,
                "Deformer original shape requires Cubism Editor 5.2.00 or later.");
        final Object helper = lifecycleResolver.readStaticField(ALIAS_ORIGINAL_SHAPE_INSTANCE);
        final Object shape = lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_FIND, helper, deformerSource);
        if (shape == null) {
            return Optional.empty();
        }
        return Optional.of(readOriginalShapeSnapshot(lifecycleResolver, shape));
    }

    static void setOriginalShapeAutoRefresh(
            final VerifiedMemberResolver editorResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource,
            final boolean autoRefreshAvailable) {
        setOriginalShapeAutoRefresh(
                editorResolver,
                DeformerLifecycleSliceLoader.resolveFor(editorResolver).orElse(null),
                currentGuard,
                coordinator,
                binding,
                identity,
                modelSource,
                model,
                deformerId,
                deformerSource,
                autoRefreshAvailable);
    }

    static void setOriginalShapeAutoRefresh(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource,
            final boolean autoRefreshAvailable) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(deformerSource, "deformerSource");
        requireLifecycleAliases(
                lifecycleResolver,
                DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES,
                "Deformer original shape requires Cubism Editor 5.2.00 or later.");
        requireCoordinator(coordinator, binding, "Set deformer original shape auto-refresh");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        EditorHostThread.dispatch("Set deformer original shape auto-refresh", () -> {
            currentGuard.requireCurrent(identity, model);
            final Object helper = lifecycleResolver.readStaticField(ALIAS_ORIGINAL_SHAPE_INSTANCE);
            final Object shape = lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_FIND, helper, deformerSource);
            if (!isOriginalShapeAvailable(lifecycleResolver, shape)) {
                throw new IllegalStateException(
                        "Deformer has no available original shape to update auto-refresh: " + deformerId);
            }
            final String subjectId = identity + ":deformer:" + deformerId;
            writer.apply(EditorAuthoringWrite.of(
                            "cubism.deformer.original-shape.set-auto-refresh",
                            "Turboism: Set Deformer Original Shape Auto-Refresh")
                    .subject(subjectId)
                    .refusalLabel("Deformer.setOriginalShapeAutoRefresh")
                    .admit((edit, label) -> {
                        final Object undo = lifecycleResolver.construct(ALIAS_ORIGINAL_SHAPE_UNDO_INIT, deformerSource);
                        if (!Boolean.TRUE.equals(editorResolver.invoke(ALIAS_UNDO_ADD, edit, undo, Boolean.TRUE))) {
                            throw new IllegalStateException(
                                    "Deformer original shape auto-refresh Undo admission failed.");
                        }
                    })
                    .mutate(() -> {
                        lifecycleResolver.invoke(
                                ALIAS_ORIGINAL_SHAPE_SET_AUTO_REFRESH, shape, Boolean.valueOf(autoRefreshAvailable));
                        refreshModel(editorResolver, modelSource);
                    })
                    .verifyApplied(() -> verifyOriginalShapeAutoRefresh(
                            lifecycleResolver, helper, deformerSource, autoRefreshAvailable))
                    .refresh(LIFECYCLE_REFRESH)
                    .build());
            return null;
        });
    }

    static void lockOriginalShapeAutoRefresh(
            final VerifiedMemberResolver editorResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource) {
        lockOriginalShapeAutoRefresh(
                editorResolver,
                DeformerLifecycleSliceLoader.resolveFor(editorResolver).orElse(null),
                currentGuard,
                coordinator,
                binding,
                identity,
                modelSource,
                model,
                deformerId,
                deformerSource);
    }

    static void lockOriginalShapeAutoRefresh(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(deformerSource, "deformerSource");
        requireLifecycleAliases(
                lifecycleResolver,
                DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES,
                "Deformer original shape requires Cubism Editor 5.2.00 or later.");
        requireCoordinator(coordinator, binding, "Lock deformer original shape auto-refresh");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        EditorHostThread.dispatch("Lock deformer original shape auto-refresh", () -> {
            currentGuard.requireCurrent(identity, model);
            final Object helper = lifecycleResolver.readStaticField(ALIAS_ORIGINAL_SHAPE_INSTANCE);
            final Object shape = lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_FIND, helper, deformerSource);
            if (!isOriginalShapeAvailable(lifecycleResolver, shape)) {
                throw new IllegalStateException(
                        "Deformer has no available original shape to lock auto-refresh: " + deformerId);
            }
            final String subjectId = identity + ":deformer:" + deformerId;
            writer.apply(EditorAuthoringWrite.of(
                            "cubism.deformer.original-shape.lock-auto-refresh",
                            "Turboism: Lock Deformer Original Shape Auto-Refresh")
                    .subject(subjectId)
                    .refusalLabel("Deformer.lockOriginalShapeAutoRefresh")
                    .admit((edit, label) -> {
                        final Object undo = lifecycleResolver.construct(ALIAS_ORIGINAL_SHAPE_UNDO_INIT, deformerSource);
                        if (!Boolean.TRUE.equals(editorResolver.invoke(ALIAS_UNDO_ADD, edit, undo, Boolean.TRUE))) {
                            throw new IllegalStateException(
                                    "Deformer original shape auto-refresh Undo admission failed.");
                        }
                    })
                    .mutate(() -> {
                        lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_LOCK_AUTO_REFRESH, shape);
                        refreshModel(editorResolver, modelSource);
                    })
                    .verifyApplied(
                            () -> verifyOriginalShapeAutoRefresh(lifecycleResolver, helper, deformerSource, false))
                    .refresh(LIFECYCLE_REFRESH)
                    .build());
            return null;
        });
    }

    static void restoreOriginalShape(
            final VerifiedMemberResolver editorResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource) {
        restoreOriginalShape(
                editorResolver,
                DeformerLifecycleSliceLoader.resolveFor(editorResolver).orElse(null),
                currentGuard,
                coordinator,
                binding,
                identity,
                modelSource,
                model,
                deformerId,
                deformerSource);
    }

    static void restoreOriginalShape(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(deformerSource, "deformerSource");
        requireLifecycleAliases(
                lifecycleResolver,
                DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES,
                "Deformer original shape requires Cubism Editor 5.2.00 or later.");
        requireCoordinator(coordinator, binding, "Restore deformer original shape");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        EditorHostThread.dispatch("Restore deformer original shape", () -> {
            currentGuard.requireCurrent(identity, model);
            final Object helper = lifecycleResolver.readStaticField(ALIAS_ORIGINAL_SHAPE_INSTANCE);
            final Object existing = lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_FIND, helper, deformerSource);
            if (!isOriginalShapeAvailable(lifecycleResolver, existing)) {
                throw new IllegalStateException("Deformer has no saved original shape to restore: " + deformerId);
            }
            final ModelingContext ctx = resolveModelingContext(editorResolver);
            final String subjectId = identity + ":deformer:" + deformerId;
            writer.apply(EditorAuthoringWrite.of(
                            "cubism.deformer.restore-original-shape", "Turboism: Restore Deformer Original Shape")
                    .subject(subjectId)
                    .refusalLabel("Deformer.restoreOriginalShape")
                    .admit((edit, label) -> {
                        lifecycleResolver.invoke(
                                ALIAS_ORIGINAL_SHAPE_RESTORE, helper, ctx.editMode(), List.of(deformerSource), edit);
                        refreshModel(editorResolver, modelSource);
                    })
                    .mutate(() -> refreshModel(editorResolver, modelSource))
                    .verifyApplied(() -> deformerId.equals(readSourceId(editorResolver, deformerSource))
                            && isOriginalShapeAvailable(
                                    lifecycleResolver,
                                    lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_FIND, helper, deformerSource)))
                    .refresh(LIFECYCLE_REFRESH)
                    .build());
            return null;
        });
    }

    static void updateOriginalShape(
            final VerifiedMemberResolver editorResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerInstance) {
        updateOriginalShape(
                editorResolver,
                DeformerLifecycleSliceLoader.resolveFor(editorResolver).orElse(null),
                currentGuard,
                coordinator,
                binding,
                identity,
                modelSource,
                model,
                deformerId,
                deformerInstance);
    }

    static void updateOriginalShape(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerInstance) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(deformerInstance, "deformerInstance");
        requireLifecycleAliases(
                lifecycleResolver,
                DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES,
                "Deformer original shape requires Cubism Editor 5.2.00 or later.");
        requireCoordinator(coordinator, binding, "Update deformer original shape");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        EditorHostThread.dispatch("Update deformer original shape", () -> {
            currentGuard.requireCurrent(identity, model);
            final Object helper = lifecycleResolver.readStaticField(ALIAS_ORIGINAL_SHAPE_INSTANCE);
            final String subjectId = identity + ":deformer:" + deformerId;
            writer.apply(EditorAuthoringWrite.of(
                            "cubism.deformer.update-original-shape", "Turboism: Update Deformer Original Shape")
                    .subject(subjectId)
                    .refusalLabel("Deformer.updateOriginalShape")
                    .admit((edit, label) -> {
                        lifecycleResolver.invoke(
                                ALIAS_ORIGINAL_SHAPE_UPDATE,
                                helper,
                                deformerInstance,
                                edit,
                                Boolean.TRUE,
                                Boolean.FALSE);
                        refreshModel(editorResolver, modelSource);
                    })
                    .mutate(() -> refreshModel(editorResolver, modelSource))
                    .verifyApplied(() ->
                            verifyOriginalShapePresent(editorResolver, lifecycleResolver, helper, deformerInstance))
                    .refresh(LIFECYCLE_REFRESH)
                    .build());
            return null;
        });
    }

    static void deleteOriginalShape(
            final VerifiedMemberResolver editorResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource) {
        deleteOriginalShape(
                editorResolver,
                DeformerLifecycleSliceLoader.resolveFor(editorResolver).orElse(null),
                currentGuard,
                coordinator,
                binding,
                identity,
                modelSource,
                model,
                deformerId,
                deformerSource);
    }

    static void deleteOriginalShape(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(deformerSource, "deformerSource");
        requireLifecycleAliases(
                lifecycleResolver,
                DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES,
                "Deformer original shape requires Cubism Editor 5.2.00 or later.");
        requireCoordinator(coordinator, binding, "Delete deformer original shape");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        EditorHostThread.dispatch("Delete deformer original shape", () -> {
            currentGuard.requireCurrent(identity, model);
            final Object helper = lifecycleResolver.readStaticField(ALIAS_ORIGINAL_SHAPE_INSTANCE);
            final String subjectId = identity + ":deformer:" + deformerId;
            writer.apply(EditorAuthoringWrite.of(
                            "cubism.deformer.delete-original-shape", "Turboism: Delete Deformer Original Shape")
                    .subject(subjectId)
                    .refusalLabel("Deformer.deleteOriginalShape")
                    .admit((edit, label) -> {
                        lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_DELETE, helper, deformerSource, edit);
                        refreshModel(editorResolver, modelSource);
                    })
                    .mutate(() -> refreshModel(editorResolver, modelSource))
                    .verifyApplied(
                            () -> lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_FIND, helper, deformerSource) == null)
                    .refresh(LIFECYCLE_REFRESH)
                    .build());
            return null;
        });
    }

    static ParameterId addRotationParameter(
            final VerifiedMemberResolver editorResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object rotationInstance,
            final String parameterName,
            final ParameterId parameterId,
            final float maxAngle) {
        return addRotationParameter(
                editorResolver,
                DeformerLifecycleSliceLoader.resolveFor(editorResolver).orElse(null),
                currentGuard,
                coordinator,
                binding,
                identity,
                modelSource,
                model,
                deformerId,
                rotationInstance,
                parameterName,
                parameterId,
                maxAngle);
    }

    static ParameterId addRotationParameter(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object rotationInstance,
            final String parameterName,
            final ParameterId parameterId,
            final float maxAngle) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(rotationInstance, "rotationInstance");
        if (parameterName == null || parameterName.isBlank()) {
            throw new IllegalArgumentException("parameterName must not be blank");
        }
        Objects.requireNonNull(parameterId, "parameterId");
        if (!Float.isFinite(maxAngle) || maxAngle <= 0f) {
            throw new IllegalArgumentException("maxAngle must be finite and positive: " + maxAngle);
        }
        requireLifecycleAliases(
                lifecycleResolver,
                DeformerLifecycleVerificationManifest.REQUIRED_ALIASES,
                "Rotation parameter addition is unavailable on this Cubism Editor build.");
        final boolean hasV53 = lifecycleResolver.hasAlias(ALIAS_PARAM_UTILS_ADD_V53);
        final boolean hasV50 = lifecycleResolver.hasAlias(ALIAS_PARAM_UTILS_ADD_V50);
        if (!hasV53 && !hasV50) {
            throw new UnsupportedOperationException(
                    "Rotation parameter addition is unavailable on this Cubism Editor build.");
        }
        requireCoordinator(coordinator, binding, "Add rotation deformer parameter");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        return EditorHostThread.dispatch("Add rotation deformer parameter", () -> {
            currentGuard.requireCurrent(identity, model);
            final Object helper = lifecycleResolver.readStaticField(ALIAS_PARAM_UTILS_INSTANCE);
            final String subjectId = identity + ":deformer:" + deformerId;
            writer.apply(EditorAuthoringWrite.of(
                            "cubism.deformer.add-rotation-parameter", "Turboism: Add Rotation Deformer Parameter")
                    .subject(subjectId)
                    .refusalLabel("RotationDeformer.addRotationParameter")
                    .admit((edit, label) -> {
                        if (hasV53) {
                            lifecycleResolver.invoke(
                                    ALIAS_PARAM_UTILS_ADD_V53,
                                    helper,
                                    model,
                                    List.of(rotationInstance),
                                    parameterName,
                                    parameterId.value(),
                                    Float.valueOf(maxAngle),
                                    edit,
                                    Integer.valueOf(DEFAULT_PARAMETER_GROUP_INDEX));
                        } else {
                            lifecycleResolver.invoke(
                                    ALIAS_PARAM_UTILS_ADD_V50,
                                    helper,
                                    model,
                                    List.of(rotationInstance),
                                    parameterName,
                                    parameterId.value(),
                                    Float.valueOf(maxAngle),
                                    edit);
                        }
                        refreshModel(editorResolver, modelSource);
                    })
                    .mutate(() -> refreshModel(editorResolver, modelSource))
                    .verifyApplied(() -> hasParameterId(editorResolver, model, parameterId.value()))
                    .refresh(LIFECYCLE_REFRESH)
                    .build());
            return parameterId;
        });
    }

    static DeformerDeleteAndReflectResult deleteAndReflectToChildren(
            final VerifiedMemberResolver editorResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource,
            final List<ParameterId> boundParameters) {
        return deleteAndReflectToChildren(
                editorResolver,
                DeformerLifecycleSliceLoader.resolveFor(editorResolver).orElse(null),
                currentGuard,
                coordinator,
                binding,
                identity,
                modelSource,
                model,
                deformerId,
                deformerSource,
                boundParameters);
    }

    static DeformerDeleteAndReflectResult deleteAndReflectToChildren(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource,
            final List<ParameterId> boundParameters) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(deformerSource, "deformerSource");
        if (deformerId == null || deformerId.isBlank()) {
            throw new IllegalArgumentException("deformerId must not be blank");
        }
        requireLifecycleAliases(
                lifecycleResolver,
                DeformerLifecycleVerificationManifest.DELETE_AND_REFLECT_ALIASES,
                "Deformer delete and reflect to children is unavailable on this Cubism Editor build.");
        requireCoordinator(coordinator, binding, "Delete deformer and reflect to children");

        final List<ParameterId> reflectedParameters =
                boundParameters == null ? List.of() : List.copyOf(new LinkedHashSet<>(boundParameters));
        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        return EditorHostThread.dispatch("Delete deformer and reflect to children", () -> {
            currentGuard.requireCurrent(identity, model);
            final String targetGuidValue = readGuidValue(editorResolver, deformerSource);
            if (targetGuidValue == null || !containsDeformerGuid(editorResolver, modelSource, targetGuidValue)) {
                throw new NoSuchElementException("Cubism Deformer is absent: " + deformerId);
            }
            if (Boolean.TRUE.equals(editorResolver.invoke(ALIAS_LOCKED_IN_HIERARCHY, deformerSource))) {
                throw new IllegalStateException(
                        "Deformer is locked in hierarchy and cannot be deleted and reflected: " + deformerId);
            }
            final Object modelHandler = editorResolver.invoke(ALIAS_MODEL_SOURCE_HANDLER, modelSource);
            if (modelHandler == null || !lifecycleResolver.isInstance(ALIAS_MODEL_HANDLER_CLASS, modelHandler)) {
                throw new IllegalStateException("Editor ModelHandler is unavailable for deformer delete and reflect.");
            }
            final List<ModelObjectReference> affectedChildren =
                    collectDirectDeformerChildren(editorResolver, modelSource, targetGuidValue);
            final String subjectId = identity + ":deformer:" + deformerId;

            writer.apply(EditorAuthoringWrite.of(
                            "cubism.deformer.delete-and-reflect", "Turboism: Delete Deformer and Reflect to Children")
                    .subject(subjectId)
                    .refusalLabel("Deformer.deleteAndReflectToChildren")
                    .admit((edit, label) -> {
                        final Object undoable = lifecycleResolver.invoke(
                                ALIAS_MODEL_HANDLER_DELETE_AND_REFLECT,
                                modelHandler,
                                List.of(deformerSource),
                                model,
                                Boolean.TRUE);
                        if (undoable != null) {
                            editorResolver.invoke(ALIAS_UNDO_ADD, edit, undoable);
                        }
                        refreshModel(editorResolver, modelSource);
                    })
                    .mutate(() -> refreshModel(editorResolver, modelSource))
                    .verifyApplied(() -> !containsDeformerGuid(editorResolver, modelSource, targetGuidValue))
                    .refresh(LIFECYCLE_REFRESH)
                    .build());

            return new DeformerDeleteAndReflectResult(
                    new DeformerId(deformerId), affectedChildren, reflectedParameters);
        });
    }

    private static void requireLifecycleAliases(
            final VerifiedMemberResolver lifecycleResolver, final Set<String> required, final String message) {
        if (lifecycleResolver == null) {
            throw new UnsupportedOperationException(message);
        }
        for (final String alias : required) {
            if (!lifecycleResolver.hasAlias(alias)) {
                throw new UnsupportedOperationException(message);
            }
        }
    }

    private static void requireCoordinator(
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String label) {
        if (coordinator == null || binding == null) {
            throw new UnsupportedOperationException(label + " requires a verified authoring transaction coordinator.");
        }
    }

    private static ModelingContext resolveModelingContext(final VerifiedMemberResolver editorResolver) {
        final Object app = editorResolver.invokeStatic(ALIAS_APP_INSTANCE);
        final Object doc = editorResolver.invoke(ALIAS_CURRENT_DOCUMENT, app);
        if (doc == null || !editorResolver.isInstance(ALIAS_MODELING_DOCUMENT_CLASS, doc)) {
            throw new IllegalStateException("Active Cubism document is not a modeling document.");
        }
        final Object editMode = editorResolver.invoke(ALIAS_MODELING_EDIT_MODE, doc);
        final Object view = editorResolver.invoke(ALIAS_MODELING_LAST_ACTIVE_VIEW, doc);
        final Object completePack = editorResolver.invoke(ALIAS_VIEW_COMPLETE_PACK, view);
        return new ModelingContext(editMode, completePack);
    }

    private static Map<String, Object> collectDrawableGuids(
            final VerifiedMemberResolver editorResolver, final Object model) {
        final Map<String, Object> map = new LinkedHashMap<>();
        final Object all = editorResolver.invoke(ALIAS_MODEL_ALL_ART_MESHES, model);
        if (all instanceof Iterable<?> iterable) {
            for (final Object drawable : iterable) {
                if (drawable == null) continue;
                final Object src = editorResolver.invoke(ALIAS_DRAWABLE_SOURCE, drawable);
                if (src == null) continue;
                final Object idObj = editorResolver.invoke(ALIAS_SOURCE_ID, src);
                final Object idVal = idObj == null ? null : editorResolver.invoke(ALIAS_ID_VALUE, idObj);
                final Object guid = editorResolver.invoke(ALIAS_DRAWABLE_SOURCE_GUID, src);
                if (idVal instanceof String s && guid != null) {
                    map.put(s, guid);
                }
            }
        }
        return map;
    }

    private static void refreshModel(final VerifiedMemberResolver editorResolver, final Object modelSource) {
        editorResolver.invoke(ALIAS_UPDATE_INSTANCES, modelSource);
    }

    private static boolean verifyAutoCreatedDeformers(
            final VerifiedMemberResolver editorResolver, final Map<Object, Object> createdBySlot) {
        if (createdBySlot.isEmpty()) {
            return false;
        }
        for (final Object created : createdBySlot.values()) {
            final String idText = created == null ? null : readSourceId(editorResolver, created);
            if (idText == null || idText.isBlank()) {
                return false;
            }
        }
        return true;
    }

    private static boolean verifyWarpSourceReadable(
            final VerifiedMemberResolver editorResolver, final String deformerId, final Object warpSource) {
        if (!deformerId.equals(readSourceId(editorResolver, warpSource))) {
            return false;
        }
        final Object rows = editorResolver.invoke(ALIAS_WARP_SOURCE_ROW, warpSource);
        final Object cols = editorResolver.invoke(ALIAS_WARP_SOURCE_COL, warpSource);
        return rows instanceof Number r && r.intValue() > 0 && cols instanceof Number c && c.intValue() > 0;
    }

    private static boolean verifyWarpKeyformPositionsPresent(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final Object warpInstance) {
        final Object currentKeyform = lifecycleResolver.invoke(ALIAS_WARP_CURRENT_KEYFORM, warpInstance);
        if (currentKeyform == null) {
            return false;
        }
        final Object positions = editorResolver.invoke(ALIAS_WARP_FORM_POSITIONS, currentKeyform);
        if (!(positions instanceof float[] arr) || arr.length == 0) {
            return false;
        }
        for (final float v : arr) {
            if (!Float.isFinite(v)) {
                return false;
            }
        }
        return true;
    }

    private static boolean verifyOriginalShapePresent(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final Object helper,
            final Object deformerInstance) {
        final Object source = editorResolver.invoke(ALIAS_DEFORMER_SOURCE, deformerInstance);
        if (source == null) {
            return false;
        }
        return isOriginalShapeAvailable(
                lifecycleResolver, lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_FIND, helper, source));
    }

    private static boolean isOriginalShapeAvailable(
            final VerifiedMemberResolver lifecycleResolver, final Object shape) {
        return shape != null && Boolean.TRUE.equals(lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_IS_AVAILABLE, shape));
    }

    private static boolean verifyOriginalShapeAutoRefresh(
            final VerifiedMemberResolver lifecycleResolver,
            final Object helper,
            final Object deformerSource,
            final boolean expected) {
        final Object updated = lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_FIND, helper, deformerSource);
        return isOriginalShapeAvailable(lifecycleResolver, updated)
                && Boolean.valueOf(expected)
                        .equals(lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_AUTO_REFRESH, updated));
    }

    private static DeformerOriginalShape readOriginalShapeSnapshot(
            final VerifiedMemberResolver lifecycleResolver, final Object shape) {
        final List<Point2> positions = readPositions(lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_POSITIONS, shape));
        final Object rawTime = lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_LAST_UPDATED_TIME, shape);
        final Optional<ZonedDateTime> lastUpdatedTime =
                rawTime instanceof ZonedDateTime zdt ? Optional.of(zdt) : Optional.empty();
        final boolean autoRefreshAvailable =
                Boolean.TRUE.equals(lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_AUTO_REFRESH, shape));
        final DeformerOriginalShape.CreationMethod creationMethod =
                readCreationMethod(lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_CREATION_METHOD, shape));
        final boolean available =
                Boolean.TRUE.equals(lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_IS_AVAILABLE, shape));

        if (lifecycleResolver.isInstance(ALIAS_ORIGINAL_SHAPE_WARP_CLASS, shape)) {
            final int col = requireInt(lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_WARP_COL, shape), "col");
            final int row = requireInt(lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_WARP_ROW, shape), "row");
            return new DeformerOriginalShape.Warp(
                    positions, lastUpdatedTime, autoRefreshAvailable, creationMethod, available, col, row);
        }
        if (lifecycleResolver.isInstance(ALIAS_ORIGINAL_SHAPE_ROTATION_CLASS, shape)) {
            final float baseAngle = requireFloat(
                    lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_ROTATION_BASE_ANGLE, shape), "baseAngle");
            final float globalAngle = requireFloat(
                    lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_ROTATION_GLOBAL_ANGLE, shape), "globalAngle");
            final float globalScale = requireFloat(
                    lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_ROTATION_GLOBAL_SCALE, shape), "globalScale");
            final float circleRadiusTimesScale = requireFloat(
                    lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_ROTATION_CIRCLE_RADIUS_TIMES_SCALE, shape),
                    "circleRadiusTimesScale");
            final float handleLength = requireFloat(
                    lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_ROTATION_HANDLE_LENGTH, shape), "handleLength");
            final boolean reflectX =
                    Boolean.TRUE.equals(lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_ROTATION_REFLECT_X, shape));
            final boolean reflectY =
                    Boolean.TRUE.equals(lifecycleResolver.invoke(ALIAS_ORIGINAL_SHAPE_ROTATION_REFLECT_Y, shape));
            return new DeformerOriginalShape.Rotation(
                    positions,
                    lastUpdatedTime,
                    autoRefreshAvailable,
                    creationMethod,
                    available,
                    baseAngle,
                    globalAngle,
                    globalScale,
                    circleRadiusTimesScale,
                    handleLength,
                    reflectX,
                    reflectY);
        }
        throw new IllegalStateException("Unsupported native deformer original shape type: "
                + shape.getClass().getName());
    }

    private static List<Point2> readPositions(final Object rawPositions) {
        if (rawPositions == null) {
            return List.of();
        }
        if (!(rawPositions instanceof float[] arr)) {
            throw new IllegalStateException("Unexpected deformer original shape positions type: "
                    + rawPositions.getClass().getName());
        }
        if ((arr.length & 1) != 0) {
            throw new IllegalStateException("Deformer original shape positions length must be even: " + arr.length);
        }
        if (arr.length == 0) {
            return List.of();
        }
        final List<Point2> points = new ArrayList<>(arr.length / 2);
        for (int i = 0; i < arr.length; i += 2) {
            points.add(new Point2(arr[i], arr[i + 1]));
        }
        return List.copyOf(points);
    }

    private static DeformerOriginalShape.CreationMethod readCreationMethod(final Object rawMethod) {
        if (rawMethod instanceof Enum<?> hostEnum) {
            try {
                return DeformerOriginalShape.CreationMethod.valueOf(hostEnum.name());
            } catch (IllegalArgumentException ex) {
                throw new IllegalStateException("Unknown native original shape CreationMethod: " + hostEnum.name(), ex);
            }
        }
        throw new IllegalStateException("Missing or invalid native original shape CreationMethod: " + rawMethod);
    }

    private static int requireInt(final Object raw, final String name) {
        if (raw instanceof Number n) {
            return n.intValue();
        }
        throw new IllegalStateException("Missing or invalid integer field " + name + ": " + raw);
    }

    private static float requireFloat(final Object raw, final String name) {
        if (raw instanceof Number n) {
            return n.floatValue();
        }
        throw new IllegalStateException("Missing or invalid float field " + name + ": " + raw);
    }

    private static boolean hasParameterId(
            final VerifiedMemberResolver editorResolver, final Object model, final String expectedParameterId) {
        final Object parameterSet = editorResolver.invoke(ALIAS_MODEL_PARAMETER_SET, model);
        if (parameterSet == null) {
            return false;
        }
        final Object rawParams = editorResolver.invoke(ALIAS_PARAMETER_SET_PARAMETERS, parameterSet);
        if (!(rawParams instanceof Iterable<?> parameters)) {
            return false;
        }
        for (final Object parameter : parameters) {
            if (parameter == null) {
                continue;
            }
            final Object paramSource = editorResolver.invoke(ALIAS_PARAMETER_SOURCE, parameter);
            if (paramSource == null) {
                continue;
            }
            final Object idObj = editorResolver.invoke(ALIAS_PARAMETER_SOURCE_ID, paramSource);
            final Object idVal = idObj == null ? null : editorResolver.invoke(ALIAS_ID_VALUE, idObj);
            if (expectedParameterId.equals(idVal)) {
                return true;
            }
        }
        return false;
    }

    private static String readSourceId(final VerifiedMemberResolver editorResolver, final Object source) {
        final Object idObj = editorResolver.invoke(ALIAS_SOURCE_ID, source);
        final Object idVal = idObj == null ? null : editorResolver.invoke(ALIAS_ID_VALUE, idObj);
        return idVal instanceof String text ? text : null;
    }

    private static String readGuidValue(final VerifiedMemberResolver editorResolver, final Object source) {
        final Object guid = editorResolver.invoke(ALIAS_SOURCE_GUID, source);
        final Object value = guid == null ? null : editorResolver.invoke(ALIAS_GUID_VALUE, guid);
        return value instanceof String text && !text.isBlank() ? text : null;
    }

    private static boolean containsDeformerGuid(
            final VerifiedMemberResolver editorResolver, final Object modelSource, final String targetGuidValue) {
        final Object rawDeformers = editorResolver.invoke(ALIAS_MODEL_SOURCE_ALL_DEFORMERS, modelSource);
        if (!(rawDeformers instanceof Iterable<?> deformers)) {
            return false;
        }
        for (final Object candidate : deformers) {
            if (candidate == null) {
                continue;
            }
            if (targetGuidValue.equals(readGuidValue(editorResolver, candidate))) {
                return true;
            }
        }
        return false;
    }

    private static List<ModelObjectReference> collectDirectDeformerChildren(
            final VerifiedMemberResolver editorResolver, final Object modelSource, final String targetGuidValue) {
        final Object rawObjects = editorResolver.invoke(ALIAS_MODEL_SOURCE_ALL_OBJECTS, modelSource);
        if (!(rawObjects instanceof Iterable<?> objects)) {
            return List.of();
        }
        final List<ModelObjectReference> children = new ArrayList<>();
        for (final Object candidate : objects) {
            if (candidate == null) {
                continue;
            }
            final Object parentDeformer = editorResolver.invoke(ALIAS_TARGET_DEFORMER_SOURCE, candidate);
            if (parentDeformer == null) {
                continue;
            }
            if (!targetGuidValue.equals(readGuidValue(editorResolver, parentDeformer))) {
                continue;
            }
            final String childId = readSourceId(editorResolver, candidate);
            if (childId == null || childId.isBlank()) {
                continue;
            }
            final ModelObjectKind kind = classifyChildKind(editorResolver, candidate);
            if (kind != null) {
                children.add(new ModelObjectReference(kind, childId));
            }
        }
        return List.copyOf(children);
    }

    private static ModelObjectKind classifyChildKind(final VerifiedMemberResolver editorResolver, final Object source) {
        if (editorResolver.hasAlias(ALIAS_ART_MESH_SOURCE_CLASS)
                && editorResolver.isInstance(ALIAS_ART_MESH_SOURCE_CLASS, source)) {
            return ModelObjectKind.ART_MESH;
        }
        if (editorResolver.hasAlias(ALIAS_WARP_SOURCE_CLASS)
                && editorResolver.isInstance(ALIAS_WARP_SOURCE_CLASS, source)) {
            return ModelObjectKind.WARP_DEFORMER;
        }
        if (editorResolver.hasAlias(ALIAS_ROTATION_SOURCE_CLASS)
                && editorResolver.isInstance(ALIAS_ROTATION_SOURCE_CLASS, source)) {
            return ModelObjectKind.ROTATION_DEFORMER;
        }
        if (editorResolver.hasAlias(ALIAS_ART_PATH_SOURCE_CLASS)
                && editorResolver.isInstance(ALIAS_ART_PATH_SOURCE_CLASS, source)) {
            return ModelObjectKind.ART_PATH;
        }
        return null;
    }

    private record ModelingContext(Object editMode, Object completePack) {}
}
