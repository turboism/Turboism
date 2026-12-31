package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Rotate3D;
import dev.turboism.sdk.cubism.model.Rotate3DBinding;
import dev.turboism.sdk.cubism.model.Rotate3DConfig;
import dev.turboism.sdk.cubism.model.Rotate3DKeyformScope;
import dev.turboism.sdk.cubism.model.Rotate3DMethod;
import dev.turboism.sdk.cubism.model.Rotate3DTargetKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Reads, applies, and removes native Cubism Apply 3D Rotation ({@code CRotate3DExtension})
 * bindings on the Editor thread using verified selector contracts, native Undo admission,
 * and non-dialog keyform updates.
 */
public final class NativeRotate3DBridge {

    private static final String APPLY_WRITE_LABEL = "Apply 3D Rotation binding";
    private static final String APPLY_OPERATION_ID = "cubism.model.rotate-3d.apply";
    private static final String APPLY_ACTION_NAME = "Turboism: Apply 3D Rotation";
    private static final String APPLY_REFUSAL_LABEL = "Rotate3D.applyBinding";

    private static final String REMOVE_WRITE_LABEL = "Remove 3D Rotation binding";
    private static final String REMOVE_OPERATION_ID = "cubism.model.rotate-3d.remove";
    private static final String REMOVE_ACTION_NAME = "Turboism: Remove 3D Rotation";
    private static final String REMOVE_REFUSAL_LABEL = "Rotate3D.removeBinding";

    private static final String ALIAS_ALL_DEFORMERS = "cubism.editor-model.model-source.all-deformers";
    private static final String ALIAS_ALL_ART_MESHES = "cubism.editor-model.model-source.all-art-meshes";
    private static final String ALIAS_ALL_ART_PATHS = "cubism.editor-model.model-source.all-art-paths";
    private static final String ALIAS_ROTATION_SOURCE_CLASS = "cubism.editor-model.rotation-source.class";
    private static final String ALIAS_ART_MESH_SOURCE_CLASS = "cubism.editor-model.art-mesh-source.class";
    private static final String ALIAS_ART_PATH_SOURCE_CLASS = "cubism.editor-model.art-path-source.class";

    private static final String ALIAS_EXT_CLASS = "cubism.editor-model.rotate-3d-extension.class";
    private static final String ALIAS_EXT_CREATE = "cubism.editor-model.rotate-3d-extension.create";
    private static final String ALIAS_EXT_CAMERA_X = "cubism.editor-model.rotate-3d-extension.camera-x";
    private static final String ALIAS_EXT_SET_CAMERA_X = "cubism.editor-model.rotate-3d-extension.set-camera-x";
    private static final String ALIAS_EXT_CAMERA_Y = "cubism.editor-model.rotate-3d-extension.camera-y";
    private static final String ALIAS_EXT_SET_CAMERA_Y = "cubism.editor-model.rotate-3d-extension.set-camera-y";
    private static final String ALIAS_EXT_CENTER_X = "cubism.editor-model.rotate-3d-extension.center-x";
    private static final String ALIAS_EXT_SET_CENTER_X = "cubism.editor-model.rotate-3d-extension.set-center-x";
    private static final String ALIAS_EXT_CENTER_Y = "cubism.editor-model.rotate-3d-extension.center-y";
    private static final String ALIAS_EXT_SET_CENTER_Y = "cubism.editor-model.rotate-3d-extension.set-center-y";
    private static final String ALIAS_EXT_RANGE_X = "cubism.editor-model.rotate-3d-extension.rotation-range-x";
    private static final String ALIAS_EXT_SET_RANGE_X = "cubism.editor-model.rotate-3d-extension.set-rotation-range-x";
    private static final String ALIAS_EXT_RANGE_Y = "cubism.editor-model.rotate-3d-extension.rotation-range-y";
    private static final String ALIAS_EXT_SET_RANGE_Y = "cubism.editor-model.rotate-3d-extension.set-rotation-range-y";
    private static final String ALIAS_EXT_SYMMETRY_X = "cubism.editor-model.rotate-3d-extension.symmetry-x";
    private static final String ALIAS_EXT_SET_SYMMETRY_X = "cubism.editor-model.rotate-3d-extension.set-symmetry-x";
    private static final String ALIAS_EXT_SYMMETRY_Y = "cubism.editor-model.rotate-3d-extension.symmetry-y";
    private static final String ALIAS_EXT_SET_SYMMETRY_Y = "cubism.editor-model.rotate-3d-extension.set-symmetry-y";
    private static final String ALIAS_EXT_Z_OFFSET = "cubism.editor-model.rotate-3d-extension.z-offset";
    private static final String ALIAS_EXT_SET_Z_OFFSET = "cubism.editor-model.rotate-3d-extension.set-z-offset";
    private static final String ALIAS_EXT_PERSPECTIVE = "cubism.editor-model.rotate-3d-extension.perspective";
    private static final String ALIAS_EXT_SET_PERSPECTIVE = "cubism.editor-model.rotate-3d-extension.set-perspective";
    private static final String ALIAS_EXT_METHOD = "cubism.editor-model.rotate-3d-extension.rotation-method";
    private static final String ALIAS_EXT_SET_METHOD = "cubism.editor-model.rotate-3d-extension.set-rotation-method";
    private static final String ALIAS_EXT_PARAM_0 = "cubism.editor-model.rotate-3d-extension.mapped-parameter-guid-0";
    private static final String ALIAS_EXT_SET_PARAM_0 =
            "cubism.editor-model.rotate-3d-extension.set-mapped-parameter-guid-0";
    private static final String ALIAS_EXT_PARAM_1 = "cubism.editor-model.rotate-3d-extension.mapped-parameter-guid-1";
    private static final String ALIAS_EXT_SET_PARAM_1 =
            "cubism.editor-model.rotate-3d-extension.set-mapped-parameter-guid-1";
    private static final String ALIAS_EXT_DEPTH = "cubism.editor-model.rotate-3d-extension.depth-estimation-enabled";
    private static final String ALIAS_EXT_SET_DEPTH =
            "cubism.editor-model.rotate-3d-extension.set-depth-estimation-enabled";
    private static final String ALIAS_EXT_FILTER = "cubism.editor-model.rotate-3d-extension.keyform-filter-kind";
    private static final String ALIAS_EXT_SET_FILTER =
            "cubism.editor-model.rotate-3d-extension.set-keyform-filter-kind";
    private static final String ALIAS_EXT_UPDATE_KEYFORMS = "cubism.editor-model.rotate-3d-extension.update-keyforms";
    private static final String ALIAS_EXT_RESET_DEPTH = "cubism.editor-model.rotate-3d-extension.reset-depth-buffer";

    private static final String ALIAS_METHOD_CLASS = "cubism.editor-model.rotate-3d-method.class";
    private static final String ALIAS_METHOD_XY = "cubism.editor-model.rotate-3d-method.xy-order";
    private static final String ALIAS_METHOD_YX = "cubism.editor-model.rotate-3d-method.yx-order";
    private static final String ALIAS_METHOD_ARBITRARY = "cubism.editor-model.rotate-3d-method.arbitrary-axis";

    private static final String ALIAS_FILTER_CLASS = "cubism.editor-model.rotate-3d-keyform-filter.class";
    private static final String ALIAS_FILTER_ALL = "cubism.editor-model.rotate-3d-keyform-filter.all-keyforms";
    private static final String ALIAS_FILTER_X = "cubism.editor-model.rotate-3d-keyform-filter.x-direction";
    private static final String ALIAS_FILTER_Y = "cubism.editor-model.rotate-3d-keyform-filter.y-direction";
    private static final String ALIAS_FILTER_CORNERS = "cubism.editor-model.rotate-3d-keyform-filter.corners";

    private NativeRotate3DBridge() {}

    /**
     * Performs read bindings on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelSource model source
     * @param model model
     * @return read bindings result
     */
    public static List<Rotate3DBinding> readBindings(
            final VerifiedMemberResolver resolver, final Object modelSource, final Object model) {
        final Map<String, ParameterId> paramByGuid =
                NativeExtensionBridgeSupport.indexParametersByGuid(resolver, model);
        final List<Rotate3DBinding> bindings = new ArrayList<>();
        collectBindings(
                resolver,
                modelSource,
                GeneratedEditorBridgeExtensionsCallSites::modelSourceAllDeformers,
                paramByGuid,
                bindings);
        collectBindings(
                resolver,
                modelSource,
                GeneratedEditorBridgeExtensionsCallSites::modelSourceAllArtMeshes,
                paramByGuid,
                bindings);
        collectBindings(
                resolver,
                modelSource,
                GeneratedEditorBridgeExtensionsCallSites::modelSourceAllArtPaths,
                paramByGuid,
                bindings);
        return List.copyOf(bindings);
    }

    /**
     * Performs apply binding on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param binding binding
     */
    public static void applyBinding(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final Rotate3D.BindingSpec binding) {
        Objects.requireNonNull(binding, "binding");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Apply 3D Rotation authoring requires a verified authoring transaction runtime.");
        }
        EditorHostThread.dispatch(APPLY_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final TargetSource target = resolveTargetSource(resolver, modelSource, binding.targetId());
            final Object paramGuid0 = binding.xParameterId() == null
                    ? null
                    : NativeExtensionBridgeSupport.resolveParameterGuid(resolver, model, binding.xParameterId());
            final Object paramGuid1 = binding.yParameterId() == null
                    ? null
                    : NativeExtensionBridgeSupport.resolveParameterGuid(resolver, model, binding.yParameterId());
            final Object completePack = NativeExtensionBridgeSupport.resolveCompletePack(
                    resolver, "Editor modeling context for 3D Rotation is unavailable.");
            final Object nativeMethod =
                    toNativeMethod(resolver, binding.config().rotationMethod());
            final Object nativeFilter =
                    toNativeFilter(resolver, binding.config().keyformScope());
            final NativeExtensionBridgeSupport.ExtensionMatch existing = NativeExtensionBridgeSupport.findExtension(
                    resolver, target.source(), GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionClass);
            final Object[] createdExtension = new Object[1];
            final String subjectId = identity + ":rotate-3d:" + binding.targetId();

            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(APPLY_OPERATION_ID, APPLY_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(APPLY_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                NativeExtensionBridgeSupport.admitKeyformUndo(
                                        resolver,
                                        edit,
                                        transactionLabel,
                                        target.source(),
                                        "Editor target handler is unavailable for 3D Rotation Undo.");
                                if (existing == null) {
                                    createdExtension[0] = NativeExtensionBridgeSupport.withHandles(
                                            resolver,
                                            h -> h.rotate3dExtensionCreate().construct(target.source()));
                                    if (!NativeExtensionBridgeSupport.withHandles(
                                            resolver,
                                            h -> h.rotate3dExtensionClass().isInstance(createdExtension[0]))) {
                                        throw new IllegalStateException(
                                                "Editor returned an invalid CRotate3DExtension instance.");
                                    }
                                    NativeExtensionBridgeSupport.admitExtensionUndo(
                                            resolver,
                                            edit,
                                            transactionLabel,
                                            target.source(),
                                            createdExtension[0],
                                            -1,
                                            true,
                                            () -> NativeExtensionBridgeSupport.refreshModel(resolver, modelSource));
                                } else {
                                    authoringRuntime.admitSimpleUndo(
                                            edit,
                                            transactionLabel,
                                            existing.extension(),
                                            () -> NativeExtensionBridgeSupport.refreshModel(resolver, modelSource));
                                }
                            })
                            .mutate(() -> {
                                final Object ext =
                                        createdExtension[0] != null ? createdExtension[0] : existing.extension();
                                final Rotate3DConfig config = binding.config();
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetPerspective()
                                                .invoke(ext, Float.valueOf(config.perspective())));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetCameraX()
                                                .invoke(ext, Float.valueOf(config.cameraX())));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetCameraY()
                                                .invoke(ext, Float.valueOf(config.cameraY())));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetCenterX()
                                                .invoke(ext, Float.valueOf(config.centerX())));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetCenterY()
                                                .invoke(ext, Float.valueOf(config.centerY())));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetZOffset()
                                                .invoke(ext, Float.valueOf(config.zOffset())));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetRotationRangeX()
                                                .invoke(ext, Float.valueOf(config.rotationRangeX())));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetRotationRangeY()
                                                .invoke(ext, Float.valueOf(config.rotationRangeY())));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetSymmetryX()
                                                .invoke(ext, Boolean.valueOf(config.symmetryX())));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetSymmetryY()
                                                .invoke(ext, Boolean.valueOf(config.symmetryY())));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetRotationMethod()
                                                .invoke(ext, nativeMethod));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetMappedParameterGuid0()
                                                .invoke(ext, paramGuid0));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetMappedParameterGuid1()
                                                .invoke(ext, paramGuid1));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetDepthEstimationEnabled()
                                                .invoke(ext, Boolean.valueOf(config.depthEstimationEnabled())));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionSetKeyformFilterKind()
                                                .invoke(ext, nativeFilter));
                                if (createdExtension[0] != null) {
                                    NativeExtensionBridgeSupport.withHandles(
                                            resolver,
                                            h -> h.parameterControllableSourceAddExtension()
                                                    .invoke(target.source(), createdExtension[0]));
                                }
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionResetDepthBuffer()
                                                .invoke(ext));
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.rotate3dExtensionUpdateKeyforms().invoke(ext, completePack));
                                NativeExtensionBridgeSupport.refreshModel(resolver, modelSource);
                            })
                            .verifyApplied(() -> NativeExtensionBridgeSupport.findExtension(
                                            resolver,
                                            target.source(),
                                            GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionClass)
                                    != null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, APPLY_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    /**
     * Performs remove binding on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param targetId target id
     */
    public static void removeBinding(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String targetId) {
        Objects.requireNonNull(targetId, "targetId");
        if (targetId.isBlank()) {
            throw new IllegalArgumentException("targetId must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Apply 3D Rotation authoring requires a verified authoring transaction runtime.");
        }
        EditorHostThread.dispatch(REMOVE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final TargetSource target = resolveTargetSource(resolver, modelSource, targetId);
            final NativeExtensionBridgeSupport.ExtensionMatch existing = NativeExtensionBridgeSupport.findExtension(
                    resolver, target.source(), GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionClass);
            if (existing == null) {
                return null;
            }
            final String subjectId = identity + ":rotate-3d:" + targetId;
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(REMOVE_OPERATION_ID, REMOVE_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(REMOVE_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> NativeExtensionBridgeSupport.admitExtensionUndo(
                                    resolver,
                                    edit,
                                    transactionLabel,
                                    target.source(),
                                    existing.extension(),
                                    existing.index(),
                                    false,
                                    () -> NativeExtensionBridgeSupport.refreshModel(resolver, modelSource)))
                            .mutate(() -> {
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.parameterControllableSourceRemoveExtension()
                                                .invoke(target.source(), existing.extension()));
                                NativeExtensionBridgeSupport.refreshModel(resolver, modelSource);
                            })
                            .verifyApplied(() -> NativeExtensionBridgeSupport.findExtension(
                                            resolver,
                                            target.source(),
                                            GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionClass)
                                    == null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REMOVE_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    private static void collectBindings(
            final VerifiedMemberResolver resolver,
            final Object modelSource,
            final java.util.function.Function<
                            GeneratedEditorBridgeExtensionsCallSites,
                            dev.turboism.mapping.verification.VerifiedMethodCallSite>
                    collectionMethod,
            final Map<String, ParameterId> paramByGuid,
            final List<Rotate3DBinding> out) {
        final Object raw = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> collectionMethod.apply(h).invoke(modelSource));
        if (!(raw instanceof List<?> sources)) {
            return;
        }
        for (final Object source : sources) {
            if (source == null) continue;
            final NativeExtensionBridgeSupport.ExtensionMatch match = NativeExtensionBridgeSupport.findExtension(
                    resolver, source, GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionClass);
            if (match == null) continue;
            final String id = NativeExtensionBridgeSupport.idValue(
                    resolver,
                    NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.parameterControllableSourceId().invoke(source)));
            if (id == null) continue;
            final Rotate3DTargetKind kind = classifyTarget(resolver, source);
            final Object ext = match.extension();
            final String guid0 = NativeExtensionBridgeSupport.guidValue(
                    resolver,
                    NativeExtensionBridgeSupport.withHandles(
                            resolver,
                            h -> h.rotate3dExtensionMappedParameterGuid0().invoke(ext)));
            final String guid1 = NativeExtensionBridgeSupport.guidValue(
                    resolver,
                    NativeExtensionBridgeSupport.withHandles(
                            resolver,
                            h -> h.rotate3dExtensionMappedParameterGuid1().invoke(ext)));
            final ParameterId xParam = guid0 == null ? null : paramByGuid.get(guid0);
            final ParameterId yParam = guid1 == null ? null : paramByGuid.get(guid1);
            final Rotate3DConfig config = new Rotate3DConfig.Spec(
                    readFloat(resolver, GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionPerspective, ext),
                    readFloat(resolver, GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionCameraX, ext),
                    readFloat(resolver, GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionCameraY, ext),
                    readFloat(resolver, GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionCenterX, ext),
                    readFloat(resolver, GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionCenterY, ext),
                    readFloat(resolver, GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionZOffset, ext),
                    readFloat(resolver, GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionRotationRangeX, ext),
                    readFloat(resolver, GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionRotationRangeY, ext),
                    fromNativeMethod(
                            resolver,
                            NativeExtensionBridgeSupport.withHandles(
                                    resolver,
                                    h -> h.rotate3dExtensionRotationMethod().invoke(ext))),
                    readBoolean(
                            resolver,
                            GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionDepthEstimationEnabled,
                            ext),
                    readBoolean(resolver, GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionSymmetryX, ext),
                    readBoolean(resolver, GeneratedEditorBridgeExtensionsCallSites::rotate3dExtensionSymmetryY, ext),
                    fromNativeFilter(
                            resolver,
                            NativeExtensionBridgeSupport.withHandles(
                                    resolver,
                                    h -> h.rotate3dExtensionKeyformFilterKind().invoke(ext))));
            out.add(new BindingRecord(
                    id, kind, java.util.Optional.ofNullable(xParam), java.util.Optional.ofNullable(yParam), config));
        }
    }

    private static Rotate3DTargetKind classifyTarget(final VerifiedMemberResolver resolver, final Object source) {
        if (NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.warpSourceClass().isInstance(source))) {
            return Rotate3DTargetKind.WARP_DEFORMER;
        }
        if (NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.rotationSourceClass().isInstance(source))) return Rotate3DTargetKind.ROTATION_DEFORMER;
        if (NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.artMeshSourceClass().isInstance(source))) return Rotate3DTargetKind.ART_MESH;
        if (NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.artPathSourceClass().isInstance(source))) return Rotate3DTargetKind.ART_PATH;
        return Rotate3DTargetKind.WARP_DEFORMER;
    }

    private static TargetSource resolveTargetSource(
            final VerifiedMemberResolver resolver, final Object modelSource, final String targetId) {
        for (final java.util.function.Function<
                        GeneratedEditorBridgeExtensionsCallSites,
                        dev.turboism.mapping.verification.VerifiedMethodCallSite>
                collectionMethod : List
                        .<java.util.function.Function<
                                        GeneratedEditorBridgeExtensionsCallSites,
                                        dev.turboism.mapping.verification.VerifiedMethodCallSite>>
                                of(
                                        GeneratedEditorBridgeExtensionsCallSites::modelSourceAllDeformers,
                                        GeneratedEditorBridgeExtensionsCallSites::modelSourceAllArtMeshes,
                                        GeneratedEditorBridgeExtensionsCallSites::modelSourceAllArtPaths)) {
            final Object raw = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> collectionMethod.apply(h).invoke(modelSource));
            if (!(raw instanceof List<?> sources)) continue;
            for (final Object source : sources) {
                if (source == null) continue;
                final String id = NativeExtensionBridgeSupport.idValue(
                        resolver,
                        NativeExtensionBridgeSupport.withHandles(
                                resolver, h -> h.parameterControllableSourceId().invoke(source)));
                if (targetId.equals(id)) {
                    return new TargetSource(source, id);
                }
            }
        }
        throw new NoSuchElementException("3D Rotation target not found: " + targetId);
    }

    private static Object toNativeMethod(final VerifiedMemberResolver resolver, final Rotate3DMethod method) {
        final Object value = NativeExtensionBridgeSupport.withHandles(
                resolver,
                handles -> (switch (method) {
                            case XY_ORDER -> handles.rotate3dMethodXyOrder();
                            case YX_ORDER -> handles.rotate3dMethodYxOrder();
                            case ARBITRARY_AXIS -> handles.rotate3dMethodArbitraryAxis();
                        })
                        .readStatic());
        if (value == null) {
            throw new IllegalStateException("Native RotationMethod constant is unavailable for: " + method);
        }
        return value;
    }

    private static Rotate3DMethod fromNativeMethod(final VerifiedMemberResolver resolver, final Object raw) {
        if (raw == null
                || !NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.rotate3dMethodClass().isInstance(raw))) {
            return Rotate3DMethod.XY_ORDER;
        }
        if (Objects.equals(
                raw,
                NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.rotate3dMethodYxOrder().readStatic()))) return Rotate3DMethod.YX_ORDER;
        if (Objects.equals(
                raw,
                NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.rotate3dMethodArbitraryAxis().readStatic())))
            return Rotate3DMethod.ARBITRARY_AXIS;
        return Rotate3DMethod.XY_ORDER;
    }

    private static Object toNativeFilter(final VerifiedMemberResolver resolver, final Rotate3DKeyformScope scope) {
        final Object value = NativeExtensionBridgeSupport.withHandles(
                resolver,
                handles -> (switch (scope) {
                            case ALL_KEYFORMS -> handles.rotate3dKeyformFilterAllKeyforms();
                            case X_DIRECTION -> handles.rotate3dKeyformFilterXDirection();
                            case Y_DIRECTION -> handles.rotate3dKeyformFilterYDirection();
                            case CORNERS -> handles.rotate3dKeyformFilterCorners();
                        })
                        .readStatic());
        if (value == null) {
            throw new IllegalStateException("Native KeyformFilterKind constant is unavailable for: " + scope);
        }
        return value;
    }

    private static Rotate3DKeyformScope fromNativeFilter(final VerifiedMemberResolver resolver, final Object raw) {
        if (raw == null
                || !NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.rotate3dKeyformFilterClass().isInstance(raw))) {
            return Rotate3DKeyformScope.ALL_KEYFORMS;
        }
        if (Objects.equals(
                raw,
                NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.rotate3dKeyformFilterXDirection().readStatic())))
            return Rotate3DKeyformScope.X_DIRECTION;
        if (Objects.equals(
                raw,
                NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.rotate3dKeyformFilterYDirection().readStatic())))
            return Rotate3DKeyformScope.Y_DIRECTION;
        if (Objects.equals(
                raw,
                NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.rotate3dKeyformFilterCorners().readStatic())))
            return Rotate3DKeyformScope.CORNERS;
        return Rotate3DKeyformScope.ALL_KEYFORMS;
    }

    private static float readFloat(
            final VerifiedMemberResolver resolver,
            final java.util.function.Function<
                            GeneratedEditorBridgeExtensionsCallSites,
                            dev.turboism.mapping.verification.VerifiedMethodCallSite>
                    method,
            final Object target) {
        final Object raw = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> method.apply(h).invoke(target));
        return raw instanceof Number n ? n.floatValue() : 0f;
    }

    private static boolean readBoolean(
            final VerifiedMemberResolver resolver,
            final java.util.function.Function<
                            GeneratedEditorBridgeExtensionsCallSites,
                            dev.turboism.mapping.verification.VerifiedMethodCallSite>
                    method,
            final Object target) {
        final Object raw = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> method.apply(h).invoke(target));
        return raw instanceof Boolean b && b;
    }

    private record BindingRecord(
            String targetId,
            Rotate3DTargetKind targetKind,
            java.util.Optional<ParameterId> xParameterId,
            java.util.Optional<ParameterId> yParameterId,
            Rotate3DConfig config)
            implements Rotate3DBinding {}

    private record TargetSource(Object source, String id) {}
}
