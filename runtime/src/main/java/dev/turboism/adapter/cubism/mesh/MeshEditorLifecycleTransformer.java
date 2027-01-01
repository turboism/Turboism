package dev.turboism.adapter.cubism.mesh;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.TransformOutcome;
import dev.turboism.core.reflect.CodeSources;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Exact-owner lifecycle callbacks for mesh-editor start/end and native document mode switches. */
public final class MeshEditorLifecycleTransformer implements TargetedClassFileTransformer {
    private static final BytecodeContractTable.BytecodeContract CONTRACT =
            BytecodeContractTable.load("mesh-editor-lifecycle");
    private static final String BRIDGE = "dev/turboism/adapter/cubism/mesh/NativeMeshToolSessionBridge";

    private final MeshToolSessionHostProfile profile;
    private final ClassLoader expectedClassLoader;
    private final Path expectedArtifact;
    private final Consumer<String> diagnostic;
    private final TransformOutcome<Outcome> outcome = new TransformOutcome<>(Outcome.NONE);
    private final java.util.concurrent.atomic.AtomicInteger transformedCount =
            new java.util.concurrent.atomic.AtomicInteger();

    /**
     * Creates a new {@code MeshEditorLifecycleTransformer} instance.
     *
     * @param profile the profile
     * @param expectedClassLoader the expected class loader
     * @param expectedArtifact the expected artifact
     * @param diagnostic the diagnostic
     */
    public MeshEditorLifecycleTransformer(
            final MeshToolSessionHostProfile profile,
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
        return profile.meshEditorOwnerInternalName();
    }

    /**
     * Includes the document setter used by native confirmation, which bypasses mesh-editor endMode.
     *
     * @return the target class names
     */
    public Set<String> targetClassNames() {
        return Set.of(profile.meshEditorOwnerInternalName(), profile.modelingDocumentOwnerInternalName());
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
            return reject(Outcome.LOADER_MISMATCH, "MESH_TOOL_SESSION_LOADER_MISMATCH");
        if (!expectedArtifact.equals(CodeSources.pathOf(protectionDomain))) {
            return reject(Outcome.ARTIFACT_MISMATCH, "MESH_TOOL_SESSION_ARTIFACT_MISMATCH");
        }
        try {
            final int[] startCount = {0};
            final int[] endCount = {0};
            final int[] setModeCount = {0};
            final boolean document = profile.modelingDocumentOwnerInternalName().equals(className);
            final byte[] transformed = AdapterBytecode.rewriteClass(
                    classfileBuffer,
                    loader,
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
                            if (document) {
                                if (profile.setEditModeMethod().equals(name)
                                        && profile.setEditModeDescriptor().equals(descriptor)
                                        && (access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE))
                                                == 0) {
                                    setModeCount[0]++;
                                    return setModeVisitor(delegate);
                                }
                                return delegate;
                            }
                            if (profile.startMethod().equals(name)
                                    && profile.startDescriptor().equals(descriptor)) {
                                startCount[0]++;
                                return startVisitor(delegate);
                            }
                            if (profile.endMethod().equals(name)
                                    && profile.endDescriptor().equals(descriptor)) {
                                endCount[0]++;
                                return endVisitor(delegate);
                            }
                            return delegate;
                        }
                    },
                    () -> document ? setModeCount[0] == 1 : startCount[0] == 1 && endCount[0] == 1);
            if (transformed == null) {
                return reject(Outcome.METHOD_SHAPE_MISMATCH, "MESH_TOOL_SESSION_METHOD_SHAPE_MISMATCH");
            }
            transformedCount.incrementAndGet();
            outcome(Outcome.TARGET_TRANSFORMED, "MESH_TOOL_SESSION_TARGET_TRANSFORMED");
            return transformed;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return reject(Outcome.TRANSFORMATION_FAILED, "MESH_TOOL_SESSION_TRANSFORMATION_FAILED");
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

    private static MethodVisitor startVisitor(final MethodVisitor delegate) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            @Override
            public void visitInsn(final int opcode) {
                if (opcode == Opcodes.RETURN) {
                    visitVarInsn(Opcodes.ALOAD, 0);
                    visitVarInsn(Opcodes.ALOAD, 1);
                    visitMethodInsn(
                            Opcodes.INVOKESTATIC, BRIDGE, "afterStart", "(Ljava/lang/Object;Ljava/util/List;)V", false);
                }
                super.visitInsn(opcode);
            }
        };
    }

    private static MethodVisitor endVisitor(final MethodVisitor delegate) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                visitVarInsn(Opcodes.ALOAD, 0);
                visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "beforeEnd", "(Ljava/lang/Object;)V", false);
            }
        };
    }

    private static MethodVisitor setModeVisitor(final MethodVisitor delegate) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            @Override
            public void visitInsn(final int opcode) {
                if (opcode == Opcodes.RETURN) {
                    visitVarInsn(Opcodes.ALOAD, 0);
                    visitVarInsn(Opcodes.ALOAD, 1);
                    visitMethodInsn(
                            Opcodes.INVOKESTATIC,
                            BRIDGE,
                            "afterEditModeChanged",
                            "(Ljava/lang/Object;Ljava/lang/Object;)V",
                            false);
                }
                super.visitInsn(opcode);
            }
        };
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
