package dev.turboism.adapter.cubism.bytecode.ui;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.weaving.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.weaving.TargetedClassFileTransformer;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.ui.overlay.NativeCanvasOverlayBridge;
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
 * Exact-selector ASM transformer weaving the event-driven canvas overlay hooks into Cubism's
 * modeling view and action manager.
 *
 * <ul>
 *   <li>{@code CEViewContext_ModelingView.updateScene(a)V}: invokes the
 *       {@link NativeCanvasOverlayBridge#UPDATE_SCENE_PROPERTY} {@code BiConsumer(this, gl)}
 *       before every normal {@code RETURN} so overlay scene-graph entities synchronize in the
 *       same frame.</li>
 *   <li>{@code CEViewContext_ModelingView.keyPressed(N)V}: invokes the
 *       {@link NativeCanvasOverlayBridge#KEY_PRESSED_PROPERTY} {@code BiPredicate(this, pack)}
 *       at method entry and returns early when consumed.</li>
 *   <li>{@code CEActionManager.mouseAction(N)V}: invokes the
 *       {@link NativeCanvasOverlayBridge#MOUSE_ACTION_PROPERTY} {@code BiPredicate(this, pack)}
 *       at method entry and returns early when consumed.</li>
 * </ul>
 *
 * <p>Woven bytecode is strictly loader-neutral: it uses only JDK functional interfaces via
 * {@link SlotBridgeEmitter} and contains zero {@code dev/turboism/**} references. Any callback
 * error fails open and is reported through {@link NativeCanvasOverlayBridge#FAILURE_PROPERTY}.</p>
 */
public class CanvasOverlayHookTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "canvas-overlay";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String UPDATE_SCENE_PROPERTY = NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY;
    static final String MOUSE_ACTION_PROPERTY = NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY;
    static final String KEY_PRESSED_PROPERTY = NativeCanvasOverlayBridge.KEY_PRESSED_PROPERTY;
    static final String FAILURE_PROPERTY = NativeCanvasOverlayBridge.FAILURE_PROPERTY;

    private static final String BICONSUMER = "java/util/function/BiConsumer";
    private static final String BIPREDICATE = "java/util/function/BiPredicate";
    private static final String CONSUMER = "java/util/function/Consumer";
    private static final String THROWABLE = "java/lang/Throwable";
    private static final String BICONSUMER_ACCEPT_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String BIPREDICATE_TEST_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)Z";
    private static final String CONSUMER_ACCEPT_DESCRIPTOR = "(Ljava/lang/Object;)V";

    private final ClassLoader expectedLoader;
    private final StaticSelector updateSceneSelector;
    private final StaticSelector keyPressedSelector;
    private final StaticSelector mouseActionSelector;

    /**
     * Creates a new {@code CanvasOverlayHookTransformer}.
     *
     * @param expectedLoader verified host classloader
     * @param updateSceneSelector verified {@code CEViewContext_ModelingView.updateScene} selector
     * @param keyPressedSelector verified {@code CEViewContext_ModelingView.keyPressed} selector
     * @param mouseActionSelector verified {@code CEActionManager.mouseAction} selector
     */
    public CanvasOverlayHookTransformer(
            final ClassLoader expectedLoader,
            final StaticSelector updateSceneSelector,
            final StaticSelector keyPressedSelector,
            final StaticSelector mouseActionSelector) {
        this.expectedLoader = Objects.requireNonNull(expectedLoader, "expectedLoader");
        this.updateSceneSelector = Objects.requireNonNull(updateSceneSelector, "updateSceneSelector");
        this.keyPressedSelector = Objects.requireNonNull(keyPressedSelector, "keyPressedSelector");
        this.mouseActionSelector = Objects.requireNonNull(mouseActionSelector, "mouseActionSelector");
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.copyOf(
                java.util.List.of(updateSceneSelector.ownerInternalName(), mouseActionSelector.ownerInternalName()));
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (loader != expectedLoader || className == null) {
            return null;
        }
        final boolean isModelingView = className.equals(updateSceneSelector.ownerInternalName())
                && className.equals(keyPressedSelector.ownerInternalName());
        final boolean isActionManager = className.equals(mouseActionSelector.ownerInternalName());
        if (!isModelingView && !isActionManager) {
            return null;
        }
        try {
            if (isModelingView) {
                return transformModelingView(classfileBuffer);
            }
            return transformActionManager(classfileBuffer);
        } catch (RuntimeException | Error failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            // Fail closed: an unexpected host class shape never yields partial instrumentation.
            return null;
        }
    }

    private byte[] transformModelingView(final byte[] classfileBuffer) {
        final ClassReader analyzer = AdapterBytecode.newClassReader(classfileBuffer);
        if (!updateSceneSelector.ownerInternalName().equals(analyzer.getClassName())) {
            return null;
        }
        final boolean[] updateMatched = {false};
        final boolean[] updateAccessOk = {false};
        final int[] updateMaxLocals = {-1};
        final int[] updateReturns = {0};
        final boolean[] keyMatched = {false};
        final boolean[] keyAccessOk = {false};
        final int[] keyMaxLocals = {-1};

        analyzer.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (updateSceneSelector.memberName().equals(name)
                                && updateSceneSelector.descriptor().equals(descriptor)) {
                            updateMatched[0] = true;
                            updateAccessOk[0] = matchesAccess(access, updateSceneSelector);
                            return new MethodVisitor(Opcodes.ASM9) {
                                @Override
                                public void visitInsn(final int opcode) {
                                    if (opcode == Opcodes.RETURN) {
                                        updateReturns[0]++;
                                    }
                                }

                                @Override
                                public void visitMaxs(final int maxStack, final int maxLocals) {
                                    updateMaxLocals[0] = maxLocals;
                                }
                            };
                        }
                        if (keyPressedSelector.memberName().equals(name)
                                && keyPressedSelector.descriptor().equals(descriptor)) {
                            keyMatched[0] = true;
                            keyAccessOk[0] = matchesAccess(access, keyPressedSelector);
                            return new MethodVisitor(Opcodes.ASM9) {
                                @Override
                                public void visitMaxs(final int maxStack, final int maxLocals) {
                                    keyMaxLocals[0] = maxLocals;
                                }
                            };
                        }
                        return null;
                    }
                },
                0);

        if (!updateMatched[0]
                || !updateAccessOk[0]
                || updateMaxLocals[0] < 2
                || updateReturns[0] == 0
                || !keyMatched[0]
                || !keyAccessOk[0]
                || keyMaxLocals[0] < 2) {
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
                        if (updateSceneSelector.memberName().equals(name)
                                && updateSceneSelector.descriptor().equals(descriptor)) {
                            return new MethodVisitor(Opcodes.ASM9, delegate) {
                                @Override
                                public void visitInsn(final int opcode) {
                                    if (opcode == Opcodes.RETURN) {
                                        emitBiConsumerCall(
                                                delegate, classVersion, UPDATE_SCENE_PROPERTY, updateMaxLocals[0]);
                                    }
                                    super.visitInsn(opcode);
                                }
                            };
                        }
                        if (keyPressedSelector.memberName().equals(name)
                                && keyPressedSelector.descriptor().equals(descriptor)) {
                            return new MethodVisitor(Opcodes.ASM9, delegate) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    emitBiPredicateShortCircuit(
                                            delegate, classVersion, KEY_PRESSED_PROPERTY, keyMaxLocals[0]);
                                }
                            };
                        }
                        return delegate;
                    }
                },
                ClassReader.EXPAND_FRAMES);

        final byte[] candidate = writer.toByteArray();
        return verifyReadable(candidate, updateSceneSelector.ownerInternalName()) ? candidate : null;
    }

    private byte[] transformActionManager(final byte[] classfileBuffer) {
        final ClassReader analyzer = AdapterBytecode.newClassReader(classfileBuffer);
        if (!mouseActionSelector.ownerInternalName().equals(analyzer.getClassName())) {
            return null;
        }
        final boolean[] mouseMatched = {false};
        final boolean[] mouseAccessOk = {false};
        final int[] mouseMaxLocals = {-1};

        analyzer.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (mouseActionSelector.memberName().equals(name)
                                && mouseActionSelector.descriptor().equals(descriptor)) {
                            mouseMatched[0] = true;
                            mouseAccessOk[0] = matchesAccess(access, mouseActionSelector);
                            return new MethodVisitor(Opcodes.ASM9) {
                                @Override
                                public void visitMaxs(final int maxStack, final int maxLocals) {
                                    mouseMaxLocals[0] = maxLocals;
                                }
                            };
                        }
                        return null;
                    }
                },
                0);

        if (!mouseMatched[0] || !mouseAccessOk[0] || mouseMaxLocals[0] < 2) {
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
                        if (mouseActionSelector.memberName().equals(name)
                                && mouseActionSelector.descriptor().equals(descriptor)) {
                            return new MethodVisitor(Opcodes.ASM9, delegate) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    emitBiPredicateShortCircuit(
                                            delegate, classVersion, MOUSE_ACTION_PROPERTY, mouseMaxLocals[0]);
                                }
                            };
                        }
                        return delegate;
                    }
                },
                ClassReader.EXPAND_FRAMES);

        final byte[] candidate = writer.toByteArray();
        return verifyReadable(candidate, mouseActionSelector.ownerInternalName()) ? candidate : null;
    }

    /** Emits fail-open {@code BiConsumer.accept(this, arg1)} before returning from {@code updateScene}. */
    private static void emitBiConsumerCall(
            final MethodVisitor out, final int classVersion, final String propertyKey, final int tempSlot) {
        final Label tryStart = new Label();
        final Label tryEnd = new Label();
        final Label catchHandler = new Label();
        final Label cbMissing = new Label();
        final Label complete = new Label();

        out.visitTryCatchBlock(tryStart, tryEnd, catchHandler, THROWABLE);
        out.visitLabel(tryStart);

        SlotBridgeEmitter.emitGetSlot(out, classVersion, propertyKey);
        out.visitTypeInsn(Opcodes.CHECKCAST, BICONSUMER);
        out.visitInsn(Opcodes.DUP);
        out.visitJumpInsn(Opcodes.IFNULL, cbMissing);
        out.visitVarInsn(Opcodes.ALOAD, 0);
        out.visitVarInsn(Opcodes.ALOAD, 1);
        out.visitMethodInsn(Opcodes.INVOKEINTERFACE, BICONSUMER, "accept", BICONSUMER_ACCEPT_DESCRIPTOR, true);
        out.visitJumpInsn(Opcodes.GOTO, tryEnd);

        out.visitLabel(cbMissing);
        out.visitInsn(Opcodes.POP);
        out.visitLabel(tryEnd);
        out.visitJumpInsn(Opcodes.GOTO, complete);

        emitFailureHandler(out, classVersion, catchHandler, complete, tempSlot);
        out.visitLabel(complete);
    }

    /**
     * Emits fail-open {@code if (BiPredicate.test(this, arg1)) return;} at method entry.
     */
    private static void emitBiPredicateShortCircuit(
            final MethodVisitor out, final int classVersion, final String propertyKey, final int tempSlot) {
        final Label tryStart = new Label();
        final Label tryEnd = new Label();
        final Label catchHandler = new Label();
        final Label cbMissing = new Label();
        final Label passThrough = new Label();

        out.visitTryCatchBlock(tryStart, tryEnd, catchHandler, THROWABLE);
        out.visitLabel(tryStart);

        SlotBridgeEmitter.emitGetSlot(out, classVersion, propertyKey);
        out.visitTypeInsn(Opcodes.CHECKCAST, BIPREDICATE);
        out.visitInsn(Opcodes.DUP);
        out.visitJumpInsn(Opcodes.IFNULL, cbMissing);
        out.visitVarInsn(Opcodes.ALOAD, 0);
        out.visitVarInsn(Opcodes.ALOAD, 1);
        out.visitMethodInsn(Opcodes.INVOKEINTERFACE, BIPREDICATE, "test", BIPREDICATE_TEST_DESCRIPTOR, true);
        out.visitJumpInsn(Opcodes.IFEQ, tryEnd);
        out.visitInsn(Opcodes.RETURN);

        out.visitLabel(cbMissing);
        out.visitInsn(Opcodes.POP);
        out.visitLabel(tryEnd);
        out.visitJumpInsn(Opcodes.GOTO, passThrough);

        emitFailureHandler(out, classVersion, catchHandler, passThrough, tempSlot);
        out.visitLabel(passThrough);
    }

    private static void emitFailureHandler(
            final MethodVisitor out,
            final int classVersion,
            final Label catchHandler,
            final Label complete,
            final int tempSlot) {
        final Label diagStart = new Label();
        final Label diagEnd = new Label();
        final Label diagMissing = new Label();
        final Label diagHandler = new Label();

        out.visitTryCatchBlock(diagStart, diagEnd, diagHandler, THROWABLE);
        out.visitLabel(catchHandler);
        out.visitVarInsn(Opcodes.ASTORE, tempSlot);
        out.visitLabel(diagStart);
        SlotBridgeEmitter.emitGetSlot(out, classVersion, FAILURE_PROPERTY);
        out.visitTypeInsn(Opcodes.CHECKCAST, CONSUMER);
        out.visitInsn(Opcodes.DUP);
        out.visitJumpInsn(Opcodes.IFNULL, diagMissing);
        out.visitVarInsn(Opcodes.ALOAD, tempSlot);
        out.visitMethodInsn(Opcodes.INVOKEINTERFACE, CONSUMER, "accept", CONSUMER_ACCEPT_DESCRIPTOR, true);
        out.visitJumpInsn(Opcodes.GOTO, diagEnd);
        out.visitLabel(diagMissing);
        out.visitInsn(Opcodes.POP);
        out.visitLabel(diagEnd);
        out.visitJumpInsn(Opcodes.GOTO, complete);
        out.visitLabel(diagHandler);
        out.visitInsn(Opcodes.POP);
    }

    private static boolean verifyReadable(final byte[] candidate, final String expectedOwner) {
        final ClassReader reader = AdapterBytecode.newClassReader(candidate);
        if (!expectedOwner.equals(reader.getClassName())) {
            return false;
        }
        reader.accept(new ClassVisitor(Opcodes.ASM9) {}, ClassReader.EXPAND_FRAMES);
        return true;
    }

    private static boolean matchesAccess(final int access, final StaticSelector selector) {
        return (access & selector.requiredAccessFlags()) == selector.requiredAccessFlags()
                && (access & selector.forbiddenAccessFlags()) == 0;
    }
}
