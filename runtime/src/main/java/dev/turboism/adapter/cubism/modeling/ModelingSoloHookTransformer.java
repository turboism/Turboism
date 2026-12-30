package dev.turboism.adapter.cubism.modeling;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.BytecodeContractTable;
import dev.turboism.mapping.verification.StaticSelector;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.Objects;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Fail-closed ASM transformer weaving loader-neutral exit probes into
 * {@code CEViewContext_ModelingView#updateSoloState()} (all 21 reviewed Cubism 5.0.00–5.3.05
 * versions) and, when present on Cubism 5.3.00+, {@code setEnableApplyOpacityForSolo(Z)V} and
 * {@code setEnableApplyColorForSolo(Z)V}.
 *
 * <p>Woven bytecode invokes only {@link java.util.function.Consumer#accept(Object)} resolved
 * through {@link SlotBridgeEmitter} using {@link NativeModelingSoloBridge#ON_SOLO_STATE_UPDATED_PROPERTY},
 * keeping host bytecode strictly loader-neutral and fail-open on callback errors.</p>
 */
public final class ModelingSoloHookTransformer implements ClassFileTransformer {

    private static final String CONTRACT_ID = "modeling-solo";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    private static final String CONSUMER = "java/util/function/Consumer";
    private static final String CONSUMER_ACCEPT_DESCRIPTOR = "(Ljava/lang/Object;)V";
    private static final String THROWABLE = "java/lang/Throwable";

    private final ClassLoader expectedLoader;
    private final StaticSelector updateSoloStateSelector;
    private final StaticSelector setApplyOpacitySelector;
    private final StaticSelector setApplyColorSelector;

    /**
     * Creates a new {@code ModelingSoloHookTransformer}.
     *
     * @param expectedLoader verified host classloader
     * @param updateSoloStateSelector verified {@code CEViewContext_ModelingView#updateSoloState}
     *     selector (required on all 21 reviewed releases)
     * @param setApplyOpacitySelector optional verified {@code setEnableApplyOpacityForSolo} selector
     *     (non-null on Cubism 5.3.00+, null on 5.0.00–5.2.03)
     * @param setApplyColorSelector optional verified {@code setEnableApplyColorForSolo} selector
     *     (non-null on Cubism 5.3.00+, null on 5.0.00–5.2.03)
     */
    public ModelingSoloHookTransformer(
            final ClassLoader expectedLoader,
            final StaticSelector updateSoloStateSelector,
            final StaticSelector setApplyOpacitySelector,
            final StaticSelector setApplyColorSelector) {
        this.expectedLoader = Objects.requireNonNull(expectedLoader, "expectedLoader");
        this.updateSoloStateSelector = Objects.requireNonNull(updateSoloStateSelector, "updateSoloStateSelector");
        if ((setApplyOpacitySelector == null) != (setApplyColorSelector == null)) {
            throw new IllegalArgumentException(
                    "setApplyOpacitySelector and setApplyColorSelector must either both be present or both be null");
        }
        this.setApplyOpacitySelector = setApplyOpacitySelector;
        this.setApplyColorSelector = setApplyColorSelector;
    }

    /**
     * Returns the verified target internal class name ({@code CEViewContext_ModelingView}).
     *
     * @return target internal class name
     */
    public String targetClassName() {
        return updateSoloStateSelector.ownerInternalName();
    }

    /**
     * Returns the loaded bytecode contract backing this transformer.
     *
     * @return the verified bytecode contract
     */
    static BytecodeContractTable.BytecodeContract contract() {
        return CONTRACT;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (loader != expectedLoader
                || className == null
                || classfileBuffer == null
                || !updateSoloStateSelector.ownerInternalName().equals(className)) {
            return null;
        }
        try {
            return transformModelingView(classfileBuffer);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Fail closed: never emit partial instrumentation on an unexpected class shape.
            return null;
        }
    }

    private byte[] transformModelingView(final byte[] classfileBuffer) {
        final ClassReader analyzer = AdapterBytecode.newClassReader(classfileBuffer);
        if (!updateSoloStateSelector.ownerInternalName().equals(analyzer.getClassName())) {
            return null;
        }
        final boolean expectDisplayControls = setApplyOpacitySelector != null && setApplyColorSelector != null;
        final boolean[] updateMatched = {false};
        final boolean[] updateAccessOk = {false};
        final int[] updateReturns = {0};
        final boolean[] opacityMatched = {false};
        final boolean[] opacityAccessOk = {false};
        final int[] opacityReturns = {0};
        final boolean[] colorMatched = {false};
        final boolean[] colorAccessOk = {false};
        final int[] colorReturns = {0};

        analyzer.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (matches(updateSoloStateSelector, name, descriptor)) {
                            updateMatched[0] = true;
                            updateAccessOk[0] = matchesAccess(access, updateSoloStateSelector);
                            return countReturns(updateReturns);
                        }
                        if (expectDisplayControls && matches(setApplyOpacitySelector, name, descriptor)) {
                            opacityMatched[0] = true;
                            opacityAccessOk[0] = matchesAccess(access, setApplyOpacitySelector);
                            return countReturns(opacityReturns);
                        }
                        if (expectDisplayControls && matches(setApplyColorSelector, name, descriptor)) {
                            colorMatched[0] = true;
                            colorAccessOk[0] = matchesAccess(access, setApplyColorSelector);
                            return countReturns(colorReturns);
                        }
                        return null;
                    }
                },
                0);

        if (!updateMatched[0] || !updateAccessOk[0] || updateReturns[0] == 0) {
            return null;
        }
        if (expectDisplayControls
                && (!opacityMatched[0]
                        || !opacityAccessOk[0]
                        || opacityReturns[0] == 0
                        || !colorMatched[0]
                        || !colorAccessOk[0]
                        || colorReturns[0] == 0)) {
            return null;
        }

        final ClassReader reader = AdapterBytecode.newClassReader(classfileBuffer);
        final ClassWriter writer = AdapterBytecode.newFrameWriter(reader, expectedLoader);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, writer) {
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
                        final boolean shouldHook = matches(updateSoloStateSelector, name, descriptor)
                                || (expectDisplayControls
                                        && (matches(setApplyOpacitySelector, name, descriptor)
                                                || matches(setApplyColorSelector, name, descriptor)));
                        if (!shouldHook) {
                            return delegate;
                        }
                        return new MethodVisitor(Opcodes.ASM9, delegate) {
                            @Override
                            public void visitInsn(final int opcode) {
                                if (opcode == Opcodes.RETURN) {
                                    emitExitHook(delegate, classVersion);
                                }
                                super.visitInsn(opcode);
                            }
                        };
                    }
                },
                ClassReader.EXPAND_FRAMES);

        final byte[] candidate = writer.toByteArray();
        return verifyReadable(candidate, updateSoloStateSelector.ownerInternalName()) ? candidate : null;
    }

    private static void emitExitHook(final MethodVisitor mv, final int classVersion) {
        final Label tryStart = new Label();
        final Label tryEnd = new Label();
        final Label catchStart = new Label();
        final Label skip = new Label();
        final Label done = new Label();

        mv.visitTryCatchBlock(tryStart, tryEnd, catchStart, THROWABLE);
        mv.visitLabel(tryStart);
        SlotBridgeEmitter.emitTypedConsult(
                mv, classVersion, NativeModelingSoloBridge.ON_SOLO_STATE_UPDATED_PROPERTY, CONSUMER, skip);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, CONSUMER, "accept", CONSUMER_ACCEPT_DESCRIPTOR, true);
        mv.visitJumpInsn(Opcodes.GOTO, tryEnd);
        mv.visitLabel(skip);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(tryEnd);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(catchStart);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(done);
    }

    private static MethodVisitor countReturns(final int[] counter) {
        return new MethodVisitor(Opcodes.ASM9) {
            @Override
            public void visitInsn(final int opcode) {
                if (opcode == Opcodes.RETURN) {
                    counter[0]++;
                }
            }
        };
    }

    private static boolean matches(final StaticSelector selector, final String name, final String descriptor) {
        return selector != null
                && selector.memberName().equals(name)
                && selector.descriptor().equals(descriptor);
    }

    private static boolean matchesAccess(final int access, final StaticSelector selector) {
        return (access & selector.requiredAccessFlags()) == selector.requiredAccessFlags()
                && (access & selector.forbiddenAccessFlags()) == 0;
    }

    private static boolean verifyReadable(final byte[] candidate, final String expectedOwner) {
        final ClassReader check = AdapterBytecode.newClassReader(candidate);
        return expectedOwner.equals(check.getClassName());
    }
}
