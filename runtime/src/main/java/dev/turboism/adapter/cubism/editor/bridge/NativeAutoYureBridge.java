package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoYure;
import dev.turboism.sdk.cubism.model.AutoYureConfig;
import dev.turboism.sdk.cubism.model.YureDeformConfig;
import dev.turboism.sdk.cubism.model.YureRootDirection;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Applies and removes native Cubism Auto Sway ({@code AutoYure}) bindings on the Editor thread
 * using verified selector contracts, native Undo admission, and non-dialog sway generation.
 */
public final class NativeAutoYureBridge {

    private static final String APPLY_WRITE_LABEL = "Apply Auto Sway binding";
    private static final String APPLY_OPERATION_ID = "cubism.model.auto-yure.apply";
    private static final String APPLY_ACTION_NAME = "Turboism: Apply Auto Sway";
    private static final String APPLY_REFUSAL_LABEL = "AutoYure.applyBinding";

    private static final String REMOVE_WRITE_LABEL = "Remove Auto Sway binding";
    private static final String REMOVE_OPERATION_ID = "cubism.model.auto-yure.remove";
    private static final String REMOVE_ACTION_NAME = "Turboism: Remove Auto Sway";
    private static final String REMOVE_REFUSAL_LABEL = "AutoYure.removeBinding";

    private static final int REQUIRED_SWAY_KEY_COUNT = 3;

    private static final String ALIAS_WARP_CLASS = "cubism.editor-model.warp.class";

    private static final String ALIAS_EXTENSION_CLASS = "cubism.editor-model.auto-yure-config-extension.class";
    private static final String ALIAS_EXTENSION_CREATE = "cubism.editor-model.auto-yure-config-extension.create";
    private static final String ALIAS_EXTENSION_MAP =
            "cubism.editor-model.auto-yure-config-extension.param-to-config-map";
    private static final String ALIAS_EXTENSION_ADD_CONFIG =
            "cubism.editor-model.auto-yure-config-extension.add-config";
    private static final String ALIAS_EXTENSION_REMOVE_CONFIG =
            "cubism.editor-model.auto-yure-config-extension.remove-config";

    private static final String ALIAS_YURE_DEFORM_CREATE = "cubism.editor-model.yure-deform-config.create";
    private static final String ALIAS_AUTO_YURE_CONFIG_CREATE = "cubism.editor-model.auto-yure-config.create";
    private static final String ALIAS_ROOT_TOP = "cubism.editor-model.auto-yure-config-root-direction.top";
    private static final String ALIAS_ROOT_RIGHT = "cubism.editor-model.auto-yure-config-root-direction.right";
    private static final String ALIAS_ROOT_BOTTOM = "cubism.editor-model.auto-yure-config-root-direction.bottom";
    private static final String ALIAS_ROOT_LEFT = "cubism.editor-model.auto-yure-config-root-direction.left";

    private static final String ALIAS_CREATOR_CREATE = "cubism.editor-model.auto-yure-creator.create";
    private static final String ALIAS_CREATOR_APPLY = "cubism.editor-model.auto-yure-creator.apply";
    private static final String ALIAS_CREATOR_KEY_VALUES = "cubism.editor-model.auto-yure-creator.key-values";

    private NativeAutoYureBridge() {}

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
            final AutoYure.BindingSpec binding) {
        Objects.requireNonNull(binding, "binding");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Auto Sway authoring requires a verified authoring transaction runtime.");
        }
        EditorHostThread.dispatch(APPLY_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final NativeExtensionBridgeSupport.WarpDeformerMatch warp =
                    resolveWarpDeformer(resolver, model, binding.deformerId());
            final NativeExtensionBridgeSupport.ParameterTarget parameter =
                    NativeExtensionBridgeSupport.resolveParameterTarget(resolver, model, binding.parameterId());
            final Object creator = createNativeSwayCreator(resolver, model);
            validateThreeKeyforms(resolver, creator, warp, parameter);

            final Object nativeConfig = toNativeConfig(resolver, binding.config());
            final NativeExtensionBridgeSupport.ExtensionMatch existing = NativeExtensionBridgeSupport.findExtension(
                    resolver, warp.source(), GeneratedEditorBridgeExtensionsCallSites::autoYureConfigExtensionClass);
            final Object[] createdExtension = new Object[1];
            final String subjectId = identity + ":auto-yure:"
                    + binding.deformerId().value() + ":" + binding.parameterId().value();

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
                                        warp.source(),
                                        "Editor warp deformer handler is unavailable for Auto Sway Undo.");
                                if (existing == null) {
                                    createdExtension[0] = NativeExtensionBridgeSupport.withHandles(
                                            resolver,
                                            h -> h.autoYureConfigExtensionCreate()
                                                    .construct(warp.source()));
                                    if (!NativeExtensionBridgeSupport.withHandles(
                                            resolver,
                                            h -> h.autoYureConfigExtensionClass()
                                                    .isInstance(createdExtension[0]))) {
                                        throw new IllegalStateException(
                                                "Editor returned an invalid Auto Sway config extension.");
                                    }
                                    NativeExtensionBridgeSupport.admitExtensionUndo(
                                            resolver,
                                            edit,
                                            transactionLabel,
                                            warp.source(),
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
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.autoYureCreatorApply()
                                                .invoke(creator, warp.deformer(), parameter.parameter(), nativeConfig));
                                final Object targetExtension =
                                        createdExtension[0] != null ? createdExtension[0] : existing.extension();
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.autoYureConfigExtensionAddConfig()
                                                .invoke(targetExtension, parameter.guid(), nativeConfig));
                                if (createdExtension[0] != null) {
                                    NativeExtensionBridgeSupport.withHandles(
                                            resolver,
                                            h -> h.parameterControllableSourceAddExtension()
                                                    .invoke(warp.source(), createdExtension[0]));
                                }
                                NativeExtensionBridgeSupport.refreshModel(resolver, modelSource);
                            })
                            .verifyApplied(() -> hasBinding(resolver, warp.source(), parameter.guidValue()))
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
     * @param deformerId deformer id
     * @param parameterId parameter id
     */
    public static void removeBinding(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final DeformerId deformerId,
            final ParameterId parameterId) {
        Objects.requireNonNull(deformerId, "deformerId");
        Objects.requireNonNull(parameterId, "parameterId");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Auto Sway authoring requires a verified authoring transaction runtime.");
        }
        EditorHostThread.dispatch(REMOVE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final NativeExtensionBridgeSupport.WarpDeformerMatch warp =
                    resolveWarpDeformer(resolver, model, deformerId);
            final NativeExtensionBridgeSupport.ParameterTarget parameter =
                    NativeExtensionBridgeSupport.resolveParameterTarget(resolver, model, parameterId);
            final NativeExtensionBridgeSupport.ExtensionMatch existing = NativeExtensionBridgeSupport.findExtension(
                    resolver, warp.source(), GeneratedEditorBridgeExtensionsCallSites::autoYureConfigExtensionClass);
            if (existing == null || !hasBinding(resolver, warp.source(), parameter.guidValue())) {
                return null;
            }
            final Map<?, ?> beforeMap = configMap(resolver, existing.extension());
            final boolean removeExtension = beforeMap.size() <= 1;
            final String subjectId = identity + ":auto-yure:" + deformerId.value() + ":" + parameterId.value();

            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(REMOVE_OPERATION_ID, REMOVE_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(REMOVE_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                authoringRuntime.admitSimpleUndo(
                                        edit,
                                        transactionLabel,
                                        existing.extension(),
                                        () -> NativeExtensionBridgeSupport.refreshModel(resolver, modelSource));
                                if (removeExtension) {
                                    NativeExtensionBridgeSupport.admitExtensionUndo(
                                            resolver,
                                            edit,
                                            transactionLabel,
                                            warp.source(),
                                            existing.extension(),
                                            existing.index(),
                                            false,
                                            () -> NativeExtensionBridgeSupport.refreshModel(resolver, modelSource));
                                }
                            })
                            .mutate(() -> {
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.autoYureConfigExtensionRemoveConfig()
                                                .invoke(existing.extension(), parameter.guid()));
                                if (removeExtension) {
                                    NativeExtensionBridgeSupport.withHandles(
                                            resolver,
                                            h -> h.parameterControllableSourceRemoveExtension()
                                                    .invoke(warp.source(), existing.extension()));
                                }
                                NativeExtensionBridgeSupport.refreshModel(resolver, modelSource);
                            })
                            .verifyApplied(() -> !hasBinding(resolver, warp.source(), parameter.guidValue()))
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REMOVE_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    private static NativeExtensionBridgeSupport.WarpDeformerMatch resolveWarpDeformer(
            final VerifiedMemberResolver resolver, final Object model, final DeformerId deformerId) {
        return NativeExtensionBridgeSupport.resolveWarpDeformer(
                resolver,
                model,
                deformerId,
                GeneratedEditorBridgeExtensionsCallSites::warpClass,
                "Auto Sway requires a warp deformer, but '" + deformerId.value() + "' is not a warp deformer.");
    }

    private static Object createNativeSwayCreator(final VerifiedMemberResolver resolver, final Object model) {
        final NativeExtensionBridgeSupport.ModelingContext context =
                NativeExtensionBridgeSupport.resolveModelingContext(
                        resolver, "Editor modeling context for Auto Sway generation is unavailable.");
        return NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.autoYureCreatorCreate().construct(context.completePack(), model, context.editMode()));
    }

    private static void validateThreeKeyforms(
            final VerifiedMemberResolver resolver,
            final Object creator,
            final NativeExtensionBridgeSupport.WarpDeformerMatch warp,
            final NativeExtensionBridgeSupport.ParameterTarget parameter) {
        final Object rawKeys = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.autoYureCreatorKeyValues().invoke(creator, warp.source(), parameter.source()));
        final int count = rawKeys instanceof List<?> keys ? keys.size() : 0;
        if (count != REQUIRED_SWAY_KEY_COUNT) {
            throw new IllegalArgumentException("Auto Sway requires exactly " + REQUIRED_SWAY_KEY_COUNT
                    + " keyforms on the bound parameter (found " + count + ").");
        }
    }

    private static Object toNativeConfig(final VerifiedMemberResolver resolver, final AutoYureConfig.Spec config) {
        final Object left = toNativeDeformConfig(resolver, config.left());
        final Object right = toNativeDeformConfig(resolver, config.right());
        final Object rootDirection = toNativeRootDirection(resolver, config.rootDirection());
        return NativeExtensionBridgeSupport.withHandles(
                resolver,
                h -> h.autoYureConfigCreate()
                        .construct(
                                left,
                                right,
                                Boolean.valueOf(config.syncLeftRight()),
                                rootDirection,
                                Boolean.valueOf(config.isFlip())));
    }

    private static Object toNativeDeformConfig(
            final VerifiedMemberResolver resolver, final YureDeformConfig.Spec config) {
        return NativeExtensionBridgeSupport.withHandles(
                resolver,
                h -> h.yureDeformConfigCreate()
                        .construct(
                                Float.valueOf(config.scalePercentX()),
                                Float.valueOf(config.scalePercentY()),
                                Float.valueOf(config.expandScale()),
                                Double.valueOf(config.decayLevel())));
    }

    private static Object toNativeRootDirection(
            final VerifiedMemberResolver resolver, final YureRootDirection direction) {
        final Object value = NativeExtensionBridgeSupport.withHandles(
                resolver,
                handles -> (switch (direction) {
                            case TOP -> handles.autoYureConfigRootDirectionTop();
                            case RIGHT -> handles.autoYureConfigRootDirectionRight();
                            case BOTTOM -> handles.autoYureConfigRootDirectionBottom();
                            case LEFT -> handles.autoYureConfigRootDirectionLeft();
                        })
                        .readStatic());
        if (value == null) {
            throw new IllegalStateException("Native YureRootDirection constant is unavailable for: " + direction);
        }
        return value;
    }

    private static Map<?, ?> configMap(final VerifiedMemberResolver resolver, final Object extension) {
        final Object rawMap = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.autoYureConfigExtensionParamToConfigMap().invoke(extension));
        if (!(rawMap instanceof Map<?, ?> map)) {
            throw new IllegalStateException("Editor Auto Sway configuration map is invalid.");
        }
        return map;
    }

    private static boolean hasBinding(
            final VerifiedMemberResolver resolver, final Object warpSource, final String targetGuidValue) {
        final NativeExtensionBridgeSupport.ExtensionMatch match = NativeExtensionBridgeSupport.findExtension(
                resolver, warpSource, GeneratedEditorBridgeExtensionsCallSites::autoYureConfigExtensionClass);
        if (match == null) {
            return false;
        }
        for (final Object key : configMap(resolver, match.extension()).keySet()) {
            if (targetGuidValue.equals(NativeExtensionBridgeSupport.guidValue(resolver, key))) {
                return true;
            }
        }
        return false;
    }
}
