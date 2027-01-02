package dev.turboism.adapter.cubism.modeling;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.weaving.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.weaving.TargetedClassFileTransformer;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.contract.StaticSelector;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Fail-closed ASM transformer weaving loader-neutral entry baseline probes and exit update probes
 * into {@code CEViewContext_ModelingView}:
 * <ul>
 *   <li>{@code updateSoloState()V} (all 21 reviewed Cubism 5.0.00–5.3.05 versions): exit probe</li>
 *   <li>{@code setSolo(Z)V} (all 21 reviewed versions): entry baseline probe</li>
 *   <li>{@code setSoloMaskColor(CColor)V} (all 21 reviewed versions): entry baseline + exit probe</li>
 *   <li>{@code setEnableApplyOpacityForSolo(Z)V} and {@code setEnableApplyColorForSolo(Z)V}
 *       (Cubism 5.3.00+): entry baseline + exit probe</li>
 * </ul>
 *
 * <p>Woven bytecode invokes only {@link java.util.function.Consumer#accept(Object)} resolved
 * through {@link SlotBridgeEmitter} using
 * {@link NativeModelingSoloBridge#ON_SOLO_STATE_BEFORE_UPDATE_PROPERTY} and
 * {@link NativeModelingSoloBridge#ON_SOLO_STATE_UPDATED_PROPERTY}, keeping host bytecode strictly
 * loader-neutral and fail-open on callback errors.</p>
 */
public final class ModelingSoloHookTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "modeling-solo";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    private static final String CONSUMER = "java/util/function/Consumer";
    private static final String CONSUMER_ACCEPT_DESCRIPTOR = "(Ljava/lang/Object;)V";
    private static final String THROWABLE = "java/lang/Throwable";

    private final ClassLoader expectedLoader;
    private final StaticSelector updateSoloStateSelector;
    private final StaticSelector setSoloSelector;
    private final StaticSelector setSoloMaskColorSelector;
    private final StaticSelector setApplyOpacitySelector;
    private final StaticSelector setApplyColorSelector;

    /**
     * Creates a new {@code ModelingSoloHookTransformer}.
     *
     * @param expectedLoader verified host classloader
     * @param updateSoloStateSelector verified {@code CEViewContext_ModelingView#updateSoloState}
     *     selector (required on all 21 reviewed releases)
     * @param setSoloSelector verified {@code CEViewContext_ModelingView#setSolo} selector
     *     (required on all 21 reviewed releases)
     * @param setSoloMaskColorSelector verified {@code CEViewContext_ModelingView#setSoloMaskColor}
     *     selector (required on all 21 reviewed releases)
     * @param setApplyOpacitySelector optional verified {@code setEnableApplyOpacityForSolo} selector
     *     (non-null on Cubism 5.3.00+, null on 5.0.00–5.2.03)
     * @param setApplyColorSelector optional verified {@code setEnableApplyColorForSolo} selector
     *     (non-null on Cubism 5.3.00+, null on 5.0.00–5.2.03)
     */
    public ModelingSoloHookTransformer(
            final ClassLoader expectedLoader,
            final StaticSelector updateSoloStateSelector,
            final StaticSelector setSoloSelector,
            final StaticSelector setSoloMaskColorSelector,
            final StaticSelector setApplyOpacitySelector,
            final StaticSelector setApplyColorSelector) {
        this.expectedLoader = Objects.requireNonNull(expectedLoader, "expectedLoader");
        this.updateSoloStateSelector = Objects.requireNonNull(updateSoloStateSelector, "updateSoloStateSelector");
        this.setSoloSelector = Objects.requireNonNull(setSoloSelector, "setSoloSelector");
        this.setSoloMaskColorSelector = Objects.requireNonNull(setSoloMaskColorSelector, "setSoloMaskColorSelector");
        if ((setApplyOpacitySelector == null) != (setApplyColorSelector == null)) {
            throw new IllegalArgumentException(
                    "setApplyOpacitySelector and setApplyColorSelector must either both be present or both be null");
        }
        final String owner = updateSoloStateSelector.ownerInternalName();
        requireSameOwner(owner, setSoloSelector, "setSoloSelector");
        requireSameOwner(owner, setSoloMaskColorSelector, "setSoloMaskColorSelector");
        if (setApplyOpacitySelector != null) {
            requireSameOwner(owner, setApplyOpacitySelector, "setApplyOpacitySelector");
            requireSameOwner(owner, setApplyColorSelector, "setApplyColorSelector");
        }
        this.setApplyOpacitySelector = setApplyOpacitySelector;
        this.setApplyColorSelector = setApplyColorSelector;
    }

    private static void requireSameOwner(final String expectedOwner, final StaticSelector selector, final String name) {
        if (!expectedOwner.equals(selector.ownerInternalName())) {
            throw new IllegalArgumentException(
                    name + " owner mismatch: expected " + expectedOwner + ", got " + selector.ownerInternalName());
        }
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
    public Set<String> targetInternalNames() {
        return Set.of(updateSoloStateSelector.ownerInternalName());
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
        final boolean[] setSoloMatched = {false};
        final boolean[] setSoloAccessOk = {false};
        final int[] setSoloReturns = {0};
        final boolean[] maskColorMatched = {false};
        final boolean[] maskColorAccessOk = {false};
        final int[] maskColorReturns = {0};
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
                        if (matches(setSoloSelector, name, descriptor)) {
                            setSoloMatched[0] = true;
                            setSoloAccessOk[0] = matchesAccess(access, setSoloSelector);
                            return countReturns(setSoloReturns);
                        }
                        if (matches(setSoloMaskColorSelector, name, descriptor)) {
                            maskColorMatched[0] = true;
                            maskColorAccessOk[0] = matchesAccess(access, setSoloMaskColorSelector);
                            return countReturns(maskColorReturns);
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

        if (!updateMatched[0]
                || !updateAccessOk[0]
                || updateReturns[0] == 0
                || !setSoloMatched[0]
                || !setSoloAccessOk[0]
                || setSoloReturns[0] == 0
                || !maskColorMatched[0]
                || !maskColorAccessOk[0]
                || maskColorReturns[0] == 0) {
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
                        final boolean isDisplayControl = expectDisplayControls
                                && (matches(setApplyOpacitySelector, name, descriptor)
                                        || matches(setApplyColorSelector, name, descriptor));
                        final boolean isMaskColor = matches(setSoloMaskColorSelector, name, descriptor);
                        final boolean weaveEntry =
                                matches(setSoloSelector, name, descriptor) || isMaskColor || isDisplayControl;
                        final boolean weaveExit =
                                matches(updateSoloStateSelector, name, descriptor) || isMaskColor || isDisplayControl;
                        if (!weaveEntry && !weaveExit) {
                            return delegate;
                        }
                        return new MethodVisitor(Opcodes.ASM9, delegate) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                if (weaveEntry) {
                                    emitHook(
                                            delegate,
                                            classVersion,
                                            NativeModelingSoloBridge.ON_SOLO_STATE_BEFORE_UPDATE_PROPERTY);
                                }
                            }

                            @Override
                            public void visitInsn(final int opcode) {
                                if (weaveExit && opcode == Opcodes.RETURN) {
                                    emitHook(
                                            delegate,
                                            classVersion,
                                            NativeModelingSoloBridge.ON_SOLO_STATE_UPDATED_PROPERTY);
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

    private static void emitHook(final MethodVisitor mv, final int classVersion, final String propertyKey) {
        final Label tryStart = new Label();
        final Label tryEnd = new Label();
        final Label catchStart = new Label();
        final Label skip = new Label();
        final Label done = new Label();

        mv.visitTryCatchBlock(tryStart, tryEnd, catchStart, THROWABLE);
        mv.visitLabel(tryStart);
        SlotBridgeEmitter.emitTypedConsult(mv, classVersion, propertyKey, CONSUMER, skip);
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
