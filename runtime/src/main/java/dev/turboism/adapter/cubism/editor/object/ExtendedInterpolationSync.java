package dev.turboism.adapter.cubism.editor.object;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.OptimizationDeformHostNames;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Preserves and rebuilds Cubism {@code CExtendedInterpolationExtension} state across
 * parameter-binding batch transfers and morph-target transfers.
 */
public final class ExtendedInterpolationSync {

    private static final String EXTENSION_CLASS_NAME =
            "com.live2d.cubism.doc.model.interpolator.extendedInterpolation.CExtendedInterpolationExtension";
    private static final String EXTENSIONS_ALIAS = "cubism.editor-model.parameter-controllable-source.extensions";
    private static final String EXTENSION_CLASS_ALIAS = "cubism.editor-model.extended-interpolation.class";
    private static final String GET_EXTENSIONS_METHOD = hostSymbol("controllableSource.getExtensions");
    private static final String GET_MORPH_TARGET_SET_METHOD =
            hostSymbol("extendedInterpolation.getExtendedKeyformMorphTargetSet");
    private static final String CHANGE_SETTING_METHOD = "changeSetting";
    private static final String SETUP_FORM_STRUCTURE_METHOD =
            hostSymbol("extendedKeyFormMorphTargetSet.setupFormStructure");
    private static final String UPDATE_INTERPOLATED_FORMS_METHOD =
            hostSymbol("extendedKeyFormMorphTargetSet.updateInterpolatedForms");
    private static final String GET_HANDLER_METHOD = hostSymbol("cModelSource.getHandler");
    private static final String RECORD_UNDO_METHOD =
            OptimizationDeformHostNames.EXTENDED_INTERPOLATION_HANDLER_RECORD_UNDO;

    private static final String SETUP_FORMS_ALIAS = "cubism.editor-model.extended-interpolation.setup-forms";
    private static final String UPDATE_FORMS_ALIAS = "cubism.editor-model.extended-interpolation.update-forms";
    private static final String SIMPLE_UNDO_CREATE_ALIAS = "cubism.editor-model.simple-undo.create";
    private static final String UNDO_ADD_ALIAS = "cubism.editor-model.undo.add";
    private static final java.util.Set<String> VERIFIED_REBUILD_ALIASES =
            java.util.Set.of(SETUP_FORMS_ALIAS, UPDATE_FORMS_ALIAS);
    private static final java.util.Set<String> VERIFIED_UNDO_ALIASES =
            java.util.Set.of(SIMPLE_UNDO_CREATE_ALIAS, UNDO_ADD_ALIAS);

    private ExtendedInterpolationSync() {}

    /**
     * Rebuilds the extended-interpolation form structure and interpolated forms for one
     * controllable source after its parameter bindings or key values change.
     * @param controllableSource controllable source
     */
    public static void rebuild(final Object controllableSource) {
        rebuild(null, controllableSource);
    }

    /**
     * Returns whether {@code controllableSource} carries a supported
     * {@code CExtendedInterpolationExtension} that can participate in Undo and cache rebuilds.
     * @param resolver resolver
     * @param controllableSource controllable source
     * @return is supported result
     */
    public static boolean isSupported(final VerifiedMemberResolver resolver, final Object controllableSource) {
        return findExtension(resolver, controllableSource) != null;
    }

    /**
     * Rebuilds the extended-interpolation form structure and interpolated forms for one
     * controllable source, consulting verified selectors when available.
     * @param resolver resolver
     * @param controllableSource controllable source
     */
    public static void rebuild(final VerifiedMemberResolver resolver, final Object controllableSource) {
        final Object extension = findExtension(resolver, controllableSource);
        if (extension == null) {
            return;
        }
        if (resolver != null
                && resolver.authorizesFeature(
                        dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                                .ADAPTER_SLICE_ID,
                        dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                                .CAPABILITY_ID,
                        VERIFIED_REBUILD_ALIASES)) {
            EditorObjectCallSites.withHandles(resolver, handles -> {
                handles.extendedInterpolationSetupForms().invoke(extension, Boolean.FALSE, Boolean.FALSE);
                handles.extendedInterpolationUpdateForms().invoke(extension, Boolean.TRUE);
                return null;
            });
            return;
        }
        rebuildExtension(extension);
    }

    /**
     * Records an extended-interpolation Undo entry into {@code groupUndo} when the target
     * carries {@code CExtendedInterpolationExtension}.
     * @param resolver resolver
     * @param controllableSource controllable source
     * @param groupUndo group undo
     * @param label label
     */
    public static void recordUndo(
            final VerifiedMemberResolver resolver,
            final Object controllableSource,
            final Object groupUndo,
            final String label) {
        final Object extension = findExtension(resolver, controllableSource);
        if (extension == null || groupUndo == null) {
            return;
        }
        if (resolver != null
                && resolver.authorizesFeature(
                        dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                                .ADAPTER_SLICE_ID,
                        dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                                .CAPABILITY_ID,
                        VERIFIED_UNDO_ALIASES)) {
            EditorObjectCallSites.withHandles(resolver, handles -> {
                final Object extUndo = handles.newSimpleUndoCreate().construct(label, extension, null);
                handles.undoAdd().invoke(groupUndo, extUndo, Boolean.TRUE);
                return null;
            });
            return;
        }
        recordExtensionUndo(extension, groupUndo, label);
    }

    /**
     * Transfers a Morph Target extended-interpolation setting from {@code sourceGuid} to
     * {@code targetGuid}, optionally recording its Undo entry into {@code groupUndo}, and
     * rebuilds the extension's form structure.
     * @param controllableSource controllable source
     * @param sourceGuid source guid
     * @param targetGuid target guid
     * @param groupUndo group undo
     * @param label label
     */
    public static void transferMorphSetting(
            final Object controllableSource,
            final Object sourceGuid,
            final Object targetGuid,
            final Object groupUndo,
            final String label) {
        if (sourceGuid == null || targetGuid == null || sourceGuid.equals(targetGuid)) {
            rebuild(controllableSource);
            return;
        }
        final Object extension = findExtension(controllableSource);
        if (extension == null) {
            return;
        }
        recordExtensionUndo(extension, groupUndo, label);
        try {
            final Method getMorphSet = HostHandleBinder.publicMethod(extension.getClass(), GET_MORPH_TARGET_SET_METHOD);
            final Object morphSet = HostHandleBinder.invokeMethod(getMorphSet, extension);
            if (morphSet != null) {
                final Method changeSetting = findTwoArgMethod(morphSet.getClass(), CHANGE_SETTING_METHOD);
                if (changeSetting != null) {
                    HostHandleBinder.invokeMethod(changeSetting, morphSet, sourceGuid, targetGuid);
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        rebuildExtension(extension);
    }

    private static void rebuildExtension(final Object extension) {
        try {
            final Method setup = HostHandleBinder.publicMethod(
                    extension.getClass(), SETUP_FORM_STRUCTURE_METHOD, boolean.class, boolean.class);
            HostHandleBinder.invokeMethod(setup, extension, Boolean.FALSE, Boolean.FALSE);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        try {
            final Method update = HostHandleBinder.publicMethod(
                    extension.getClass(), UPDATE_INTERPOLATED_FORMS_METHOD, boolean.class);
            HostHandleBinder.invokeMethod(update, extension, Boolean.TRUE);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static void recordExtensionUndo(final Object extension, final Object groupUndo, final String label) {
        if (groupUndo == null) {
            return;
        }
        try {
            final Method getHandler = HostHandleBinder.publicMethod(extension.getClass(), GET_HANDLER_METHOD);
            final Object handler = HostHandleBinder.invokeMethod(getHandler, extension);
            if (handler == null) {
                return;
            }
            for (final Method method : handler.getClass().getMethods()) {
                if (!RECORD_UNDO_METHOD.equals(method.getName()) || method.getParameterCount() != 3) {
                    continue;
                }
                final Class<?>[] params = method.getParameterTypes();
                if (params[0].isInstance(groupUndo) && params[1] == String.class && params[2] == boolean.class) {
                    HostHandleBinder.invokeMethod(method, handler, groupUndo, label, Boolean.FALSE);
                    return;
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static Object findExtension(final VerifiedMemberResolver resolver, final Object controllableSource) {
        final Object direct = findExtension(controllableSource);
        if (direct != null || resolver == null || controllableSource == null) {
            return direct;
        }
        try {
            return EditorObjectCallSites.withHandles(resolver, handles -> {
                final Object result =
                        handles.parameterControllableSourceExtensions().invoke(controllableSource);
                if (!(result instanceof List<?> extensions)) {
                    return null;
                }
                for (final Object ext : extensions) {
                    if (ext != null
                            && (EXTENSION_CLASS_NAME.equals(ext.getClass().getName())
                                    || handles.extendedInterpolationClass().isInstance(ext))) {
                        return ext;
                    }
                }
                return null;
            });
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static Object findExtension(final Object controllableSource) {
        if (controllableSource == null) {
            return null;
        }
        try {
            final Method getExtensions =
                    HostHandleBinder.publicMethod(controllableSource.getClass(), GET_EXTENSIONS_METHOD);
            final Object result = HostHandleBinder.invokeMethod(getExtensions, controllableSource);
            if (!(result instanceof List<?> extensions)) {
                return null;
            }
            for (final Object ext : extensions) {
                if (ext != null && EXTENSION_CLASS_NAME.equals(ext.getClass().getName())) {
                    return ext;
                }
            }
            return null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static Method findTwoArgMethod(final Class<?> type, final String name) {
        for (final Method method : type.getMethods()) {
            if (name.equals(method.getName()) && method.getParameterCount() == 2) {
                return method;
            }
        }
        return null;
    }
}
