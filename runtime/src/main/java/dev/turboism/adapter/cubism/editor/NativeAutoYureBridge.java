package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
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
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Applies and removes native Cubism Auto Sway ({@code AutoYure}) bindings on the Editor thread
 * using verified selector contracts, native Undo admission, and non-dialog sway generation.
 */
final class NativeAutoYureBridge {

    private static final String APPLY_WRITE_LABEL = "Apply Auto Sway binding";
    private static final String APPLY_OPERATION_ID = "cubism.model.auto-yure.apply";
    private static final String APPLY_ACTION_NAME = "Turboism: Apply Auto Sway";
    private static final String APPLY_REFUSAL_LABEL = "AutoYure.applyBinding";

    private static final String REMOVE_WRITE_LABEL = "Remove Auto Sway binding";
    private static final String REMOVE_OPERATION_ID = "cubism.model.auto-yure.remove";
    private static final String REMOVE_ACTION_NAME = "Turboism: Remove Auto Sway";
    private static final String REMOVE_REFUSAL_LABEL = "AutoYure.removeBinding";

    private static final int REQUIRED_SWAY_KEY_COUNT = 3;

    private static final String ALIAS_APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    private static final String ALIAS_CURRENT_DOCUMENT = "cubism.editor-model.app-controller.current-document";
    private static final String ALIAS_MODELING_DOCUMENT_CLASS = "cubism.editor-model.modeling-document.class";
    private static final String ALIAS_MODELING_EDIT_MODE = "cubism.editor-model.modeling-document.edit-mode";
    private static final String ALIAS_MODELING_LAST_ACTIVE_VIEW =
            "cubism.editor-model.modeling-document.last-active-view";
    private static final String ALIAS_VIEW_COMPLETE_PACK = "cubism.editor-model.view.complete-pack";

    private static final String ALIAS_ALL_DEFORMERS = "cubism.editor-model.model.all-deformers";
    private static final String ALIAS_WARP_CLASS = "cubism.editor-model.warp.class";
    private static final String ALIAS_DEFORMER_SOURCE = "cubism.editor-model.deformer.source";
    private static final String ALIAS_WARP_SOURCE_CLASS = "cubism.editor-model.warp-source.class";
    private static final String ALIAS_UPDATE_INSTANCES = "cubism.editor-model.model-source.update-instances";

    private static final String ALIAS_PARAMETER_SET = "cubism.editor-model.model.parameter-set";
    private static final String ALIAS_PARAMETERS = "cubism.editor-model.parameter-set.parameters";
    private static final String ALIAS_PARAMETER_CLASS = "cubism.editor-model.parameter.class";
    private static final String ALIAS_PARAMETER_SOURCE = "cubism.editor-model.parameter.source";
    private static final String ALIAS_PARAMETER_ID = "cubism.editor-model.parameter.id";
    private static final String ALIAS_PARAM_GUID = "cubism.editor-model.parameter-source.guid";
    private static final String ALIAS_SOURCE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String ALIAS_ID_VALUE = "cubism.editor-model.id.value";
    private static final String ALIAS_GUID_VALUE = "cubism.editor-model.guid.value";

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

    static void applyBinding(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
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
            final WarpTarget warp = resolveWarpDeformer(resolver, model, binding.deformerId());
            final ParameterTarget parameter = resolveParameter(resolver, model, binding.parameterId());
            final Object creator = createNativeSwayCreator(resolver, model);
            validateThreeKeyforms(resolver, creator, warp, parameter);

            final Object nativeConfig = toNativeConfig(resolver, binding.config());
            final ExtensionMatch existing = findExtension(resolver, warp.source());
            final Object[] createdExtension = new Object[1];
            final String subjectId = identity + ":auto-yure:"
                    + binding.deformerId().value() + ":" + binding.parameterId().value();

            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(APPLY_OPERATION_ID, APPLY_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(APPLY_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                admitKeyformUndo(resolver, edit, transactionLabel, warp.source());
                                if (existing == null) {
                                    createdExtension[0] = resolver.construct(ALIAS_EXTENSION_CREATE, warp.source());
                                    if (!resolver.isInstance(ALIAS_EXTENSION_CLASS, createdExtension[0])) {
                                        throw new IllegalStateException(
                                                "Editor returned an invalid Auto Sway config extension.");
                                    }
                                    admitExtensionUndo(
                                            resolver,
                                            edit,
                                            transactionLabel,
                                            warp.source(),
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
                                resolver.invoke(
                                        ALIAS_CREATOR_APPLY,
                                        creator,
                                        warp.deformer(),
                                        parameter.parameter(),
                                        nativeConfig);
                                final Object targetExtension =
                                        createdExtension[0] != null ? createdExtension[0] : existing.extension();
                                resolver.invoke(
                                        ALIAS_EXTENSION_ADD_CONFIG, targetExtension, parameter.guid(), nativeConfig);
                                if (createdExtension[0] != null) {
                                    resolver.invoke(ALIAS_ADD_EXTENSION, warp.source(), createdExtension[0]);
                                }
                                refreshModel(resolver, modelSource);
                            })
                            .verifyApplied(() -> hasBinding(resolver, warp.source(), parameter.guidValue()))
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
            final WarpTarget warp = resolveWarpDeformer(resolver, model, deformerId);
            final ParameterTarget parameter = resolveParameter(resolver, model, parameterId);
            final ExtensionMatch existing = findExtension(resolver, warp.source());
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
                                        () -> refreshModel(resolver, modelSource));
                                if (removeExtension) {
                                    admitExtensionUndo(
                                            resolver,
                                            edit,
                                            transactionLabel,
                                            warp.source(),
                                            existing.extension(),
                                            existing.index(),
                                            false,
                                            () -> refreshModel(resolver, modelSource));
                                }
                            })
                            .mutate(() -> {
                                resolver.invoke(ALIAS_EXTENSION_REMOVE_CONFIG, existing.extension(), parameter.guid());
                                if (removeExtension) {
                                    resolver.invoke(ALIAS_REMOVE_EXTENSION, warp.source(), existing.extension());
                                }
                                refreshModel(resolver, modelSource);
                            })
                            .verifyApplied(() -> !hasBinding(resolver, warp.source(), parameter.guidValue()))
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REMOVE_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    private static WarpTarget resolveWarpDeformer(
            final VerifiedMemberResolver resolver, final Object model, final DeformerId deformerId) {
        final Object rawDeformers = resolver.invoke(ALIAS_ALL_DEFORMERS, model);
        if (!(rawDeformers instanceof List<?> deformers)) {
            throw new IllegalStateException("Editor model deformer list is unavailable.");
        }
        for (final Object deformer : deformers) {
            if (deformer == null) continue;
            final Object source = resolver.invoke(ALIAS_DEFORMER_SOURCE, deformer);
            if (source == null) continue;
            final String id = idValue(resolver, resolver.invoke(ALIAS_SOURCE_ID, source));
            if (!deformerId.value().equals(id)) continue;
            if (!resolver.isInstance(ALIAS_WARP_CLASS, deformer)
                    || !resolver.isInstance(ALIAS_WARP_SOURCE_CLASS, source)) {
                throw new IllegalArgumentException(
                        "Auto Sway requires a warp deformer, but '" + deformerId.value() + "' is not a warp deformer.");
            }
            return new WarpTarget(deformer, source);
        }
        throw new NoSuchElementException("Deformer not found: " + deformerId.value());
    }

    private static ParameterTarget resolveParameter(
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
            if (source == null) {
                throw new IllegalStateException("Editor parameter source is unavailable for: " + parameterId.value());
            }
            final Object guid = resolver.invoke(ALIAS_PARAM_GUID, source);
            final String guidValue = guidValue(resolver, guid);
            if (guidValue == null) {
                throw new IllegalStateException("Editor parameter GUID is unavailable for: " + parameterId.value());
            }
            return new ParameterTarget(parameter, source, guid, guidValue);
        }
        throw new NoSuchElementException("Parameter not found: " + parameterId.value());
    }

    private static Object createNativeSwayCreator(final VerifiedMemberResolver resolver, final Object model) {
        final Object app = resolver.invokeStatic(ALIAS_APP_INSTANCE);
        final Object document = app == null ? null : resolver.invoke(ALIAS_CURRENT_DOCUMENT, app);
        if (document == null || !resolver.isInstance(ALIAS_MODELING_DOCUMENT_CLASS, document)) {
            throw new IllegalStateException("The active Cubism document is not a modeling document.");
        }
        final Object editMode = resolver.invoke(ALIAS_MODELING_EDIT_MODE, document);
        final Object view = resolver.invoke(ALIAS_MODELING_LAST_ACTIVE_VIEW, document);
        final Object completePack = view == null ? null : resolver.invoke(ALIAS_VIEW_COMPLETE_PACK, view);
        if (editMode == null || completePack == null) {
            throw new IllegalStateException("Editor modeling context for Auto Sway generation is unavailable.");
        }
        return resolver.construct(ALIAS_CREATOR_CREATE, completePack, model, editMode);
    }

    private static void validateThreeKeyforms(
            final VerifiedMemberResolver resolver,
            final Object creator,
            final WarpTarget warp,
            final ParameterTarget parameter) {
        final Object rawKeys = resolver.invoke(ALIAS_CREATOR_KEY_VALUES, creator, warp.source(), parameter.source());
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
        return resolver.construct(
                ALIAS_AUTO_YURE_CONFIG_CREATE,
                left,
                right,
                Boolean.valueOf(config.syncLeftRight()),
                rootDirection,
                Boolean.valueOf(config.isFlip()));
    }

    private static Object toNativeDeformConfig(
            final VerifiedMemberResolver resolver, final YureDeformConfig.Spec config) {
        return resolver.construct(
                ALIAS_YURE_DEFORM_CREATE,
                Float.valueOf(config.scalePercentX()),
                Float.valueOf(config.scalePercentY()),
                Float.valueOf(config.expandScale()),
                Double.valueOf(config.decayLevel()));
    }

    private static Object toNativeRootDirection(
            final VerifiedMemberResolver resolver, final YureRootDirection direction) {
        final String alias =
                switch (direction) {
                    case TOP -> ALIAS_ROOT_TOP;
                    case RIGHT -> ALIAS_ROOT_RIGHT;
                    case BOTTOM -> ALIAS_ROOT_BOTTOM;
                    case LEFT -> ALIAS_ROOT_LEFT;
                };
        final Object value = resolver.readStaticField(alias);
        if (value == null) {
            throw new IllegalStateException("Native YureRootDirection constant is unavailable for: " + direction);
        }
        return value;
    }

    private static void admitKeyformUndo(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String transactionLabel,
            final Object warpSource) {
        final Object handler = resolver.invoke(ALIAS_HANDLER, warpSource);
        if (handler == null) {
            throw new IllegalStateException("Editor warp deformer handler is unavailable for Auto Sway Undo.");
        }
        final Object keyformUndo = resolver.invoke(ALIAS_KEYFORM_UNDO, handler, transactionLabel);
        EditorAuthoringWrite.requireUndoAccepted(
                resolver.invoke(ALIAS_UNDO_ADD, edit, keyformUndo, Boolean.TRUE), transactionLabel);
    }

    private static void admitExtensionUndo(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String transactionLabel,
            final Object warpSource,
            final Object extension,
            final int index,
            final boolean isAdd,
            final Runnable onUndoReplay) {
        final Object undo = resolver.construct(
                ALIAS_UNDO_ADD_REMOVE_EXTENSION, warpSource, extension, Integer.valueOf(index), Boolean.valueOf(isAdd));
        EditorAuthoringWrite.requireUndoAccepted(
                resolver.invoke(ALIAS_UNDO_ADD, edit, undo, Boolean.TRUE), transactionLabel);
        final Object listener = resolver.createFunctionalProxy(ALIAS_UNDO_LISTENER_CLASS, ignored -> {
            onUndoReplay.run();
            return null;
        });
        resolver.invoke(ALIAS_UNDO_ADD_LISTENER, undo, listener);
    }

    private static ExtensionMatch findExtension(final VerifiedMemberResolver resolver, final Object warpSource) {
        final Object rawExtensions = resolver.invoke(ALIAS_EXTENSIONS, warpSource);
        if (!(rawExtensions instanceof List<?> extensions)) {
            return null;
        }
        for (int i = 0; i < extensions.size(); i++) {
            final Object extension = extensions.get(i);
            if (extension != null && resolver.isInstance(ALIAS_EXTENSION_CLASS, extension)) {
                return new ExtensionMatch(extension, i);
            }
        }
        return null;
    }

    private static Map<?, ?> configMap(final VerifiedMemberResolver resolver, final Object extension) {
        final Object rawMap = resolver.invoke(ALIAS_EXTENSION_MAP, extension);
        if (!(rawMap instanceof Map<?, ?> map)) {
            throw new IllegalStateException("Editor Auto Sway configuration map is invalid.");
        }
        return map;
    }

    private static boolean hasBinding(
            final VerifiedMemberResolver resolver, final Object warpSource, final String targetGuidValue) {
        final ExtensionMatch match = findExtension(resolver, warpSource);
        if (match == null) {
            return false;
        }
        for (final Object key : configMap(resolver, match.extension()).keySet()) {
            if (targetGuidValue.equals(guidValue(resolver, key))) {
                return true;
            }
        }
        return false;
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

    private record WarpTarget(Object deformer, Object source) {}

    private record ParameterTarget(Object parameter, Object source, Object guid, String guidValue) {}

    private record ExtensionMatch(Object extension, int index) {}
}
