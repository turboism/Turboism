package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.BytecodeContractTable;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import java.security.ProtectionDomain;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Exact-selector transformer for model, animation, and editor lifecycle methods. */
public final class ProjectLifecycleNativeMethodTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "project-lifecycle";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);
    private static final String BRIDGE = "dev/turboism/adapter/cubism/lifecycle/NativeProjectLifecycleBridge";

    private final List<Binding> bindings;
    private final ClassLoader expectedClassLoader;

    /**
     * Creates a new {@code ProjectLifecycleNativeMethodTransformer} instance.
     *
     * @param bindings the bindings
     * @param expectedClassLoader the expected class loader
     */
    public ProjectLifecycleNativeMethodTransformer(
            final List<Binding> bindings, final ClassLoader expectedClassLoader) {
        this.bindings = List.copyOf(Objects.requireNonNull(bindings, "bindings"));
        if (this.bindings.isEmpty()) throw new IllegalArgumentException("bindings must not be empty");
        this.expectedClassLoader = expectedClassLoader;
        dev.turboism.runtime.log.RuntimeDiagnostics.debug(
                "lifecycle", "Prepared verified lifecycle transformer with " + this.bindings.size() + " bindings");
    }

    @Override
    public Set<String> targetInternalNames() {
        return bindings.stream()
                .map(Binding::ownerInternalName)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (classfileBuffer == null) {
            return null;
        }
        if (bindings.stream().noneMatch(binding -> binding.ownerInternalName().equals(className))) {
            return null;
        }
        if (expectedClassLoader != null && loader != expectedClassLoader) {
            dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                    "lifecycle",
                    "Lifecycle transform skipped for " + className + " under loader " + loader + " (expected "
                            + expectedClassLoader + ")");
            return null;
        }
        try {
            return transformMatched(className, classfileBuffer);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // A throwing transformer must fail the weave, not the host class load.
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "lifecycle",
                    "Lifecycle transform failed for " + className + " ("
                            + failure.getClass().getName() + ": " + failure.getMessage() + ")",
                    null);
            return null;
        }
    }

    private byte[] transformMatched(final String className, final byte[] classfileBuffer) {
        final boolean[] transformed = {false};
        final byte[] result = AdapterBytecode.rewriteClass(
                classfileBuffer,
                expectedClassLoader,
                writer -> new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        final Binding binding = bindings.stream()
                                .filter(candidate ->
                                        candidate.ownerInternalName().equals(className))
                                .filter(candidate -> candidate.methodName().equals(name))
                                .filter(candidate -> candidate.descriptor().equals(descriptor))
                                .findFirst()
                                .orElse(null);
                        if (binding == null) return delegate;
                        transformed[0] = true;
                        dev.turboism.runtime.log.RuntimeDiagnostics.debug(
                                "lifecycle", "Installed one verified lifecycle transform");
                        return instrument(delegate, binding);
                    }
                },
                () -> transformed[0]);
        if (result != null) {
            dev.turboism.runtime.log.RuntimeDiagnostics.info(
                    "lifecycle", "Lifecycle transform applied to " + className);
            return result;
        }
        dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                "lifecycle", "Lifecycle binding produced no method transform for " + className);
        return null;
    }

    private static MethodVisitor instrument(final MethodVisitor delegate, final Binding binding) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            private final Label start = new Label();
            private final Label end = new Label();
            private final Label handler = new Label();

            @Override
            public void visitCode() {
                super.visitCode();
                emitBegin(this, binding);
                visitJumpInsn(Opcodes.IFNE, start);
                if (binding.shape() == HookShape.MODEL_OPEN || binding.shape() == HookShape.ANIMATION_OPEN) {
                    super.visitInsn(Opcodes.ACONST_NULL);
                    super.visitInsn(Opcodes.ARETURN);
                } else {
                    super.visitInsn(Opcodes.ICONST_0);
                    super.visitInsn(Opcodes.IRETURN);
                }
                visitLabel(start);
            }

            @Override
            public void visitInsn(final int opcode) {
                if (binding.shape() == HookShape.MODEL_OPEN && opcode == Opcodes.ARETURN
                        || binding.shape() == HookShape.ANIMATION_OPEN && opcode == Opcodes.ARETURN) {
                    visitInsn(Opcodes.DUP);
                    visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "completeObject", "(Ljava/lang/Object;)V", false);
                } else if (binding.shape() == HookShape.CONTENT_BOOLEAN && opcode == Opcodes.IRETURN) {
                    visitInsn(Opcodes.DUP);
                    visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "completeBoolean", "(Z)V", false);
                } else if (binding.shape() == HookShape.EDITOR_EXIT && opcode == Opcodes.IRETURN) {
                    visitInsn(Opcodes.DUP);
                    visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "completeEditorExit", "(Z)V", false);
                }
                super.visitInsn(opcode);
            }

            @Override
            public void visitMaxs(final int maxStack, final int maxLocals) {
                visitLabel(end);
                visitTryCatchBlock(start, end, handler, null);
                visitLabel(handler);
                visitInsn(Opcodes.DUP);
                if (binding.shape() == HookShape.EDITOR_EXIT) {
                    visitMethodInsn(
                            Opcodes.INVOKESTATIC, BRIDGE, "failedEditorExit", "(Ljava/lang/Throwable;)V", false);
                } else {
                    visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "failedFile", "(Ljava/lang/Throwable;)V", false);
                }
                visitInsn(Opcodes.ATHROW);
                super.visitMaxs(maxStack, maxLocals);
            }
        };
    }

    private static void emitBegin(final MethodVisitor visitor, final Binding binding) {
        switch (binding.shape()) {
            case MODEL_OPEN -> {
                visitor.visitVarInsn(Opcodes.ALOAD, 1);
                visitor.visitVarInsn(Opcodes.ALOAD, 3);
                visitor.visitMethodInsn(
                        Opcodes.INVOKESTATIC, BRIDGE, "beginModelOpen", "(Ljava/lang/String;Ljava/io/File;)Z", false);
            }
            case ANIMATION_OPEN -> {
                visitor.visitVarInsn(Opcodes.ALOAD, 1);
                visitor.visitVarInsn(Opcodes.ALOAD, 2);
                visitor.visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        BRIDGE,
                        "beginAnimationOpen",
                        "(Ljava/lang/Object;Ljava/io/File;)Z",
                        false);
            }
            case CONTENT_BOOLEAN -> {
                visitor.visitVarInsn(Opcodes.ALOAD, 0);
                pushInt(visitor, binding.kind().ordinal());
                pushInt(visitor, binding.operation().ordinal());
                visitor.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "beginContent", "(Ljava/lang/Object;II)Z", false);
            }
            case EDITOR_EXIT -> visitor.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "beforeEditorExit", "()Z", false);
        }
    }

    private static void pushInt(final MethodVisitor visitor, final int value) {
        if (value >= -1 && value <= 5) {
            visitor.visitInsn(Opcodes.ICONST_0 + value);
        } else if (value >= Byte.MIN_VALUE && value <= Byte.MAX_VALUE) {
            visitor.visitIntInsn(Opcodes.BIPUSH, value);
        } else if (value >= Short.MIN_VALUE && value <= Short.MAX_VALUE) {
            visitor.visitIntInsn(Opcodes.SIPUSH, value);
        } else {
            visitor.visitLdcInsn(value);
        }
    }

    /**
     * Which bridge entry/completion pair a {@link Binding} weaves into its host method.
     */
    public enum HookShape {
        /** Host model open; reported to the bridge as {@code MODEL}/{@code OPEN}. */
        MODEL_OPEN,
        /** Host animation open; reported to the bridge as {@code ANIMATION}/{@code OPEN}. */
        ANIMATION_OPEN,
        /** Boolean-returning operation on open content; the returned boolean is the success signal. */
        CONTENT_BOOLEAN,
        /** Host editor exit; carries no content kind or operation. */
        EDITOR_EXIT
    }

    /**
     * One reviewed host method selector and the ingress shape to weave into it. Only methods named here
     * are transformed, so an unreviewed host build simply produces no bindings.
     *
     * @param ownerInternalName JVM internal name of the declaring host class
     * @param methodName exact host method name
     * @param descriptor exact JVM method descriptor, which pins the overload
     * @param shape which bridge entry and completion pair is woven in
     * @param kind content kind reported to the bridge; required for {@code CONTENT_BOOLEAN}
     * @param operation operation type reported to the bridge; required for {@code CONTENT_BOOLEAN}
     */
    public record Binding(
            String ownerInternalName,
            String methodName,
            String descriptor,
            HookShape shape,
            ProjectContentKind kind,
            ProjectFileOperationType operation) {
        /**
         * Creates a new {@code Binding} instance.
         *
         * @param ownerInternalName the owner internal name
         * @param methodName the method name
         * @param descriptor the descriptor
         * @param shape the shape
         * @param kind the kind
         * @param operation the operation
         */
        public Binding {
            ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
            methodName = Requirements.text(methodName, "methodName");
            descriptor = Requirements.text(descriptor, "descriptor");
            shape = Objects.requireNonNull(shape, "shape");
            if (shape == HookShape.CONTENT_BOOLEAN) {
                kind = Objects.requireNonNull(kind, "kind");
                operation = Objects.requireNonNull(operation, "operation");
            }
        }

        /**
         * Binding for the host's model open method, reported as {@code MODEL}/{@code OPEN}.
         *
         * @param owner JVM internal name of the declaring host class
         * @param name host method name
         * @param descriptor JVM method descriptor pinning the overload
         * @return the binding
         */
        public static Binding modelOpen(final String owner, final String name, final String descriptor) {
            return new Binding(
                    owner,
                    name,
                    descriptor,
                    HookShape.MODEL_OPEN,
                    ProjectContentKind.MODEL,
                    ProjectFileOperationType.OPEN);
        }

        /**
         * Binding for the host's animation open method, reported as {@code ANIMATION}/{@code OPEN}.
         *
         * @param owner JVM internal name of the declaring host class
         * @param name host method name
         * @param descriptor JVM method descriptor pinning the overload
         * @return the binding
         */
        public static Binding animationOpen(final String owner, final String name, final String descriptor) {
            return new Binding(
                    owner,
                    name,
                    descriptor,
                    HookShape.ANIMATION_OPEN,
                    ProjectContentKind.ANIMATION,
                    ProjectFileOperationType.OPEN);
        }

        /**
         * Binding for a boolean-returning operation on already-open content, such as save or close, where
         * the returned boolean is the success signal.
         *
         * @param owner JVM internal name of the declaring host class
         * @param name host method name
         * @param descriptor JVM method descriptor pinning the overload
         * @param kind content kind reported to the bridge
         * @param operation operation type reported to the bridge
         * @return the binding
         * @throws NullPointerException when {@code kind} or {@code operation} is null
         */
        public static Binding content(
                final String owner,
                final String name,
                final String descriptor,
                final ProjectContentKind kind,
                final ProjectFileOperationType operation) {
            return new Binding(owner, name, descriptor, HookShape.CONTENT_BOOLEAN, kind, operation);
        }

        /**
         * Binding for the host's exit command. Carries no content kind or operation, because editor exit is
         * not a project-file operation.
         *
         * @param owner JVM internal name of the declaring host class
         * @param name host method name
         * @param descriptor JVM method descriptor pinning the overload
         * @return the binding
         */
        public static Binding editorExit(final String owner, final String name, final String descriptor) {
            return new Binding(owner, name, descriptor, HookShape.EDITOR_EXIT, null, null);
        }
    }
}
