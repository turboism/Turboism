package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.ProtectionDomain;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Routes one exact native automatic-layout entry through a loader-neutral Predicate receiver ingress. */
public final class TextureAtlasAutoLayoutTransformer implements TargetedClassFileTransformer {

    /** Reviewed bytecode contract covering the Texture Atlas ingress transformers. */
    public static final String CONTRACT_ID = "texture-atlas-ingress";

    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String SCALE_LOCK_VETO_KEY = "dev.turboism.texture-atlas.scale-lock.veto";

    /**
     * Slot holding the synchronous {@code TextureAtlasLifecycleEvent.BeforeVeto} consult the entry
     * runs before the host packs. A {@code true} decision returns from the entry without laying out.
     */
    static final String LIFECYCLE_VETO_KEY = "dev.turboism.texture-atlas.lifecycle.veto";

    private final String ownerInternalName;
    private final String methodName;
    private final String descriptor;
    private final ClassLoader expectedClassLoader;
    private final String callbackKey;
    private final String handledReturnKey;
    private final String nativeBodyEntryKey;
    private final String nativeCompletionKey;

    /**
     * Creates a new {@code TextureAtlasAutoLayoutTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param methodName the method name
     * @param descriptor the descriptor
     * @param expectedClassLoader the expected class loader
     * @param callbackKey the callback key
     */
    public TextureAtlasAutoLayoutTransformer(
            final String ownerInternalName,
            final String methodName,
            final String descriptor,
            final ClassLoader expectedClassLoader,
            final String callbackKey) {
        this(ownerInternalName, methodName, descriptor, expectedClassLoader, callbackKey, "", "", "");
    }

    /**
     * Creates a new {@code TextureAtlasAutoLayoutTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param methodName the method name
     * @param descriptor the descriptor
     * @param expectedClassLoader the expected class loader
     * @param callbackKey the callback key
     * @param nativeCompletionKey the native completion key
     */
    public TextureAtlasAutoLayoutTransformer(
            final String ownerInternalName,
            final String methodName,
            final String descriptor,
            final ClassLoader expectedClassLoader,
            final String callbackKey,
            final String nativeCompletionKey) {
        this(ownerInternalName, methodName, descriptor, expectedClassLoader, callbackKey, "", "", nativeCompletionKey);
    }

    /**
     * Creates a new {@code TextureAtlasAutoLayoutTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param methodName the method name
     * @param descriptor the descriptor
     * @param expectedClassLoader the expected class loader
     * @param callbackKey the callback key
     * @param handledReturnKey the handled return key
     * @param nativeBodyEntryKey the native body entry key
     * @param nativeCompletionKey the native completion key
     */
    public TextureAtlasAutoLayoutTransformer(
            final String ownerInternalName,
            final String methodName,
            final String descriptor,
            final ClassLoader expectedClassLoader,
            final String callbackKey,
            final String handledReturnKey,
            final String nativeBodyEntryKey,
            final String nativeCompletionKey) {
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        this.methodName = Requirements.text(methodName, "methodName");
        this.descriptor = Requirements.text(descriptor, "descriptor");
        this.expectedClassLoader = expectedClassLoader;
        this.callbackKey = Requirements.text(callbackKey, "callbackKey");
        this.handledReturnKey = Objects.requireNonNull(handledReturnKey, "handledReturnKey");
        this.nativeBodyEntryKey = Objects.requireNonNull(nativeBodyEntryKey, "nativeBodyEntryKey");
        this.nativeCompletionKey = Objects.requireNonNull(nativeCompletionKey, "nativeCompletionKey");
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.of(ownerInternalName);
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (!AdapterBytecode.matchesOptionalLoaderTarget(
                ownerInternalName, className, expectedClassLoader, loader, classfileBuffer)) {
            return null;
        }
        final boolean[] transformed = {false};
        final byte[] transformedBytes = AdapterBytecode.rewriteMethod(
                classfileBuffer,
                loader,
                methodName,
                descriptor,
                (delegate, classVersion) -> {
                    transformed[0] = true;
                    return new MethodVisitor(Opcodes.ASM9, delegate) {
                        @Override
                        public void visitCode() {
                            super.visitCode();
                            emitLifecycleVeto();
                            final Label callback = new Label();
                            final Label nativePath = new Label();
                            final Label callbackStart = new Label();
                            final Label callbackEnd = new Label();
                            final Label callbackFailure = new Label();
                            visitTryCatchBlock(callbackStart, callbackEnd, callbackFailure, "java/lang/Throwable");
                            visitLabel(callbackStart);
                            SlotBridgeEmitter.emitGetSlot(mv, classVersion, callbackKey);
                            visitInsn(Opcodes.DUP);
                            visitTypeInsn(Opcodes.INSTANCEOF, "java/util/function/Predicate");
                            visitJumpInsn(Opcodes.IFNE, callback);
                            visitInsn(Opcodes.POP);
                            visitJumpInsn(Opcodes.GOTO, callbackEnd);
                            visitLabel(callback);
                            visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/Predicate");
                            visitVarInsn(Opcodes.ALOAD, 0);
                            visitMethodInsn(
                                    Opcodes.INVOKEINTERFACE,
                                    "java/util/function/Predicate",
                                    "test",
                                    "(Ljava/lang/Object;)Z",
                                    true);
                            visitJumpInsn(Opcodes.IFEQ, callbackEnd);
                            if (!handledReturnKey.isEmpty()) {
                                emitObserver(handledReturnKey);
                            }
                            visitInsn(Opcodes.ICONST_1);
                            super.visitInsn(Opcodes.IRETURN);
                            visitLabel(callbackEnd);
                            visitJumpInsn(Opcodes.GOTO, nativePath);
                            visitLabel(callbackFailure);
                            visitInsn(Opcodes.POP);
                            visitLabel(nativePath);
                            emitScaleLockVeto();
                            // Any explicit non-native algorithm choice must never silently run native
                            // packing, including missing/failed ingress or rejected plans. The coordinator
                            // has restored any failed plugin session; report failure without claiming apply.
                            final Label nativeAllowed = new Label();
                            final Label nativeAllowedPop = new Label();
                            visitLdcInsn(TextureAtlasAutoLayoutDialogContributor.ALGORITHM_KEY);
                            visitMethodInsn(
                                    Opcodes.INVOKESTATIC,
                                    "java/lang/System",
                                    "getProperty",
                                    "(Ljava/lang/String;)Ljava/lang/String;",
                                    false);
                            visitInsn(Opcodes.DUP);
                            visitJumpInsn(Opcodes.IFNULL, nativeAllowedPop);
                            visitInsn(Opcodes.DUP);
                            visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "isEmpty", "()Z", false);
                            visitJumpInsn(Opcodes.IFNE, nativeAllowedPop);
                            visitLdcInsn(TextureAtlasAutoLayoutDialogContributor.ALGO_NATIVE);
                            visitMethodInsn(
                                    Opcodes.INVOKEVIRTUAL,
                                    "java/lang/String",
                                    "equals",
                                    "(Ljava/lang/Object;)Z",
                                    false);
                            visitJumpInsn(Opcodes.IFNE, nativeAllowed);
                            visitInsn(Opcodes.ICONST_0);
                            super.visitInsn(Opcodes.IRETURN);
                            visitLabel(nativeAllowedPop);
                            visitInsn(Opcodes.POP);
                            visitLabel(nativeAllowed);
                            if (!nativeBodyEntryKey.isEmpty()) {
                                emitObserver(nativeBodyEntryKey);
                            }
                        }

                        @Override
                        public void visitInsn(final int opcode) {
                            if (!nativeCompletionKey.isEmpty()
                                    && opcode >= Opcodes.IRETURN
                                    && opcode <= Opcodes.RETURN) {
                                emitObserver(nativeCompletionKey);
                            }
                            super.visitInsn(opcode);
                        }

                        @Override
                        public void visitMaxs(final int maxStack, final int maxLocals) {
                            super.visitMaxs(
                                    handledReturnKey.isEmpty()
                                                    && nativeBodyEntryKey.isEmpty()
                                                    && nativeCompletionKey.isEmpty()
                                            ? maxStack + 3
                                            : maxStack + 4,
                                    maxLocals);
                        }

                        private void emitObserver(final String propertyKey) {
                            SlotBridgeEmitter.emitGetSlot(mv, classVersion, propertyKey);
                            final Label completionEnd = new Label();
                            visitInsn(Opcodes.DUP);
                            visitTypeInsn(Opcodes.INSTANCEOF, "java/util/function/Consumer");
                            visitJumpInsn(Opcodes.IFEQ, completionEnd);
                            visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/Consumer");
                            visitVarInsn(Opcodes.ALOAD, 0);
                            visitMethodInsn(
                                    Opcodes.INVOKEINTERFACE,
                                    "java/util/function/Consumer",
                                    "accept",
                                    "(Ljava/lang/Object;)V",
                                    true);
                            final Label completionDone = new Label();
                            visitJumpInsn(Opcodes.GOTO, completionDone);
                            visitLabel(completionEnd);
                            visitInsn(Opcodes.POP);
                            visitLabel(completionDone);
                        }

                        /**
                         * Consults the lifecycle veto before anything else runs.
                         *
                         * <p>A vetoed layout returns from the entry with the host's own "not applied"
                         * answer, so neither the plugin algorithm nor the host's own packing runs. The
                         * consult is exception-isolated: an absent slot or a failing subscriber lets the
                         * host proceed.
                         */
                        private void emitLifecycleVeto() {
                            final Label absent = new Label();
                            final Label allowed = new Label();
                            final Label start = new Label();
                            final Label end = new Label();
                            final Label failure = new Label();
                            final Label done = new Label();
                            visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
                            visitLabel(start);
                            SlotBridgeEmitter.emitTypedConsult(
                                    mv, classVersion, LIFECYCLE_VETO_KEY, "java/util/function/Predicate", absent);
                            visitVarInsn(Opcodes.ALOAD, 0);
                            visitMethodInsn(
                                    Opcodes.INVOKEINTERFACE,
                                    "java/util/function/Predicate",
                                    "test",
                                    "(Ljava/lang/Object;)Z",
                                    true);
                            visitJumpInsn(Opcodes.IFEQ, allowed);
                            visitInsn(Opcodes.ICONST_0);
                            super.visitInsn(Opcodes.IRETURN);
                            visitLabel(allowed);
                            visitLabel(end);
                            visitJumpInsn(Opcodes.GOTO, done);
                            visitLabel(failure);
                            visitInsn(Opcodes.POP);
                            visitJumpInsn(Opcodes.GOTO, done);
                            visitLabel(absent);
                            visitInsn(Opcodes.POP);
                            visitLabel(done);
                        }

                        private void emitScaleLockVeto() {
                            SlotBridgeEmitter.emitGetSlot(mv, classVersion, SCALE_LOCK_VETO_KEY);
                            final Label absent = new Label();
                            final Label allowed = new Label();
                            visitInsn(Opcodes.DUP);
                            visitTypeInsn(Opcodes.INSTANCEOF, "java/util/function/Predicate");
                            visitJumpInsn(Opcodes.IFEQ, absent);
                            visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/Predicate");
                            visitVarInsn(Opcodes.ALOAD, 0);
                            visitMethodInsn(
                                    Opcodes.INVOKEINTERFACE,
                                    "java/util/function/Predicate",
                                    "test",
                                    "(Ljava/lang/Object;)Z",
                                    true);
                            visitJumpInsn(Opcodes.IFEQ, allowed);
                            visitInsn(Opcodes.ICONST_0);
                            super.visitInsn(Opcodes.IRETURN);
                            visitLabel(absent);
                            visitInsn(Opcodes.POP);
                            visitLabel(allowed);
                        }
                    };
                },
                () -> transformed[0]);
        if (transformedBytes != null && !handledReturnKey.isEmpty()) {
            diag("ingress transform applied owner=" + className
                    + " method=" + methodName
                    + " handledReturnKey=" + handledReturnKey
                    + " nativeBodyEntryKey=" + nativeBodyEntryKey
                    + " nativeCompletionKey=" + nativeCompletionKey
                    + " bytes=" + transformedBytes.length);
        }
        return transformedBytes;
    }

    private static void diag(final String message) {
        try {
            final Path home = Path.of(System.getProperty("turboism.home", "."));
            final Path file = home.resolve("logs").resolve("auto-layout-transform.log");
            Files.createDirectories(file.getParent());
            Files.writeString(
                    file,
                    Instant.now() + " " + message + "\n",
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // diagnostics are best-effort
        }
    }
}
