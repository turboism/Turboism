package dev.turboism.adapter.cubism.optimization.physicsopen;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Elides the unreachable render-wrapper allocation on the Physics Simulator open path.
 *
 * <p>The rewritten holder constructor stores {@code null} into the field that held a freshly
 * constructed render wrapper. The field is private, has no accessor, and neither the constructor nor
 * any other method of the holder reads it, so the wrapper instance was unreachable and its
 * construction only performed eager resource acquisition.</p>
 *
 * <p>Two proofs are enforced before any bytes are emitted, and both fail closed:</p>
 * <ul>
 *   <li>the reviewed method shape of the holder constructor matches the attested reference bytes;</li>
 *   <li>the class reads the render-wrapper field nowhere, and constructs a render wrapper exactly
 *       once, in the constructor being rewritten.</li>
 * </ul>
 */
public final class PhysicsOpenTransformer implements ClassFileTransformer {

    private static final String CONTRACT_ID = "physics-open";

    /** Constructor name every rewrite targets. */
    private static final String CONSTRUCTOR = "<init>";

    /** Field access opcode that would defeat the unreachability proof. */
    private static final int FIELD_READ = Opcodes.GETFIELD;

    private final ClassLoader loader;
    private final Path artifact;
    private final PhysicsOpenTarget target;
    private final String holderOwner;
    private final String wrapperOwner;
    private final String wrapperField;
    private final String wrapperFieldDescriptor;
    private final String holderConstructorDescriptor;
    private final String wrapperConstructorDescriptor;
    private final List<String> reviewedShape;
    private final Set<String> wovenOwners = ConcurrentHashMap.newKeySet();
    private final AtomicInteger matches = new AtomicInteger();
    private volatile String failure;

    /**
     * @param loader admitted host loader
     * @param artifact exact official artifact used for code-source attestation
     * @param reference official holder class bytes
     * @param target reviewed open-path contract
     * @throws IllegalArgumentException when the reference bytes lack the reviewed constructor shape
     */
    public PhysicsOpenTransformer(
            final ClassLoader loader, final Path artifact, final byte[] reference, final PhysicsOpenTarget target) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.artifact =
                Objects.requireNonNull(artifact, "artifact").toAbsolutePath().normalize();
        this.target = Objects.requireNonNull(target, "target");
        this.holderOwner = target.previewHolderOwner();
        this.wrapperOwner = target.unusedRenderWrapperOwner();
        this.wrapperField = target.unusedRenderWrapperField();
        this.wrapperFieldDescriptor = target.unusedRenderWrapperFieldDescriptor();
        this.holderConstructorDescriptor = target.previewHolderConstructorDescriptor();
        this.wrapperConstructorDescriptor = target.unusedRenderWrapperConstructorDescriptor();
        final List<String> shape = ReviewedMethodShape.resolveExpected(
                CONTRACT_ID, "default", reference, holderOwner, CONSTRUCTOR, holderConstructorDescriptor);
        if (shape == null) {
            throw new IllegalArgumentException(
                    "reviewed open-path constructor absent: " + holderOwner + "." + CONSTRUCTOR);
        }
        this.reviewedShape = shape;
    }

    /**
     * Internal names this transformer actually rewrote.
     *
     * @return the woven owners
     */
    public Set<String> wovenOwners() {
        return Set.copyOf(wovenOwners);
    }

    /**
     * Rewritten class definitions observed so far.
     *
     * @return the matches
     */
    public int matches() {
        return matches.get();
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
        if (actualLoader != loader || name == null || bytes == null || !holderOwner.equals(name)) {
            return null;
        }
        try {
            if (!HostCodeSource.matchesArtifact(domain, artifact)) {
                failure = "open-path seam source is not the reviewed artifact: " + name;
                return null;
            }
            if (!reviewedShape.equals(ReviewedMethodShape.readObserved(
                    CONTRACT_ID, "default", bytes, holderOwner, CONSTRUCTOR, holderConstructorDescriptor))) {
                failure = "open-path constructor shape mismatch: " + name;
                return null;
            }
            final byte[] rewritten = rewrite(
                    bytes,
                    loader,
                    holderOwner,
                    wrapperOwner,
                    wrapperField,
                    wrapperFieldDescriptor,
                    holderConstructorDescriptor,
                    wrapperConstructorDescriptor);
            if (rewritten == null) {
                failure = "open-path render wrapper is reachable: " + name;
                return null;
            }
            wovenOwners.add(name);
            matches.incrementAndGet();
            return rewritten;
        } catch (RuntimeException | LinkageError rejected) {
            failure = rejected.toString();
            return null;
        }
    }

    /**
     * Rewrites one holder class so its constructor stores {@code null} instead of constructing the
     * render wrapper.
     *
     * @param reference official holder class bytes
     * @param loader loader used to resolve common supertypes for frame computation
     * @param holderOwner internal name of the preview model holder
     * @param wrapperOwner internal name of the render wrapper
     * @param wrapperField holder field the wrapper is stored in
     * @param wrapperFieldDescriptor exact descriptor of that field
     * @param holderConstructorDescriptor exact descriptor of the holder constructor
     * @param wrapperConstructorDescriptor exact descriptor of the render wrapper constructor
     * @return the rewritten class, or {@code null} when the unreachability proof does not hold
     * @throws NullPointerException when any argument is null
     */
    public static byte[] rewrite(
            final byte[] reference,
            final ClassLoader loader,
            final String holderOwner,
            final String wrapperOwner,
            final String wrapperField,
            final String wrapperFieldDescriptor,
            final String holderConstructorDescriptor,
            final String wrapperConstructorDescriptor) {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(loader, "loader");
        if (!isUnreachable(reference, holderOwner, wrapperOwner, wrapperField, holderConstructorDescriptor)) {
            return null;
        }
        final ClassReader reader = AdapterBytecode.newClassReader(reference);
        // A load-time transformer runs before the class it rewrites is defined, so supertypes are
        // resolved from classfile resources instead of loaded classes.
        final ClassWriter writer = HostClassWriters.newResourceFrameWriter(reader, loader);
        final ElisionVisitor[] slot = {null};
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor visitor =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (!CONSTRUCTOR.equals(name) || !holderConstructorDescriptor.equals(descriptor)) {
                            return visitor;
                        }
                        final ElisionVisitor elision = new ElisionVisitor(
                                visitor,
                                holderOwner,
                                wrapperOwner,
                                wrapperField,
                                wrapperFieldDescriptor,
                                wrapperConstructorDescriptor);
                        slot[0] = elision;
                        return elision;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        final ElisionVisitor elision = slot[0];
        if (elision == null || elision.elided != 1) {
            return null;
        }
        return writer.toByteArray();
    }

    /**
     * Proves the render wrapper instance cannot be observed through the holder.
     *
     * @return {@code true} when the field is read nowhere and the wrapper is constructed exactly once,
     *     inside the constructor the rewrite targets
     */
    private static boolean isUnreachable(
            final byte[] reference,
            final String holderOwner,
            final String wrapperOwner,
            final String wrapperField,
            final String holderConstructorDescriptor) {
        final int[] constructions = {0};
        final int[] reads = {0};
        final int[] constructionsOutsideConstructor = {0};
        final ClassReader reader = AdapterBytecode.newClassReader(reference);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final boolean inTargetConstructor =
                                CONSTRUCTOR.equals(name) && holderConstructorDescriptor.equals(descriptor);
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitTypeInsn(final int opcode, final String type) {
                                if (opcode == Opcodes.NEW && wrapperOwner.equals(type)) {
                                    constructions[0]++;
                                    if (!inTargetConstructor) {
                                        constructionsOutsideConstructor[0]++;
                                    }
                                }
                                super.visitTypeInsn(opcode, type);
                            }

                            @Override
                            public void visitFieldInsn(
                                    final int opcode,
                                    final String owner,
                                    final String field,
                                    final String fieldDescriptor) {
                                if (opcode == FIELD_READ && holderOwner.equals(owner) && wrapperField.equals(field)) {
                                    reads[0]++;
                                }
                                super.visitFieldInsn(opcode, owner, field, fieldDescriptor);
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return reads[0] == 0 && constructions[0] == 1 && constructionsOutsideConstructor[0] == 0;
    }

    /**
     * Swallows the reviewed {@code new}-and-store sequence and stores {@code null} instead.
     *
     * <p>The sequence is exactly the reviewed constructor spelling: {@code NEW}, {@code DUP},
     * {@code ALOAD 0}, {@code INVOKESPECIAL <init>}, {@code PUTFIELD}. The receiver pushed before the
     * sequence is already forwarded, so the replacement leaves the operand stack unchanged.</p>
     */
    private static final class ElisionVisitor extends MethodVisitor {

        private final String holderOwner;
        private final String wrapperOwner;
        private final String wrapperField;
        private final String wrapperFieldDescriptor;
        private final String wrapperConstructorDescriptor;
        private State state = State.SEARCHING;
        private boolean violated;
        int elided;

        ElisionVisitor(
                final MethodVisitor visitor,
                final String holderOwner,
                final String wrapperOwner,
                final String wrapperField,
                final String wrapperFieldDescriptor,
                final String wrapperConstructorDescriptor) {
            super(Opcodes.ASM9, visitor);
            this.holderOwner = holderOwner;
            this.wrapperOwner = wrapperOwner;
            this.wrapperField = wrapperField;
            this.wrapperFieldDescriptor = wrapperFieldDescriptor;
            this.wrapperConstructorDescriptor = wrapperConstructorDescriptor;
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            if (opcode == Opcodes.NEW && wrapperOwner.equals(type) && state == State.SEARCHING) {
                state = State.AWAIT_DUP;
                return;
            }
            if (!passing()) {
                violated = true;
            }
            super.visitTypeInsn(opcode, type);
        }

        /** Whether the visitor is outside the reviewed sequence, so the instruction passes through. */
        private boolean passing() {
            return state == State.SEARCHING || state == State.DONE;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (state == State.AWAIT_DUP) {
                if (opcode != Opcodes.DUP) {
                    violated = true;
                }
                state = State.AWAIT_RECEIVER;
                return;
            }
            if (!passing()) {
                violated = true;
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitVarInsn(final int opcode, final int slot) {
            if (state == State.AWAIT_RECEIVER) {
                if (opcode != Opcodes.ALOAD || slot != 0) {
                    violated = true;
                }
                state = State.AWAIT_CONSTRUCTOR;
                return;
            }
            if (!passing()) {
                violated = true;
            }
            super.visitVarInsn(opcode, slot);
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            if (state == State.AWAIT_CONSTRUCTOR) {
                if (opcode != Opcodes.INVOKESPECIAL
                        || !wrapperOwner.equals(owner)
                        || !CONSTRUCTOR.equals(name)
                        || !wrapperConstructorDescriptor.equals(descriptor)) {
                    violated = true;
                }
                state = State.AWAIT_STORE;
                return;
            }
            if (!passing()) {
                violated = true;
            }
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            if (state == State.AWAIT_STORE) {
                if (opcode != Opcodes.PUTFIELD
                        || !holderOwner.equals(owner)
                        || !wrapperField.equals(name)
                        || !wrapperFieldDescriptor.equals(descriptor)) {
                    violated = true;
                    state = State.SEARCHING;
                    super.visitFieldInsn(opcode, owner, name, descriptor);
                    return;
                }
                super.visitInsn(Opcodes.ACONST_NULL);
                super.visitFieldInsn(opcode, owner, name, descriptor);
                state = State.DONE;
                elided++;
                return;
            }
            if (!passing()) {
                violated = true;
            }
            super.visitFieldInsn(opcode, owner, name, descriptor);
        }

        @Override
        public void visitMaxs(final int stack, final int locals) {
            if (violated || state != State.DONE) {
                elided = 0;
            }
            super.visitMaxs(stack, locals);
        }
    }

    /** Position inside the reviewed construction sequence. */
    private enum State {
        /** Looking for the reviewed construction sequence. */
        SEARCHING,
        /** The wrapper type was pushed; the duplication follows. */
        AWAIT_DUP,
        /** The duplicated reference is on the stack; the holder reference follows. */
        AWAIT_RECEIVER,
        /** The holder reference is on the stack; the wrapper constructor call follows. */
        AWAIT_CONSTRUCTOR,
        /** The wrapper is constructed; the holder field store follows. */
        AWAIT_STORE,
        /** The reviewed sequence was replaced. */
        DONE
    }
}
