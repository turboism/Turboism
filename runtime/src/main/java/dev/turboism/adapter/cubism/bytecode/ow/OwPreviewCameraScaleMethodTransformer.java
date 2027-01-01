package dev.turboism.adapter.cubism.bytecode.ow;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.editor.ow.OwPreviewCameraScaleCallbackBridge;
import dev.turboism.adapter.cubism.editor.ow.OwPreviewCameraScaleHookTarget;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Instruments the entry of Cubism's {@code OWPreviewWidget#setOnCameraScaleChanged} method so
 * every incoming callback argument passes through the loader-neutral
 * {@link java.util.function.BiFunction} slot published by
 * {@link OwPreviewCameraScaleCallbackBridge#install()}.
 *
 * <p>All target class names, method names, and descriptors come exclusively from
 * {@link OwPreviewCameraScaleHookTarget}; no host symbols are hardcoded here and emitted bytecode
 * contains zero {@code dev/turboism/*} references. Transformation fails closed when the loader,
 * artifact code source, or non-static single-object void method signature does not match, and
 * introduces zero extra local scratch slots.</p>
 */
public final class OwPreviewCameraScaleMethodTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "ow-preview-callback";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);
    private static final String BIFUNCTION_OWNER = "java/util/function/BiFunction";
    private static final String BIFUNCTION_APPLY_DESCRIPTOR =
            "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String THROWABLE_OWNER = "java/lang/Throwable";

    private final OwPreviewCameraScaleHookTarget target;
    private final String parameterInternalName;
    private final ClassLoader expectedClassLoader;
    private final Path expectedArtifact;
    private final AtomicInteger matches = new AtomicInteger();

    /**
     * Creates a transformer for the supplied {@code OWPreviewWidget#setOnCameraScaleChanged}
     * target.
     *
     * @param target JSON-externalized host target
     * @param expectedClassLoader exact host class loader to match
     * @param expectedArtifact optional host artifact path for code-source attestation, or
     *     {@code null} in synthetic unit tests without a JAR code source
     */
    public OwPreviewCameraScaleMethodTransformer(
            final OwPreviewCameraScaleHookTarget target,
            final ClassLoader expectedClassLoader,
            final Path expectedArtifact) {
        this.target = Objects.requireNonNull(target, "target");
        final Type methodType = Type.getMethodType(target.setOnCameraScaleChangedDescriptor());
        final Type[] argTypes = methodType.getArgumentTypes();
        if (argTypes.length != 1
                || argTypes[0].getSort() != Type.OBJECT
                || methodType.getReturnType().getSort() != Type.VOID) {
            throw new IllegalArgumentException(
                    "setOnCameraScaleChanged descriptor must take one object parameter and return void: "
                            + target.setOnCameraScaleChangedDescriptor());
        }
        this.parameterInternalName = argTypes[0].getInternalName();
        this.expectedClassLoader = Objects.requireNonNull(expectedClassLoader, "expectedClassLoader");
        this.expectedArtifact = expectedArtifact == null
                ? null
                : expectedArtifact.toAbsolutePath().normalize();
    }

    /**
     * Returns the number of target class definitions successfully transformed by this instance.
     *
     * @return count of transformed class definitions
     */
    public int matches() {
        return matches.get();
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.of(target.previewWidgetOwner());
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (classfileBuffer == null || loader != expectedClassLoader || className == null) {
            return null;
        }
        if (!target.previewWidgetOwner().equals(className) || !matchesArtifact(protectionDomain)) {
            return null;
        }
        final int[] instrumentedMethods = {0};
        final byte[] rewritten = AdapterBytecode.rewriteClass(
                classfileBuffer,
                expectedClassLoader,
                delegate -> new ClassVisitor(Opcodes.ASM9, delegate) {
                    private int classVersion = Opcodes.V1_8;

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
                        final MethodVisitor downstream =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (!target.setOnCameraScaleChangedMethod().equals(name)
                                || !target.setOnCameraScaleChangedDescriptor().equals(descriptor)) {
                            return downstream;
                        }
                        if ((access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
                            return downstream;
                        }
                        final int capturedClassVersion = this.classVersion;
                        return new MethodVisitor(Opcodes.ASM9, downstream) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                final Label tryStart = new Label();
                                final Label tryEnd = new Label();
                                final Label catchHandler = new Label();
                                final Label skip = new Label();
                                final Label done = new Label();

                                super.visitTryCatchBlock(tryStart, tryEnd, catchHandler, THROWABLE_OWNER);
                                super.visitLabel(tryStart);
                                SlotBridgeEmitter.emitGetSlot(
                                        downstream,
                                        capturedClassVersion,
                                        OwPreviewCameraScaleCallbackBridge.ON_SET_CAMERA_SCALE_CHANGED_PROPERTY);
                                super.visitInsn(Opcodes.DUP);
                                super.visitTypeInsn(Opcodes.INSTANCEOF, BIFUNCTION_OWNER);
                                super.visitJumpInsn(Opcodes.IFEQ, skip);
                                super.visitTypeInsn(Opcodes.CHECKCAST, BIFUNCTION_OWNER);
                                super.visitVarInsn(Opcodes.ALOAD, 0);
                                super.visitVarInsn(Opcodes.ALOAD, 1);
                                super.visitMethodInsn(
                                        Opcodes.INVOKEINTERFACE,
                                        BIFUNCTION_OWNER,
                                        "apply",
                                        BIFUNCTION_APPLY_DESCRIPTOR,
                                        true);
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
                                instrumentedMethods[0]++;
                            }
                        };
                    }
                },
                () -> instrumentedMethods[0] == 1);
        if (rewritten != null) {
            matches.incrementAndGet();
        }
        return rewritten;
    }

    private boolean matchesArtifact(final ProtectionDomain protectionDomain) {
        if (expectedArtifact == null) {
            return true;
        }
        if (protectionDomain == null) {
            return false;
        }
        final CodeSource codeSource = protectionDomain.getCodeSource();
        if (codeSource == null || codeSource.getLocation() == null) {
            return false;
        }
        try {
            final Path actual =
                    Path.of(codeSource.getLocation().toURI()).toAbsolutePath().normalize();
            return actual.equals(expectedArtifact);
        } catch (final URISyntaxException | IllegalArgumentException rejected) {
            return false;
        }
    }
}
