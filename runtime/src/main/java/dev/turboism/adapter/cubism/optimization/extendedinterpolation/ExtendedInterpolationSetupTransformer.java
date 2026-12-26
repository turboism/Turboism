package dev.turboism.adapter.cubism.optimization.extendedinterpolation;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.DynamicLocalAllocator;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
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

/**
 * Rewrites the two forced extended-interpolation rebuilds in {@code CModelSource.setup()} and
 * brackets the method with an exception-safe per-setup scope.
 *
 * <p>On entry, the woven prologue consults {@link ExtendedInterpolationSetupBridge#SCOPE_ENTER_PROPERTY}
 * with {@code this} ({@code CModelSource}) and stores the returned scope token in a fresh local.
 * Every normal {@code RETURN} and uncaught exception exit ({@code try/finally} semantics) consults
 * {@link ExtendedInterpolationSetupBridge#SCOPE_EXIT_PROPERTY} with that token so per-setup caches
 * are released deterministically. Both scope calls are exception-isolated and never interrupt native
 * setup execution.</p>
 *
 * <p>Each reviewed call site pushes the four default arguments
 * ({@code ICONST_0 ICONST_0 ICONST_3 ACONST_NULL}) and calls
 * {@code CExtendedInterpolationExtension.setupFormStructure$default}. The transform drops those
 * four arguments and, in place, consults {@code Function<Object, Object>} in
 * {@link System#getProperties()}: {@link Boolean#TRUE} means the bridge already applied the host's
 * own incremental update and the forced rebuild is skipped; anything else — no slot, wrong type,
 * a thrown error or a non-{@code TRUE} answer — executes the original call.</p>
 *
 * <p>Nothing is added to the class: retransformation cannot change its schema, so the scope and
 * consult logic are inlined into {@code setup()V} using scratch locals budgeted by the bytecode
 * contract. Nothing is rewritten unless the artifact's own bytes prove the reviewed premise: the
 * exact {@code setup()V} method shape, exactly two class-wide forced call sites, both inside
 * {@code setup()}, each directly preceded by the four default arguments.</p>
 */
public final class ExtendedInterpolationSetupTransformer implements ClassFileTransformer {

    private static final String CONTRACT_ID = "extended-interpolation-setup";
    private static final String THROWABLE_OWNER = "java/lang/Throwable";

    private final ClassLoader loader;
    private final Path artifact;
    private final byte[] reference;
    private final List<String> referenceShape;
    private final List<String> anchorProblems;
    private final int extensionSlot;
    private final int scopeTokenSlot;
    private final int exceptionSlot;
    private final int minMaxLocals;
    private volatile int sites;
    private volatile String failure;

    /**
     * @param loader host loader this transformer may rewrite
     * @param artifact exact admitted artifact, compared to the candidate's code source
     * @param reference {@code CModelSource.class} bytes read from the artifact
     * @throws IllegalArgumentException when the reviewed anchors are absent from the reference
     */
    public ExtendedInterpolationSetupTransformer(
            final ClassLoader loader, final Path artifact, final byte[] reference) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.artifact =
                Objects.requireNonNull(artifact, "artifact").toAbsolutePath().normalize();
        this.reference = Objects.requireNonNull(reference, "reference").clone();
        this.referenceShape = ReviewedMethodShape.resolveExpected(
                CONTRACT_ID,
                "default",
                this.reference,
                ExtendedInterpolationSetupTarget.MODEL_SOURCE,
                ExtendedInterpolationSetupTarget.SETUP_METHOD,
                ExtendedInterpolationSetupTarget.SETUP_DESCRIPTOR);
        if (referenceShape == null) {
            throw new IllegalArgumentException("reviewed setup entry absent");
        }
        this.anchorProblems = ExtendedInterpolationSetupTarget.verify(this.reference);
        if (!anchorProblems.isEmpty()) {
            throw new IllegalArgumentException("reviewed setup anchors absent: " + anchorProblems);
        }
        final BytecodeContractTable.MethodContract contract =
                BytecodeContractTable.load(CONTRACT_ID).method("default");
        final int hostMaxLocals = DynamicLocalAllocator.scanMaxLocals(
                this.reference,
                ExtendedInterpolationSetupTarget.SETUP_METHOD,
                ExtendedInterpolationSetupTarget.SETUP_DESCRIPTOR);
        final DynamicLocalAllocator allocator = DynamicLocalAllocator.above(hostMaxLocals, contract.scratchSlots());
        this.extensionSlot = allocator.allocateRef();
        this.scopeTokenSlot = allocator.allocateRef();
        this.exceptionSlot = allocator.allocateRef();
        this.minMaxLocals = allocator.maxLocals();
    }

    /** {@return the number of rewritten call sites} */
    public int sites() {
        return sites;
    }

    /** {@return the most recent rejection, or {@code null}} */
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
        if (bytes == null || actualLoader != loader || name == null) return null;
        if (!ExtendedInterpolationSetupTarget.MODEL_SOURCE.equals(name)) return null;
        try {
            if (!HostCodeSource.matchesArtifact(domain, artifact)) {
                failure = "setup owner source mismatch";
                return null;
            }
            final List<String> shape = ReviewedMethodShape.readObserved(
                    CONTRACT_ID,
                    "default",
                    bytes,
                    ExtendedInterpolationSetupTarget.MODEL_SOURCE,
                    ExtendedInterpolationSetupTarget.SETUP_METHOD,
                    ExtendedInterpolationSetupTarget.SETUP_DESCRIPTOR);
            if (!referenceShape.equals(shape)) {
                failure = "setup method shape mismatch";
                return null;
            }
            final List<String> problems = ExtendedInterpolationSetupTarget.verify(bytes);
            if (!problems.isEmpty()) {
                failure = "setup anchors changed: " + problems;
                return null;
            }

            final ClassReader reader = AdapterBytecode.newClassReader(bytes);
            final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
            final int[] woven = {0};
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
                            final MethodVisitor delegate =
                                    super.visitMethod(access, method, descriptor, signature, exceptions);
                            if (!ExtendedInterpolationSetupTarget.SETUP_METHOD.equals(method)
                                    || !ExtendedInterpolationSetupTarget.SETUP_DESCRIPTOR.equals(descriptor)) {
                                return delegate;
                            }
                            return new SetupMethodWeaver(delegate, classVersion, woven);
                        }
                    },
                    ClassReader.EXPAND_FRAMES);

            if (woven[0] != ExtendedInterpolationSetupTarget.EXPECTED_CALL_SITES) {
                failure = "woven call sites " + woven[0] + "/" + ExtendedInterpolationSetupTarget.EXPECTED_CALL_SITES;
                return null;
            }
            final byte[] result = writer.toByteArray();

            sites += woven[0];
            return result;
        } catch (Exception | LinkageError rejected) {
            final StackTraceElement[] trace = rejected.getStackTrace();
            failure = rejected + " at " + (trace.length == 0 ? "<no frames>" : trace[0].toString());
            return null;
        }
    }

    private final class SetupMethodWeaver extends MethodVisitor {

        private final int classVersion;
        private final int[] woven;
        private final List<TryCatchBlock> originalHandlers = new ArrayList<>();
        private final Label bodyStart = new Label();
        private final Label bodyEnd = new Label();
        private final Label exceptionalExit = new Label();

        private SetupMethodWeaver(final MethodVisitor delegate, final int classVersion, final int[] woven) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.woven = woven;
        }

        @Override
        public void visitTryCatchBlock(final Label start, final Label end, final Label handler, final String type) {
            originalHandlers.add(new TryCatchBlock(start, end, handler, type));
        }

        @Override
        public void visitCode() {
            super.visitCode();
            emitScopeEnter(mv, classVersion, scopeTokenSlot);
            mv.visitLabel(bodyStart);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.RETURN) {
                emitScopeExit(mv, classVersion, scopeTokenSlot);
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String methodName,
                final String desc,
                final boolean isInterface) {
            if (opcode == Opcodes.INVOKESTATIC
                    && ExtendedInterpolationSetupTarget.EXTENSION.equals(owner)
                    && ExtendedInterpolationSetupTarget.FORCED_METHOD.equals(methodName)
                    && ExtendedInterpolationSetupTarget.FORCED_DESCRIPTOR.equals(desc)) {
                for (int i = 0; i < 4; i++) {
                    mv.visitInsn(Opcodes.POP);
                }
                emitConsult(mv, classVersion, extensionSlot);
                woven[0]++;
                return;
            }
            super.visitMethodInsn(opcode, owner, methodName, desc, isInterface);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            mv.visitLabel(bodyEnd);
            mv.visitLabel(exceptionalExit);
            mv.visitVarInsn(Opcodes.ASTORE, exceptionSlot);
            emitScopeExit(mv, classVersion, scopeTokenSlot);
            mv.visitVarInsn(Opcodes.ALOAD, exceptionSlot);
            mv.visitInsn(Opcodes.ATHROW);
            for (final TryCatchBlock handler : originalHandlers) {
                mv.visitTryCatchBlock(handler.start(), handler.end(), handler.handler(), handler.type());
            }
            mv.visitTryCatchBlock(bodyStart, bodyEnd, exceptionalExit, null);
            super.visitMaxs(maxStack, Math.max(maxLocals, minMaxLocals));
        }
    }

    private record TryCatchBlock(Label start, Label end, Label handler, String type) {}

    /**
     * Emits the exception-isolated scope entry consult, initializing {@code tokenSlot} to
     * {@code null} first so stack map verification sees a defined reference along every path.
     */
    private static void emitScopeEnter(final MethodVisitor out, final int classVersion, final int tokenSlot) {
        final Label tryStart = new Label(), tryEnd = new Label(), handler = new Label();
        final Label notFunction = new Label(), done = new Label();
        out.visitInsn(Opcodes.ACONST_NULL);
        out.visitVarInsn(Opcodes.ASTORE, tokenSlot);
        out.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
        out.visitLabel(tryStart);
        SlotBridgeEmitter.emitFunctionConsult(
                out, classVersion, ExtendedInterpolationSetupBridge.SCOPE_ENTER_PROPERTY, notFunction);
        out.visitVarInsn(Opcodes.ALOAD, 0);
        SlotBridgeEmitter.emitApply(out);
        out.visitVarInsn(Opcodes.ASTORE, tokenSlot);
        out.visitJumpInsn(Opcodes.GOTO, done);
        out.visitLabel(notFunction);
        out.visitInsn(Opcodes.POP);
        out.visitLabel(tryEnd);
        out.visitJumpInsn(Opcodes.GOTO, done);
        out.visitLabel(handler);
        out.visitInsn(Opcodes.POP);
        out.visitLabel(done);
    }

    /**
     * Emits the exception-isolated scope exit consult, short-circuiting when no scope token was
     * acquired on entry.
     */
    private static void emitScopeExit(final MethodVisitor out, final int classVersion, final int tokenSlot) {
        final Label tryStart = new Label(), tryEnd = new Label(), handler = new Label();
        final Label notFunction = new Label(), done = new Label();
        out.visitVarInsn(Opcodes.ALOAD, tokenSlot);
        out.visitJumpInsn(Opcodes.IFNULL, done);
        out.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
        out.visitLabel(tryStart);
        SlotBridgeEmitter.emitFunctionConsult(
                out, classVersion, ExtendedInterpolationSetupBridge.SCOPE_EXIT_PROPERTY, notFunction);
        out.visitVarInsn(Opcodes.ALOAD, tokenSlot);
        SlotBridgeEmitter.emitApply(out);
        out.visitInsn(Opcodes.POP);
        out.visitJumpInsn(Opcodes.GOTO, done);
        out.visitLabel(notFunction);
        out.visitInsn(Opcodes.POP);
        out.visitLabel(tryEnd);
        out.visitJumpInsn(Opcodes.GOTO, done);
        out.visitLabel(handler);
        out.visitInsn(Opcodes.POP);
        out.visitLabel(done);
    }

    /**
     * Emits the inlined consult: the extension reference on the stack is parked in
     * {@code slot}, the property slot is checked, and either the forced call is skipped or the
     * exact reviewed arguments are pushed again.
     */
    private static void emitConsult(final MethodVisitor out, final int classVersion, final int slot) {
        final Label tryStart = new Label(), tryEnd = new Label(), handler = new Label();
        final Label nativeCall = new Label(), notFunction = new Label(), done = new Label();
        out.visitVarInsn(Opcodes.ASTORE, slot);
        out.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
        out.visitLabel(tryStart);
        SlotBridgeEmitter.emitFunctionConsult(
                out, classVersion, ExtendedInterpolationSetupBridge.CONSULT_PROPERTY, notFunction);
        out.visitVarInsn(Opcodes.ALOAD, slot);
        SlotBridgeEmitter.emitApply(out);
        out.visitFieldInsn(Opcodes.GETSTATIC, "java/lang/Boolean", "TRUE", "Ljava/lang/Boolean;");
        out.visitJumpInsn(Opcodes.IF_ACMPNE, nativeCall);
        out.visitJumpInsn(Opcodes.GOTO, done);
        out.visitLabel(notFunction);
        out.visitInsn(Opcodes.POP);
        out.visitLabel(tryEnd);
        out.visitLabel(nativeCall);
        out.visitVarInsn(Opcodes.ALOAD, slot);
        out.visitInsn(Opcodes.ICONST_0);
        out.visitInsn(Opcodes.ICONST_0);
        out.visitInsn(Opcodes.ICONST_3);
        out.visitInsn(Opcodes.ACONST_NULL);
        out.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                ExtendedInterpolationSetupTarget.EXTENSION,
                ExtendedInterpolationSetupTarget.FORCED_METHOD,
                ExtendedInterpolationSetupTarget.FORCED_DESCRIPTOR,
                false);
        out.visitJumpInsn(Opcodes.GOTO, done);
        out.visitLabel(handler);
        out.visitInsn(Opcodes.POP);
        out.visitJumpInsn(Opcodes.GOTO, nativeCall);
        out.visitLabel(done);
    }
}
