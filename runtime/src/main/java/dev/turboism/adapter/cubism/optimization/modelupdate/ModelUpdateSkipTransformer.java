package dev.turboism.adapter.cubism.optimization.modelupdate;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Preserves native canvas hints on unchanged frames without repeating model evaluation.
 *
 * <p>Two guarded injection sites, both delegated through JDK functional interfaces stored
 * in {@link System#getProperties()}:</p>
 * <ul>
 *   <li>at method entry — {@code Predicate<Object[]>} receiving {@code this} plus every
 *   argument (booleans boxed); {@code true} retains only the native hint passes;</li>
 *   <li>before every {@code RETURN} — {@code Consumer<Object>} receiving the
 *   {@code CModel} argument.</li>
 * </ul>
 *
 * <p>Missing or wrongly-typed slots and any callback failure fall through to the
 * unmodified host path. The owner/method pair is admitted only when its shape equals the
 * reviewed {@link ReviewedMethodShape} capture and its protection domain is the exact
 * reviewed artifact.</p>
 */
public final class ModelUpdateSkipTransformer implements ClassFileTransformer {
    private static final String CONTRACT_ID = "model-update-skip";

    static {
        BytecodeContractTable.load(CONTRACT_ID);
    }

    private static final String TABLE_NAME = "model-update-skip";
    private final ModelUpdateSkipTarget target;
    private final ClassLoader loader;
    private final Path artifact;
    private final List<String> shape;
    private final List<String> directShape;
    private final List<String> colorChooserShape;
    private final List<HintPass> hints;
    private final String declaredOwner;
    private final String declaredHintDescriptor;
    private final boolean hasConflictHints;
    private static final String CANVAS_HINTS = OptimizationModelHostNames.CANVAS_HINTS;
    private static final String CONFLICT_HINTS = OptimizationModelHostNames.CONFLICT_HINTS;
    private static final int RECEIVER_SLOT = 0;
    private static final int VIEW_SLOT = 1;
    private static final int MODEL_SLOT = 2;
    private static final int UPDATE_SLOT = 4;
    private static final String MISSING_HINT_PASS = "Missing native model-update hint pass";
    private static final String HINT_SHAPE_MISMATCH = "Native model-update hint shape mismatch";
    private static final String MISSING_COLOR_CHOOSER = "Reviewed color-chooser notify method absent";
    private static final String COLOR_CHOOSER_SHAPE_MISMATCH = "Color-chooser notify method shape mismatch";

    private record HintPass(String contractKey, String name, String descriptor, List<String> shape) {}

    private volatile String failure;
    private volatile int matches;

    /**
     * @param loader the host loader this instance is allowed to rewrite
     * @param artifact official artifact, compared to each candidate's code source
     * @param reference official {@link ClassReader#EXPAND_FRAMES} reference bytes
     * @param target the reviewed target for this artifact
     * @throws IllegalArgumentException when the reviewed method is absent from the reference
     */
    public ModelUpdateSkipTransformer(
            final ClassLoader loader, final Path artifact, final byte[] reference, final ModelUpdateSkipTarget target) {
        this(loader, artifact, reference, null, target);
    }

    /**
     * @param loader the host loader this instance is allowed to rewrite
     * @param artifact official artifact, compared to each candidate's code source
     * @param reference official reference bytes for the model-update entry owner
     * @param colorChooserReference official reference bytes for {@code CColorChooser}, or {@code null}
     * @param target the reviewed target for this artifact
     * @throws IllegalArgumentException when a reviewed method is absent from its reference
     */
    public ModelUpdateSkipTransformer(
            final ClassLoader loader,
            final Path artifact,
            final byte[] reference,
            final byte[] colorChooserReference,
            final ModelUpdateSkipTarget target) {
        this.target = Objects.requireNonNull(target, "target");
        this.loader = loader;
        this.artifact = artifact == null ? null : artifact.toAbsolutePath().normalize();
        Objects.requireNonNull(reference, "reference");
        shape = ReviewedMethodShape.resolveExpected(
                CONTRACT_ID,
                "updateEntry",
                reference,
                target.owner(),
                ModelUpdateSkipTarget.METHOD,
                target.methodDescriptor());
        if (shape == null) {
            throw new IllegalArgumentException("reviewed model-update entry absent");
        }
        directShape = ReviewedMethodShape.resolveExpected(
                CONTRACT_ID,
                "directUpdate",
                reference,
                target.owner(),
                ModelUpdateSkipTarget.METHOD,
                target.directUpdateDescriptor());
        if (directShape == null) {
            throw new IllegalArgumentException("reviewed direct model-update entry absent");
        }
        if (colorChooserReference == null) {
            colorChooserShape = null;
        } else {
            colorChooserShape = ReviewedMethodShape.resolveExpected(
                    CONTRACT_ID,
                    "colorChooserNotify",
                    colorChooserReference,
                    ModelUpdateSkipTarget.COLOR_CHOOSER_OWNER,
                    ModelUpdateSkipTarget.COLOR_CHOOSER_NOTIFY_METHOD,
                    ModelUpdateSkipTarget.COLOR_CHOOSER_NOTIFY_DESCRIPTOR);
            if (colorChooserShape == null) {
                throw new IllegalArgumentException(MISSING_COLOR_CHOOSER);
            }
        }
        final Type[] args = Type.getArgumentTypes(target.methodDescriptor());
        final String hintDescriptor = Type.getMethodDescriptor(
                Type.VOID_TYPE, args[MODEL_SLOT - 1], args[UPDATE_SLOT - 1], args[VIEW_SLOT - 1]);
        this.declaredOwner = TargetClassTable.value(TABLE_NAME, target.version(), "updaterOwner");
        this.declaredHintDescriptor = TargetClassTable.value(TABLE_NAME, target.version(), "hintDescriptor");
        if (!declaredOwner.equals(target.owner()) || !declaredHintDescriptor.equals(hintDescriptor)) {
            throw new IllegalArgumentException("model-update-skip target table mismatch for " + target.version());
        }
        final List<HintPass> passes = new ArrayList<>();
        for (String name : List.of(CANVAS_HINTS, CONFLICT_HINTS)) {
            if (ReviewedMethodShape.invokesSpecial(directShape, target.owner(), name, hintDescriptor)) {
                final String contractKey = CANVAS_HINTS.equals(name) ? "canvasHints" : "conflictHints";
                final List<String> body = ReviewedMethodShape.resolveExpected(
                        CONTRACT_ID, contractKey, reference, target.owner(), name, hintDescriptor);
                if (body == null) throw new IllegalArgumentException(MISSING_HINT_PASS);
                passes.add(new HintPass(contractKey, name, hintDescriptor, body));
            }
        }
        if (passes.isEmpty() || !CANVAS_HINTS.equals(passes.get(0).name())) {
            throw new IllegalArgumentException(MISSING_HINT_PASS);
        }
        hints = List.copyOf(passes);
        final boolean observedConflictHints =
                passes.size() > 1 && CONFLICT_HINTS.equals(passes.get(1).name());
        hasConflictHints = TargetClassTable.flag(TABLE_NAME, target.version(), "hasConflictHints");
        if (hasConflictHints != observedConflictHints) {
            throw new IllegalArgumentException("model-update-skip conflict hints mismatch for " + target.version());
        }
    }

    /**
     * Rewritten methods observed so far.
     *
     * @return the matches
     */
    public int matches() {
        return matches;
    }

    /**
     * Most recent rejection, or null when none has occurred.
     *
     * @return the failure
     */
    public String failure() {
        return failure;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader actualLoader,
            final String name,
            final Class<?> type,
            final ProtectionDomain domain,
            final byte[] bytes) {
        if (actualLoader != loader || name == null || bytes == null) {
            return null;
        }
        final boolean isEntry = target.owner().equals(name);
        final boolean isColorChooser =
                colorChooserShape != null && ModelUpdateSkipTarget.COLOR_CHOOSER_OWNER.equals(name);
        if (!isEntry && !isColorChooser) {
            return null;
        }
        try {
            if (artifact == null || !HostCodeSource.matchesArtifact(domain, artifact)) {
                failure = "model-update entry source is not the reviewed artifact";
                return null;
            }
            if (isColorChooser) {
                if (!ReviewedMethodShape.matches(
                        CONTRACT_ID,
                        "colorChooserNotify",
                        colorChooserShape,
                        bytes,
                        ModelUpdateSkipTarget.COLOR_CHOOSER_OWNER,
                        ModelUpdateSkipTarget.COLOR_CHOOSER_NOTIFY_METHOD,
                        ModelUpdateSkipTarget.COLOR_CHOOSER_NOTIFY_DESCRIPTOR)) {
                    failure = COLOR_CHOOSER_SHAPE_MISMATCH;
                    return null;
                }
                final ClassReader reader = AdapterBytecode.newClassReader(bytes);
                final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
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
                                    final String method,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                final MethodVisitor visitor =
                                        super.visitMethod(access, method, descriptor, signature, exceptions);
                                if (ModelUpdateSkipTarget.COLOR_CHOOSER_NOTIFY_METHOD.equals(method)
                                        && ModelUpdateSkipTarget.COLOR_CHOOSER_NOTIFY_DESCRIPTOR.equals(descriptor)) {
                                    return new ColorChooserNotifyVisitor(visitor, classVersion);
                                }
                                return visitor;
                            }
                        },
                        ClassReader.EXPAND_FRAMES);
                matches++;
                return writer.toByteArray();
            }
            if (!ReviewedMethodShape.matches(
                            CONTRACT_ID,
                            "updateEntry",
                            shape,
                            bytes,
                            target.owner(),
                            ModelUpdateSkipTarget.METHOD,
                            target.methodDescriptor())
                    || !ReviewedMethodShape.matches(
                            CONTRACT_ID,
                            "directUpdate",
                            directShape,
                            bytes,
                            target.owner(),
                            ModelUpdateSkipTarget.METHOD,
                            target.directUpdateDescriptor())) {
                failure = "model-update entry method shape mismatch";
                return null;
            }
            for (HintPass pass : hints) {
                if (!ReviewedMethodShape.matches(
                        CONTRACT_ID, pass.contractKey(), pass.shape(), bytes, name, pass.name(), pass.descriptor())) {
                    failure = HINT_SHAPE_MISMATCH;
                    return null;
                }
            }
            final ClassReader reader = AdapterBytecode.newClassReader(bytes);
            final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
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
                                final String method,
                                final String descriptor,
                                final String signature,
                                final String[] exceptions) {
                            final MethodVisitor visitor =
                                    super.visitMethod(access, method, descriptor, signature, exceptions);
                            if (!ModelUpdateSkipTarget.METHOD.equals(method)) {
                                return visitor;
                            }
                            if (target.methodDescriptor().equals(descriptor)) {
                                return new EntryVisitor(
                                        visitor,
                                        classVersion,
                                        descriptor,
                                        declaredOwner,
                                        declaredHintDescriptor,
                                        hasConflictHints);
                            }
                            if (target.directUpdateDescriptor().equals(descriptor)) {
                                return new DirectUpdateResetVisitor(visitor, classVersion);
                            }
                            return visitor;
                        }
                    },
                    ClassReader.EXPAND_FRAMES);

            matches++;
            return writer.toByteArray();
        } catch (Exception | LinkageError rejected) {
            failure = rejected.toString();
            return null;
        }
    }

    private static final class EntryVisitor extends MethodVisitor {
        private final int classVersion;
        private final List<Handler> handlers = new ArrayList<>();
        private final Type[] arguments;
        private final String owner;
        private final String hintDescriptor;
        private final boolean hasConflictHints;

        EntryVisitor(
                final MethodVisitor visitor,
                final int classVersion,
                final String descriptor,
                final String owner,
                final String hintDescriptor,
                final boolean hasConflictHints) {
            super(Opcodes.ASM9, visitor);
            this.classVersion = classVersion;
            this.owner = owner;
            this.hintDescriptor = hintDescriptor;
            this.hasConflictHints = hasConflictHints;
            arguments = Type.getArgumentTypes(descriptor);
        }

        @Override
        public void visitTryCatchBlock(final Label start, final Label end, final Label handler, final String type) {
            handlers.add(new Handler(start, end, handler, type));
        }

        @Override
        public void visitCode() {
            super.visitCode();
            emitEntryGuard();
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.RETURN) emitAfterUpdate();
            super.visitInsn(opcode);
        }

        @Override
        public void visitMaxs(final int stack, final int locals) {
            for (final Handler handler : handlers) {
                super.visitTryCatchBlock(handler.start(), handler.end(), handler.target(), handler.type());
            }
            super.visitMaxs(stack, locals);
        }

        /**
         * Retains native evaluation if the skip predicate or a hint pass fails.
         */
        private void emitEntryGuard() {
            final Label start = new Label(), end = new Label(), handler = new Label();
            final Label discard = new Label(), nativePath = new Label();
            super.visitTryCatchBlock(start, end, handler, "java/lang/Throwable");
            super.visitLabel(start);
            SlotBridgeEmitter.emitGetSlot(this, classVersion, ModelUpdateSkipBridge.CALLBACK_PROPERTY);
            this.visitInsn(Opcodes.DUP);
            this.visitTypeInsn(Opcodes.INSTANCEOF, "java/util/function/Predicate");
            super.visitJumpInsn(Opcodes.IFEQ, discard);
            super.visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/Predicate");
            emitArgumentsArray();
            super.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE, "java/util/function/Predicate", "test", "(Ljava/lang/Object;)Z", true);
            super.visitJumpInsn(Opcodes.IFEQ, nativePath);
            emitHintRefresh();
            super.visitInsn(Opcodes.RETURN);
            super.visitLabel(end);
            super.visitLabel(discard);
            super.visitInsn(Opcodes.POP);
            super.visitJumpInsn(Opcodes.GOTO, nativePath);
            super.visitLabel(handler);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(nativePath);
        }

        /** Cubism owns each hint's condition, click handler, position and expiry. */
        private void emitHintRefresh() {
            super.visitVarInsn(Opcodes.ALOAD, RECEIVER_SLOT);
            super.visitVarInsn(Opcodes.ALOAD, MODEL_SLOT);
            super.visitVarInsn(Opcodes.ALOAD, UPDATE_SLOT);
            super.visitVarInsn(Opcodes.ALOAD, VIEW_SLOT);
            super.visitMethodInsn(Opcodes.INVOKESPECIAL, owner, CANVAS_HINTS, hintDescriptor, false);
            if (hasConflictHints) {
                super.visitVarInsn(Opcodes.ALOAD, RECEIVER_SLOT);
                super.visitVarInsn(Opcodes.ALOAD, MODEL_SLOT);
                super.visitVarInsn(Opcodes.ALOAD, UPDATE_SLOT);
                super.visitVarInsn(Opcodes.ALOAD, VIEW_SLOT);
                super.visitMethodInsn(Opcodes.INVOKESPECIAL, owner, CONFLICT_HINTS, hintDescriptor, false);
            }
        }

        /** Emits {@code consumer.accept(model)} inside the same always-fall-through guard. */
        private void emitAfterUpdate() {
            final Label start = new Label(), end = new Label(), handler = new Label();
            final Label discard = new Label(), done = new Label();
            super.visitTryCatchBlock(start, end, handler, "java/lang/Throwable");
            super.visitLabel(start);
            SlotBridgeEmitter.emitGetSlot(this, classVersion, ModelUpdateSkipBridge.AFTER_PROPERTY);
            this.visitInsn(Opcodes.DUP);
            this.visitTypeInsn(Opcodes.INSTANCEOF, "java/util/function/Consumer");
            super.visitJumpInsn(Opcodes.IFEQ, discard);
            super.visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/Consumer");
            super.visitVarInsn(Opcodes.ALOAD, MODEL_SLOT);
            super.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE, "java/util/function/Consumer", "accept", "(Ljava/lang/Object;)V", true);
            super.visitLabel(end);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(discard);
            super.visitInsn(Opcodes.POP);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(handler);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(done);
        }

        /**
         * Pushes {@code Object[]{this, arg1..argN}} with boolean arguments boxed through
         * {@link Boolean#valueOf}; the layout is fixed by the reviewed descriptor.
         */
        private void emitArgumentsArray() {
            pushInt(arguments.length + 1);
            super.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object");
            super.visitInsn(Opcodes.DUP);
            pushInt(0);
            super.visitVarInsn(Opcodes.ALOAD, 0);
            super.visitInsn(Opcodes.AASTORE);
            int local = 1;
            for (int index = 0; index < arguments.length; index++) {
                super.visitInsn(Opcodes.DUP);
                pushInt(index + 1);
                if (arguments[index].equals(Type.BOOLEAN_TYPE)) {
                    super.visitVarInsn(Opcodes.ILOAD, local);
                    super.visitMethodInsn(
                            Opcodes.INVOKESTATIC, "java/lang/Boolean", "valueOf", "(Z)Ljava/lang/Boolean;", false);
                } else {
                    super.visitVarInsn(Opcodes.ALOAD, local);
                }
                super.visitInsn(Opcodes.AASTORE);
                local += arguments[index].getSize();
            }
        }

        private void pushInt(final int value) {
            if (value <= 5) {
                super.visitInsn(Opcodes.ICONST_0 + value);
            } else {
                super.visitIntInsn(Opcodes.BIPUSH, value);
            }
        }
    }

    /**
     * Clears the global skipped-frame slot at entry to the direct model-update overload so
     * non-modeling viewers (such as Physics preview) never inherit a stale skip flag.
     */
    private static final class DirectUpdateResetVisitor extends MethodVisitor {
        private static final String ATOMIC_BOOLEAN = "java/util/concurrent/atomic/AtomicBoolean";
        private final int classVersion;
        private final List<Handler> handlers = new ArrayList<>();

        DirectUpdateResetVisitor(final MethodVisitor visitor, final int classVersion) {
            super(Opcodes.ASM9, visitor);
            this.classVersion = classVersion;
        }

        @Override
        public void visitTryCatchBlock(final Label start, final Label end, final Label handler, final String type) {
            handlers.add(new Handler(start, end, handler, type));
        }

        @Override
        public void visitCode() {
            super.visitCode();
            emitSkippedFrameReset();
        }

        @Override
        public void visitMaxs(final int stack, final int locals) {
            for (final Handler handler : handlers) {
                super.visitTryCatchBlock(handler.start(), handler.end(), handler.target(), handler.type());
            }
            super.visitMaxs(stack, locals);
        }

        private void emitSkippedFrameReset() {
            final Label start = new Label(), end = new Label(), handler = new Label();
            final Label discard = new Label(), nativePath = new Label();
            super.visitTryCatchBlock(start, end, handler, "java/lang/Throwable");
            super.visitLabel(start);
            SlotBridgeEmitter.emitGetSlot(this, classVersion, ModelUpdateSkipBridge.SKIPPED_FRAME_PROPERTY);
            this.visitInsn(Opcodes.DUP);
            this.visitTypeInsn(Opcodes.INSTANCEOF, ATOMIC_BOOLEAN);
            super.visitJumpInsn(Opcodes.IFEQ, discard);
            super.visitTypeInsn(Opcodes.CHECKCAST, ATOMIC_BOOLEAN);
            super.visitInsn(Opcodes.ICONST_0);
            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ATOMIC_BOOLEAN, "set", "(Z)V", false);
            super.visitLabel(end);
            super.visitJumpInsn(Opcodes.GOTO, nativePath);
            super.visitLabel(discard);
            super.visitInsn(Opcodes.POP);
            super.visitJumpInsn(Opcodes.GOTO, nativePath);
            super.visitLabel(handler);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(nativePath);
        }
    }

    /**
     * Increments the external mutation counter after color-chooser listeners finish updating
     * model form colors so live-preview drags bypass unchanged-frame skips.
     */
    private static final class ColorChooserNotifyVisitor extends MethodVisitor {
        private static final String ATOMIC_LONG = "java/util/concurrent/atomic/AtomicLong";
        private static final String INCREMENT_METHOD = "incrementAndGet";
        private static final String INCREMENT_DESCRIPTOR = "()J";
        private final int classVersion;
        private final List<Handler> handlers = new ArrayList<>();

        ColorChooserNotifyVisitor(final MethodVisitor visitor, final int classVersion) {
            super(Opcodes.ASM9, visitor);
            this.classVersion = classVersion;
        }

        @Override
        public void visitTryCatchBlock(final Label start, final Label end, final Label handler, final String type) {
            handlers.add(new Handler(start, end, handler, type));
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.RETURN) emitMutationVersionBump();
            super.visitInsn(opcode);
        }

        @Override
        public void visitMaxs(final int stack, final int locals) {
            for (final Handler handler : handlers) {
                super.visitTryCatchBlock(handler.start(), handler.end(), handler.target(), handler.type());
            }
            super.visitMaxs(stack, locals);
        }

        private void emitMutationVersionBump() {
            final Label start = new Label(), end = new Label(), handler = new Label();
            final Label discard = new Label(), done = new Label();
            super.visitTryCatchBlock(start, end, handler, "java/lang/Throwable");
            super.visitLabel(start);
            SlotBridgeEmitter.emitGetSlot(this, classVersion, ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY);
            this.visitInsn(Opcodes.DUP);
            this.visitTypeInsn(Opcodes.INSTANCEOF, ATOMIC_LONG);
            super.visitJumpInsn(Opcodes.IFEQ, discard);
            super.visitTypeInsn(Opcodes.CHECKCAST, ATOMIC_LONG);
            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ATOMIC_LONG, INCREMENT_METHOD, INCREMENT_DESCRIPTOR, false);
            super.visitInsn(Opcodes.POP2);
            super.visitLabel(end);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(discard);
            super.visitInsn(Opcodes.POP);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(handler);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(done);
        }
    }

    private record Handler(Label start, Label end, Label target, String type) {}
}
