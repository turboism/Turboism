package dev.turboism.adapter.cubism.guide;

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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/** Exact-selector transformer for native modeling-guide draw, snap and drag hooks. */
public final class ModelingGuideNativeMethodTransformer implements TargetedClassFileTransformer {

    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load("modeling-guide");

    private static final String BRIDGE = "dev/turboism/adapter/cubism/guide/NativeModelingGuideBridge";
    private static final String SETTINGS_ANGLE_COLUMN = "dev/turboism/adapter/cubism/guide/GuideSettingsAngleColumn";
    private static final int EXPECTED_DRAW_CALLS = 2;

    private final ModelingGuideHostProfile profile;
    private final ClassLoader expectedClassLoader;
    private final Path expectedArtifact;
    private final Consumer<String> diagnostic;
    private final TransformOutcome<Outcome> outcome = new TransformOutcome<>(Outcome.NONE);
    private final Set<String> transformedOwners = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean active = new AtomicBoolean(true);

    /**
     * Creates a transformer bound to one exact host loader and artifact.
     *
     * @param profile the profile
     * @param expectedClassLoader the expected class loader
     * @param expectedArtifact the expected artifact
     * @param diagnostic the diagnostic
     */
    public ModelingGuideNativeMethodTransformer(
            final ModelingGuideHostProfile profile,
            final ClassLoader expectedClassLoader,
            final Path expectedArtifact,
            final Consumer<String> diagnostic) {
        this.profile = Objects.requireNonNull(profile, "profile");
        this.expectedClassLoader = expectedClassLoader;
        this.expectedArtifact = expectedArtifact == null
                ? null
                : expectedArtifact.toAbsolutePath().normalize();
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.copyOf(java.util.List.of(
                profile.guideOwner(),
                profile.snapOwner(),
                profile.dragDeltaOwner(),
                ModelingGuideHostProfile.settingsPanelClass()));
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (!active.get() || className == null || classfileBuffer == null || !isOwner(className)) {
            return null;
        }
        if (expectedClassLoader != null && loader != expectedClassLoader) {
            reject(Outcome.LOADER_MISMATCH, "MODELING_GUIDE_LOADER_MISMATCH owner=" + className);
            return null;
        }
        if (expectedArtifact != null && !expectedArtifact.equals(CodeSources.pathOf(protectionDomain))) {
            reject(Outcome.ARTIFACT_MISMATCH, "MODELING_GUIDE_ARTIFACT_MISMATCH owner=" + className);
            return null;
        }
        try {
            final boolean[] contextAttached = {false};
            final boolean[] guidePass = {false};
            final boolean[] guideDraw = {false};
            final boolean[] snap = {false};
            final boolean[] dragDelta = {false};
            final boolean[] settingsTable = {false};
            final int[] drawCalls = {0};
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
                            if (className.equals(profile.guideOwner())) {
                                if (name.equals(profile.contextAttachMethod())
                                        && descriptor.equals(profile.contextAttachDescriptor())
                                        && (access & Opcodes.ACC_STATIC) == 0) {
                                    contextAttached[0] = true;
                                    return new MethodVisitor(Opcodes.ASM9, delegate) {
                                        @Override
                                        public void visitCode() {
                                            super.visitCode();
                                            visitVarInsn(Opcodes.ALOAD, 0);
                                            visitMethodInsn(
                                                    Opcodes.INVOKESTATIC,
                                                    BRIDGE,
                                                    "contextAttached",
                                                    "(Ljava/lang/Object;)V",
                                                    false);
                                        }
                                    };
                                }
                                if (name.equals(profile.guidePassMethod())
                                        && descriptor.equals("()V")
                                        && (access & Opcodes.ACC_STATIC) == 0) {
                                    guidePass[0] = true;
                                    return new MethodVisitor(Opcodes.ASM9, delegate) {
                                        @Override
                                        public void visitCode() {
                                            super.visitCode();
                                            visitVarInsn(Opcodes.ALOAD, 0);
                                            visitMethodInsn(
                                                    Opcodes.INVOKESTATIC,
                                                    BRIDGE,
                                                    "beforeGuidePass",
                                                    "(Ljava/lang/Object;)V",
                                                    false);
                                        }
                                    };
                                }
                                if (name.equals(profile.guideDrawMethod())
                                        && descriptor.equals(profile.guideDrawDescriptor())
                                        && (access & Opcodes.ACC_STATIC) != 0) {
                                    guideDraw[0] = true;
                                    return new MethodVisitor(Opcodes.ASM9, delegate) {
                                        @Override
                                        public void visitMethodInsn(
                                                final int opcode,
                                                final String owner,
                                                final String methodName,
                                                final String methodDescriptor,
                                                final boolean isInterface) {
                                            if (opcode == Opcodes.INVOKESTATIC
                                                    && owner.equals(profile.drawerClass())
                                                    && methodName.equals(profile.drawLineMethod())
                                                    && methodDescriptor.equals(profile.drawLineDescriptor())) {
                                                final Label nativeDraw = new Label();
                                                final Label afterDraw = new Label();
                                                visitMethodInsn(
                                                        Opcodes.INVOKESTATIC,
                                                        BRIDGE,
                                                        "hasAngleOverrides",
                                                        "()Z",
                                                        false);
                                                visitJumpInsn(Opcodes.IFEQ, nativeDraw);
                                                visitVarInsn(Opcodes.ALOAD, 0);
                                                visitVarInsn(Opcodes.ALOAD, 2);
                                                visitMethodInsn(
                                                        Opcodes.INVOKESTATIC,
                                                        BRIDGE,
                                                        "guideLineDraw",
                                                        "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;"
                                                                + "Ljava/lang/Object;FFILjava/lang/Object;"
                                                                + "Ljava/lang/Object;Ljava/lang/Object;)V",
                                                        false);
                                                visitJumpInsn(Opcodes.GOTO, afterDraw);
                                                visitLabel(nativeDraw);
                                                super.visitMethodInsn(
                                                        opcode, owner, methodName, methodDescriptor, isInterface);
                                                visitLabel(afterDraw);
                                                drawCalls[0]++;
                                                return;
                                            }
                                            super.visitMethodInsn(
                                                    opcode, owner, methodName, methodDescriptor, isInterface);
                                        }
                                    };
                                }
                            }
                            if (className.equals(ModelingGuideHostProfile.settingsPanelClass())
                                    && name.equals(ModelingGuideHostProfile.settingsRebuildMethod())
                                    && descriptor.equals("()V")
                                    && (access & Opcodes.ACC_STATIC) == 0) {
                                settingsTable[0] = true;
                                return new MethodVisitor(Opcodes.ASM9, delegate) {
                                    @Override
                                    public void visitInsn(final int opcode) {
                                        if (opcode == Opcodes.RETURN) {
                                            visitVarInsn(Opcodes.ALOAD, 0);
                                            visitMethodInsn(
                                                    Opcodes.INVOKESTATIC,
                                                    SETTINGS_ANGLE_COLUMN,
                                                    "decorate",
                                                    "(Ljava/lang/Object;)V",
                                                    false);
                                        }
                                        super.visitInsn(opcode);
                                    }
                                };
                            }
                            if (className.equals(profile.snapOwner())
                                    && name.equals(profile.snapMethod())
                                    && descriptor.equals(profile.snapDescriptor())
                                    && (access & Opcodes.ACC_STATIC) == 0) {
                                snap[0] = true;
                                return new MethodVisitor(Opcodes.ASM9, delegate) {
                                    @Override
                                    public void visitCode() {
                                        super.visitCode();
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitVarInsn(Opcodes.ALOAD, 2);
                                        visitVarInsn(Opcodes.ILOAD, 3);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "snapToAngledGuides",
                                                "(Ljava/lang/Object;Ljava/lang/Object;Z)Z",
                                                false);
                                        final Label continueLabel = new Label();
                                        visitJumpInsn(Opcodes.IFEQ, continueLabel);
                                        visitInsn(Opcodes.RETURN);
                                        visitLabel(continueLabel);
                                    }
                                };
                            }
                            if (className.equals(profile.dragDeltaOwner())
                                    && name.equals(profile.dragDeltaMethod())
                                    && descriptor.equals(profile.dragDeltaDescriptor())
                                    && (access & Opcodes.ACC_STATIC) == 0) {
                                dragDelta[0] = true;
                                final String vectorInternal =
                                        Type.getReturnType(descriptor).getInternalName();
                                return new MethodVisitor(Opcodes.ASM9, delegate) {
                                    @Override
                                    public void visitInsn(final int opcode) {
                                        if (opcode == Opcodes.ARETURN) {
                                            visitVarInsn(Opcodes.ALOAD, 0);
                                            visitMethodInsn(
                                                    Opcodes.INVOKESTATIC,
                                                    BRIDGE,
                                                    "constrainDelta",
                                                    "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                                                    false);
                                            visitTypeInsn(Opcodes.CHECKCAST, vectorInternal);
                                        }
                                        super.visitInsn(opcode);
                                    }
                                };
                            }
                            return delegate;
                        }
                    },
                    () -> isComplete(
                            className,
                            contextAttached[0],
                            guidePass[0],
                            guideDraw[0],
                            drawCalls[0],
                            snap[0],
                            dragDelta[0],
                            settingsTable[0]));
            if (transformed == null) {
                reject(Outcome.METHOD_SHAPE_MISMATCH, "MODELING_GUIDE_METHOD_SHAPE_MISMATCH owner=" + className);
                return null;
            }
            transformedOwners.add(className);
            outcome(Outcome.TARGET_TRANSFORMED, "MODELING_GUIDE_TARGET_TRANSFORMED owner=" + className);
            return transformed;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            reject(Outcome.TRANSFORMATION_FAILED, "MODELING_GUIDE_TRANSFORMATION_FAILED owner=" + className);
            return null;
        }
    }

    private boolean isComplete(
            final String owner,
            final boolean contextAttached,
            final boolean guidePass,
            final boolean guideDraw,
            final int drawCalls,
            final boolean snap,
            final boolean dragDelta,
            final boolean settingsTable) {
        if (owner.equals(profile.guideOwner())) {
            return contextAttached && guidePass && guideDraw && drawCalls == EXPECTED_DRAW_CALLS;
        }
        if (owner.equals(ModelingGuideHostProfile.settingsPanelClass())) {
            return settingsTable;
        }
        if (owner.equals(profile.snapOwner())) {
            return snap;
        }
        return owner.equals(profile.dragDeltaOwner()) && dragDelta;
    }

    private boolean isOwner(final String owner) {
        return owner.equals(profile.guideOwner())
                || owner.equals(profile.snapOwner())
                || owner.equals(profile.dragDeltaOwner())
                || owner.equals(ModelingGuideHostProfile.settingsPanelClass());
    }

    /**
     * Returns internal names of target owners transformed successfully.
     *
     * @return the transformed owners
     */
    public Set<String> transformedOwners() {
        return Set.copyOf(transformedOwners);
    }

    /**
     * Returns the latest fail-closed outcome.
     *
     * @return the outcome
     */
    public Outcome outcome() {
        return outcome.outcome();
    }

    /**
     * Returns whether at least one target owner transformed.
     *
     * @return {@code true} if target transformed succeeds
     */
    public boolean targetTransformed() {
        return active.get() && outcome.outcome() == Outcome.TARGET_TRANSFORMED;
    }

    /** Prevents new transformations before restoration begins. */
    public void deactivate() {
        active.set(false);
    }

    private void reject(final Outcome next, final String message) {
        outcome(next, message);
    }

    private void outcome(final Outcome next, final String message) {
        outcome.set(next);
        FatalErrors.reportSafely(diagnostic, message);
    }

    /** Terminal outcome of one transformation attempt. */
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
