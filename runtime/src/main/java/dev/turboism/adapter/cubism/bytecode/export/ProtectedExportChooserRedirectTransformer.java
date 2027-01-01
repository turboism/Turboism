package dev.turboism.adapter.cubism.bytecode.export;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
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
 * Exact-owner transformer redirecting the native export chooser result on
 * {@code com/live2d/cubism/doc/model/exporter/b} while an armed protected-export
 * session is active.
 *
 * <p>Two bounded sites, each immediately after the private chooser call so the picked
 * {@code File} on the stack is rewritten before the exporter consumes it:</p>
 *
 * <ul>
 *   <li>{@code b(V, CModelSource, Function2)Z} — after the {@code a(V,String)File} pick
 *       (the moc3 export path);</li>
 *   <li>{@code c(V, CModelSource, Function2)Z} — after the {@code a(String,boolean,V)File}
 *       pick (the save-gated export path), so no armed export can bypass staging.</li>
 * </ul>
 *
 * <p>The injected sequence is pure stack manipulation (no new locals): it reads the
 * {@link CubismExportHostProfile#CHOOSER_REDIRECT_KEY} callback from {@link System}
 * properties, substitutes its result for the picked file, treats a {@code null} result
 * exactly like a dismissed chooser, and produces {@code null} on any callback failure so
 * a broken redirect can never write to the user's real destination. With no callback
 * installed the pick passes through untouched and native export is byte-identical.</p>
 *
 * <p>Cardinality is exact and fail-closed: each method must contain exactly one matching
 * chooser call. Any other shape, or a class that already carries the redirect marker,
 * leaves the class bytes unchanged.</p>
 */
public final class ProtectedExportChooserRedirectTransformer implements TargetedClassFileTransformer {

    /** Reviewed bytecode contract covering the Export Settings and Protected Export transformers. */
    public static final String CONTRACT_ID = "protected-export-ingress";

    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    private final String ownerInternalName;
    private final String exportEntryMethod;
    private final String exportEntryDescriptor;
    private final String moc3HostMethod;
    private final String moc3HostDescriptor;
    private final String moc3ChooserName;
    private final String moc3ChooserDescriptor;
    private final String gatedHostMethod;
    private final String gatedHostDescriptor;
    private final String gatedChooserName;
    private final String gatedChooserDescriptor;
    private final ClassLoader expectedClassLoader;

    /**
     * Creates a new {@code ProtectedExportChooserRedirectTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param exportEntryMethod the export entry method
     * @param exportEntryDescriptor the export entry descriptor
     * @param moc3HostMethod the moc3 host method
     * @param moc3HostDescriptor the moc3 host descriptor
     * @param moc3ChooserName the moc3 chooser name
     * @param moc3ChooserDescriptor the moc3 chooser descriptor
     * @param gatedHostMethod the gated host method
     * @param gatedHostDescriptor the gated host descriptor
     * @param gatedChooserName the gated chooser name
     * @param gatedChooserDescriptor the gated chooser descriptor
     * @param expectedClassLoader the expected class loader
     */
    public ProtectedExportChooserRedirectTransformer(
            final String ownerInternalName,
            final String exportEntryMethod,
            final String exportEntryDescriptor,
            final String moc3HostMethod,
            final String moc3HostDescriptor,
            final String moc3ChooserName,
            final String moc3ChooserDescriptor,
            final String gatedHostMethod,
            final String gatedHostDescriptor,
            final String gatedChooserName,
            final String gatedChooserDescriptor,
            final ClassLoader expectedClassLoader) {
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        this.exportEntryMethod = Requirements.text(exportEntryMethod, "exportEntryMethod");
        this.exportEntryDescriptor = Requirements.text(exportEntryDescriptor, "exportEntryDescriptor");
        this.moc3HostMethod = Requirements.text(moc3HostMethod, "moc3HostMethod");
        this.moc3HostDescriptor = Requirements.text(moc3HostDescriptor, "moc3HostDescriptor");
        this.moc3ChooserName = Requirements.text(moc3ChooserName, "moc3ChooserName");
        this.moc3ChooserDescriptor = Requirements.text(moc3ChooserDescriptor, "moc3ChooserDescriptor");
        this.gatedHostMethod = Requirements.text(gatedHostMethod, "gatedHostMethod");
        this.gatedHostDescriptor = Requirements.text(gatedHostDescriptor, "gatedHostDescriptor");
        this.gatedChooserName = Requirements.text(gatedChooserName, "gatedChooserName");
        this.gatedChooserDescriptor = Requirements.text(gatedChooserDescriptor, "gatedChooserDescriptor");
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
        final boolean[] markerFound = {false};
        final boolean[] entryShape = {false};
        final boolean[] moc3Shape = {false};
        final boolean[] gatedShape = {false};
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
                        if (exportEntryMethod.equals(name) && exportEntryDescriptor.equals(descriptor)) {
                            return new EntrySettlementMethodVisitor(delegate, classVersion, markerFound, entryShape);
                        }
                        if (moc3HostMethod.equals(name) && moc3HostDescriptor.equals(descriptor)) {
                            return new RedirectMethodVisitor(
                                    delegate,
                                    classVersion,
                                    markerFound,
                                    moc3Shape,
                                    moc3ChooserName,
                                    moc3ChooserDescriptor);
                        }
                        if (gatedHostMethod.equals(name) && gatedHostDescriptor.equals(descriptor)) {
                            return new RedirectMethodVisitor(
                                    delegate,
                                    classVersion,
                                    markerFound,
                                    gatedShape,
                                    gatedChooserName,
                                    gatedChooserDescriptor);
                        }
                        return delegate;
                    }
                },
                () -> !markerFound[0] && entryShape[0] && moc3Shape[0] && gatedShape[0]);
    }

    private static boolean isBridgeMarker(final Object value) {
        return SlotBridgeEmitter.matchesSlotLdc(value, CubismExportHostProfile.CHOOSER_REDIRECT_KEY)
                || SlotBridgeEmitter.matchesSlotLdc(value, CubismExportHostProfile.EXPORT_SETTLE_KEY);
    }

    private static void emitSettleVoidReturn(final MethodVisitor mv, final int classVersion) {
        final Label skip = new Label();
        final Label done = new Label();
        SlotBridgeEmitter.emitGetSlot(mv, classVersion, CubismExportHostProfile.EXPORT_SETTLE_KEY);
        mv.visitInsn(Opcodes.DUP);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, "java/util/function/BiConsumer");
        mv.visitJumpInsn(Opcodes.IFEQ, skip);
        mv.visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/BiConsumer");
        mv.visitFieldInsn(Opcodes.GETSTATIC, "java/lang/Boolean", "FALSE", "Ljava/lang/Boolean;");
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(
                Opcodes.INVOKEINTERFACE,
                "java/util/function/BiConsumer",
                "accept",
                "(Ljava/lang/Object;Ljava/lang/Object;)V",
                true);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(skip);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(done);
    }

    private static void emitSettleBooleanReturn(final MethodVisitor mv, final int classVersion) {
        final Label skip = new Label();
        final Label done = new Label();
        mv.visitInsn(Opcodes.DUP);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Boolean", "valueOf", "(Z)Ljava/lang/Boolean;", false);
        SlotBridgeEmitter.emitGetSlot(mv, classVersion, CubismExportHostProfile.EXPORT_SETTLE_KEY);
        mv.visitInsn(Opcodes.DUP);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, "java/util/function/BiConsumer");
        mv.visitJumpInsn(Opcodes.IFEQ, skip);
        mv.visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/BiConsumer");
        mv.visitInsn(Opcodes.SWAP);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(
                Opcodes.INVOKEINTERFACE,
                "java/util/function/BiConsumer",
                "accept",
                "(Ljava/lang/Object;Ljava/lang/Object;)V",
                true);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(skip);
        mv.visitInsn(Opcodes.POP2);
        mv.visitLabel(done);
    }

    private static void emitSettleThrowable(final MethodVisitor mv, final int classVersion) {
        final Label skip = new Label();
        final Label done = new Label();
        mv.visitInsn(Opcodes.DUP);
        SlotBridgeEmitter.emitGetSlot(mv, classVersion, CubismExportHostProfile.EXPORT_SETTLE_KEY);
        mv.visitInsn(Opcodes.DUP);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, "java/util/function/BiConsumer");
        mv.visitJumpInsn(Opcodes.IFEQ, skip);
        mv.visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/BiConsumer");
        mv.visitInsn(Opcodes.SWAP);
        mv.visitFieldInsn(Opcodes.GETSTATIC, "java/lang/Boolean", "FALSE", "Ljava/lang/Boolean;");
        mv.visitInsn(Opcodes.SWAP);
        mv.visitMethodInsn(
                Opcodes.INVOKEINTERFACE,
                "java/util/function/BiConsumer",
                "accept",
                "(Ljava/lang/Object;Ljava/lang/Object;)V",
                true);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(skip);
        mv.visitInsn(Opcodes.POP2);
        mv.visitLabel(done);
    }

    private static final class EntrySettlementMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final boolean[] markerFound;
        private final boolean[] shape;
        private final Label methodStart = new Label();
        private final Label methodEnd = new Label();
        private final Label throwHandler = new Label();
        private boolean sawMarker;
        private boolean emitting;
        private boolean sawReturn;

        private EntrySettlementMethodVisitor(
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
        public void visitCode() {
            super.visitCode();
            super.visitLabel(methodStart);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            if (!emitting && isBridgeMarker(value)) {
                sawMarker = true;
                markerFound[0] = true;
            }
            super.visitLdcInsn(value);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (!sawMarker && !emitting && opcode == Opcodes.RETURN) {
                sawReturn = true;
                emitting = true;
                try {
                    emitSettleVoidReturn(mv, classVersion);
                } finally {
                    emitting = false;
                }
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            if (!sawMarker && sawReturn) {
                emitting = true;
                try {
                    super.visitLabel(methodEnd);
                    super.visitLabel(throwHandler);
                    emitSettleThrowable(mv, classVersion);
                    super.visitInsn(Opcodes.ATHROW);
                    super.visitTryCatchBlock(methodStart, methodEnd, throwHandler, "java/lang/Throwable");
                } finally {
                    emitting = false;
                }
                shape[0] = true;
            }
            super.visitMaxs(maxStack, maxLocals);
        }
    }

    private final class RedirectMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final boolean[] markerFound;
        private final boolean[] shape;
        private final String chooserName;
        private final String chooserDescriptor;
        private final Label methodStart = new Label();
        private final Label methodEnd = new Label();
        private final Label throwHandler = new Label();
        private boolean sawMarker;
        private boolean emitting;
        private boolean callsiteFound;
        private boolean sawReturn;
        private boolean invalid;

        private RedirectMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final boolean[] markerFound,
                final boolean[] shape,
                final String chooserName,
                final String chooserDescriptor) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.markerFound = markerFound;
            this.shape = shape;
            this.chooserName = chooserName;
            this.chooserDescriptor = chooserDescriptor;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            super.visitLabel(methodStart);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            // Only an LDC already present in the original bytes (a previous transform)
            // marks the class as redirected; our own emission is guarded.
            if (!emitting && isBridgeMarker(value)) {
                sawMarker = true;
                markerFound[0] = true;
            }
            super.visitLdcInsn(value);
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
            if (sawMarker || emitting || invalid) {
                return;
            }
            if (opcode == Opcodes.INVOKESPECIAL
                    && ownerInternalName.equals(owner)
                    && chooserName.equals(name)
                    && chooserDescriptor.equals(descriptor)) {
                if (callsiteFound) {
                    // A second matching callsite means the host shape drifted; emit the
                    // redirect anyway is unsafe, so mark the transform invalid.
                    invalid = true;
                    return;
                }
                callsiteFound = true;
                emitRedirect();
            }
        }

        @Override
        public void visitInsn(final int opcode) {
            if (!sawMarker && !emitting && !invalid && opcode == Opcodes.IRETURN) {
                sawReturn = true;
                emitting = true;
                try {
                    emitSettleBooleanReturn(mv, classVersion);
                } finally {
                    emitting = false;
                }
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            if (!sawMarker && callsiteFound && sawReturn && !invalid) {
                emitting = true;
                try {
                    super.visitLabel(methodEnd);
                    super.visitLabel(throwHandler);
                    emitSettleThrowable(mv, classVersion);
                    super.visitInsn(Opcodes.ATHROW);
                    super.visitTryCatchBlock(methodStart, methodEnd, throwHandler, "java/lang/Throwable");
                } finally {
                    emitting = false;
                }
                shape[0] = true;
            }
            super.visitMaxs(maxStack, maxLocals);
        }

        /**
         * Rewrites the picked {@code File} on the stack through the bridge callback:
         * absent callback passes the pick through, a returned {@code File} substitutes
         * it, and {@code null}/throwing results yield {@code null} (native chooser-cancel
         * semantics) so a failed redirect can never write to the real destination.
         *
         * <p>Entry stack {@code [picked]}; every exit path leaves exactly one reference.</p>
         */
        private void emitRedirect() {
            final Label tryStart = new Label();
            final Label tryEnd = new Label();
            final Label haveCallback = new Label();
            final Label resultOk = new Label();
            final Label handler = new Label();
            final Label done = new Label();
            emitting = true;
            try {
                super.visitTryCatchBlock(tryStart, tryEnd, handler, "java/lang/Throwable");
                super.visitLabel(tryStart);
                SlotBridgeEmitter.emitGetSlot(mv, classVersion, CubismExportHostProfile.CHOOSER_REDIRECT_KEY);
                // stack: [picked, callback]
                super.visitInsn(Opcodes.DUP);
                super.visitJumpInsn(Opcodes.IFNONNULL, haveCallback);
                super.visitInsn(Opcodes.POP);
                // stack: [picked] — absent callback passes the pick through untouched
                super.visitJumpInsn(Opcodes.GOTO, done);
                super.visitLabel(haveCallback);
                // stack: [picked, callback]
                super.visitInsn(Opcodes.SWAP);
                // stack: [callback, picked]
                super.visitMethodInsn(
                        Opcodes.INVOKEINTERFACE,
                        "java/util/function/Function",
                        "apply",
                        "(Ljava/lang/Object;)Ljava/lang/Object;",
                        true);
                // stack: [result]
                super.visitInsn(Opcodes.DUP);
                super.visitJumpInsn(Opcodes.IFNONNULL, resultOk);
                super.visitInsn(Opcodes.POP);
                super.visitInsn(Opcodes.ACONST_NULL);
                super.visitJumpInsn(Opcodes.GOTO, done);
                super.visitLabel(resultOk);
                super.visitTypeInsn(Opcodes.CHECKCAST, "java/io/File");
                super.visitLabel(tryEnd);
                super.visitJumpInsn(Opcodes.GOTO, done);
                super.visitLabel(handler);
                super.visitInsn(Opcodes.POP);
                super.visitInsn(Opcodes.ACONST_NULL);
                super.visitLabel(done);
            } finally {
                emitting = false;
            }
        }
    }
}
