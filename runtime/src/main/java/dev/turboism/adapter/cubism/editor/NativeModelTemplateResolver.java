package dev.turboism.adapter.cubism.editor;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Structurally resolves Cubism's obfuscated Model Template classes and methods from
 * non-obfuscated anchor types across Cubism 5.x releases.
 */
final class NativeModelTemplateResolver {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_COMPANION_SUFFIX_MATCH = hostSymbol("companionSuffixMatch");

    private static final String HOST_INNER_TEMPLATE_COMPANION_SUFFIX = hostSymbol("innerTemplateCompanionSuffix");
    private static final String HOST_LOCAL_DIRECTORY_METHOD = hostSymbol("localDirectoryMethod");
    private static final String HOST_OFFICIAL_DIRECTORY_METHOD = hostSymbol("officialDirectoryMethod");
    private static final String TEMPLATE_PKG_INTERNAL = "com/live2d/cubism/doc/modeling/ui/template/";
    private static final String TEMPLATE_PKG = "com.live2d.cubism.doc.modeling.ui.template.";
    private static final String CHOOSER_LOADER = hostSymbol("chooserLoader");
    private static final String CHOOSER_VIEW = hostSymbol("chooserView");
    private static final String ID_MERGE_TYPE = "com.live2d.cubism.doc.modeling.ui.template.merge.TemplateIdMergeType";
    private static final String MERGE_CONFIG = hostSymbol("mergeConfig");
    private static final String MODEL_SOURCE = "com.live2d.cubism.doc.model.CModelSource";
    private static final String COMPLETE_PACK = "com.live2d.cubism.pack.CECompletePack";
    private static final String MODELING_DOC = "com.live2d.cubism.doc.modeling.CModelingDocument";
    private static final String DRAWABLE_GUID = "com.live2d.type.CDrawableGuid";
    private static final String GROUP_UNDO = "com.live2d.undo.GroupUndo";
    private static final String KOTLIN_FUNCTION0 = "kotlin.jvm.functions.Function0";
    private static final String KOTLIN_UNIT = "kotlin.Unit";
    private static final String RESOURCE_SUFFIX = ".class";
    private static final String VOID_NO_ARG = "()V";
    private static final String FILE_ARRAY_VOID = "([Ljava/io/File;)V";
    private static final String APPLY_MARKER = "apply template exe";
    private static final String INSTANCE_FIELD = hostSymbol("instanceField");
    private static final String COMPANION_FIELD = hostSymbol("nativeModelTemplateResolver.companionField");
    private static final String LOCAL_DIR_MARKER = "template_local";
    private static final String RESOLVE_FAILED = "Native Model Template classes are unavailable on this host";

    private static final Map<ClassLoader, ResolvedTemplateApi> CACHE = new WeakHashMap<>();

    private NativeModelTemplateResolver() {}

    /** Resolves and caches the native template API graph for the given host class loader. */
    static ResolvedTemplateApi resolve(final ClassLoader loader) throws ReflectiveOperationException {
        synchronized (CACHE) {
            final ResolvedTemplateApi cached = CACHE.get(loader);
            if (cached != null) {
                return cached;
            }
        }
        final ResolvedTemplateApi resolved = resolveUncached(loader);
        synchronized (CACHE) {
            CACHE.put(loader, resolved);
        }
        return resolved;
    }

    /** Resolves the native template directory helper independently of modeling session state. */
    static ResolvedDirectories resolveDirectories(final ClassLoader loader) throws ReflectiveOperationException {
        final Class<?> chooserViewClass = load(loader, CHOOSER_VIEW);
        final Field companionField = chooserViewClass.getField(INSTANCE_FIELD);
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

    private static ResolvedTemplateApi resolveUncached(final ClassLoader loader) throws ReflectiveOperationException {
        final Class<?> modelSourceType = load(loader, MODEL_SOURCE);
        final Class<?> completePackType = load(loader, COMPLETE_PACK);
        final Class<?> modelingDocType = load(loader, MODELING_DOC);
        final Class<?> drawableGuidType = load(loader, DRAWABLE_GUID);
        final Class<?> groupUndoType = load(loader, GROUP_UNDO);
        final Class<?> idMergeType = load(loader, ID_MERGE_TYPE);
        final Class<?> mergeConfigType = load(loader, MERGE_CONFIG);

        final Class<?> chooserLoaderType = load(loader, CHOOSER_LOADER);
        final Constructor<?> chooserCtor = findSingleArgConstructor(chooserLoaderType);
        final Class<?> sessionType = chooserCtor.getParameterTypes()[0];
        final String sessionInternal = internalName(sessionType);

        final ChooserLoaderScan loaderScan = scanChooserLoader(loader, CHOOSER_LOADER, sessionInternal);
        if (loaderScan.templateModelInternal == null
                || loaderScan.initPairingMethod == null
                || loaderScan.dialogControllerCompanionInternal == null) {
            throw new NoSuchMethodException(RESOLVE_FAILED);
        }

        final Class<?> templateModelType = loadInternal(loader, loaderScan.templateModelInternal);
        final Class<?> templateBaseType = templateModelType.getSuperclass();
        final Method templateModelSourceGetter = findNoArgMethodReturning(templateModelType, modelSourceType);
        final Field templateModelCompanionField = templateModelType.getField(COMPANION_FIELD);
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
        final Field mergeWrapperCompanionField = mergeWrapperType.getField(COMPANION_FIELD);
        final Method mergeWrapperFactory =
                findMethodByParams(mergeWrapperCompanionField.getType(), mergeWrapperType, modelSourceType, List.class);
        final Method mergeWrapperApply =
                findMethodByParams(mergeWrapperType, modelSourceType, groupUndoType, List.class, mergeConfigType);

        final Constructor<?> sessionCtor =
                sessionType.getConstructor(templateBaseType, completePackType, modelingDocType);
        final Method sessionSetTemplate = findMethodByParams(sessionType, void.class, templateModelType);
        final Method sessionSetFile = findMethodByParams(sessionType, void.class, File.class);
        final Method sessionInitPairing = sessionType.getMethod(loaderScan.initPairingMethod);
        final Method sessionGetPairManager = findPairManagerGetter(sessionType, drawableGuidType);
        final Class<?> pairManagerType = sessionGetPairManager.getReturnType();
        final Method pairGetMap = findOptionalNoArgMethodReturning(pairManagerType, Map.class);
        final Field pairMapField = pairGetMap == null ? findPairMapField(pairManagerType, drawableGuidType) : null;
        final Method pairGetTargets = findNoArgListMethodWithElement(pairManagerType, drawableGuidType);
        final Method pairClear = findPairClearMethod(pairManagerType);
        final Method pairAdd = findMethodByParams(pairManagerType, boolean.class, drawableGuidType, drawableGuidType);

        final Class<?> applyEngineType = loadInternal(loader, dialogScan.applyEngineInternal);
        final Field applyEngineSingletonField = applyEngineType.getField(INSTANCE_FIELD);
        final Class<?> function0Type = load(loader, KOTLIN_FUNCTION0);
        final Class<?> unitType = load(loader, KOTLIN_UNIT);
        final Method applyEngineMethod = findApplyEngineMethod(applyEngineType, sessionType, function0Type);

        final Field mergeConfigCompanionField = mergeConfigType.getField(INSTANCE_FIELD);
        final Method mergeConfigDefault =
                findNoArgMethodReturning(mergeConfigCompanionField.getType(), mergeConfigType);

        final ResolvedDirectories directories = resolveDirectories(loader);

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
                dialogControllerType);
    }

    private static ChooserLoaderScan scanChooserLoader(
            final ClassLoader loader, final String className, final String sessionInternal)
            throws ReflectiveOperationException {
        final byte[] bytes = readClassBytes(loader, className.replace('.', '/'));
        final ChooserLoaderScan result = new ChooserLoaderScan();
        new ClassReader(bytes)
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
        new ClassReader(companionBytes)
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
        new ClassReader(dialogBytes)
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
            new ClassReader(bytes)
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
                field.setAccessible(true);
                return field;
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
        return Class.forName(name, false, loader);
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
        final Object defaultConfig =
                api.mergeConfigDefault().invoke(api.mergeConfigCompanionField().get(null));
        @SuppressWarnings({"unchecked", "rawtypes"})
        final Object requestedMode = Enum.valueOf((Class<? extends Enum>) api.idMergeType(), mergeModeName);
        for (Constructor<?> ctor : api.mergeConfigType().getConstructors()) {
            final Class<?>[] paramTypes = ctor.getParameterTypes();
            if (paramTypes.length == 0 || paramTypes[0] != api.idMergeType()) {
                continue;
            }
            final Object[] args = new Object[paramTypes.length];
            args[0] = requestedMode;
            final Field[] fields = api.mergeConfigType().getDeclaredFields();
            int cursor = 1;
            for (Field field : fields) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType() == api.idMergeType()) {
                    continue;
                }
                if (cursor < args.length && paramTypes[cursor].isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    args[cursor++] = field.get(defaultConfig);
                }
            }
            if (cursor == args.length) {
                return ctor.newInstance(args);
            }
        }
        return defaultConfig;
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

    record ResolvedDirectories(Field singletonField, Method localDirMethod, Method officialDirMethod) {
        Object singleton() throws IllegalAccessException {
            return singletonField.get(null);
        }
    }

    record ResolvedTemplateApi(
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
            Class<?> dialogControllerType) {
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
}
