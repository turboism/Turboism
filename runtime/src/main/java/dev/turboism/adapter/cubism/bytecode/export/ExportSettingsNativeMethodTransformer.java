package dev.turboism.adapter.cubism.bytecode.export;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.adapter.cubism.profile.CubismExportHostProfile;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Exact-owner transformer for the embedded-model Export Settings dialog of a reviewed host.
 *
 * <p>The reviewed {@code export-settings} target-class table and host profile select the owner,
 * the attach site, the gate site and the window field for one admitted build, so this class
 * declares no version range of its own.</p>
 *
 * <p>Transforms the selected owner at two bounded sites:</p>
 *
 * <ul>
 *   <li><b>content attach</b> — at the single {@code RETURN} of the private content
 *       builder {@code b()V}, injects one loader-neutral bridge call that materializes
 *       the contributed checkbox panel into the {@code JDialog} content pane;</li>
 *   <li><b>post-modal decision gate</b> — in {@code a(...)Z}, injects a cancel-cleanup
 *       call before the {@code iconst_0; ireturn} cancel pair and a decision gate at the
 *       start of the confirm path. The gate returns {@code false} (preventing native
 *       export continuation) on any rejection and otherwise falls through to the native
 *       confirm write-back byte-for-byte.</li>
 * </ul>
 *
 * <p>The injected instructions reference only bootstrap/JDK-visible APIs
 * ({@code java/lang/System}, {@code java/util/Properties}, {@code java/util/function/*},
 * {@code java/lang/Boolean}, {@code javax/swing/JDialog}, {@code java/awt/Container})
 * plus the exact verified host members of the selected owner; no
 * SDK/runtime/ASM type ever appears in transformed bytecode.</p>
 *
 * <p>Cardinality is exact and fail-closed: the content builder must contain exactly one
 * {@code RETURN} and the gate method exactly two {@code IRETURN}s preceded by
 * {@code ICONST_0}/{@code ICONST_1}. Any other shape, or a class that already carries
 * the bridge marker (idempotent retransformation), leaves the class bytes unchanged.</p>
 */
public final class ExportSettingsNativeMethodTransformer implements TargetedClassFileTransformer {

    private static final BytecodeContractTable.BytecodeContract CONTRACT =
            BytecodeContractTable.load("export-settings");
    private static final String TABLE = "export-settings";
    private static final String DIALOG_OWNER = TargetClassTable.baselineValue(TABLE, "dialogOwner");
    private static final String WINDOW_FIELD_NAME = TargetClassTable.baselineValue(TABLE, "windowFieldName");
    private static final String WINDOW_FIELD_DESCRIPTOR = TargetClassTable.uniqueValue(TABLE, "windowFieldDescriptor");
    private static final String LEGACY_WINDOW_FIELD_DESCRIPTOR =
            TargetClassTable.uniqueValue(TABLE, "legacyWindowFieldDescriptor");
    private static final String JDIALOG_METHOD_OWNER = TargetClassTable.uniqueValue(TABLE, "jdialogMethodOwner");
    private static final String LEGACY_JDIALOG_METHOD_OWNER =
            TargetClassTable.uniqueValue(TABLE, "legacyJdialogMethodOwner");
    private static final String JDIALOG_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "jdialogMethodName");
    private static final String JDIALOG_METHOD_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "jdialogMethodDescriptor");

    private final String ownerInternalName;
    private final String attachMethodName;
    private final String attachMethodDescriptor;
    private final String gateMethodName;
    private final String gateMethodDescriptor;
    private final String windowFieldName;
    private final String windowFieldDescriptor;
    private final String jdialogMethodOwner;
    private final String jdialogMethodName;
    private final String jdialogMethodDescriptor;
    private final ClassLoader expectedClassLoader;

    /**
     * Creates a new {@code ExportSettingsNativeMethodTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param attachMethodName the attach method name
     * @param attachMethodDescriptor the attach method descriptor
     * @param gateMethodName the gate method name
     * @param gateMethodDescriptor the gate method descriptor
     * @param windowFieldName the window field name
     * @param windowFieldDescriptor the window field descriptor
     * @param jdialogMethodOwner the jdialog method owner
     * @param jdialogMethodName the jdialog method name
     * @param jdialogMethodDescriptor the jdialog method descriptor
     * @param expectedClassLoader the expected class loader
     */
    public ExportSettingsNativeMethodTransformer(
            final String ownerInternalName,
            final String attachMethodName,
            final String attachMethodDescriptor,
            final String gateMethodName,
            final String gateMethodDescriptor,
            final String windowFieldName,
            final String windowFieldDescriptor,
            final String jdialogMethodOwner,
            final String jdialogMethodName,
            final String jdialogMethodDescriptor,
            final ClassLoader expectedClassLoader) {
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        this.attachMethodName = Requirements.text(attachMethodName, "attachMethodName");
        this.attachMethodDescriptor = Requirements.text(attachMethodDescriptor, "attachMethodDescriptor");
        this.gateMethodName = Requirements.text(gateMethodName, "gateMethodName");
        this.gateMethodDescriptor = Requirements.text(gateMethodDescriptor, "gateMethodDescriptor");
        this.windowFieldName = Requirements.text(windowFieldName, "windowFieldName");
        this.windowFieldDescriptor = Requirements.text(windowFieldDescriptor, "windowFieldDescriptor");
        this.jdialogMethodOwner = Requirements.text(jdialogMethodOwner, "jdialogMethodOwner");
        this.jdialogMethodName = Requirements.text(jdialogMethodName, "jdialogMethodName");
        this.jdialogMethodDescriptor = Requirements.text(jdialogMethodDescriptor, "jdialogMethodDescriptor");
        this.expectedClassLoader = Objects.requireNonNull(expectedClassLoader, "expectedClassLoader");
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
        if (!AdapterBytecode.matchesExactTarget(
                ownerInternalName, className, expectedClassLoader, loader, classfileBuffer)) {
            return null;
        }
        final boolean matchesCurrentWindow = WINDOW_FIELD_DESCRIPTOR.equals(windowFieldDescriptor)
                && JDIALOG_METHOD_OWNER.equals(jdialogMethodOwner);
        final boolean matchesLegacyWindow = LEGACY_WINDOW_FIELD_DESCRIPTOR.equals(windowFieldDescriptor)
                && LEGACY_JDIALOG_METHOD_OWNER.equals(jdialogMethodOwner);
        if (!DIALOG_OWNER.equals(ownerInternalName)
                || !WINDOW_FIELD_NAME.equals(windowFieldName)
                || !JDIALOG_METHOD_NAME.equals(jdialogMethodName)
                || !JDIALOG_METHOD_DESCRIPTOR.equals(jdialogMethodDescriptor)
                || (!matchesCurrentWindow && !matchesLegacyWindow)) {
            return null;
        }
        final boolean[] markerFound = {false};
        final boolean[] attachShape = {false};
        final boolean[] gateShape = {false};
        return AdapterBytecode.rewriteClass(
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
                        if (attachMethodName.equals(name) && attachMethodDescriptor.equals(descriptor)) {
                            return new AttachMethodVisitor(delegate, classVersion, markerFound, attachShape);
                        }
                        if (gateMethodName.equals(name) && gateMethodDescriptor.equals(descriptor)) {
                            return new GateMethodVisitor(delegate, classVersion, markerFound, gateShape);
                        }
                        return delegate;
                    }
                },
                () -> !markerFound[0] && attachShape[0] && gateShape[0]);
    }

    // ------------------------------------------------------------------
    // Attach site: end of b()V
    // ------------------------------------------------------------------

    private final class AttachMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final boolean[] markerFound;
        private final boolean[] shape;
        private boolean sawMarker;
        private boolean emitting;
        private int returns;

        private AttachMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final boolean[] markerFound,
                final boolean[] shape) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.markerFound = markerFound;
            this.shape = shape;
        }

        @Override
        public void visitLdcInsn(final Object value) {
            // The marker is the bridge property key; only an LDC present in the original
            // class bytes (a previous transformation) counts. The emitting guard keeps the
            // transformer's own emission from poisoning the marker detection of this pass.
            if (!emitting && CubismExportHostProfile.DIALOG_ATTACH_KEY.equals(value)) {
                sawMarker = true;
                markerFound[0] = true;
            }
            super.visitLdcInsn(value);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (sawMarker) {
                super.visitInsn(opcode);
                return;
            }
            if (opcode == Opcodes.RETURN) {
                returns++;
                if (returns == 1) {
                    emitAttach();
                }
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            if (!sawMarker && returns == 1) {
                shape[0] = true;
            }
            super.visitMaxs(maxStack, maxLocals);
        }

        private void emitAttach() {
            final Label tryStart = new Label();
            final Label tryEnd = new Label();
            final Label noBridge = new Label();
            final Label handler = new Label();
            final Label complete = new Label();
            emitting = true;
            try {
                super.visitTryCatchBlock(tryStart, tryEnd, handler, "java/lang/Throwable");
                super.visitLabel(tryStart);
                emitPropertyLookup(this, classVersion, CubismExportHostProfile.DIALOG_ATTACH_KEY);
            } finally {
                emitting = false;
            }
            super.visitJumpInsn(Opcodes.IFNULL, noBridge);
            super.visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/BiFunction");
            super.visitVarInsn(Opcodes.ALOAD, 0);
            super.visitVarInsn(Opcodes.ALOAD, 0);
            if (LEGACY_WINDOW_FIELD_DESCRIPTOR.equals(windowFieldDescriptor)) {
                super.visitFieldInsn(Opcodes.GETFIELD, DIALOG_OWNER, WINDOW_FIELD_NAME, LEGACY_WINDOW_FIELD_DESCRIPTOR);
            } else if (WINDOW_FIELD_DESCRIPTOR.equals(windowFieldDescriptor)) {
                super.visitFieldInsn(Opcodes.GETFIELD, DIALOG_OWNER, WINDOW_FIELD_NAME, WINDOW_FIELD_DESCRIPTOR);
            } else {
                throw new IllegalStateException("Unsupported windowFieldDescriptor: " + windowFieldDescriptor);
            }
            if (LEGACY_JDIALOG_METHOD_OWNER.equals(jdialogMethodOwner)) {
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        LEGACY_JDIALOG_METHOD_OWNER,
                        JDIALOG_METHOD_NAME,
                        JDIALOG_METHOD_DESCRIPTOR,
                        false);
            } else if (JDIALOG_METHOD_OWNER.equals(jdialogMethodOwner)) {
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        JDIALOG_METHOD_OWNER,
                        JDIALOG_METHOD_NAME,
                        JDIALOG_METHOD_DESCRIPTOR,
                        false);
            } else {
                throw new IllegalStateException("Unsupported jdialogMethodOwner: " + jdialogMethodOwner);
            }
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, "javax/swing/JDialog", "getContentPane", "()Ljava/awt/Container;", false);
            super.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    "java/util/function/BiFunction",
                    "apply",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                    true);
            super.visitInsn(Opcodes.POP);
            super.visitJumpInsn(Opcodes.GOTO, tryEnd);
            super.visitLabel(noBridge);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(tryEnd);
            super.visitJumpInsn(Opcodes.GOTO, complete);
            super.visitLabel(handler);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(complete);
        }
    }

    // ------------------------------------------------------------------
    // Gate site: cancel cleanup + confirm decision in a(...)Z
    // ------------------------------------------------------------------

    private final class GateMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final boolean[] markerFound;
        private final boolean[] shape;
        private boolean sawMarker;
        private boolean emitting;
        private boolean sawFirstIreturn;
        private boolean gatePending;
        private boolean gateEmitted;
        private boolean invalid;
        private Integer buffered;
        private int ireturnCount;

        private GateMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final boolean[] markerFound,
                final boolean[] shape) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.markerFound = markerFound;
            this.shape = shape;
        }

        @Override
        public void visitLdcInsn(final Object value) {
            // Same marker discipline as the attach site: only an LDC present in the
            // original class bytes counts; the transformer's own emission is guarded.
            if (!emitting
                    && (CubismExportHostProfile.DIALOG_CANCEL_KEY.equals(value)
                            || CubismExportHostProfile.DIALOG_DECIDE_KEY.equals(value))) {
                sawMarker = true;
                markerFound[0] = true;
                super.visitLdcInsn(value);
                return;
            }
            beforeOtherInstruction();
            super.visitLdcInsn(value);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (sawMarker) {
                super.visitInsn(opcode);
                return;
            }
            if (emitting) {
                // The transformer's own emission must never interact with the
                // buffered-constant/gate machinery: the original cancel constant is
                // still buffered while the cleanup is emitted and re-enters this
                // visitor through the property lookup.
                super.visitInsn(opcode);
                return;
            }
            if (gatePending) {
                gatePending = false;
                gateEmitted = true;
                emitGate();
            }
            if (opcode == Opcodes.IRETURN) {
                ireturnCount++;
                if (!sawFirstIreturn && ireturnCount == 1 && bufferedIs(Opcodes.ICONST_0)) {
                    // The first return must be the cancel pair: notify the bridge, then
                    // reproduce iconst_0; ireturn.
                    emitCancelCleanup();
                    super.visitInsn(Opcodes.ICONST_0);
                    super.visitInsn(Opcodes.IRETURN);
                    buffered = null;
                    sawFirstIreturn = true;
                    gatePending = true;
                    return;
                }
                if (sawFirstIreturn && ireturnCount == 2 && bufferedIs(Opcodes.ICONST_1)) {
                    // The second and final return must be the confirm pair. Reaching it
                    // implies the decision gate was emitted before this path continued.
                    super.visitInsn(Opcodes.ICONST_1);
                    super.visitInsn(Opcodes.IRETURN);
                    buffered = null;
                    return;
                }
                // Unexpected shape: reproduce the original instruction sequence exactly
                // (including any buffered constant) and fail the whole transform.
                invalid = true;
                shape[0] = false;
                if (buffered != null) {
                    super.visitInsn(buffered);
                    buffered = null;
                }
                super.visitInsn(opcode);
                return;
            }
            if (buffered != null) {
                super.visitInsn(buffered);
                buffered = null;
            }
            if (!sawFirstIreturn && opcode == Opcodes.ICONST_0) {
                buffered = opcode;
                return;
            }
            if (sawFirstIreturn && ireturnCount == 1 && opcode == Opcodes.ICONST_1) {
                buffered = opcode;
                return;
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            beforeOtherInstruction();
            super.visitVarInsn(opcode, varIndex);
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            beforeOtherInstruction();
            super.visitFieldInsn(opcode, owner, name, descriptor);
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            beforeOtherInstruction();
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            beforeOtherInstruction();
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            beforeOtherInstruction();
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            beforeOtherInstruction();
            super.visitIntInsn(opcode, operand);
        }

        @Override
        public void visitIincInsn(final int varIndex, final int increment) {
            beforeOtherInstruction();
            super.visitIincInsn(varIndex, increment);
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name,
                final String descriptor,
                final org.objectweb.asm.Handle bootstrapMethodHandle,
                final Object... bootstrapMethodArguments) {
            beforeOtherInstruction();
            super.visitInvokeDynamicInsn(name, descriptor, bootstrapMethodHandle, bootstrapMethodArguments);
        }

        @Override
        public void visitMultiANewArrayInsn(final String descriptor, final int numDimensions) {
            beforeOtherInstruction();
            super.visitMultiANewArrayInsn(descriptor, numDimensions);
        }

        @Override
        public void visitLabel(final Label label) {
            if (sawMarker) {
                super.visitLabel(label);
                return;
            }
            if (buffered != null) {
                super.visitInsn(buffered);
                buffered = null;
            }
            super.visitLabel(label);
        }

        @Override
        public void visitFrame(
                final int type, final int numLocal, final Object[] local, final int numStack, final Object[] stack) {
            if (sawMarker) {
                super.visitFrame(type, numLocal, local, numStack, stack);
                return;
            }
            if (buffered != null) {
                super.visitInsn(buffered);
                buffered = null;
            }
            super.visitFrame(type, numLocal, local, numStack, stack);
        }

        @Override
        public void visitLineNumber(final int line, final Label start) {
            if (sawMarker) {
                super.visitLineNumber(line, start);
                return;
            }
            if (buffered != null) {
                super.visitInsn(buffered);
                buffered = null;
            }
            super.visitLineNumber(line, start);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            if (!sawMarker && !invalid && sawFirstIreturn && ireturnCount == 2 && gateEmitted) {
                shape[0] = true;
            }
            super.visitMaxs(maxStack, maxLocals);
        }

        private boolean bufferedIs(final int opcode) {
            return buffered != null && buffered == opcode;
        }

        private void beforeOtherInstruction() {
            if (sawMarker) {
                return;
            }
            if (emitting) {
                // Same re-entrancy guard as {@link #visitInsn}: emission re-enters via
                // {@code emitPropertyLookup}, and the buffered original constant must
                // stay buffered until the cancel pair is reproduced.
                return;
            }
            if (gatePending) {
                gatePending = false;
                gateEmitted = true;
                emitGate();
            }
            if (buffered != null) {
                super.visitInsn(buffered);
                buffered = null;
            }
        }

        /**
         * Injected before the first {@code iconst_0; ireturn} cancel pair: notifies the
         * bridge so dialog-scoped state is removed without invoking any plugin callback.
         */
        private void emitCancelCleanup() {
            final Label tryStart = new Label();
            final Label tryEnd = new Label();
            final Label noBridge = new Label();
            final Label handler = new Label();
            final Label complete = new Label();
            emitting = true;
            try {
                super.visitTryCatchBlock(tryStart, tryEnd, handler, "java/lang/Throwable");
                super.visitLabel(tryStart);
                emitPropertyLookup(this, classVersion, CubismExportHostProfile.DIALOG_CANCEL_KEY);
                super.visitJumpInsn(Opcodes.IFNULL, noBridge);
                super.visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/Consumer");
                super.visitVarInsn(Opcodes.ALOAD, 0);
                super.visitMethodInsn(
                        Opcodes.INVOKEINTERFACE,
                        "java/util/function/Consumer",
                        "accept",
                        "(Ljava/lang/Object;)V",
                        true);
                super.visitJumpInsn(Opcodes.GOTO, tryEnd);
                super.visitLabel(noBridge);
                super.visitInsn(Opcodes.POP);
                super.visitLabel(tryEnd);
                super.visitJumpInsn(Opcodes.GOTO, complete);
                super.visitLabel(handler);
                super.visitInsn(Opcodes.POP);
                super.visitLabel(complete);
            } finally {
                emitting = false;
            }
        }

        /**
         * Injected at the start of the confirm path: asks the bridge whether native
         * export may continue. Any rejection (including a throwing bridge) returns
         * {@code false} from the modal method, preventing export continuation.
         */
        private void emitGate() {
            final Label tryStart = new Label();
            final Label tryEnd = new Label();
            final Label reject = new Label();
            final Label noBridge = new Label();
            final Label handler = new Label();
            final Label afterHandler = new Label();
            emitting = true;
            try {
                super.visitTryCatchBlock(tryStart, tryEnd, handler, "java/lang/Throwable");
                super.visitLabel(tryStart);
                emitPropertyLookup(this, classVersion, CubismExportHostProfile.DIALOG_DECIDE_KEY);
                super.visitJumpInsn(Opcodes.IFNULL, noBridge);
                super.visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/Function");
                super.visitVarInsn(Opcodes.ALOAD, 0);
                super.visitMethodInsn(
                        Opcodes.INVOKEINTERFACE,
                        "java/util/function/Function",
                        "apply",
                        "(Ljava/lang/Object;)Ljava/lang/Object;",
                        true);
                super.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Boolean");
                super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Boolean", "booleanValue", "()Z", false);
                // Every path into the native continuation below carries an empty stack:
                // false decision and throwing/null bridge all return false from the modal
                // method, and a true decision falls through with the stack untouched.
                super.visitJumpInsn(Opcodes.IFEQ, reject);
                super.visitJumpInsn(Opcodes.GOTO, afterHandler);
                super.visitLabel(reject);
                super.visitInsn(Opcodes.ICONST_0);
                super.visitInsn(Opcodes.IRETURN);
                super.visitLabel(noBridge);
                super.visitInsn(Opcodes.POP);
                super.visitJumpInsn(Opcodes.GOTO, reject);
                super.visitLabel(tryEnd);
                super.visitJumpInsn(Opcodes.GOTO, afterHandler);
                super.visitLabel(handler);
                super.visitInsn(Opcodes.POP);
                super.visitInsn(Opcodes.ICONST_0);
                super.visitInsn(Opcodes.IRETURN);
                super.visitLabel(afterHandler);
            } finally {
                emitting = false;
            }
        }
    }

    /** Loader-neutral property lookup leaving {@code [value, value]} on the stack. */
    private static void emitPropertyLookup(final MethodVisitor mv, final int classVersion, final String key) {
        SlotBridgeEmitter.emitGetSlot(mv, classVersion, key);
        mv.visitInsn(Opcodes.DUP);
    }
}
