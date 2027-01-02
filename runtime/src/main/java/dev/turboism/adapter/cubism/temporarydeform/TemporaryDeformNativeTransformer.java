package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.TransformOutcome;
import dev.turboism.core.reflect.CodeSources;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Fail-closed ASM transformer weaving loader-neutral {@link java.util.function.BiConsumer} probes
 * into Cubism's temporary handler manager and Tool Details panel.
 */
public final class TemporaryDeformNativeTransformer implements TargetedClassFileTransformer {
    private static final String TABLE = "temporary-deform";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(TABLE);

    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_SWITCH_DESCRIPTOR_SUFFIX = hostSymbol("switchDescriptorSuffix");

    private static final String UNBIND_METHOD = hostSymbol("unbindMethod");
    private static final String UNBIND_DESCRIPTOR = hostSymbol("unbindDescriptor");
    private static final String SWITCH_METHOD = hostSymbol("switchMethod");
    private static final String TOOL_DETAIL_METHOD = hostSymbol("toolDetailMethod");
    private static final String TOOL_DETAIL_INIT_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "toolDetailInitDescriptor");
    private static final String TOOL_DETAIL_REFRESH_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "toolDetailRefreshDescriptor");

    private static final String BICONSUMER = "java/util/function/BiConsumer";
    private static final String BIFUNCTION = "java/util/function/BiFunction";
    private static final String THROWABLE_CLASS = "java/lang/Throwable";
    private static final String BICONSUMER_ACCEPT_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String BIFUNCTION_APPLY_DESCRIPTOR =
            "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";

    private static final int EXPECTED_MANAGER_METHODS = 2;
    private static final int EXPECTED_TOOL_DETAIL_METHODS = 2;
    private static final int EXPECTED_COMBO_BOX_METHODS = 1;

    private final TemporaryDeformHostProfile profile;
    private final ClassLoader expectedClassLoader;
    private final Path expectedArtifact;
    private final Consumer<String> diagnostic;
    private final String switchMethodDescriptor;
    private final String comboCallbackParameterInternalName;
    private final Set<String> targets;
    private final TransformOutcome<Outcome> outcome = new TransformOutcome<>(Outcome.NONE);
    private final AtomicInteger transformedCount = new AtomicInteger();

    /**
     * Creates a new {@code TemporaryDeformNativeTransformer} instance.
     *
     * @param profile the profile
     * @param expectedClassLoader the expected class loader
     * @param expectedArtifact the expected artifact
     * @param diagnostic the diagnostic
     */
    public TemporaryDeformNativeTransformer(
            final TemporaryDeformHostProfile profile,
            final ClassLoader expectedClassLoader,
            final Path expectedArtifact,
            final Consumer<String> diagnostic) {
        this.profile = Objects.requireNonNull(profile, "profile");
        this.expectedClassLoader = Objects.requireNonNull(expectedClassLoader, "expectedClassLoader");
        this.expectedArtifact = Objects.requireNonNull(expectedArtifact, "expectedArtifact")
                .toAbsolutePath()
                .normalize();
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
        this.switchMethodDescriptor = "(L" + profile.enumInternalName() + HOST_SWITCH_DESCRIPTOR_SUFFIX;
        final Type comboSetterType = Type.getMethodType(profile.comboBoxSetOnSelectedDescriptor());
        final Type[] comboArgTypes = comboSetterType.getArgumentTypes();
        if (comboArgTypes.length != 1
                || comboArgTypes[0].getSort() != Type.OBJECT
                || comboSetterType.getReturnType().getSort() != Type.VOID) {
            throw new IllegalArgumentException(
                    "comboBoxSetOnSelectedDescriptor must take one object parameter and return void: "
                            + profile.comboBoxSetOnSelectedDescriptor());
        }
        this.comboCallbackParameterInternalName = comboArgTypes[0].getInternalName();
        this.targets = profile.targetClassNames();
    }

    /**
     * Returns the verified internal class names targeted by this transformer.
     *
     * @return the target class names
     */
    public Set<String> targetClassNames() {
        return targets;
    }

    /**
     * Returns how many target classes transformed since the last reset.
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

    /**
     * Returns the latest fail-closed transformation outcome.
     *
     * @return the outcome
     */
    public Outcome outcome() {
        return outcome.outcome();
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
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (className == null || !targets.contains(className) || classfileBuffer == null) {
            return null;
        }
        if (loader == null || loader != expectedClassLoader) {
            return reject(Outcome.LOADER_MISMATCH, "TEMPORARY_DEFORM_LOADER_MISMATCH");
        }
        if (!expectedArtifact.equals(CodeSources.pathOf(protectionDomain))) {
            return reject(Outcome.ARTIFACT_MISMATCH, "TEMPORARY_DEFORM_ARTIFACT_MISMATCH");
        }
        try {
            final boolean isManager = profile.managerInternalName().equals(className);
            final boolean isComboBox = profile.comboBoxInternalName().equals(className);
            final int expectedCount = isManager
                    ? EXPECTED_MANAGER_METHODS
                    : (isComboBox ? EXPECTED_COMBO_BOX_METHODS : EXPECTED_TOOL_DETAIL_METHODS);
            final int[] matched = {0};
            final byte[] transformed = AdapterBytecode.rewriteClass(
                    classfileBuffer,
                    loader,
                    writer -> new ClassVisitor(Opcodes.ASM9, writer) {
                        private int classVersion;

                        @Override
                        public void visit(
                                final int version,
                                final int access,
                                final String name,
                                final String signature,
                                final String superName,
                                final String[] interfaces) {
                            this.classVersion = version;
                            super.visit(version, access, name, signature, superName, interfaces);
                        }

                        @Override
                        public MethodVisitor visitMethod(
                                final int access,
                                final String name,
                                final String descriptor,
                                final String signature,
                                final String[] exceptions) {
                            final MethodVisitor delegate =
                                    super.visitMethod(access, name, descriptor, signature, exceptions);
                            if ((access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
                                return delegate;
                            }
                            if (isManager) {
                                if (UNBIND_METHOD.equals(name) && UNBIND_DESCRIPTOR.equals(descriptor)) {
                                    matched[0]++;
                                    return headProbeVisitor(
                                            delegate, classVersion, NativeTemporaryDeformBridge.ON_UNBIND_PROPERTY);
                                }
                                if (SWITCH_METHOD.equals(name) && switchMethodDescriptor.equals(descriptor)) {
                                    matched[0]++;
                                    return headProbeVisitor(
                                            delegate,
                                            classVersion,
                                            NativeTemporaryDeformBridge.ON_SWITCH_NATIVE_PROPERTY);
                                }
                                return delegate;
                            }
                            if (isComboBox) {
                                if (profile.comboBoxSetOnSelectedMethod().equals(name)
                                        && profile.comboBoxSetOnSelectedDescriptor()
                                                .equals(descriptor)) {
                                    matched[0]++;
                                    return comboBoxSetOnSelectedVisitor(
                                            delegate,
                                            classVersion,
                                            TemporaryDeformComboBoxCallbackBridge.ON_COMBO_SET_ON_SELECTED_PROPERTY,
                                            comboCallbackParameterInternalName);
                                }
                                return delegate;
                            }
                            if (TOOL_DETAIL_METHOD.equals(name) && TOOL_DETAIL_INIT_DESCRIPTOR.equals(descriptor)) {
                                matched[0]++;
                                return tailProbeVisitor(
                                        delegate,
                                        classVersion,
                                        NativeTemporaryDeformBridge.ON_TOOL_DETAIL_INIT_PROPERTY);
                            }
                            if (TOOL_DETAIL_METHOD.equals(name) && TOOL_DETAIL_REFRESH_DESCRIPTOR.equals(descriptor)) {
                                matched[0]++;
                                return tailProbeVisitor(
                                        delegate,
                                        classVersion,
                                        NativeTemporaryDeformBridge.ON_TOOL_DETAIL_REFRESH_PROPERTY);
                            }
                            return delegate;
                        }
                    },
                    () -> matched[0] == expectedCount);
            if (transformed == null) {
                return reject(Outcome.METHOD_SHAPE_MISMATCH, "TEMPORARY_DEFORM_METHOD_SHAPE_MISMATCH:" + className);
            }
            transformedCount.incrementAndGet();
            recordOutcome(Outcome.TARGET_TRANSFORMED, "TEMPORARY_DEFORM_TARGET_TRANSFORMED:" + className);
            return transformed;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return reject(Outcome.TRANSFORMATION_FAILED, "TEMPORARY_DEFORM_TRANSFORMATION_FAILED:" + className);
        }
    }

    private static MethodVisitor comboBoxSetOnSelectedVisitor(
            final MethodVisitor delegate,
            final int classVersion,
            final String propertyKey,
            final String parameterInternalName) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                final Label tryStart = new Label();
                final Label tryEnd = new Label();
                final Label catchHandler = new Label();
                final Label skip = new Label();
                final Label done = new Label();

                super.visitTryCatchBlock(tryStart, tryEnd, catchHandler, THROWABLE_CLASS);
                super.visitLabel(tryStart);
                SlotBridgeEmitter.emitGetSlot(delegate, classVersion, propertyKey);
                super.visitInsn(Opcodes.DUP);
                super.visitTypeInsn(Opcodes.INSTANCEOF, BIFUNCTION);
                super.visitJumpInsn(Opcodes.IFEQ, skip);
                super.visitTypeInsn(Opcodes.CHECKCAST, BIFUNCTION);
                super.visitVarInsn(Opcodes.ALOAD, 0);
                super.visitVarInsn(Opcodes.ALOAD, 1);
                super.visitMethodInsn(Opcodes.INVOKEINTERFACE, BIFUNCTION, "apply", BIFUNCTION_APPLY_DESCRIPTOR, true);
                super.visitTypeInsn(Opcodes.CHECKCAST, parameterInternalName);
                super.visitVarInsn(Opcodes.ASTORE, 1);
                super.visitJumpInsn(Opcodes.GOTO, tryEnd);
                super.visitLabel(skip);
                super.visitInsn(Opcodes.POP);
                super.visitLabel(tryEnd);
                super.visitJumpInsn(Opcodes.GOTO, done);
                super.visitLabel(catchHandler);
                super.visitInsn(Opcodes.POP);
                super.visitLabel(done);
            }
        };
    }

    private static MethodVisitor headProbeVisitor(
            final MethodVisitor delegate, final int classVersion, final String propertyKey) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                emitBiConsumerProbe(delegate, classVersion, propertyKey);
            }
        };
    }

    private static MethodVisitor tailProbeVisitor(
            final MethodVisitor delegate, final int classVersion, final String propertyKey) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            @Override
            public void visitInsn(final int opcode) {
                if (opcode == Opcodes.RETURN) {
                    emitBiConsumerProbe(delegate, classVersion, propertyKey);
                }
                super.visitInsn(opcode);
            }
        };
    }

    private static void emitBiConsumerProbe(final MethodVisitor out, final int classVersion, final String propertyKey) {
        final Label tryStart = new Label();
        final Label tryEnd = new Label();
        final Label catchHandler = new Label();
        final Label skip = new Label();
        final Label done = new Label();

        out.visitTryCatchBlock(tryStart, tryEnd, catchHandler, THROWABLE_CLASS);
        out.visitLabel(tryStart);
        SlotBridgeEmitter.emitGetSlot(out, classVersion, propertyKey);
        out.visitInsn(Opcodes.DUP);
        out.visitTypeInsn(Opcodes.INSTANCEOF, BICONSUMER);
        out.visitJumpInsn(Opcodes.IFEQ, skip);
        out.visitTypeInsn(Opcodes.CHECKCAST, BICONSUMER);
        out.visitVarInsn(Opcodes.ALOAD, 0);
        out.visitVarInsn(Opcodes.ALOAD, 1);
        out.visitMethodInsn(Opcodes.INVOKEINTERFACE, BICONSUMER, "accept", BICONSUMER_ACCEPT_DESCRIPTOR, true);
        out.visitJumpInsn(Opcodes.GOTO, tryEnd);
        out.visitLabel(skip);
        out.visitInsn(Opcodes.POP);
        out.visitLabel(tryEnd);
        out.visitJumpInsn(Opcodes.GOTO, done);
        out.visitLabel(catchHandler);
        out.visitInsn(Opcodes.POP);
        out.visitLabel(done);
    }

    private byte[] reject(final Outcome next, final String message) {
        recordOutcome(next, message);
        return null;
    }

    private void recordOutcome(final Outcome next, final String message) {
        outcome.set(next);
        FatalErrors.reportSafely(diagnostic, message);
    }

    /** Latest exact-owner admission or bytecode weaving outcome. */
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
