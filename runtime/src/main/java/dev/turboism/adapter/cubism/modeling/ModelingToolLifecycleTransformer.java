package dev.turboism.adapter.cubism.modeling;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.weaving.TargetedClassFileTransformer;
import dev.turboism.adapter.cubism.weaving.TransformOutcome;
import dev.turboism.core.reflect.CodeSources;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Observes every normal return of the exact native tool setter, including same-tool requests. */
public final class ModelingToolLifecycleTransformer implements TargetedClassFileTransformer {
    private static final String CONTRACT_ID = "modeling-tool-lifecycle";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);
    private static final String BRIDGE = "dev/turboism/adapter/cubism/modeling/NativeModelingToolBridge";
    private static final String VIEW_CHANGE_METHOD =
            ReviewedResourceTable.hostSymbol("modelingToolLifecycle.viewChangeMethod");
    private static final String VIEW_CHANGE_DESCRIPTOR =
            ReviewedResourceTable.hostSymbol("modelingToolLifecycle.viewChangeDescriptor");

    private final ModelingToolHostProfile profile;
    private final ClassLoader expectedClassLoader;
    private final Path expectedArtifact;
    private final Consumer<String> diagnostic;
    private final TransformOutcome<Outcome> outcome = new TransformOutcome<>(Outcome.NONE);
    private final java.util.concurrent.atomic.AtomicInteger transformedCount =
            new java.util.concurrent.atomic.AtomicInteger();

    /**
     * Creates a new {@code ModelingToolLifecycleTransformer} instance.
     *
     * @param profile the profile
     * @param expectedClassLoader the expected class loader
     * @param expectedArtifact the expected artifact
     * @param diagnostic the diagnostic
     */
    public ModelingToolLifecycleTransformer(
            final ModelingToolHostProfile profile,
            final ClassLoader expectedClassLoader,
            final Path expectedArtifact,
            final Consumer<String> diagnostic) {
        this.profile = Objects.requireNonNull(profile, "profile");
        this.expectedClassLoader = Objects.requireNonNull(expectedClassLoader, "expectedClassLoader");
        this.expectedArtifact = Objects.requireNonNull(expectedArtifact, "expectedArtifact")
                .toAbsolutePath()
                .normalize();
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
    }

    /**
     * Returns the exact reviewed owner internal name this transformer targets.
     *
     * @return the target class name
     */
    public String targetClassName() {
        return profile.ownerInternalName();
    }

    /**
     * Returns the single reviewed native app owner.
     *
     * @return the target class names
     */
    public Set<String> targetClassNames() {
        return Set.of(profile.ownerInternalName());
    }

    /**
     * Returns how many target classes were transformed since the last reset.
     *
     * @return the transformed count
     */
    public int transformedCount() {
        return transformedCount.get();
    }

    /** Resets the transformation counter before a new installation pass. */
    public void resetTransformedCount() {
        transformedCount.set(0);
    }

    @Override
    public Set<String> targetInternalNames() {
        return targetClassNames();
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            // `classBeingRedefined` is intentionally not a rejection: the installer retransforms the
            // exact owner when the host loaded it before this hook was installed.
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (className == null || !targetClassNames().contains(className) || classfileBuffer == null) return null;
        if (loader == null || loader != expectedClassLoader)
            return reject(Outcome.LOADER_MISMATCH, "MODELING_TOOL_LOADER_MISMATCH");
        if (!expectedArtifact.equals(CodeSources.pathOf(protectionDomain))) {
            return reject(Outcome.ARTIFACT_MISMATCH, "MODELING_TOOL_ARTIFACT_MISMATCH");
        }
        try {
            final int[] toolMethods = {0};
            final int[] viewMethods = {0};
            final byte[] transformed = AdapterBytecode.rewriteClass(
                    classfileBuffer,
                    loader,
                    writer -> new ClassVisitor(Opcodes.ASM9, writer) {
                        @Override
                        public MethodVisitor visitMethod(
                                int access, String name, String descriptor, String signature, String[] exceptions) {
                            final MethodVisitor delegate =
                                    super.visitMethod(access, name, descriptor, signature, exceptions);
                            if ((access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0)
                                return delegate;
                            if (profile.method().equals(name)
                                    && profile.descriptor().equals(descriptor)) {
                                toolMethods[0]++;
                                return new MethodVisitor(Opcodes.ASM9, delegate) {
                                    @Override
                                    public void visitInsn(int opcode) {
                                        if (opcode == Opcodes.RETURN) {
                                            visitVarInsn(Opcodes.ALOAD, 0);
                                            visitMethodInsn(
                                                    Opcodes.INVOKESTATIC,
                                                    BRIDGE,
                                                    "afterToolChanged",
                                                    "(Ljava/lang/Object;)V",
                                                    false);
                                        }
                                        super.visitInsn(opcode);
                                    }
                                };
                            }
                            if (profile.hookViewChanges()
                                    && VIEW_CHANGE_METHOD.equals(name)
                                    && VIEW_CHANGE_DESCRIPTOR.equals(descriptor)) {
                                viewMethods[0]++;
                                return new MethodVisitor(Opcodes.ASM9, delegate) {
                                    @Override
                                    public void visitInsn(int opcode) {
                                        if (opcode == Opcodes.RETURN) {
                                            visitVarInsn(Opcodes.ALOAD, 0);
                                            visitVarInsn(Opcodes.ALOAD, 1);
                                            visitMethodInsn(
                                                    Opcodes.INVOKESTATIC,
                                                    BRIDGE,
                                                    "afterViewChanged",
                                                    "(Ljava/lang/Object;Ljava/lang/Object;)V",
                                                    false);
                                        }
                                        super.visitInsn(opcode);
                                    }
                                };
                            }
                            return delegate;
                        }
                    },
                    () -> toolMethods[0] == 1 && (!profile.hookViewChanges() || viewMethods[0] == 1));
            if (transformed == null)
                return reject(Outcome.METHOD_SHAPE_MISMATCH, "MODELING_TOOL_METHOD_SHAPE_MISMATCH");
            transformedCount.incrementAndGet();
            outcome(Outcome.TARGET_TRANSFORMED, "MODELING_TOOL_TARGET_TRANSFORMED");
            return transformed;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return reject(Outcome.TRANSFORMATION_FAILED, "MODELING_TOOL_TRANSFORMATION_FAILED");
        }
    }

    /**
     * Returns the latest fail-closed transformation outcome.
     *
     * @return the outcome
     */
    public Outcome outcome() {
        return outcome.outcome();
    }

    private byte[] reject(final Outcome next, final String message) {
        outcome(next, message);
        return null;
    }

    private void outcome(final Outcome next, final String message) {
        outcome.set(next);
        FatalErrors.reportSafely(diagnostic, message);
    }

    /** Latest exact-owner admission or weaving outcome. */
    public enum Outcome {
        /** None. */
        NONE,
        /** Target transformed. */
        TARGET_TRANSFORMED,
        /** Method shape mismatch. */
        METHOD_SHAPE_MISMATCH,
        /** Loader mismatch. */
        LOADER_MISMATCH,
        /** Artifact mismatch. */
        ARTIFACT_MISMATCH,
        /** Transformation failed. */
        TRANSFORMATION_FAILED
    }
}
