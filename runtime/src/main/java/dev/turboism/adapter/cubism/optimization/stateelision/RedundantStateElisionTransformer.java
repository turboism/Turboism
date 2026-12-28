package dev.turboism.adapter.cubism.optimization.stateelision;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Entry-level redundant-GL-state elision transformer for the bundled JOGL
 * {@code GL4bcImpl}. For each tracked setter the injected consult
 * ({@code MethodHandle.invokeExact (Ljava/lang/Object;IIIII)Z}) runs inside an
 * always-fall-through {@code Throwable} guard; a true result returns before
 * the native dispatch. The original body is additionally wrapped in a
 * catch-all whose handler clears the context and rethrows, so a thrown call
 * never leaves a signature recorded that the driver did not apply.
 * Invalidator methods emit a fire-and-forget notify at entry; a slot failure
 * there falls back to a context clear through the exception slot.
 */
public final class RedundantStateElisionTransformer implements ClassFileTransformer {

    private static final String CONTRACT_ID = "redundant-state-elision";

    /** Opt-in validation switch; the experiment is inert without it. */
    public static final String ENABLE_PROPERTY = "turboism.validation.redundantStateElision";

    /** Human-readable target description for the ACTIVE marker. */
    public static final String OWNER_DESCRIPTION = "jogamp/opengl/gl4/GL4bcImpl";

    private final ClassLoader loader;
    private final Path artifact;
    private final Map<String, List<String>> shapes = new HashMap<>();
    private final Map<String, Integer> locals = new HashMap<>();
    private final Map<Integer, String> invalidatorNames = new LinkedHashMap<>();
    private volatile String failure;
    private volatile boolean rewrote;
    private volatile int matches, lastSites;
    private Runnable onRejection = () -> {};

    /**
     * Creates an inert transform from official JOGL reference bytes.
     * @param loader the exact defining loader of {@code GL4bcImpl}
     * @param artifact the digest-attested {@code jogl-all.jar}
     * @param reference the official {@code GL4bcImpl} class bytes
     * @throws IllegalArgumentException if a tracked method is absent, duplicated or non-concrete
     */
    public RedundantStateElisionTransformer(final ClassLoader loader, final Path artifact, final byte[] reference) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.artifact =
                Objects.requireNonNull(artifact, "artifact").toAbsolutePath().normalize();
        final int[] count = {0};
        AdapterBytecode.newClassReader(Objects.requireNonNull(reference, "reference"))
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                final Integer site = RedundantStateElisionTarget.SITES.get(name + descriptor);
                                if (site == null) return null;
                                count[0]++;
                                if ((access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE | Opcodes.ACC_STATIC)) != 0) {
                                    throw new IllegalArgumentException(
                                            "tracked method not concrete: " + name + descriptor);
                                }
                                final List<String> shape = ReviewedMethodShape.resolveExpected(
                                        CONTRACT_ID,
                                        "default",
                                        reference,
                                        RedundantStateElisionTarget.OWNER,
                                        name,
                                        descriptor);
                                if (shape == null) {
                                    throw new IllegalArgumentException(
                                            "tracked method unreadable: " + name + descriptor);
                                }
                                shapes.put(name + descriptor, shape);
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMaxs(final int stack, final int maxLocals) {
                                        locals.put(name + descriptor, maxLocals);
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (count[0] != RedundantStateElisionTarget.SITES.size()
                || shapes.size() != RedundantStateElisionTarget.SITES.size()
                || locals.size() != RedundantStateElisionTarget.SITES.size()) {
            throw new IllegalArgumentException("incomplete tracked method inventory: " + count[0]);
        }
    }

    /**
     * Registers a fail-closed action before installing this transformer.
     *
     * @param action the action
     */
    public void onRejection(final Runnable action) {
        onRejection = Objects.requireNonNull(action, "action");
    }

    /**
     * Returns the latest rejection, or null.
     *
     * @return the failure
     */
    public String failure() {
        return failure;
    }

    /**
     * Returns successful class rewrites, not method counts.
     *
     * @return the matches
     */
    public int matches() {
        return matches;
    }

    /**
     * Returns whether this transformer rewrote the class at least once.
     *
     * @return {@code true} if rewrote succeeds
     */
    public boolean rewrote() {
        return rewrote;
    }

    /**
     * Returns the invalidator site-id → method-name map discovered during the last transform.
     *
     * @return the invalidator names
     */
    public Map<Integer, String> invalidatorNames() {
        return invalidatorNames;
    }

    /**
     * Returns the number of methods instrumented by the last transform.
     *
     * @return the sites
     */
    public int sites() {
        return lastSites;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader actualLoader,
            final String name,
            final Class<?> type,
            final ProtectionDomain domain,
            final byte[] bytes) {
        if (actualLoader != loader || !RedundantStateElisionTarget.OWNER.equals(name) || bytes == null) {
            return null;
        }
        try {
            if (!HostCodeSource.matchesArtifact(domain, artifact)) {
                throw new IllegalArgumentException("state-elision artifact mismatch");
            }
            for (final var entry : shapes.entrySet()) {
                final String method = entry.getKey().substring(0, entry.getKey().indexOf('('));
                final String descriptor =
                        entry.getKey().substring(entry.getKey().indexOf('('));
                if (!entry.getValue()
                        .equals(ReviewedMethodShape.readObserved(
                                CONTRACT_ID,
                                "default",
                                bytes,
                                RedundantStateElisionTarget.OWNER,
                                method,
                                descriptor))) {
                    throw new IllegalArgumentException("tracked method shape mismatch: " + entry.getKey());
                }
            }
            final ClassReader reader = AdapterBytecode.newClassReader(bytes);
            final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
            invalidatorNames.clear();
            final int[] sites = {0};
            reader.accept(
                    new ClassVisitor(Opcodes.ASM9, writer) {
                        private int classVersion;

                        @Override
                        public void visit(
                                final int version,
                                final int access,
                                final String className,
                                final String signature,
                                final String superName,
                                final String[] interfaces) {
                            this.classVersion = version;
                            super.visit(version, access, className, signature, superName, interfaces);
                        }

                        @Override
                        public MethodVisitor visitMethod(
                                final int access,
                                final String method,
                                final String descriptor,
                                final String signature,
                                final String[] exceptions) {
                            final MethodVisitor original =
                                    super.visitMethod(access, method, descriptor, signature, exceptions);
                            if ((access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) return original;
                            final Integer site = RedundantStateElisionTarget.SITES.get(method + descriptor);
                            if (site != null) {
                                sites[0]++;
                                return new Consult(original, classVersion, site, locals.get(method + descriptor));
                            }
                            if ((access & Opcodes.ACC_STATIC) == 0 && RedundantStateElisionTarget.invalidates(method)) {
                                final int invalidatorSite =
                                        RedundantStateElisionTarget.INVALIDATOR_BASE + invalidatorNames.size();
                                invalidatorNames.put(invalidatorSite, method);
                                sites[0]++;
                                return new Notify(original, classVersion, invalidatorSite);
                            }
                            return original;
                        }
                    },
                    ClassReader.EXPAND_FRAMES);
            final byte[] changed = writer.toByteArray();
            rewrote = true;
            matches++;
            lastSites = sites[0];
            return changed;
        } catch (final Exception | LinkageError problem) {
            failure = problem.toString();
            onRejection.run();
            return null;
        }
    }

    private record Handler(Label start, Label end, Label target, String type) {}

    /** Tracked-setter observer: entry consult with early return, body wrapped catch-all. */
    private static final class Consult extends MethodVisitor {
        private final int classVersion;
        private final int site;
        private final int base;
        private final int arity;
        private final List<Handler> originalHandlers = new ArrayList<>();
        private final Label bodyStart = new Label(), bodyEnd = new Label(), exceptionalExit = new Label();

        Consult(final MethodVisitor visitor, final int classVersion, final int site, final int base) {
            super(Opcodes.ASM9, visitor);
            this.classVersion = classVersion;
            this.site = site;
            this.base = base;
            this.arity = RedundantStateElisionTarget.SITE_ARITY[site];
        }

        @Override
        public void visitTryCatchBlock(final Label start, final Label end, final Label handler, final String type) {
            originalHandlers.add(new Handler(start, end, handler, type));
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label start = new Label(), end = new Label(), failure = new Label();
            final Label discard = new Label(), done = new Label();
            super.visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
            super.visitLabel(start);
            SlotBridgeEmitter.emitMethodHandleConsult(
                    this, classVersion, RedundantStateElisionBridge.CONSULT_PROPERTY, discard);
            super.visitVarInsn(Opcodes.ALOAD, 0);
            pushInt(site);
            for (int i = 0; i < 4; i++) {
                if (i < arity) {
                    super.visitVarInsn(Opcodes.ILOAD, i + 1);
                } else {
                    super.visitInsn(Opcodes.ICONST_0);
                }
            }
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    "java/lang/invoke/MethodHandle",
                    "invokeExact",
                    "(Ljava/lang/Object;IIIII)Z",
                    false);
            super.visitJumpInsn(Opcodes.IFEQ, done);
            super.visitInsn(Opcodes.RETURN);
            super.visitLabel(end);
            super.visitLabel(discard);
            super.visitInsn(Opcodes.POP);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(failure);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(done);
            super.visitLabel(bodyStart);
        }

        @Override
        public void visitMaxs(final int stack, final int localCount) {
            super.visitLabel(bodyEnd);
            super.visitLabel(exceptionalExit);
            super.visitVarInsn(Opcodes.ASTORE, base);
            emitExceptionNotify();
            super.visitVarInsn(Opcodes.ALOAD, base);
            super.visitInsn(Opcodes.ATHROW);
            for (final Handler handler : originalHandlers) {
                super.visitTryCatchBlock(handler.start, handler.end, handler.target, handler.type);
            }
            super.visitTryCatchBlock(bodyStart, bodyEnd, exceptionalExit, null);
            super.visitMaxs(stack, Math.max(localCount, base + 1));
        }

        /** {@code slot.exception(this)} inside an always-fall-through guard. */
        private void emitExceptionNotify() {
            final Label start = new Label(), end = new Label(), failure = new Label();
            final Label discard = new Label(), done = new Label();
            super.visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
            super.visitLabel(start);
            SlotBridgeEmitter.emitMethodHandleConsult(
                    this, classVersion, RedundantStateElisionBridge.EXCEPTION_PROPERTY, discard);
            super.visitVarInsn(Opcodes.ALOAD, 0);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    "java/lang/invoke/MethodHandle",
                    "invokeExact",
                    "(Ljava/lang/Object;)V",
                    false);
            super.visitLabel(end);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(discard);
            super.visitInsn(Opcodes.POP);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(failure);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(done);
        }

        private void pushInt(final int value) {
            if (value >= -1 && value <= 5) {
                super.visitInsn(Opcodes.ICONST_0 + value);
            } else {
                super.visitIntInsn(Opcodes.BIPUSH, value);
            }
        }
    }

    /**
     * Invalidator observer: notifies at entry; a slot failure falls back to a
     * context clear through the exception slot so a broken bridge still fails
     * safe rather than tracking stale state.
     */
    private static final class Notify extends MethodVisitor {
        private final int classVersion;
        private final int site;

        Notify(final MethodVisitor visitor, final int classVersion, final int site) {
            super(Opcodes.ASM9, visitor);
            this.classVersion = classVersion;
            this.site = site;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label start = new Label(), end = new Label(), failure = new Label();
            final Label discard = new Label(), done = new Label();
            super.visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
            super.visitLabel(start);
            SlotBridgeEmitter.emitMethodHandleConsult(
                    this, classVersion, RedundantStateElisionBridge.INVALIDATE_PROPERTY, discard);
            super.visitVarInsn(Opcodes.ALOAD, 0);
            pushInt(site);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    "java/lang/invoke/MethodHandle",
                    "invokeExact",
                    "(Ljava/lang/Object;I)V",
                    false);
            super.visitLabel(end);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(discard);
            super.visitInsn(Opcodes.POP);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(failure);
            super.visitInsn(Opcodes.POP);
            emitClearFallback();
            super.visitLabel(done);
        }

        /** {@code slot.exception(this)} inside its own guard; failure just continues. */
        private void emitClearFallback() {
            final Label start = new Label(), end = new Label(), failure = new Label();
            final Label discard = new Label(), done = new Label();
            super.visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
            super.visitLabel(start);
            SlotBridgeEmitter.emitMethodHandleConsult(
                    this, classVersion, RedundantStateElisionBridge.EXCEPTION_PROPERTY, discard);
            super.visitVarInsn(Opcodes.ALOAD, 0);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    "java/lang/invoke/MethodHandle",
                    "invokeExact",
                    "(Ljava/lang/Object;)V",
                    false);
            super.visitLabel(end);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(discard);
            super.visitInsn(Opcodes.POP);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(failure);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(done);
        }

        private void pushInt(final int value) {
            if (value <= 5) {
                super.visitInsn(Opcodes.ICONST_0 + value);
            } else if (value <= Byte.MAX_VALUE) {
                super.visitIntInsn(Opcodes.BIPUSH, value);
            } else {
                super.visitIntInsn(Opcodes.SIPUSH, value);
            }
        }
    }
}
