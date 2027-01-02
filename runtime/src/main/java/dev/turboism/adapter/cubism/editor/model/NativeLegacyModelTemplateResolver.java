package dev.turboism.adapter.cubism.editor.model;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.optionalHostSymbol;

import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.io.File;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationTargetException;
import java.util.Map;

/**
 * Resolves and caches the Cubism 5.0 legacy native Model Template apply engine handles from
 * declarative {@code host-bindings/editor-model-template-legacy.json} bindings.
 */
final class NativeLegacyModelTemplateResolver {

    private static final String HOST_BINDINGS_TABLE = "editor-model-template-legacy";

    private static final MethodType MODEL_CTOR_TYPE =
            MethodType.methodType(Object.class, Object.class, Object.class, String.class, int.class);
    private static final MethodType MODEL_LOAD_TYPE =
            MethodType.methodType(Object.class, Object.class, File.class, String.class, int.class);
    private static final MethodType UNARY_OBJECT_TYPE = MethodType.methodType(Object.class, Object.class);
    private static final MethodType UNARY_MAP_TYPE = MethodType.methodType(Map.class, Object.class);
    private static final MethodType STATIC_GETTER_TYPE = MethodType.methodType(Object.class);
    private static final MethodType SESSION_CTOR_TYPE = MethodType.methodType(Object.class, Object.class, Object.class);
    private static final MethodType VOID_OBJ_OBJ_TYPE = MethodType.methodType(void.class, Object.class, Object.class);
    private static final MethodType VOID_OBJ_FILE_TYPE = MethodType.methodType(void.class, Object.class, File.class);
    private static final MethodType VOID_OBJ_TYPE = MethodType.methodType(void.class, Object.class);
    private static final MethodType VOID_OBJ_OBJ_OBJ_TYPE =
            MethodType.methodType(void.class, Object.class, Object.class, Object.class);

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
        return LEGACY_CACHE.getOrCompute(loader, key -> resolveLegacyUncached(key, cubismVersion));
    }

    private static ResolvedLegacyTemplateApi resolveLegacyUncached(final ClassLoader loader, final String cubismVersion)
            throws ReflectiveOperationException {
        final HostTableHandleBinder binder = cubismVersion != null && !cubismVersion.isBlank()
                ? HostTableHandleBinder.forVersion(HOST_BINDINGS_TABLE, cubismVersion, loader)
                : HostTableHandleBinder.forLoader(HOST_BINDINGS_TABLE, loader);

        final Class<?> legacyModelType = binder.loadClass("legacyModel");
        final MethodHandle modelCtor = binder.construct(legacyModelType, "modelCtor", MODEL_CTOR_TYPE);
        final MethodHandle modelSourceGetter = binder.virtual(legacyModelType, "modelSourceGetter", UNARY_OBJECT_TYPE);
        final MethodHandle modelCompanionGetter = binder.getter(legacyModelType, "modelCompanion", STATIC_GETTER_TYPE);
        final MethodHandle modelLoadMethod = binder.virtual("modelLoad", MODEL_LOAD_TYPE);

        final Class<?> sessionType = binder.loadClass("legacySession");
        final MethodHandle sessionCtor = binder.construct(sessionType, "sessionCtor", SESSION_CTOR_TYPE);
        final MethodHandle sessionSetDst = binder.virtual(sessionType, "sessionSetDst", VOID_OBJ_OBJ_TYPE);
        final MethodHandle sessionSetSrc = binder.virtual(sessionType, "sessionSetSrc", VOID_OBJ_OBJ_TYPE);
        final MethodHandle sessionSetFile = binder.virtual(sessionType, "sessionSetFile", VOID_OBJ_FILE_TYPE);
        final MethodHandle sessionInitPairing = binder.virtual(sessionType, "sessionInitPairing", VOID_OBJ_TYPE);
        final MethodHandle sessionPairMap = binder.virtual(sessionType, "sessionPairMap", UNARY_MAP_TYPE);
        final MethodHandle sessionPairAdd = binder.virtual(sessionType, "sessionPairAdd", VOID_OBJ_OBJ_OBJ_TYPE);
        final MethodHandle sessionPairClear = binder.virtual(sessionType, "sessionPairClear", VOID_OBJ_TYPE);
        final MethodHandle sessionUndoGroup = binder.virtual(sessionType, "sessionUndoGroup", UNARY_OBJECT_TYPE);

        final Class<?> applyEngineType = binder.loadClass("legacyApplyEngine");
        final MethodHandle applyEngineSingletonGetter =
                binder.getter(applyEngineType, "applyEngineSingleton", STATIC_GETTER_TYPE);
        final MethodHandle applyEngineMethod = binder.virtual(applyEngineType, "applyEngineApply", VOID_OBJ_OBJ_TYPE);

        final MethodHandle groupUndoPlusAssign = binder.virtual("groupUndoPlusAssign", VOID_OBJ_OBJ_TYPE);

        return new ResolvedLegacyTemplateApi(
                legacyModelType,
                modelCtor,
                modelSourceGetter,
                modelCompanionGetter,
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
                applyEngineSingletonGetter,
                applyEngineMethod,
                groupUndoPlusAssign,
                cubismVersion);
    }

    /** Resolved Cubism 5.0 legacy native Model Template apply engine handles. */
    record ResolvedLegacyTemplateApi(
            Class<?> modelType,
            MethodHandle modelCtor,
            MethodHandle modelSourceGetter,
            MethodHandle modelCompanionGetter,
            MethodHandle modelLoadMethod,
            Class<?> sessionType,
            MethodHandle sessionCtor,
            MethodHandle sessionSetDst,
            MethodHandle sessionSetSrc,
            MethodHandle sessionSetFile,
            MethodHandle sessionInitPairing,
            MethodHandle sessionPairMap,
            MethodHandle sessionPairAdd,
            MethodHandle sessionPairClear,
            MethodHandle sessionUndoGroup,
            MethodHandle applyEngineSingletonGetter,
            MethodHandle applyEngineMethod,
            MethodHandle groupUndoPlusAssign,
            String cubismVersion) {

        @FunctionalInterface
        private interface HandleSupplier<T> {
            T invoke() throws Throwable;
        }

        @FunctionalInterface
        private interface HandleRunnable {
            void invoke() throws Throwable;
        }

        Object modelCompanion() throws ReflectiveOperationException {
            return invokeHandle(modelCompanionGetter::invokeExact);
        }

        Object applyEngineSingleton() throws ReflectiveOperationException {
            return invokeHandle(applyEngineSingletonGetter::invokeExact);
        }

        Object newModel(final Object source, final Object model, final String label, final int size)
                throws ReflectiveOperationException {
            return invokeHandle(() -> modelCtor.invokeExact(source, model, label, size));
        }

        Object loadModel(final File templateFile, final String label, final int size)
                throws ReflectiveOperationException {
            final Object companion = modelCompanion();
            return invokeHandle(() -> modelLoadMethod.invokeExact(companion, templateFile, label, size));
        }

        Object modelSource(final Object model) throws ReflectiveOperationException {
            return invokeHandle(() -> modelSourceGetter.invokeExact(model));
        }

        Object newSession(final Object completePack, final Object document) throws ReflectiveOperationException {
            return invokeHandle(() -> sessionCtor.invokeExact(completePack, document));
        }

        void setSessionDst(final Object session, final Object dstModel) throws ReflectiveOperationException {
            runHandle(() -> {
                sessionSetDst.invokeExact(session, dstModel);
            });
        }

        void setSessionSrc(final Object session, final Object srcModel) throws ReflectiveOperationException {
            runHandle(() -> {
                sessionSetSrc.invokeExact(session, srcModel);
            });
        }

        void setSessionFile(final Object session, final File templateFile) throws ReflectiveOperationException {
            runHandle(() -> {
                sessionSetFile.invokeExact(session, templateFile);
            });
        }

        void initSessionPairing(final Object session) throws ReflectiveOperationException {
            runHandle(() -> {
                sessionInitPairing.invokeExact(session);
            });
        }

        Map<?, ?> sessionPairMap(final Object session) throws ReflectiveOperationException {
            return invokeHandle(() -> (Map<?, ?>) sessionPairMap.invokeExact(session));
        }

        void applySession(final Object session) throws ReflectiveOperationException {
            final Object singleton = applyEngineSingleton();
            runHandle(() -> {
                applyEngineMethod.invokeExact(singleton, session);
            });
        }

        Object sessionUndoGroup(final Object session) throws ReflectiveOperationException {
            return invokeHandle(() -> sessionUndoGroup.invokeExact(session));
        }

        void attachUndo(final Object editGroup, final Object templateUndo) throws ReflectiveOperationException {
            runHandle(() -> {
                groupUndoPlusAssign.invokeExact(editGroup, templateUndo);
            });
        }

        private static <T> T invokeHandle(final HandleSupplier<T> call) throws ReflectiveOperationException {
            try {
                return call.invoke();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapNonFatal(failure);
            }
        }

        private static void runHandle(final HandleRunnable call) throws ReflectiveOperationException {
            try {
                call.invoke();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapNonFatal(failure);
            }
        }

        private static ReflectiveOperationException wrapNonFatal(final Throwable failure) {
            if (failure instanceof ReflectiveOperationException reflective) {
                return reflective;
            }
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            return new InvocationTargetException(failure);
        }
    }
}
