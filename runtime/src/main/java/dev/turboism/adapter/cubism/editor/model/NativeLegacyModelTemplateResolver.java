package dev.turboism.adapter.cubism.editor.model;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;
import static dev.turboism.mapping.verification.ReviewedResourceTable.optionalHostSymbol;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Resolves and caches the Cubism 5.0 legacy native Model Template apply engine handles from
 * externalized host-symbol tables.
 */
final class NativeLegacyModelTemplateResolver {

    private static final String GROUP_UNDO = "com.live2d.undo.GroupUndo";
    private static final String AC_UNDOABLE = "com.live2d.undo.ACUndoable";
    private static final String GROUP_UNDO_PLUS_ASSIGN = hostSymbol("nativeMeshMirrorReflectionOps.plusAssign");

    private static final ReflectCaches.PerClassLoaderCache<ResolvedLegacyTemplateApi> LEGACY_CACHE =
            ReflectCaches.perClassLoader();

    private NativeLegacyModelTemplateResolver() {}

    /** Returns whether the admitted Cubism version uses the Cubism 5.0 legacy template apply engine. */
    static boolean usesLegacyEngine(final String cubismVersion) {
        return cubismVersion != null
                && !cubismVersion.isBlank()
                && optionalHostSymbol(cubismVersion, "chooserLoader").isEmpty()
                && optionalHostSymbol(cubismVersion, "legacyTemplateApplyEngine")
                        .isPresent();
    }

    /**
     * Resolves and caches the Cubism 5.0 legacy native template apply engine handles for the
     * given host class loader and Cubism version.
     */
    static ResolvedLegacyTemplateApi resolveLegacy(final ClassLoader loader, final String cubismVersion)
            throws ReflectiveOperationException {
        final String modelName = NativeModelTemplateResolver.resolveHostClassName(cubismVersion, "legacyTemplateModel");
        final String sessionName =
                NativeModelTemplateResolver.resolveHostClassName(cubismVersion, "legacyTemplateSession");
        final String applyEngineName =
                NativeModelTemplateResolver.resolveHostClassName(cubismVersion, "legacyTemplateApplyEngine");
        final String setDstName =
                NativeModelTemplateResolver.resolveHostClassName(cubismVersion, "legacyTemplateSessionSetDst");
        final String setSrcName =
                NativeModelTemplateResolver.resolveHostClassName(cubismVersion, "legacyTemplateSessionSetSrc");
        final String initPairingName =
                NativeModelTemplateResolver.resolveHostClassName(cubismVersion, "legacyTemplateSessionInitPairing");
        final String pairMapName =
                NativeModelTemplateResolver.resolveHostClassName(cubismVersion, "legacyTemplateSessionPairMap");
        final String clearPairsName =
                NativeModelTemplateResolver.resolveHostClassName(cubismVersion, "legacyTemplateSessionClearPairs");
        return LEGACY_CACHE.getOrCompute(
                loader,
                key -> resolveLegacyUncached(
                        key,
                        cubismVersion,
                        modelName,
                        sessionName,
                        applyEngineName,
                        setDstName,
                        setSrcName,
                        initPairingName,
                        pairMapName,
                        clearPairsName));
    }

    private static ResolvedLegacyTemplateApi resolveLegacyUncached(
            final ClassLoader loader,
            final String cubismVersion,
            final String modelName,
            final String sessionName,
            final String applyEngineName,
            final String setDstName,
            final String setSrcName,
            final String initPairingName,
            final String pairMapName,
            final String clearPairsName)
            throws ReflectiveOperationException {
        final Class<?> modelSourceType =
                NativeModelTemplateResolver.load(loader, NativeModelTemplateResolver.MODEL_SOURCE);
        final Class<?> modelTypeClass = NativeModelTemplateResolver.load(loader, NativeModelTemplateResolver.MODEL);
        final Class<?> completePackType =
                NativeModelTemplateResolver.load(loader, NativeModelTemplateResolver.COMPLETE_PACK);
        final Class<?> modelingDocType =
                NativeModelTemplateResolver.load(loader, NativeModelTemplateResolver.MODELING_DOC);
        final Class<?> drawableGuidType =
                NativeModelTemplateResolver.load(loader, NativeModelTemplateResolver.DRAWABLE_GUID);
        final Class<?> groupUndoType = NativeModelTemplateResolver.load(loader, GROUP_UNDO);
        final Class<?> acUndoableType = NativeModelTemplateResolver.load(loader, AC_UNDOABLE);

        final Class<?> legacyModelType = NativeModelTemplateResolver.load(loader, modelName);
        final Constructor<?> modelCtor = HostHandleBinder.publicConstructor(
                legacyModelType, modelSourceType, modelTypeClass, String.class, int.class);
        final Method modelSourceGetter =
                NativeModelTemplateResolver.findNoArgMethodReturning(legacyModelType, modelSourceType);
        final Field modelCompanionField =
                HostHandleBinder.publicField(legacyModelType, NativeModelTemplateResolver.INSTANCE_FIELD);
        final Method modelLoadMethod = NativeModelTemplateResolver.findMethodByParams(
                modelCompanionField.getType(), legacyModelType, File.class, String.class, int.class);

        final Class<?> sessionType = NativeModelTemplateResolver.load(loader, sessionName);
        final Constructor<?> sessionCtor =
                HostHandleBinder.publicConstructor(sessionType, completePackType, modelingDocType);
        final Method sessionSetDst = HostHandleBinder.publicMethod(sessionType, setDstName, legacyModelType);
        final Method sessionSetSrc = HostHandleBinder.publicMethod(sessionType, setSrcName, legacyModelType);
        final Method sessionSetFile =
                NativeModelTemplateResolver.findMethodByParams(sessionType, void.class, File.class);
        final Method sessionInitPairing = HostHandleBinder.publicMethod(sessionType, initPairingName);
        final Method sessionPairMap = HostHandleBinder.publicMethod(sessionType, pairMapName);
        final Method sessionPairAdd = NativeModelTemplateResolver.findMethodByParams(
                sessionType, void.class, drawableGuidType, drawableGuidType);
        final Method sessionPairClear = HostHandleBinder.publicMethod(sessionType, clearPairsName);
        final Method sessionUndoGroup =
                NativeModelTemplateResolver.findNoArgMethodReturning(sessionType, groupUndoType);

        final Class<?> applyEngineType = NativeModelTemplateResolver.load(loader, applyEngineName);
        final Field applyEngineSingletonField =
                HostHandleBinder.publicField(applyEngineType, NativeModelTemplateResolver.INSTANCE_FIELD);
        final Method applyEngineMethod =
                NativeModelTemplateResolver.findMethodByParams(applyEngineType, void.class, sessionType);

        final Method groupUndoPlusAssign =
                HostHandleBinder.publicMethod(groupUndoType, GROUP_UNDO_PLUS_ASSIGN, acUndoableType);

        return new ResolvedLegacyTemplateApi(
                legacyModelType,
                modelCtor,
                modelSourceGetter,
                modelCompanionField,
                modelLoadMethod,
                sessionType,
                sessionCtor,
                sessionSetDst,
                sessionSetSrc,
                sessionSetFile,
                sessionInitPairing,
                sessionPairMap,
                sessionPairAdd,
                sessionPairClear,
                sessionUndoGroup,
                applyEngineSingletonField,
                applyEngineMethod,
                groupUndoPlusAssign,
                cubismVersion);
    }

    /** Resolved Cubism 5.0 legacy native Model Template apply engine handles. */
    record ResolvedLegacyTemplateApi(
            Class<?> modelType,
            Constructor<?> modelCtor,
            Method modelSourceGetter,
            Field modelCompanionField,
            Method modelLoadMethod,
            Class<?> sessionType,
            Constructor<?> sessionCtor,
            Method sessionSetDst,
            Method sessionSetSrc,
            Method sessionSetFile,
            Method sessionInitPairing,
            Method sessionPairMap,
            Method sessionPairAdd,
            Method sessionPairClear,
            Method sessionUndoGroup,
            Field applyEngineSingletonField,
            Method applyEngineMethod,
            Method groupUndoPlusAssign,
            String cubismVersion) {

        Object modelCompanion() throws IllegalAccessException {
            return modelCompanionField.get(null);
        }

        Object applyEngineSingleton() throws IllegalAccessException {
            return applyEngineSingletonField.get(null);
        }
    }
}
