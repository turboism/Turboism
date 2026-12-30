package dev.turboism.adapter.cubism.editor.model;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbolValues;
import static dev.turboism.mapping.verification.ReviewedResourceTable.optionalHostSymbol;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.mapping.verification.BytecodeContractTable;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Structurally resolves Cubism's obfuscated Model Template classes and methods from
 * non-obfuscated anchor types across Cubism 5.x releases.
 */
public final class NativeModelTemplateResolver {
    static final String CONTRACT_ID = "editor-model-template";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_COMPANION_SUFFIX_MATCH = hostSymbol("companionSuffixMatch");

    private static final String HOST_INNER_TEMPLATE_COMPANION_SUFFIX = hostSymbol("innerTemplateCompanionSuffix");
    private static final String HOST_LOCAL_DIRECTORY_METHOD = hostSymbol("localDirectoryMethod");
    private static final String HOST_OFFICIAL_DIRECTORY_METHOD = hostSymbol("officialDirectoryMethod");
    private static final String TEMPLATE_PKG_INTERNAL = "com/live2d/cubism/doc/modeling/ui/template/";
    private static final String TEMPLATE_PKG = "com.live2d.cubism.doc.modeling.ui.template.";
    private static final String LABEL_COLOR = "com.live2d.cubism.doc.model.CLabelColor";
    private static final String LABEL_COLOR_TYPE = "com.live2d.cubism.doc.model.CLabelColorType";
    private static final String C_COLOR = "com.live2d.type.CColor";
    private static final String MODEL_SOURCE = "com.live2d.cubism.doc.model.CModelSource";
    private static final String MODEL = "com.live2d.cubism.doc.model.CModel";
    private static final String COMPLETE_PACK = "com.live2d.cubism.pack.CECompletePack";
    private static final String MODELING_DOC = "com.live2d.cubism.doc.modeling.CModelingDocument";
    private static final String DRAWABLE_GUID = "com.live2d.type.CDrawableGuid";
    private static final String GROUP_UNDO = "com.live2d.undo.GroupUndo";
    private static final String AC_UNDOABLE = "com.live2d.undo.ACUndoable";
    private static final String KOTLIN_FUNCTION0 = "kotlin.jvm.functions.Function0";
    private static final String KOTLIN_UNIT = "kotlin.Unit";
    private static final String RESOURCE_SUFFIX = ".class";
    private static final String VOID_NO_ARG = "()V";
    private static final String FILE_ARRAY_VOID = "([Ljava/io/File;)V";
    private static final String INSTANCE_FIELD = hostSymbol("instanceField");
    private static final String COMPANION_FIELD = hostSymbol("nativeModelTemplateResolver.companionField");
    private static final String GROUP_UNDO_PLUS_ASSIGN = hostSymbol("nativeMeshMirrorReflectionOps.plusAssign");
    private static final String RESOLVE_FAILED = "Native Model Template classes are unavailable on this host";

    private static final ReflectCaches.PerClassLoaderCache<ResolvedTemplateApi> CACHE = ReflectCaches.perClassLoader();
    private static final ReflectCaches.PerClassLoaderCache<ResolvedLegacyTemplateApi> LEGACY_CACHE =
            ReflectCaches.perClassLoader();
    private static final ReflectCaches.PerClassLoaderCache<ResolvedDirectories> DIRECTORIES_CACHE =
            ReflectCaches.perClassLoader();
    private static final ReflectCaches.PerClassLoaderCache<MergeConfigHandles> MERGE_CONFIG_CACHE =
            ReflectCaches.perClassLoader();

    private NativeModelTemplateResolver() {}

    /** Resolves and caches the native template API graph for the given host class loader. */
    static ResolvedTemplateApi resolve(final ClassLoader loader) throws ReflectiveOperationException {
        return resolve(loader, null);
    }

    /** Resolves and caches the native template API graph for the given host class loader and Cubism version. */
    static ResolvedTemplateApi resolve(final ClassLoader loader, final String cubismVersion)
            throws ReflectiveOperationException {
        final String chooserLoaderName = resolveHostClassName(cubismVersion, "chooserLoader");
        final String mergeConfigName = resolveHostClassName(cubismVersion, "mergeConfig");
        final String idMergeTypeName = resolveHostClassName(cubismVersion, "templateIdMergeType");
        return CACHE.getOrCompute(
                loader,
                key -> resolveUncached(key, cubismVersion, chooserLoaderName, mergeConfigName, idMergeTypeName));
    }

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
        final String modelName = resolveHostClassName(cubismVersion, "legacyTemplateModel");
        final String sessionName = resolveHostClassName(cubismVersion, "legacyTemplateSession");
        final String applyEngineName = resolveHostClassName(cubismVersion, "legacyTemplateApplyEngine");
        final String setDstName = resolveHostClassName(cubismVersion, "legacyTemplateSessionSetDst");
        final String setSrcName = resolveHostClassName(cubismVersion, "legacyTemplateSessionSetSrc");
        final String initPairingName = resolveHostClassName(cubismVersion, "legacyTemplateSessionInitPairing");
        final String pairMapName = resolveHostClassName(cubismVersion, "legacyTemplateSessionPairMap");
        final String clearPairsName = resolveHostClassName(cubismVersion, "legacyTemplateSessionClearPairs");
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
        final Class<?> modelSourceType = load(loader, MODEL_SOURCE);
        final Class<?> modelTypeClass = load(loader, MODEL);
        final Class<?> completePackType = load(loader, COMPLETE_PACK);
        final Class<?> modelingDocType = load(loader, MODELING_DOC);
        final Class<?> drawableGuidType = load(loader, DRAWABLE_GUID);
        final Class<?> groupUndoType = load(loader, GROUP_UNDO);
        final Class<?> acUndoableType = load(loader, AC_UNDOABLE);

        final Class<?> legacyModelType = load(loader, modelName);
        final Constructor<?> modelCtor = HostHandleBinder.publicConstructor(
                legacyModelType, modelSourceType, modelTypeClass, String.class, int.class);
        final Method modelSourceGetter = findNoArgMethodReturning(legacyModelType, modelSourceType);
        final Field modelCompanionField = HostHandleBinder.publicField(legacyModelType, INSTANCE_FIELD);
        final Method modelLoadMethod =
                findMethodByParams(modelCompanionField.getType(), legacyModelType, File.class, String.class, int.class);

        final Class<?> sessionType = load(loader, sessionName);
        final Constructor<?> sessionCtor =
                HostHandleBinder.publicConstructor(sessionType, completePackType, modelingDocType);
        final Method sessionSetDst = HostHandleBinder.publicMethod(sessionType, setDstName, legacyModelType);
        final Method sessionSetSrc = HostHandleBinder.publicMethod(sessionType, setSrcName, legacyModelType);
        final Method sessionSetFile = findMethodByParams(sessionType, void.class, File.class);
        final Method sessionInitPairing = HostHandleBinder.publicMethod(sessionType, initPairingName);
        final Method sessionPairMap = HostHandleBinder.publicMethod(sessionType, pairMapName);
        final Method sessionPairAdd = findMethodByParams(sessionType, void.class, drawableGuidType, drawableGuidType);
        final Method sessionPairClear = HostHandleBinder.publicMethod(sessionType, clearPairsName);
        final Method sessionUndoGroup = findNoArgMethodReturning(sessionType, groupUndoType);

        final Class<?> applyEngineType = load(loader, applyEngineName);
        final Field applyEngineSingletonField = HostHandleBinder.publicField(applyEngineType, INSTANCE_FIELD);
        final Method applyEngineMethod = findMethodByParams(applyEngineType, void.class, sessionType);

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

    /**
     * Resolves and caches the native template directory helper independently of modeling session state.
     *
     * @param loader host class loader
     * @return resolved native template directory handles
     * @throws ReflectiveOperationException if native template directory members cannot be resolved
     */
    public static ResolvedDirectories resolveDirectories(final ClassLoader loader) throws ReflectiveOperationException {
        return resolveDirectories(loader, null);
    }

    /** Resolves and caches the native template directory helper for the given host class loader and Cubism version. */
    static ResolvedDirectories resolveDirectories(final ClassLoader loader, final String cubismVersion)
            throws ReflectiveOperationException {
        final String chooserViewName = resolveHostClassName(cubismVersion, "chooserView");
        return DIRECTORIES_CACHE.getOrCompute(loader, key -> resolveDirectoriesUncached(key, chooserViewName));
    }

    private static String resolveHostClassName(final String cubismVersion, final String symbolId)
            throws ClassNotFoundException {
        if (cubismVersion != null && !cubismVersion.isBlank()) {
            return optionalHostSymbol(cubismVersion, symbolId)
                    .orElseThrow(
                            () -> new ClassNotFoundException(symbolId + " is unavailable on Cubism " + cubismVersion));
        }
        final java.util.Set<String> candidates = hostSymbolValues(symbolId);
        if (candidates.isEmpty()) {
            throw new ClassNotFoundException(symbolId);
        }
        return candidates.iterator().next();
    }

    private static ResolvedDirectories resolveDirectoriesUncached(
            final ClassLoader loader, final String chooserViewName) throws ReflectiveOperationException {
        final Class<?> chooserViewClass = load(loader, chooserViewName);
        final Field companionField = HostHandleBinder.publicField(chooserViewClass, INSTANCE_FIELD);
        final Class<?> companionType = companionField.getType();
        Method localDirMethod = null;
        Method officialDirMethod = null;
        for (Method method : companionType.getDeclaredMethods()) {
            if (method.getParameterCount() == 0 && method.getReturnType() == File.class) {
                if (HOST_LOCAL_DIRECTORY_METHOD.equals(method.getName())) {
                    localDirMethod = method;
                } else if (HOST_OFFICIAL_DIRECTORY_METHOD.equals(method.getName())) {
                    officialDirMethod = method;
                }
            }
        }
        if (localDirMethod == null) {
            throw new NoSuchMethodException("Template local directory accessor missing");
        }
        return new ResolvedDirectories(companionField, localDirMethod, officialDirMethod);
    }

    private static ResolvedTemplateApi resolveUncached(
            final ClassLoader loader,
            final String cubismVersion,
            final String chooserLoaderName,
            final String mergeConfigName,
            final String idMergeTypeName)
            throws ReflectiveOperationException {
        final Class<?> modelSourceType = load(loader, MODEL_SOURCE);
        final Class<?> completePackType = load(loader, COMPLETE_PACK);
        final Class<?> modelingDocType = load(loader, MODELING_DOC);
        final Class<?> drawableGuidType = load(loader, DRAWABLE_GUID);
        final Class<?> groupUndoType = load(loader, GROUP_UNDO);
        final Class<?> idMergeType = load(loader, idMergeTypeName);
        final Class<?> mergeConfigType = load(loader, mergeConfigName);

        final Class<?> chooserLoaderType = load(loader, chooserLoaderName);
        final Constructor<?> chooserCtor = findSingleArgConstructor(chooserLoaderType);
        final Class<?> sessionType = chooserCtor.getParameterTypes()[0];
        final String sessionInternal = internalName(sessionType);

        final ChooserLoaderScan loaderScan = scanChooserLoader(loader, chooserLoaderName, sessionInternal);
        if (loaderScan.templateModelInternal == null
                || loaderScan.initPairingMethod == null
                || loaderScan.dialogControllerCompanionInternal == null) {
            throw new NoSuchMethodException(RESOLVE_FAILED);
        }

        final Class<?> templateModelType = loadInternal(loader, loaderScan.templateModelInternal);
        final Class<?> templateBaseType = templateModelType.getSuperclass();
        final Method templateModelSourceGetter = findNoArgMethodReturning(templateModelType, modelSourceType);
        final Field templateModelCompanionField = HostHandleBinder.publicField(templateModelType, COMPANION_FIELD);
        final Method templateModelFactory =
                findMethodByParams(templateModelCompanionField.getType(), templateModelType, File.class);

        final String dialogControllerInternal = stripCompanionSuffix(loaderScan.dialogControllerCompanionInternal);
        final Class<?> dialogControllerType = loadInternal(loader, dialogControllerInternal);
        final DialogScan dialogScan = scanDialogController(
                loader, dialogControllerInternal, loaderScan.dialogControllerCompanionInternal, sessionInternal);
        if (dialogScan.mergeWrapperInternal == null || dialogScan.applyEngineInternal == null) {
            throw new NoSuchMethodException(RESOLVE_FAILED);
        }

        final Class<?> mergeWrapperType = loadInternal(loader, dialogScan.mergeWrapperInternal);
        final Field mergeWrapperCompanionField = HostHandleBinder.publicField(mergeWrapperType, COMPANION_FIELD);
        final Method mergeWrapperFactory =
                findMethodByParams(mergeWrapperCompanionField.getType(), mergeWrapperType, modelSourceType, List.class);
        final Method mergeWrapperApply =
                findMethodByParams(mergeWrapperType, modelSourceType, groupUndoType, List.class, mergeConfigType);

        final Constructor<?> sessionCtor =
                HostHandleBinder.publicConstructor(sessionType, templateBaseType, completePackType, modelingDocType);
        final Method sessionSetTemplate = findMethodByParams(sessionType, void.class, templateModelType);
        final Method sessionSetFile = findMethodByParams(sessionType, void.class, File.class);
        final Method sessionInitPairing = HostHandleBinder.publicMethod(sessionType, loaderScan.initPairingMethod);
        final Method sessionGetPairManager = findPairManagerGetter(sessionType, drawableGuidType);
        final Class<?> pairManagerType = sessionGetPairManager.getReturnType();
        final Method pairGetMap = findOptionalNoArgMethodReturning(pairManagerType, Map.class);
        final Field pairMapField = pairGetMap == null ? findPairMapField(pairManagerType, drawableGuidType) : null;
        final Method pairGetTargets = findNoArgListMethodWithElement(pairManagerType, drawableGuidType);
        final Method pairClear = findPairClearMethod(pairManagerType);
        final Method pairAdd = findMethodByParams(pairManagerType, boolean.class, drawableGuidType, drawableGuidType);

        final Class<?> applyEngineType = loadInternal(loader, dialogScan.applyEngineInternal);
        final Field applyEngineSingletonField = HostHandleBinder.publicField(applyEngineType, INSTANCE_FIELD);
        final Class<?> function0Type = load(loader, KOTLIN_FUNCTION0);
        final Class<?> unitType = load(loader, KOTLIN_UNIT);
        final Method applyEngineMethod = findApplyEngineMethod(applyEngineType, sessionType, function0Type);

        final Field mergeConfigCompanionField = HostHandleBinder.publicField(mergeConfigType, INSTANCE_FIELD);
        final Method mergeConfigDefault =
                findNoArgMethodReturning(mergeConfigCompanionField.getType(), mergeConfigType);

        final ResolvedDirectories directories = resolveDirectories(loader, cubismVersion);

        return new ResolvedTemplateApi(
                directories,
                modelSourceType,
                drawableGuidType,
                groupUndoType,
                idMergeType,
                mergeConfigType,
                mergeConfigCompanionField,
                mergeConfigDefault,
                templateModelType,
                templateModelCompanionField,
                templateModelFactory,
                templateModelSourceGetter,
                mergeWrapperType,
                mergeWrapperCompanionField,
                mergeWrapperFactory,
                mergeWrapperApply,
                sessionType,
                sessionCtor,
                sessionSetTemplate,
                sessionSetFile,
                sessionInitPairing,
                sessionGetPairManager,
                pairGetMap,
                pairMapField,
                pairGetTargets,
                pairClear,
                pairAdd,
                applyEngineSingletonField,
                applyEngineMethod,
                function0Type,
                unitType,
                dialogControllerType,
                cubismVersion);
    }

    private static ChooserLoaderScan scanChooserLoader(
            final ClassLoader loader, final String className, final String sessionInternal)
            throws ReflectiveOperationException {
        final byte[] bytes = readClassBytes(loader, className.replace('.', '/'));
        final ChooserLoaderScan result = new ChooserLoaderScan();
        AdapterBytecode.newClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    private boolean sawFileArrayCall;

                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean isInterface) {
                                        if (owner.startsWith(TEMPLATE_PKG_INTERNAL)
                                                && owner.endsWith(HOST_INNER_TEMPLATE_COMPANION_SUFFIX)
                                                && mDesc.startsWith("(Ljava/io/File;)L" + TEMPLATE_PKG_INTERNAL)) {
                                            result.templateModelInternal = stripCompanionSuffix(owner);
                                        }
                                        if (owner.startsWith(TEMPLATE_PKG_INTERNAL)
                                                && owner.endsWith(HOST_INNER_TEMPLATE_COMPANION_SUFFIX)
                                                && "()Ljava/io/File;".equals(mDesc)) {
                                            result.dialogControllerCompanionInternal = owner;
                                        }
                                        if (sessionInternal.equals(owner) && FILE_ARRAY_VOID.equals(mDesc)) {
                                            sawFileArrayCall = true;
                                        } else if (sawFileArrayCall
                                                && sessionInternal.equals(owner)
                                                && VOID_NO_ARG.equals(mDesc)
                                                && result.initPairingMethod == null) {
                                            result.initPairingMethod = mName;
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return result;
    }

    private static DialogScan scanDialogController(
            final ClassLoader loader,
            final String dialogInternal,
            final String companionInternal,
            final String sessionInternal)
            throws ReflectiveOperationException {
        final DialogScan result = new DialogScan();
        final byte[] companionBytes = readClassBytes(loader, companionInternal);
        AdapterBytecode.newClassReader(companionBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean isInterface) {
                                        if (owner.startsWith(TEMPLATE_PKG_INTERNAL)
                                                && mDesc.contains("Lcom/live2d/undo/GroupUndo;")
                                                && mDesc.endsWith("Lcom/live2d/cubism/doc/model/CModelSource;")) {
                                            result.mergeWrapperInternal = owner;
                                        }
                                    }
                                };
                            }
                        },
                        0);

        final byte[] dialogBytes = readClassBytes(loader, dialogInternal);
        AdapterBytecode.newClassReader(dialogBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean isInterface) {
                                        if (owner.startsWith(TEMPLATE_PKG_INTERNAL)
                                                && !owner.equals(dialogInternal)
                                                && !owner.equals(sessionInternal)
                                                && (mDesc.equals("(L" + sessionInternal
                                                                + ";Lkotlin/jvm/functions/Function0;)V")
                                                        || mDesc.equals("(L" + sessionInternal + ";)V"))) {
                                            if (result.applyEngineInternal == null && isApplyEngine(loader, owner)) {
                                                result.applyEngineInternal = owner;
                                            }
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return result;
    }

    private static boolean isApplyEngine(final ClassLoader loader, final String ownerInternal) {
        try {
            final byte[] bytes = readClassBytes(loader, ownerInternal);
            final boolean[] found = new boolean[1];
            AdapterBytecode.newClassReader(bytes)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public MethodVisitor visitMethod(
                                        final int access,
                                        final String name,
                                        final String descriptor,
                                        final String signature,
                                        final String[] exceptions) {
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitLdcInsn(final Object value) {
                                            if (value instanceof String text && text.contains("apply template auto")) {
                                                found[0] = true;
                                            }
                                        }
                                    };
                                }
                            },
                            0);
            return found[0];
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }

    private static byte[] readClassBytes(final ClassLoader loader, final String internalName)
            throws ReflectiveOperationException {
        try (InputStream stream = loader.getResourceAsStream(internalName + RESOURCE_SUFFIX)) {
            if (stream == null) {
                throw new ClassNotFoundException(internalName.replace('/', '.'));
            }
            return stream.readAllBytes();
        } catch (IOException failure) {
            throw new ReflectiveOperationException(RESOLVE_FAILED, failure);
        }
    }

    private static Constructor<?> findSingleArgConstructor(final Class<?> type) throws NoSuchMethodException {
        for (Constructor<?> ctor : type.getConstructors()) {
            if (ctor.getParameterCount() == 1) {
                return ctor;
            }
        }
        throw new NoSuchMethodException(type.getName() + ".<init>(1)");
    }

    private static Method findNoArgMethodReturning(final Class<?> owner, final Class<?> returnType)
            throws NoSuchMethodException {
        for (Method method : owner.getMethods()) {
            if (method.getParameterCount() == 0
                    && !Modifier.isStatic(method.getModifiers())
                    && method.getReturnType() == returnType) {
                return method;
            }
        }
        throw new NoSuchMethodException(owner.getName() + " () -> " + returnType.getName());
    }

    private static Method findMethodByParams(
            final Class<?> owner, final Class<?> returnType, final Class<?>... paramTypes)
            throws NoSuchMethodException {
        for (Method method : owner.getMethods()) {
            if (Modifier.isStatic(method.getModifiers())) {
                continue;
            }
            if (method.getReturnType() != returnType) {
                continue;
            }
            final Class<?>[] actual = method.getParameterTypes();
            if (actual.length != paramTypes.length) {
                continue;
            }
            boolean match = true;
            for (int i = 0; i < paramTypes.length; i++) {
                if (!actual[i].equals(paramTypes[i])) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return method;
            }
        }
        throw new NoSuchMethodException(owner.getName() + " returning " + returnType.getName());
    }

    private static Method findOptionalNoArgMethodReturning(final Class<?> owner, final Class<?> returnType) {
        for (Method method : owner.getMethods()) {
            if (method.getParameterCount() == 0
                    && !Modifier.isStatic(method.getModifiers())
                    && method.getReturnType() == returnType) {
                return method;
            }
        }
        return null;
    }

    private static Method findNoArgListMethodWithElement(final Class<?> owner, final Class<?> elementType)
            throws NoSuchMethodException {
        for (Method method : owner.getMethods()) {
            if (method.getParameterCount() == 0
                    && !Modifier.isStatic(method.getModifiers())
                    && method.getReturnType() == List.class
                    && method.getGenericReturnType().getTypeName().contains(elementType.getName())) {
                return method;
            }
        }
        return findNoArgMethodReturning(owner, List.class);
    }

    private static Field findPairMapField(final Class<?> pairManagerType, final Class<?> drawableGuidType)
            throws NoSuchFieldException {
        final String guidName = drawableGuidType.getName();
        for (Field field : pairManagerType.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())
                    && Map.class.isAssignableFrom(field.getType())
                    && field.getGenericType().getTypeName().contains(guidName + ", " + guidName)) {
                return HostHandleBinder.open(field);
            }
        }
        throw new NoSuchFieldException("Pair map field on " + pairManagerType.getName());
    }

    private static Method findPairManagerGetter(final Class<?> sessionType, final Class<?> drawableGuidType)
            throws NoSuchMethodException {
        for (Method method : sessionType.getMethods()) {
            if (method.getParameterCount() != 0 || Modifier.isStatic(method.getModifiers())) {
                continue;
            }
            final Class<?> candidate = method.getReturnType();
            if (!candidate.getName().startsWith(TEMPLATE_PKG)) {
                continue;
            }
            boolean hasAddPair = false;
            boolean hasList = false;
            boolean hasClear = false;
            for (Method candidateMethod : candidate.getMethods()) {
                if (Modifier.isStatic(candidateMethod.getModifiers())) {
                    continue;
                }
                final Class<?>[] params = candidateMethod.getParameterTypes();
                if (params.length == 2
                        && params[0] == drawableGuidType
                        && params[1] == drawableGuidType
                        && candidateMethod.getReturnType() == boolean.class) {
                    hasAddPair = true;
                } else if (params.length == 0 && candidateMethod.getReturnType() == List.class) {
                    hasList = true;
                } else if (params.length == 0 && candidateMethod.getReturnType() == void.class) {
                    hasClear = true;
                }
            }
            if (hasAddPair && hasList && hasClear) {
                return method;
            }
        }
        throw new NoSuchMethodException("Pair manager getter on " + sessionType.getName());
    }

    private static Method findPairClearMethod(final Class<?> pairManagerType) throws NoSuchMethodException {
        for (Method method : pairManagerType.getDeclaredMethods()) {
            if (Modifier.isPublic(method.getModifiers())
                    && !Modifier.isStatic(method.getModifiers())
                    && method.getParameterCount() == 0
                    && method.getReturnType() == void.class) {
                return method;
            }
        }
        throw new NoSuchMethodException("Clear method on " + pairManagerType.getName());
    }

    private static Method findApplyEngineMethod(
            final Class<?> applyEngineType, final Class<?> sessionType, final Class<?> function0Type)
            throws NoSuchMethodException {
        for (Method method : applyEngineType.getMethods()) {
            if (Modifier.isStatic(method.getModifiers()) || method.getReturnType() != void.class) {
                continue;
            }
            final Class<?>[] params = method.getParameterTypes();
            if (params.length == 2 && params[0] == sessionType && params[1] == function0Type) {
                return method;
            }
        }
        for (Method method : applyEngineType.getMethods()) {
            if (Modifier.isStatic(method.getModifiers()) || method.getReturnType() != void.class) {
                continue;
            }
            final Class<?>[] params = method.getParameterTypes();
            if (params.length == 1 && params[0] == sessionType) {
                return method;
            }
        }
        throw new NoSuchMethodException("Apply method on " + applyEngineType.getName());
    }

    private static Class<?> load(final ClassLoader loader, final String name) throws ClassNotFoundException {
        return HostClassCache.load(loader, name, false);
    }

    private static Class<?> loadInternal(final ClassLoader loader, final String internalName)
            throws ClassNotFoundException {
        return load(loader, internalName.replace('/', '.'));
    }

    private static String internalName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static String stripCompanionSuffix(final String internalName) {
        return internalName.endsWith(HOST_COMPANION_SUFFIX_MATCH)
                ? internalName.substring(0, internalName.length() - 2)
                : internalName;
    }

    /** Constructs a merge config matching the default instance with an overridden {@code TemplateIdMergeType}. */
    static Object buildMergeConfig(final ResolvedTemplateApi api, final String mergeModeName)
            throws ReflectiveOperationException {
        return buildMergeConfig(api, mergeModeName, ModelTemplateService.MergeOptions.defaults());
    }

    /**
     * Constructs a native {@code TemplateMergeSetting} matching the default instance with
     * {@code TemplateIdMergeType} and every explicitly specified {@link ModelTemplateService.MergeOptions}
     * field applied. Fails closed with {@link UnsupportedOperationException} if the host's native
     * constructor shape, enum constants, or label-color types do not match verified signatures.
     *
     * @param api resolved native template API handles
     * @param mergeModeName name of the {@code TemplateIdMergeType} enum constant
     * @param mergeOptions optional merge configuration overrides
     * @return newly instantiated native {@code TemplateMergeSetting}
     * @throws ReflectiveOperationException if native merge config construction fails
     */
    public static Object buildMergeConfig(
            final ResolvedTemplateApi api,
            final String mergeModeName,
            final ModelTemplateService.MergeOptions mergeOptions)
            throws ReflectiveOperationException {
        final ModelTemplateService.MergeOptions options =
                mergeOptions == null ? ModelTemplateService.MergeOptions.defaults() : mergeOptions;
        final ClassLoader loader = api.mergeConfigType().getClassLoader();
        final MergeConfigHandles handles = resolveMergeConfigHandles(loader, api);
        final Object defaultConfig = HostHandleBinder.invokeMethod(
                api.mergeConfigDefault(), api.mergeConfigCompanionField().get(null));
        final Object requestedMode = resolveEnumConstant(api.idMergeType(), mergeModeName);
        final Class<?>[] paramTypes = handles.paramTypes();
        final Object[] args = readDefaultMergeConfigArgs(handles, defaultConfig);
        args[0] = requestedMode;

        final Class<?> nameMergeType = paramTypes[1];
        if (options.physicsNameMergeMode() != null) {
            args[1] = resolveEnumConstant(
                    nameMergeType, options.physicsNameMergeMode().name());
        }
        if (options.motionSyncNameMergeMode() != null) {
            if (paramTypes.length < 7) {
                throw new UnsupportedOperationException(
                        "Native TemplateMergeSetting on this Cubism version does not support motionSyncNameMergeMode");
            }
            args[2] = resolveEnumConstant(
                    nameMergeType, options.motionSyncNameMergeMode().name());
        }

        final int labelStart = paramTypes.length - 4;
        if (options.parameterGroupLabelColor() != null) {
            args[labelStart] = buildLabelColorMergeSetting(handles, options.parameterGroupLabelColor());
        }
        if (options.partLabelColor() != null) {
            args[labelStart + 1] = buildLabelColorMergeSetting(handles, options.partLabelColor());
        }
        if (options.deformerLabelColor() != null) {
            args[labelStart + 2] = buildLabelColorMergeSetting(handles, options.deformerLabelColor());
        }
        if (options.artMeshLabelColor() != null) {
            args[labelStart + 3] = buildLabelColorMergeSetting(handles, options.artMeshLabelColor());
        }
        return HostHandleBinder.newInstance(handles.mergeConfigCtor(), args);
    }

    private static MergeConfigHandles resolveMergeConfigHandles(
            final ClassLoader loader, final ResolvedTemplateApi api) {
        return MERGE_CONFIG_CACHE.getOrCompute(loader, key -> resolveMergeConfigHandlesUncached(key, api));
    }

    private static MergeConfigHandles resolveMergeConfigHandlesUncached(
            final ClassLoader loader, final ResolvedTemplateApi api) {
        final Class<?> labelSettingType;
        try {
            labelSettingType = load(loader, resolveHostClassName(api.cubismVersion(), "mergeConfigLabelSetting"));
        } catch (ClassNotFoundException failure) {
            throw new UnsupportedOperationException(
                    "Native template label-color merge setting class is unavailable", failure);
        }
        final Constructor<?> matchedCtor = findVerifiedMergeConfigConstructor(api, labelSettingType);
        final Class<?>[] paramTypes = matchedCtor.getParameterTypes();
        final Field[] orderedFields = resolveDefaultMergeConfigFields(api, paramTypes);
        return new MergeConfigHandles(
                loader, api.cubismVersion(), labelSettingType, matchedCtor, paramTypes, orderedFields);
    }

    private static Constructor<?> findVerifiedMergeConfigConstructor(
            final ResolvedTemplateApi api, final Class<?> labelSettingType) {
        for (Constructor<?> ctor : api.mergeConfigType().getConstructors()) {
            final Class<?>[] paramTypes = ctor.getParameterTypes();
            if (paramTypes.length != 6 && paramTypes.length != 7) {
                continue;
            }
            if (paramTypes[0] != api.idMergeType()) {
                continue;
            }
            final Class<?> nameMergeType = paramTypes[1];
            if (!nameMergeType.isEnum() || !hasEnumConstants(nameMergeType, "SKIP", "RENAME")) {
                continue;
            }
            if (paramTypes.length == 7 && paramTypes[2] != nameMergeType) {
                continue;
            }
            final int labelStart = paramTypes.length - 4;
            if (paramTypes[labelStart] == labelSettingType
                    && paramTypes[labelStart + 1] == labelSettingType
                    && paramTypes[labelStart + 2] == labelSettingType
                    && paramTypes[labelStart + 3] == labelSettingType) {
                return ctor;
            }
        }
        throw new UnsupportedOperationException("Unsupported native TemplateMergeSetting constructor signature on "
                + api.mergeConfigType().getName());
    }

    private static Field[] resolveDefaultMergeConfigFields(final ResolvedTemplateApi api, final Class<?>[] paramTypes) {
        final Field[] ordered = new Field[paramTypes.length];
        final Field[] fields = api.mergeConfigType().getDeclaredFields();
        int cursor = 1;
        for (Field field : fields) {
            if (Modifier.isStatic(field.getModifiers()) || field.getType() == api.idMergeType()) {
                continue;
            }
            if (cursor < ordered.length && paramTypes[cursor].isAssignableFrom(field.getType())) {
                ordered[cursor++] = HostHandleBinder.open(field);
            }
        }
        if (cursor != ordered.length) {
            throw new UnsupportedOperationException(
                    "Native TemplateMergeSetting field layout does not match verified constructor on "
                            + api.mergeConfigType().getName());
        }
        return ordered;
    }

    private static Object[] readDefaultMergeConfigArgs(final MergeConfigHandles handles, final Object defaultConfig)
            throws IllegalAccessException {
        final Field[] orderedFields = handles.orderedFields();
        final Object[] args = new Object[orderedFields.length];
        for (int i = 1; i < orderedFields.length; i++) {
            args[i] = orderedFields[i].get(defaultConfig);
        }
        return args;
    }

    private static Object buildLabelColorMergeSetting(
            final MergeConfigHandles handles, final ModelTemplateService.LabelColorMergeSetting setting) {
        try {
            final LabelColorHandles labelHandles = handles.labelColorHandles();
            final Object nativeMode = resolveEnumConstant(
                    labelHandles.labelMergeType(), setting.mode().name());
            final Object nativeColor = buildNativeLabelColor(labelHandles, setting.specifiedColor());
            return HostHandleBinder.newInstance(labelHandles.settingCtor(), nativeMode, nativeColor);
        } catch (ReflectiveOperationException failure) {
            throw new UnsupportedOperationException(
                    "Native template label-color merge setting construction failed", failure);
        }
    }

    private static Object buildNativeLabelColor(final LabelColorHandles labelHandles, final NativeLabelColor color)
            throws ReflectiveOperationException {
        if (color instanceof NativeLabelColor.Custom custom) {
            final UiColor rgba = custom.color();
            final Object cColor = HostHandleBinder.newInstance(
                    labelHandles.cColorCtor(), rgba.red(), rgba.green(), rgba.blue(), rgba.alpha());
            return HostHandleBinder.newInstance(labelHandles.labelColorFromCColorCtor(), cColor);
        }
        final Object instance = HostHandleBinder.newInstance(labelHandles.labelColorDefaultCtor());
        if (color instanceof NativeLabelColor.Default) {
            labelHandles
                    .labelTypeField()
                    .set(instance, resolveEnumConstant(labelHandles.labelColorEnum(), "UNDEFINED"));
            return instance;
        }
        if (color instanceof NativeLabelColor.Preset preset) {
            labelHandles
                    .labelTypeField()
                    .set(
                            instance,
                            resolveEnumConstant(
                                    labelHandles.labelColorEnum(),
                                    preset.color().name()));
            return instance;
        }
        throw new UnsupportedOperationException("Unsupported NativeLabelColor variant: " + color);
    }

    // enumType.isEnum() is verified before reflective Enum.valueOf lookup.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object resolveEnumConstant(final Class<?> enumType, final String constantName) {
        if (!enumType.isEnum()) {
            throw new UnsupportedOperationException("Expected enum type but found " + enumType.getName());
        }
        try {
            return Enum.valueOf((Class<? extends Enum>) enumType, constantName);
        } catch (IllegalArgumentException failure) {
            throw new UnsupportedOperationException(
                    "Native enum " + enumType.getName() + " does not define constant " + constantName, failure);
        }
    }

    private static boolean hasEnumConstants(final Class<?> enumType, final String... requiredNames) {
        for (String name : requiredNames) {
            try {
                resolveEnumConstant(enumType, name);
            } catch (UnsupportedOperationException missing) {
                return false;
            }
        }
        return true;
    }

    private static final class ChooserLoaderScan {
        String templateModelInternal;
        String dialogControllerCompanionInternal;
        String initPairingMethod;
    }

    private static final class DialogScan {
        String mergeWrapperInternal;
        String applyEngineInternal;
    }

    private static final class MergeConfigHandles {
        private final ClassLoader loader;
        private final String cubismVersion;
        private final Class<?> labelSettingType;
        private final Constructor<?> mergeConfigCtor;
        private final Class<?>[] paramTypes;
        private final Field[] orderedFields;
        private volatile LabelColorHandles labelColorHandles;

        MergeConfigHandles(
                final ClassLoader loader,
                final String cubismVersion,
                final Class<?> labelSettingType,
                final Constructor<?> mergeConfigCtor,
                final Class<?>[] paramTypes,
                final Field[] orderedFields) {
            this.loader = loader;
            this.cubismVersion = cubismVersion;
            this.labelSettingType = labelSettingType;
            this.mergeConfigCtor = mergeConfigCtor;
            this.paramTypes = paramTypes;
            this.orderedFields = orderedFields;
        }

        Constructor<?> mergeConfigCtor() {
            return mergeConfigCtor;
        }

        Class<?>[] paramTypes() {
            return paramTypes;
        }

        Field[] orderedFields() {
            return orderedFields;
        }

        LabelColorHandles labelColorHandles() throws ReflectiveOperationException {
            LabelColorHandles resolved = this.labelColorHandles;
            if (resolved != null) {
                return resolved;
            }
            final Class<?> labelMergeType =
                    load(loader, resolveHostClassName(cubismVersion, "mergeConfigLabelMergeType"));
            final Class<?> labelColorType = load(loader, LABEL_COLOR);
            final Constructor<?> settingCtor =
                    HostHandleBinder.publicConstructor(labelSettingType, labelMergeType, labelColorType);
            final Class<?> labelColorEnum = load(loader, LABEL_COLOR_TYPE);
            final Class<?> cColorClass = load(loader, C_COLOR);
            final Constructor<?> cColorCtor =
                    HostHandleBinder.publicConstructor(cColorClass, float.class, float.class, float.class, float.class);
            final Constructor<?> labelColorFromCColorCtor =
                    HostHandleBinder.publicConstructor(labelColorType, cColorClass);
            final Constructor<?> labelColorDefaultCtor = HostHandleBinder.publicConstructor(labelColorType);
            final Field labelTypeField =
                    HostHandleBinder.declaredField(labelColorType, hostSymbol("labelColor.labelType"));
            if (labelTypeField.getType() != labelColorEnum) {
                throw new UnsupportedOperationException("Unexpected CLabelColor.labelType field type: "
                        + labelTypeField.getType().getName());
            }
            HostHandleBinder.open(labelTypeField);
            resolved = new LabelColorHandles(
                    labelMergeType,
                    settingCtor,
                    labelColorEnum,
                    cColorCtor,
                    labelColorFromCColorCtor,
                    labelColorDefaultCtor,
                    labelTypeField);
            this.labelColorHandles = resolved;
            return resolved;
        }
    }

    private record LabelColorHandles(
            Class<?> labelMergeType,
            Constructor<?> settingCtor,
            Class<?> labelColorEnum,
            Constructor<?> cColorCtor,
            Constructor<?> labelColorFromCColorCtor,
            Constructor<?> labelColorDefaultCtor,
            Field labelTypeField) {}

    /**
     * Resolved reflection handles for native Cubism template directories.
     *
     * @param singletonField static singleton field for the directory helper
     * @param localDirMethod method returning the local template directory
     * @param officialDirMethod method returning the official template directory
     */
    public record ResolvedDirectories(Field singletonField, Method localDirMethod, Method officialDirMethod) {
        Object singleton() throws IllegalAccessException {
            return singletonField.get(null);
        }
    }

    /**
     * Resolved reflection handles for the native Cubism Model Template workflow.
     *
     * @param directories resolved template directory handles
     * @param modelSourceType native {@code CModelSource} class
     * @param drawableGuidType native {@code CDrawableGuid} class
     * @param groupUndoType native {@code GroupUndo} class
     * @param idMergeType native {@code TemplateIdMergeType} enum class
     * @param mergeConfigType native {@code TemplateMergeSetting} class
     * @param mergeConfigCompanionField companion singleton field on {@code mergeConfigType}
     * @param mergeConfigDefault default factory method on the merge config companion
     * @param templateModelType native template model wrapper class
     * @param templateModelCompanionField companion singleton field on {@code templateModelType}
     * @param templateModelFactory factory method creating a template model instance
     * @param templateModelSourceGetter getter returning the underlying model source
     * @param mergeWrapperType native merge wrapper class
     * @param mergeWrapperCompanionField companion singleton field on {@code mergeWrapperType}
     * @param mergeWrapperFactory factory method creating a merge wrapper
     * @param mergeWrapperApply method applying a template merge
     * @param sessionType native template session class
     * @param sessionCtor constructor for the native template session
     * @param sessionSetTemplate setter for the template model on the session
     * @param sessionSetFile setter for the template file on the session
     * @param sessionInitPairing method initializing pairing state on the session
     * @param sessionGetPairManager getter for the pairing manager on the session
     * @param pairGetMap getter for the pairing map
     * @param pairMapField backing map field on the pairing manager
     * @param pairGetTargets getter for target items on a pairing entry
     * @param pairClear method clearing target items on a pairing entry
     * @param pairAdd method adding a target item to a pairing entry
     * @param applyEngineSingletonField singleton field for the apply engine
     * @param applyEngineMethod apply execution method on the apply engine
     * @param function0Type Kotlin {@code Function0} interface class
     * @param unitType Kotlin {@code Unit} class
     * @param dialogControllerType native dialog controller class
     * @param cubismVersion optional Cubism version string
     */
    public record ResolvedTemplateApi(
            ResolvedDirectories directories,
            Class<?> modelSourceType,
            Class<?> drawableGuidType,
            Class<?> groupUndoType,
            Class<?> idMergeType,
            Class<?> mergeConfigType,
            Field mergeConfigCompanionField,
            Method mergeConfigDefault,
            Class<?> templateModelType,
            Field templateModelCompanionField,
            Method templateModelFactory,
            Method templateModelSourceGetter,
            Class<?> mergeWrapperType,
            Field mergeWrapperCompanionField,
            Method mergeWrapperFactory,
            Method mergeWrapperApply,
            Class<?> sessionType,
            Constructor<?> sessionCtor,
            Method sessionSetTemplate,
            Method sessionSetFile,
            Method sessionInitPairing,
            Method sessionGetPairManager,
            Method pairGetMap,
            Field pairMapField,
            Method pairGetTargets,
            Method pairClear,
            Method pairAdd,
            Field applyEngineSingletonField,
            Method applyEngineMethod,
            Class<?> function0Type,
            Class<?> unitType,
            Class<?> dialogControllerType,
            String cubismVersion) {
        /**
         * Creates a resolved template API descriptor with no explicit Cubism version tag.
         *
         * @param directories resolved template directory handles
         * @param modelSourceType native {@code CModelSource} class
         * @param drawableGuidType native {@code CDrawableGuid} class
         * @param groupUndoType native {@code GroupUndo} class
         * @param idMergeType native {@code TemplateIdMergeType} enum class
         * @param mergeConfigType native {@code TemplateMergeSetting} class
         * @param mergeConfigCompanionField companion singleton field on {@code mergeConfigType}
         * @param mergeConfigDefault default factory method on the merge config companion
         * @param templateModelType native template model wrapper class
         * @param templateModelCompanionField companion singleton field on {@code templateModelType}
         * @param templateModelFactory factory method creating a template model instance
         * @param templateModelSourceGetter getter returning the underlying model source
         * @param mergeWrapperType native merge wrapper class
         * @param mergeWrapperCompanionField companion singleton field on {@code mergeWrapperType}
         * @param mergeWrapperFactory factory method creating a merge wrapper
         * @param mergeWrapperApply method applying a template merge
         * @param sessionType native template session class
         * @param sessionCtor constructor for the native template session
         * @param sessionSetTemplate setter for the template model on the session
         * @param sessionSetFile setter for the template file on the session
         * @param sessionInitPairing method initializing pairing state on the session
         * @param sessionGetPairManager getter for the pairing manager on the session
         * @param pairGetMap getter for the pairing map
         * @param pairMapField backing map field on the pairing manager
         * @param pairGetTargets getter for target items on a pairing entry
         * @param pairClear method clearing target items on a pairing entry
         * @param pairAdd method adding a target item to a pairing entry
         * @param applyEngineSingletonField singleton field for the apply engine
         * @param applyEngineMethod apply execution method on the apply engine
         * @param function0Type Kotlin {@code Function0} interface class
         * @param unitType Kotlin {@code Unit} class
         * @param dialogControllerType native dialog controller class
         */
        public ResolvedTemplateApi(
                final ResolvedDirectories directories,
                final Class<?> modelSourceType,
                final Class<?> drawableGuidType,
                final Class<?> groupUndoType,
                final Class<?> idMergeType,
                final Class<?> mergeConfigType,
                final Field mergeConfigCompanionField,
                final Method mergeConfigDefault,
                final Class<?> templateModelType,
                final Field templateModelCompanionField,
                final Method templateModelFactory,
                final Method templateModelSourceGetter,
                final Class<?> mergeWrapperType,
                final Field mergeWrapperCompanionField,
                final Method mergeWrapperFactory,
                final Method mergeWrapperApply,
                final Class<?> sessionType,
                final Constructor<?> sessionCtor,
                final Method sessionSetTemplate,
                final Method sessionSetFile,
                final Method sessionInitPairing,
                final Method sessionGetPairManager,
                final Method pairGetMap,
                final Field pairMapField,
                final Method pairGetTargets,
                final Method pairClear,
                final Method pairAdd,
                final Field applyEngineSingletonField,
                final Method applyEngineMethod,
                final Class<?> function0Type,
                final Class<?> unitType,
                final Class<?> dialogControllerType) {
            this(
                    directories,
                    modelSourceType,
                    drawableGuidType,
                    groupUndoType,
                    idMergeType,
                    mergeConfigType,
                    mergeConfigCompanionField,
                    mergeConfigDefault,
                    templateModelType,
                    templateModelCompanionField,
                    templateModelFactory,
                    templateModelSourceGetter,
                    mergeWrapperType,
                    mergeWrapperCompanionField,
                    mergeWrapperFactory,
                    mergeWrapperApply,
                    sessionType,
                    sessionCtor,
                    sessionSetTemplate,
                    sessionSetFile,
                    sessionInitPairing,
                    sessionGetPairManager,
                    pairGetMap,
                    pairMapField,
                    pairGetTargets,
                    pairClear,
                    pairAdd,
                    applyEngineSingletonField,
                    applyEngineMethod,
                    function0Type,
                    unitType,
                    dialogControllerType,
                    null);
        }

        Object templateModelCompanion() throws IllegalAccessException {
            return templateModelCompanionField.get(null);
        }

        Object mergeWrapperCompanion() throws IllegalAccessException {
            return mergeWrapperCompanionField.get(null);
        }

        Object applyEngineSingleton() throws IllegalAccessException {
            return applyEngineSingletonField.get(null);
        }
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
