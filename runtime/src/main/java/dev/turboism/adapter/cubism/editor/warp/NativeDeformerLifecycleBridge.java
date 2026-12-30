package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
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
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.DeformerDeleteAndReflectResult;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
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

    private static final String ALIAS_SMART_EXPAND_INSTANCE = "cubism.deformer-lifecycle.smart-expand.helper.instance";
    private static final String ALIAS_SMART_EXPAND_EXECUTE = "cubism.deformer-lifecycle.smart-expand.helper.expand";

    private static final String ALIAS_MODEL_HANDLER_CLASS = "cubism.deformer-lifecycle.model-handler.class";
    private static final String ALIAS_MODEL_HANDLER_DELETE_AND_REFLECT =
            "cubism.deformer-lifecycle.model-handler.delete-and-reflect";

    private static final int DEFAULT_PARAMETER_GROUP_INDEX = -1;
    static final Set<EditorRefreshRequirement> LIFECYCLE_REFRESH = EnumSet.of(EditorRefreshRequirement.MARK_DIRTY);

    private static final EditorCallSiteScope<GeneratedDeformerLifecycleCallSites> LIFECYCLE_CALL_SITES =
            new EditorCallSiteScope<>(
                    GeneratedDeformerLifecycleCallSites::bind,
                    GeneratedDeformerLifecycleCallSites::isClosed,
                    GeneratedDeformerLifecycleCallSites::close);

    private static <T> T withLifecycleSites(
            final VerifiedMemberResolver lifecycleResolver,
            final java.util.function.Function<GeneratedDeformerLifecycleCallSites, T> action) {
        return LIFECYCLE_CALL_SITES.withHandles(lifecycleResolver, action);
    }

    private static void runWithLifecycleSites(
            final VerifiedMemberResolver lifecycleResolver,
            final java.util.function.Consumer<GeneratedDeformerLifecycleCallSites> action) {
        LIFECYCLE_CALL_SITES.withHandles(lifecycleResolver, sites -> {
            action.accept(sites);
            return null;
        });
    }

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
        return EditorHostThread.dispatch(
                "Auto-create deformers",
                () -> EditorDeformerEvaluationSupport.withWarpSites(
                        editorResolver,
                        editorSites -> withLifecycleSites(lifecycleResolver, lifecycleSites -> {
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
                                final Object nativeSlot =
                                        lifecycleSites.autoCreateSlotValueOf().invokeStatic(slot.name());
                                if (nativeSlot == null
                                        || !lifecycleSites.autoCreateSlotClass().isInstance(nativeSlot)) {
                                    throw new IllegalStateException(
                                            "Native auto-create deformer slot is unavailable: " + slot);
                                }
                                nativeAssignments.put(drawableGuid, nativeSlot);
                            }

                            final Object creator = lifecycleSites
                                    .autoCreateCreatorInit()
                                    .construct(model, ctx.completePack(), ctx.editMode());
                            final Map<Object, Object> createdBySlot = new LinkedHashMap<>();
                            final String subjectId = identity + ":deformers:auto-create";

                            writer.apply(EditorAuthoringWrite.of(
                                            "cubism.deformer.auto-create", "Turboism: Auto-Create Deformers")
                                    .subject(subjectId)
                                    .refusalLabel("Deformers.autoCreate")
                                    .admit((edit, label) -> {
                                        runWithLifecycleSites(
                                                lifecycleResolver,
                                                ls -> ls.autoCreateCreatorExecute()
                                                        .invoke(creator, nativeAssignments, createdBySlot, edit));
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
                                    final Object idObj = editorSites
                                            .parameterControllableSourceId()
                                            .invoke(entry.getValue());
                                    final Object idVal = idObj == null
                                            ? null
                                            : editorSites.idValue().invoke(idObj);
                                    if (idVal instanceof String idText && !idText.isBlank()) {
                                        createdMap.put(
                                                AutoDeformerSlot.valueOf(slotEnum.name()), new DeformerId(idText));
                                    }
                                }
                            }
                            return new AutoCreateDeformersResult(createdMap);
                        })));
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
        EditorHostThread.dispatch(
                "Smart-expand Warp Deformer",
                () -> withLifecycleSites(lifecycleResolver, lifecycleSites -> {
                    currentGuard.requireCurrent(identity, model);
                    final Object helper =
                            lifecycleSites.smartExpandHelperInstance().readStatic();
                    final String subjectId = identity + ":deformer:" + deformerId;
                    writer.apply(EditorAuthoringWrite.of(
                                    "cubism.deformer.smart-expand", "Turboism: Smart Expand Warp Deformer")
                            .subject(subjectId)
                            .refusalLabel("WarpDeformer.smartExpand")
                            .admit((edit, label) -> {
                                runWithLifecycleSites(
                                        lifecycleResolver,
                                        ls -> ls.smartExpandHelperExpand().invoke(helper, List.of(warpSource), edit));
                                refreshModel(editorResolver, modelSource);
                            })
                            .mutate(() -> refreshModel(editorResolver, modelSource))
                            .verifyApplied(() -> verifyWarpSourceReadable(editorResolver, deformerId, warpSource))
                            .refresh(LIFECYCLE_REFRESH)
                            .build());
                    return null;
                }));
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
        EditorHostThread.dispatch(
                "Reshape Warp Deformer",
                () -> withLifecycleSites(lifecycleResolver, lifecycleSites -> {
                    currentGuard.requireCurrent(identity, model);
                    final Object helper =
                            lifecycleSites.warpReshapeHelperInstance().readStatic();
                    final Object keyform =
                            lifecycleSites.warpDeformerCurrentKeyform().invoke(warpInstance);
                    final Object bezierCache = lifecycleSites
                            .warpDeformerBezierControllerCache()
                            .invoke(warpInstance, Integer.valueOf(editLevel));
                    final Object handler = lifecycleSites.warpDeformerHandler().invoke(warpInstance);
                    final String subjectId = identity + ":deformer:" + deformerId;

                    writer.apply(EditorAuthoringWrite.of("cubism.deformer.reshape", "Turboism: Reshape Warp Deformer")
                            .subject(subjectId)
                            .refusalLabel("WarpDeformer.reshape")
                            .admit((edit, label) -> {
                                final Object undo = withLifecycleSites(
                                        lifecycleResolver,
                                        ls -> ls.warpDeformerHandlerCreateUndoKeyform()
                                                .invoke(handler, label));
                                if (!addUndoEdit(editorResolver, edit, undo)) {
                                    throw new IllegalStateException("Warp reshape Undo admission failed.");
                                }
                            })
                            .mutate(() -> {
                                runWithLifecycleSites(
                                        lifecycleResolver,
                                        ls -> ls.warpReshapeHelperReshape()
                                                .invoke(helper, model, keyform, bezierCache));
                                refreshModel(editorResolver, modelSource);
                            })
                            .verifyApplied(() ->
                                    verifyWarpKeyformPositionsPresent(editorResolver, lifecycleResolver, warpInstance))
                            .refresh(LIFECYCLE_REFRESH)
                            .build());
                    return null;
                }));
    }

    static boolean hasOriginalShape(final VerifiedMemberResolver editorResolver, final Object deformerSource) {
        return NativeDeformerOriginalShapeBridge.hasOriginalShape(editorResolver, deformerSource);
    }

    static boolean hasOriginalShapeWithLifecycle(
            final VerifiedMemberResolver lifecycleResolver, final Object deformerSource) {
        return NativeDeformerOriginalShapeBridge.hasOriginalShapeWithLifecycle(lifecycleResolver, deformerSource);
    }

    static Optional<Deformer.OriginalShape> originalShape(
            final VerifiedMemberResolver editorResolver, final Object deformerSource) {
        return NativeDeformerOriginalShapeBridge.originalShape(editorResolver, deformerSource);
    }

    static Optional<Deformer.OriginalShape> originalShapeWithLifecycle(
            final VerifiedMemberResolver lifecycleResolver, final Object deformerSource) {
        return NativeDeformerOriginalShapeBridge.originalShapeWithLifecycle(lifecycleResolver, deformerSource);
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
        NativeDeformerOriginalShapeBridge.setAutoRefresh(
                editorResolver,
                lifecycleResolver,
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
        NativeDeformerOriginalShapeBridge.lockAutoRefresh(
                editorResolver,
                lifecycleResolver,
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
        NativeDeformerOriginalShapeBridge.restore(
                editorResolver,
                lifecycleResolver,
                currentGuard,
                coordinator,
                binding,
                identity,
                modelSource,
                model,
                deformerId,
                deformerSource);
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
        NativeDeformerOriginalShapeBridge.update(
                editorResolver,
                lifecycleResolver,
                currentGuard,
                coordinator,
                binding,
                identity,
                modelSource,
                model,
                deformerId,
                deformerInstance);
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
        NativeDeformerOriginalShapeBridge.delete(
                editorResolver,
                lifecycleResolver,
                currentGuard,
                coordinator,
                binding,
                identity,
                modelSource,
                model,
                deformerId,
                deformerSource);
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
        return EditorHostThread.dispatch(
                "Add rotation deformer parameter",
                () -> withLifecycleSites(lifecycleResolver, lifecycleSites -> {
                    currentGuard.requireCurrent(identity, model);
                    final Object helper = lifecycleSites.paramUtilsInstance().readStatic();
                    final String subjectId = identity + ":deformer:" + deformerId;
                    writer.apply(EditorAuthoringWrite.of(
                                    "cubism.deformer.add-rotation-parameter",
                                    "Turboism: Add Rotation Deformer Parameter")
                            .subject(subjectId)
                            .refusalLabel("RotationDeformer.addRotationParameter")
                            .admit((edit, label) -> {
                                runWithLifecycleSites(lifecycleResolver, ls -> {
                                    if (hasV53) {
                                        ls.paramUtilsAddRotationParamV53()
                                                .invoke(
                                                        helper,
                                                        model,
                                                        List.of(rotationInstance),
                                                        parameterName,
                                                        parameterId.value(),
                                                        Float.valueOf(maxAngle),
                                                        edit,
                                                        Integer.valueOf(DEFAULT_PARAMETER_GROUP_INDEX));
                                    } else {
                                        ls.paramUtilsAddRotationParamV50()
                                                .invoke(
                                                        helper,
                                                        model,
                                                        List.of(rotationInstance),
                                                        parameterName,
                                                        parameterId.value(),
                                                        Float.valueOf(maxAngle),
                                                        edit);
                                    }
                                });
                                refreshModel(editorResolver, modelSource);
                            })
                            .mutate(() -> refreshModel(editorResolver, modelSource))
                            .verifyApplied(() -> hasParameterId(editorResolver, model, parameterId.value()))
                            .refresh(LIFECYCLE_REFRESH)
                            .build());
                    return parameterId;
                }));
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
        return EditorHostThread.dispatch(
                "Delete deformer and reflect to children",
                () -> EditorDeformerEvaluationSupport.withWarpSites(
                        editorResolver,
                        editorSites -> withLifecycleSites(lifecycleResolver, lifecycleSites -> {
                            currentGuard.requireCurrent(identity, model);
                            final String targetGuidValue = readGuidValue(editorResolver, deformerSource);
                            if (targetGuidValue == null
                                    || !containsDeformerGuid(editorResolver, modelSource, targetGuidValue)) {
                                throw new NoSuchElementException("Cubism Deformer is absent: " + deformerId);
                            }
                            if (Boolean.TRUE.equals(editorSites
                                    .parameterControllableSourceLockedInHierarchy()
                                    .invoke(deformerSource))) {
                                throw new IllegalStateException(
                                        "Deformer is locked in hierarchy and cannot be deleted and reflected: "
                                                + deformerId);
                            }
                            final Object modelHandler =
                                    editorSites.modelSourceHandler().invoke(modelSource);
                            if (modelHandler == null
                                    || !lifecycleSites.modelHandlerClass().isInstance(modelHandler)) {
                                throw new IllegalStateException(
                                        "Editor ModelHandler is unavailable for deformer delete and reflect.");
                            }
                            final List<ModelObjectReference> affectedChildren =
                                    collectDirectDeformerChildren(editorResolver, modelSource, targetGuidValue);
                            final String subjectId = identity + ":deformer:" + deformerId;

                            writer.apply(EditorAuthoringWrite.of(
                                            "cubism.deformer.delete-and-reflect",
                                            "Turboism: Delete Deformer and Reflect to Children")
                                    .subject(subjectId)
                                    .refusalLabel("Deformer.deleteAndReflectToChildren")
                                    .admit((edit, label) -> {
                                        final Object undoable = withLifecycleSites(
                                                lifecycleResolver,
                                                ls -> ls.modelHandlerDeleteAndReflect()
                                                        .invoke(
                                                                modelHandler,
                                                                List.of(deformerSource),
                                                                model,
                                                                Boolean.TRUE));
                                        if (undoable != null) {
                                            EditorDeformerEvaluationSupport.runWithWarpSites(
                                                    editorResolver,
                                                    es -> es.undoAdd().invoke(edit, undoable));
                                        }
                                        refreshModel(editorResolver, modelSource);
                                    })
                                    .mutate(() -> refreshModel(editorResolver, modelSource))
                                    .verifyApplied(
                                            () -> !containsDeformerGuid(editorResolver, modelSource, targetGuidValue))
                                    .refresh(LIFECYCLE_REFRESH)
                                    .build());

                            return new DeformerDeleteAndReflectResult(
                                    new DeformerId(deformerId), affectedChildren, reflectedParameters);
                        })));
    }

    static void requireLifecycleAliases(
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

    static void requireCoordinator(
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String label) {
        if (coordinator == null || binding == null) {
            throw new UnsupportedOperationException(label + " requires a verified authoring transaction coordinator.");
        }
    }

    static ModelingContext resolveModelingContext(final VerifiedMemberResolver editorResolver) {
        return EditorDeformerEvaluationSupport.withWarpSites(editorResolver, sites -> {
            final Object app = sites.appControllerInstance().invokeStatic();
            final Object doc = sites.appControllerCurrentDocument().invoke(app);
            if (doc == null || !sites.modelingDocumentClass().isInstance(doc)) {
                throw new IllegalStateException("Active Cubism document is not a modeling document.");
            }
            final Object editMode = sites.modelingDocumentEditMode().invoke(doc);
            final Object view = sites.modelingDocumentLastActiveView().invoke(doc);
            final Object completePack = sites.viewCompletePack().invoke(view);
            return new ModelingContext(editMode, completePack);
        });
    }

    private static Map<String, Object> collectDrawableGuids(
            final VerifiedMemberResolver editorResolver, final Object model) {
        return EditorDeformerEvaluationSupport.withWarpSites(editorResolver, sites -> {
            final Map<String, Object> map = new LinkedHashMap<>();
            final Object all = sites.modelAllArtMeshes().invoke(model);
            if (all instanceof Iterable<?> iterable) {
                for (final Object drawable : iterable) {
                    if (drawable == null) continue;
                    final Object src = sites.artMeshSource().invoke(drawable);
                    if (src == null) continue;
                    final Object idObj = sites.parameterControllableSourceId().invoke(src);
                    final Object idVal = idObj == null ? null : sites.idValue().invoke(idObj);
                    final Object guid = sites.artMeshSourceGuid().invoke(src);
                    if (idVal instanceof String s && guid != null) {
                        map.put(s, guid);
                    }
                }
            }
            return map;
        });
    }

    static void refreshModel(final VerifiedMemberResolver editorResolver, final Object modelSource) {
        EditorDeformerEvaluationSupport.runWithWarpSites(
                editorResolver, sites -> sites.modelSourceUpdateInstances().invoke(modelSource));
    }

    static boolean addUndoEdit(final VerifiedMemberResolver editorResolver, final Object edit, final Object undo) {
        return Boolean.TRUE.equals(EditorDeformerEvaluationSupport.withWarpSites(
                editorResolver, sites -> sites.undoAdd().invoke(edit, undo, Boolean.TRUE)));
    }

    static Object readDeformerSource(final VerifiedMemberResolver editorResolver, final Object deformerInstance) {
        return EditorDeformerEvaluationSupport.withWarpSites(
                editorResolver, sites -> sites.deformerSource().invoke(deformerInstance));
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
        return EditorDeformerEvaluationSupport.withWarpSites(editorResolver, sites -> {
            final Object rows = sites.warpSourceRow().invoke(warpSource);
            final Object cols = sites.warpSourceCol().invoke(warpSource);
            return rows instanceof Number r && r.intValue() > 0 && cols instanceof Number c && c.intValue() > 0;
        });
    }

    private static boolean verifyWarpKeyformPositionsPresent(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final Object warpInstance) {
        final Object currentKeyform = withLifecycleSites(
                lifecycleResolver, ls -> ls.warpDeformerCurrentKeyform().invoke(warpInstance));
        if (currentKeyform == null) {
            return false;
        }
        final Object positions = EditorDeformerEvaluationSupport.withWarpSites(
                editorResolver, sites -> sites.warpFormPositions().invoke(currentKeyform));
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

    private static boolean hasParameterId(
            final VerifiedMemberResolver editorResolver, final Object model, final String expectedParameterId) {
        return EditorDeformerEvaluationSupport.withWarpSites(editorResolver, sites -> {
            final Object parameterSet = sites.modelParameterSet().invoke(model);
            if (parameterSet == null) {
                return false;
            }
            final Object rawParams = sites.parameterSetParameters().invoke(parameterSet);
            if (!(rawParams instanceof Iterable<?> parameters)) {
                return false;
            }
            for (final Object parameter : parameters) {
                if (parameter == null) {
                    continue;
                }
                final Object paramSource = sites.parameterSource().invoke(parameter);
                if (paramSource == null) {
                    continue;
                }
                final Object idObj = sites.parameterSourceId().invoke(paramSource);
                final Object idVal = idObj == null ? null : sites.idValue().invoke(idObj);
                if (expectedParameterId.equals(idVal)) {
                    return true;
                }
            }
            return false;
        });
    }

    static String readSourceId(final VerifiedMemberResolver editorResolver, final Object source) {
        return EditorDeformerEvaluationSupport.withWarpSites(editorResolver, sites -> {
            final Object idObj = sites.parameterControllableSourceId().invoke(source);
            final Object idVal = idObj == null ? null : sites.idValue().invoke(idObj);
            return idVal instanceof String text ? text : null;
        });
    }

    private static String readGuidValue(final VerifiedMemberResolver editorResolver, final Object source) {
        return EditorDeformerEvaluationSupport.withWarpSites(editorResolver, sites -> {
            final Object guid = sites.parameterControllableSourceGuid().invoke(source);
            final Object value = guid == null ? null : sites.guidValue().invoke(guid);
            return value instanceof String text && !text.isBlank() ? text : null;
        });
    }

    private static boolean containsDeformerGuid(
            final VerifiedMemberResolver editorResolver, final Object modelSource, final String targetGuidValue) {
        return EditorDeformerEvaluationSupport.withWarpSites(editorResolver, sites -> {
            final Object rawDeformers = sites.modelSourceAllDeformers().invoke(modelSource);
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
        });
    }

    private static List<ModelObjectReference> collectDirectDeformerChildren(
            final VerifiedMemberResolver editorResolver, final Object modelSource, final String targetGuidValue) {
        return EditorDeformerEvaluationSupport.withWarpSites(editorResolver, sites -> {
            final Object rawObjects = sites.modelSourceAllObjects().invoke(modelSource);
            if (!(rawObjects instanceof Iterable<?> objects)) {
                return List.of();
            }
            final List<ModelObjectReference> children = new ArrayList<>();
            for (final Object candidate : objects) {
                if (candidate == null) {
                    continue;
                }
                final Object parentDeformer =
                        sites.parameterControllableSourceTargetDeformerSource().invoke(candidate);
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
                final ModelObjectKind kind = classifyChildKind(editorResolver, sites, candidate);
                if (kind != null) {
                    children.add(new ModelObjectReference(kind, childId));
                }
            }
            return List.copyOf(children);
        });
    }

    private static ModelObjectKind classifyChildKind(
            final VerifiedMemberResolver editorResolver,
            final GeneratedEditorWarpCallSites sites,
            final Object source) {
        if (editorResolver.hasAlias(ALIAS_ART_MESH_SOURCE_CLASS)
                && sites.artMeshSourceClass().isInstance(source)) {
            return ModelObjectKind.ART_MESH;
        }
        if (editorResolver.hasAlias(ALIAS_WARP_SOURCE_CLASS)
                && sites.warpSourceClass().isInstance(source)) {
            return ModelObjectKind.WARP_DEFORMER;
        }
        if (editorResolver.hasAlias(ALIAS_ROTATION_SOURCE_CLASS)
                && sites.rotationSourceClass().isInstance(source)) {
            return ModelObjectKind.ROTATION_DEFORMER;
        }
        if (editorResolver.hasAlias(ALIAS_ART_PATH_SOURCE_CLASS)
                && sites.artPathSourceClass().isInstance(source)) {
            return ModelObjectKind.ART_PATH;
        }
        return null;
    }

    record ModelingContext(Object editMode, Object completePack) {}
}
