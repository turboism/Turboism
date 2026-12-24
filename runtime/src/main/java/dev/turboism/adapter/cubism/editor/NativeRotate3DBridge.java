package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Reads, applies, and removes native Cubism Apply 3D Rotation ({@code CRotate3DExtension})
 * bindings on the Editor thread using verified selector contracts, native Undo admission,
 * and non-dialog keyform updates.
 */
final class NativeRotate3DBridge {

    private static final String APPLY_WRITE_LABEL = "Apply 3D Rotation binding";
    private static final String APPLY_OPERATION_ID = "cubism.model.rotate-3d.apply";
    private static final String APPLY_ACTION_NAME = "Turboism: Apply 3D Rotation";
    private static final String APPLY_REFUSAL_LABEL = "Rotate3D.applyBinding";

    private static final String REMOVE_WRITE_LABEL = "Remove 3D Rotation binding";
    private static final String REMOVE_OPERATION_ID = "cubism.model.rotate-3d.remove";
    private static final String REMOVE_ACTION_NAME = "Turboism: Remove 3D Rotation";
    private static final String REMOVE_REFUSAL_LABEL = "Rotate3D.removeBinding";

    private static final String ALIAS_APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    private static final String ALIAS_CURRENT_DOCUMENT = "cubism.editor-model.app-controller.current-document";
    private static final String ALIAS_MODELING_DOCUMENT_CLASS = "cubism.editor-model.modeling-document.class";
    private static final String ALIAS_MODELING_LAST_ACTIVE_VIEW =
            "cubism.editor-model.modeling-document.last-active-view";
    private static final String ALIAS_VIEW_COMPLETE_PACK = "cubism.editor-model.view.complete-pack";

    private static final String ALIAS_ALL_DEFORMERS = "cubism.editor-model.model-source.all-deformers";
    private static final String ALIAS_ALL_ART_MESHES = "cubism.editor-model.model-source.all-art-meshes";
    private static final String ALIAS_ALL_ART_PATHS = "cubism.editor-model.model-source.all-art-paths";
    private static final String ALIAS_WARP_SOURCE_CLASS = "cubism.editor-model.warp-source.class";
    private static final String ALIAS_ROTATION_SOURCE_CLASS = "cubism.editor-model.rotation-source.class";
    private static final String ALIAS_ART_MESH_SOURCE_CLASS = "cubism.editor-model.art-mesh-source.class";
    private static final String ALIAS_ART_PATH_SOURCE_CLASS = "cubism.editor-model.art-path-source.class";
    private static final String ALIAS_UPDATE_INSTANCES = "cubism.editor-model.model-source.update-instances";

    private static final String ALIAS_PARAMETER_SET = "cubism.editor-model.model.parameter-set";
    private static final String ALIAS_PARAMETERS = "cubism.editor-model.parameter-set.parameters";
    private static final String ALIAS_PARAMETER_CLASS = "cubism.editor-model.parameter.class";
    private static final String ALIAS_PARAMETER_SOURCE = "cubism.editor-model.parameter.source";
    private static final String ALIAS_PARAMETER_ID = "cubism.editor-model.parameter.id";
    private static final String ALIAS_PARAM_GUID = "cubism.editor-model.parameter-source.guid";

    private static final String ALIAS_SOURCE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String ALIAS_EXTENSIONS = "cubism.editor-model.parameter-controllable-source.extensions";
    private static final String ALIAS_ADD_EXTENSION = "cubism.editor-model.parameter-controllable-source.add-extension";
    private static final String ALIAS_REMOVE_EXTENSION =
            "cubism.editor-model.parameter-controllable-source.remove-extension";
    private static final String ALIAS_HANDLER = "cubism.editor-model.parameter-controllable-source.handler";
    private static final String ALIAS_KEYFORM_UNDO =
            "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit";
    private static final String ALIAS_UNDO_ADD_REMOVE_EXTENSION =
            "cubism.editor-model.undo-add-remove-extension.create";
    private static final String ALIAS_UNDO_ADD = "cubism.editor-model.undo.add";
    private static final String ALIAS_UNDO_ADD_LISTENER = "cubism.editor-model.undo.add-listener";
    private static final String ALIAS_UNDO_LISTENER_CLASS = "cubism.editor-model.undo-listener.class";
    private static final String ALIAS_ID_VALUE = "cubism.editor-model.id.value";
    private static final String ALIAS_GUID_VALUE = "cubism.editor-model.guid.value";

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

    static List<Rotate3DBinding> readBindings(
            final VerifiedMemberResolver resolver, final Object modelSource, final Object model) {
        final Map<String, ParameterId> paramByGuid = indexParametersByGuid(resolver, model);
        final List<Rotate3DBinding> bindings = new ArrayList<>();
        collectBindings(resolver, modelSource, ALIAS_ALL_DEFORMERS, paramByGuid, bindings);
        collectBindings(resolver, modelSource, ALIAS_ALL_ART_MESHES, paramByGuid, bindings);
        collectBindings(resolver, modelSource, ALIAS_ALL_ART_PATHS, paramByGuid, bindings);
        return List.copyOf(bindings);
    }

    static void applyBinding(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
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
                    : resolveParameterGuid(resolver, model, binding.xParameterId());
            final Object paramGuid1 = binding.yParameterId() == null
                    ? null
                    : resolveParameterGuid(resolver, model, binding.yParameterId());
            final Object completePack = resolveCompletePack(resolver);
            final Object nativeMethod =
                    toNativeMethod(resolver, binding.config().rotationMethod());
            final Object nativeFilter =
                    toNativeFilter(resolver, binding.config().keyformScope());
            final ExtensionMatch existing = findExtension(resolver, target.source());
            final Object[] createdExtension = new Object[1];
            final String subjectId = identity + ":rotate-3d:" + binding.targetId();

            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(APPLY_OPERATION_ID, APPLY_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(APPLY_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                admitKeyformUndo(resolver, edit, transactionLabel, target.source());
                                if (existing == null) {
                                    createdExtension[0] = resolver.construct(ALIAS_EXT_CREATE, target.source());
                                    if (!resolver.isInstance(ALIAS_EXT_CLASS, createdExtension[0])) {
                                        throw new IllegalStateException(
                                                "Editor returned an invalid CRotate3DExtension instance.");
                                    }
                                    admitExtensionUndo(
                                            resolver,
                                            edit,
                                            transactionLabel,
                                            target.source(),
                                            createdExtension[0],
                                            -1,
                                            true,
                                            () -> refreshModel(resolver, modelSource));
                                } else {
                                    authoringRuntime.admitSimpleUndo(
                                            edit,
                                            transactionLabel,
                                            existing.extension(),
                                            () -> refreshModel(resolver, modelSource));
                                }
                            })
                            .mutate(() -> {
                                final Object ext =
                                        createdExtension[0] != null ? createdExtension[0] : existing.extension();
                                final Rotate3DConfig config = binding.config();
                                resolver.invoke(ALIAS_EXT_SET_PERSPECTIVE, ext, Float.valueOf(config.perspective()));
                                resolver.invoke(ALIAS_EXT_SET_CAMERA_X, ext, Float.valueOf(config.cameraX()));
                                resolver.invoke(ALIAS_EXT_SET_CAMERA_Y, ext, Float.valueOf(config.cameraY()));
                                resolver.invoke(ALIAS_EXT_SET_CENTER_X, ext, Float.valueOf(config.centerX()));
                                resolver.invoke(ALIAS_EXT_SET_CENTER_Y, ext, Float.valueOf(config.centerY()));
                                resolver.invoke(ALIAS_EXT_SET_Z_OFFSET, ext, Float.valueOf(config.zOffset()));
                                resolver.invoke(ALIAS_EXT_SET_RANGE_X, ext, Float.valueOf(config.rotationRangeX()));
                                resolver.invoke(ALIAS_EXT_SET_RANGE_Y, ext, Float.valueOf(config.rotationRangeY()));
                                resolver.invoke(ALIAS_EXT_SET_SYMMETRY_X, ext, Boolean.valueOf(config.symmetryX()));
                                resolver.invoke(ALIAS_EXT_SET_SYMMETRY_Y, ext, Boolean.valueOf(config.symmetryY()));
                                resolver.invoke(ALIAS_EXT_SET_METHOD, ext, nativeMethod);
                                resolver.invoke(ALIAS_EXT_SET_PARAM_0, ext, paramGuid0);
                                resolver.invoke(ALIAS_EXT_SET_PARAM_1, ext, paramGuid1);
                                resolver.invoke(
                                        ALIAS_EXT_SET_DEPTH, ext, Boolean.valueOf(config.depthEstimationEnabled()));
                                resolver.invoke(ALIAS_EXT_SET_FILTER, ext, nativeFilter);
                                if (createdExtension[0] != null) {
                                    resolver.invoke(ALIAS_ADD_EXTENSION, target.source(), createdExtension[0]);
                                }
                                resolver.invoke(ALIAS_EXT_RESET_DEPTH, ext);
                                resolver.invoke(ALIAS_EXT_UPDATE_KEYFORMS, ext, completePack);
                                refreshModel(resolver, modelSource);
                            })
                            .verifyApplied(() -> findExtension(resolver, target.source()) != null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, APPLY_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    static void removeBinding(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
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
            final ExtensionMatch existing = findExtension(resolver, target.source());
            if (existing == null) {
                return null;
            }
            final String subjectId = identity + ":rotate-3d:" + targetId;
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(REMOVE_OPERATION_ID, REMOVE_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(REMOVE_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> admitExtensionUndo(
                                    resolver,
                                    edit,
                                    transactionLabel,
                                    target.source(),
                                    existing.extension(),
                                    existing.index(),
                                    false,
                                    () -> refreshModel(resolver, modelSource)))
                            .mutate(() -> {
                                resolver.invoke(ALIAS_REMOVE_EXTENSION, target.source(), existing.extension());
                                refreshModel(resolver, modelSource);
                            })
                            .verifyApplied(() -> findExtension(resolver, target.source()) == null)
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
            final String collectionAlias,
            final Map<String, ParameterId> paramByGuid,
            final List<Rotate3DBinding> out) {
        final Object raw = resolver.invoke(collectionAlias, modelSource);
        if (!(raw instanceof List<?> sources)) {
            return;
        }
        for (final Object source : sources) {
            if (source == null) continue;
            final ExtensionMatch match = findExtension(resolver, source);
            if (match == null) continue;
            final String id = idValue(resolver, resolver.invoke(ALIAS_SOURCE_ID, source));
            if (id == null) continue;
            final Rotate3DTargetKind kind = classifyTarget(resolver, source);
            final Object ext = match.extension();
            final String guid0 = guidValue(resolver, resolver.invoke(ALIAS_EXT_PARAM_0, ext));
            final String guid1 = guidValue(resolver, resolver.invoke(ALIAS_EXT_PARAM_1, ext));
            final ParameterId xParam = guid0 == null ? null : paramByGuid.get(guid0);
            final ParameterId yParam = guid1 == null ? null : paramByGuid.get(guid1);
            final Rotate3DConfig config = new Rotate3DConfig.Spec(
                    readFloat(resolver, ALIAS_EXT_PERSPECTIVE, ext),
                    readFloat(resolver, ALIAS_EXT_CAMERA_X, ext),
                    readFloat(resolver, ALIAS_EXT_CAMERA_Y, ext),
                    readFloat(resolver, ALIAS_EXT_CENTER_X, ext),
                    readFloat(resolver, ALIAS_EXT_CENTER_Y, ext),
                    readFloat(resolver, ALIAS_EXT_Z_OFFSET, ext),
                    readFloat(resolver, ALIAS_EXT_RANGE_X, ext),
                    readFloat(resolver, ALIAS_EXT_RANGE_Y, ext),
                    fromNativeMethod(resolver, resolver.invoke(ALIAS_EXT_METHOD, ext)),
                    readBoolean(resolver, ALIAS_EXT_DEPTH, ext),
                    readBoolean(resolver, ALIAS_EXT_SYMMETRY_X, ext),
                    readBoolean(resolver, ALIAS_EXT_SYMMETRY_Y, ext),
                    fromNativeFilter(resolver, resolver.invoke(ALIAS_EXT_FILTER, ext)));
            out.add(new BindingRecord(
                    id, kind, java.util.Optional.ofNullable(xParam), java.util.Optional.ofNullable(yParam), config));
        }
    }

    private static Rotate3DTargetKind classifyTarget(final VerifiedMemberResolver resolver, final Object source) {
        if (resolver.isInstance(ALIAS_WARP_SOURCE_CLASS, source)) return Rotate3DTargetKind.WARP_DEFORMER;
        if (resolver.isInstance(ALIAS_ROTATION_SOURCE_CLASS, source)) return Rotate3DTargetKind.ROTATION_DEFORMER;
        if (resolver.isInstance(ALIAS_ART_MESH_SOURCE_CLASS, source)) return Rotate3DTargetKind.ART_MESH;
        if (resolver.isInstance(ALIAS_ART_PATH_SOURCE_CLASS, source)) return Rotate3DTargetKind.ART_PATH;
        return Rotate3DTargetKind.WARP_DEFORMER;
    }

    private static TargetSource resolveTargetSource(
            final VerifiedMemberResolver resolver, final Object modelSource, final String targetId) {
        for (final String alias : List.of(ALIAS_ALL_DEFORMERS, ALIAS_ALL_ART_MESHES, ALIAS_ALL_ART_PATHS)) {
            final Object raw = resolver.invoke(alias, modelSource);
            if (!(raw instanceof List<?> sources)) continue;
            for (final Object source : sources) {
                if (source == null) continue;
                final String id = idValue(resolver, resolver.invoke(ALIAS_SOURCE_ID, source));
                if (targetId.equals(id)) {
                    return new TargetSource(source, id);
                }
            }
        }
        throw new NoSuchElementException("3D Rotation target not found: " + targetId);
    }

    private static Map<String, ParameterId> indexParametersByGuid(
            final VerifiedMemberResolver resolver, final Object model) {
        final Map<String, ParameterId> map = new HashMap<>();
        final Object parameterSet = resolver.invoke(ALIAS_PARAMETER_SET, model);
        final Object rawParameters = parameterSet == null ? null : resolver.invoke(ALIAS_PARAMETERS, parameterSet);
        if (!(rawParameters instanceof List<?> parameters)) {
            return map;
        }
        for (final Object parameter : parameters) {
            if (parameter == null || !resolver.isInstance(ALIAS_PARAMETER_CLASS, parameter)) continue;
            final String id = idValue(resolver, resolver.invoke(ALIAS_PARAMETER_ID, parameter));
            final Object source = resolver.invoke(ALIAS_PARAMETER_SOURCE, parameter);
            final String guid = source == null ? null : guidValue(resolver, resolver.invoke(ALIAS_PARAM_GUID, source));
            if (id != null && guid != null) {
                map.put(guid, new ParameterId(id));
            }
        }
        return map;
    }

    private static Object resolveParameterGuid(
            final VerifiedMemberResolver resolver, final Object model, final ParameterId parameterId) {
        final Object parameterSet = resolver.invoke(ALIAS_PARAMETER_SET, model);
        final Object rawParameters = parameterSet == null ? null : resolver.invoke(ALIAS_PARAMETERS, parameterSet);
        if (!(rawParameters instanceof List<?> parameters)) {
            throw new IllegalStateException("Editor model parameter list is unavailable.");
        }
        for (final Object parameter : parameters) {
            if (parameter == null || !resolver.isInstance(ALIAS_PARAMETER_CLASS, parameter)) continue;
            final String id = idValue(resolver, resolver.invoke(ALIAS_PARAMETER_ID, parameter));
            if (!parameterId.value().equals(id)) continue;
            final Object source = resolver.invoke(ALIAS_PARAMETER_SOURCE, parameter);
            final Object guid = source == null ? null : resolver.invoke(ALIAS_PARAM_GUID, source);
            if (guid == null) {
                throw new IllegalStateException("Editor parameter GUID is unavailable for: " + parameterId.value());
            }
            return guid;
        }
        throw new NoSuchElementException("Parameter not found: " + parameterId.value());
    }

    private static Object resolveCompletePack(final VerifiedMemberResolver resolver) {
        final Object app = resolver.invokeStatic(ALIAS_APP_INSTANCE);
        final Object document = app == null ? null : resolver.invoke(ALIAS_CURRENT_DOCUMENT, app);
        if (document == null || !resolver.isInstance(ALIAS_MODELING_DOCUMENT_CLASS, document)) {
            throw new IllegalStateException("The active Cubism document is not a modeling document.");
        }
        final Object view = resolver.invoke(ALIAS_MODELING_LAST_ACTIVE_VIEW, document);
        final Object completePack = view == null ? null : resolver.invoke(ALIAS_VIEW_COMPLETE_PACK, view);
        if (completePack == null) {
            throw new IllegalStateException("Editor modeling context for 3D Rotation is unavailable.");
        }
        return completePack;
    }

    private static Object toNativeMethod(final VerifiedMemberResolver resolver, final Rotate3DMethod method) {
        final String alias =
                switch (method) {
                    case XY_ORDER -> ALIAS_METHOD_XY;
                    case YX_ORDER -> ALIAS_METHOD_YX;
                    case ARBITRARY_AXIS -> ALIAS_METHOD_ARBITRARY;
                };
        final Object value = resolver.readStaticField(alias);
        if (value == null) {
            throw new IllegalStateException("Native RotationMethod constant is unavailable for: " + method);
        }
        return value;
    }

    private static Rotate3DMethod fromNativeMethod(final VerifiedMemberResolver resolver, final Object raw) {
        if (raw == null || !resolver.isInstance(ALIAS_METHOD_CLASS, raw)) {
            return Rotate3DMethod.XY_ORDER;
        }
        if (Objects.equals(raw, resolver.readStaticField(ALIAS_METHOD_YX))) return Rotate3DMethod.YX_ORDER;
        if (Objects.equals(raw, resolver.readStaticField(ALIAS_METHOD_ARBITRARY))) return Rotate3DMethod.ARBITRARY_AXIS;
        return Rotate3DMethod.XY_ORDER;
    }

    private static Object toNativeFilter(final VerifiedMemberResolver resolver, final Rotate3DKeyformScope scope) {
        final String alias =
                switch (scope) {
                    case ALL_KEYFORMS -> ALIAS_FILTER_ALL;
                    case X_DIRECTION -> ALIAS_FILTER_X;
                    case Y_DIRECTION -> ALIAS_FILTER_Y;
                    case CORNERS -> ALIAS_FILTER_CORNERS;
                };
        final Object value = resolver.readStaticField(alias);
        if (value == null) {
            throw new IllegalStateException("Native KeyformFilterKind constant is unavailable for: " + scope);
        }
        return value;
    }

    private static Rotate3DKeyformScope fromNativeFilter(final VerifiedMemberResolver resolver, final Object raw) {
        if (raw == null || !resolver.isInstance(ALIAS_FILTER_CLASS, raw)) {
            return Rotate3DKeyformScope.ALL_KEYFORMS;
        }
        if (Objects.equals(raw, resolver.readStaticField(ALIAS_FILTER_X))) return Rotate3DKeyformScope.X_DIRECTION;
        if (Objects.equals(raw, resolver.readStaticField(ALIAS_FILTER_Y))) return Rotate3DKeyformScope.Y_DIRECTION;
        if (Objects.equals(raw, resolver.readStaticField(ALIAS_FILTER_CORNERS))) return Rotate3DKeyformScope.CORNERS;
        return Rotate3DKeyformScope.ALL_KEYFORMS;
    }

    private static void admitKeyformUndo(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String transactionLabel,
            final Object targetSource) {
        final Object handler = resolver.invoke(ALIAS_HANDLER, targetSource);
        if (handler == null) {
            throw new IllegalStateException("Editor target handler is unavailable for 3D Rotation Undo.");
        }
        final Object keyformUndo = resolver.invoke(ALIAS_KEYFORM_UNDO, handler, transactionLabel);
        EditorAuthoringWrite.requireUndoAccepted(
                resolver.invoke(ALIAS_UNDO_ADD, edit, keyformUndo, Boolean.TRUE), transactionLabel);
    }

    private static void admitExtensionUndo(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String transactionLabel,
            final Object targetSource,
            final Object extension,
            final int index,
            final boolean isAdd,
            final Runnable onUndoReplay) {
        final Object undo = resolver.construct(
                ALIAS_UNDO_ADD_REMOVE_EXTENSION,
                targetSource,
                extension,
                Integer.valueOf(index),
                Boolean.valueOf(isAdd));
        EditorAuthoringWrite.requireUndoAccepted(
                resolver.invoke(ALIAS_UNDO_ADD, edit, undo, Boolean.TRUE), transactionLabel);
        final Object listener = resolver.createFunctionalProxy(ALIAS_UNDO_LISTENER_CLASS, ignored -> {
            onUndoReplay.run();
            return null;
        });
        resolver.invoke(ALIAS_UNDO_ADD_LISTENER, undo, listener);
    }

    private static ExtensionMatch findExtension(final VerifiedMemberResolver resolver, final Object source) {
        final Object rawExtensions = resolver.invoke(ALIAS_EXTENSIONS, source);
        if (!(rawExtensions instanceof List<?> extensions)) {
            return null;
        }
        for (int i = 0; i < extensions.size(); i++) {
            final Object extension = extensions.get(i);
            if (extension != null && resolver.isInstance(ALIAS_EXT_CLASS, extension)) {
                return new ExtensionMatch(extension, i);
            }
        }
        return null;
    }

    private static float readFloat(final VerifiedMemberResolver resolver, final String alias, final Object target) {
        final Object raw = resolver.invoke(alias, target);
        return raw instanceof Number n ? n.floatValue() : 0f;
    }

    private static boolean readBoolean(final VerifiedMemberResolver resolver, final String alias, final Object target) {
        final Object raw = resolver.invoke(alias, target);
        return raw instanceof Boolean b && b;
    }

    private static void refreshModel(final VerifiedMemberResolver resolver, final Object modelSource) {
        resolver.invoke(ALIAS_UPDATE_INSTANCES, modelSource);
    }

    private static String idValue(final VerifiedMemberResolver resolver, final Object idObject) {
        if (idObject == null) return null;
        final Object raw = resolver.invoke(ALIAS_ID_VALUE, idObject);
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    private static String guidValue(final VerifiedMemberResolver resolver, final Object guidObject) {
        if (guidObject == null) return null;
        final Object raw = resolver.invoke(ALIAS_GUID_VALUE, guidObject);
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    private record BindingRecord(
            String targetId,
            Rotate3DTargetKind targetKind,
            java.util.Optional<ParameterId> xParameterId,
            java.util.Optional<ParameterId> yParameterId,
            Rotate3DConfig config)
            implements Rotate3DBinding {}

    private record TargetSource(Object source, String id) {}

    private record ExtensionMatch(Object extension, int index) {}
}
