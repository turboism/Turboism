package dev.turboism.adapter.cubism.optimization.psd;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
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
 * Resolves the PSD folder Pass Through blend key ({@code "pass"}) to {@code CBlend_PassThrough}
 * inside {@code ACBlend.Companion.a(String)}.
 *
 * <p>Cubism Editor defines {@code CBlend_PassThrough} and {@code layer.a.PassThrough} but omits
 * the {@code "pass"} entry from {@code ACBlend.keyMap}, causing an unsupported-blend error and
 * {@code CBlend_NotSupported} fallback whenever a PSD folder uses Pass Through. This rewrite
 * intercepts the single fallback site before the error log so {@code "pass"} resolves to
 * {@code CBlend_PassThrough} without mutating shared map state.</p>
 */
public final class PsdPassThroughBlendTransformer implements ClassFileTransformer {

    private static final String CONTRACT_ID = "psd-pass-through-blend";
    /** Exact host class carrying the PSD blend lookup companion method. */
    public static final String OWNER = OptimizationAtlasHostNames.PSD_PASS_THROUGH_BLEND_OWNER;
    /** Exact reviewed lookup method name. */
    public static final String METHOD = OptimizationAtlasHostNames.PSD_PASS_THROUGH_BLEND_METHOD;
    /** Exact descriptor of {@link #METHOD}. */
    public static final String DESCRIPTOR = "(Ljava/lang/String;)Lcom/live2d/graphics/psd/blend/ACBlend;";

    private static final String TABLE_NAME = "psd-pass-through-blend";
    private static final String PASS_THROUGH_KEY = "pass";
    private static final String PASS_THROUGH_CLASS = "com/live2d/graphics/psd/blend/CBlend_PassThrough";
    private static final String NOT_SUPPORTED_CLASS = "com/live2d/graphics/psd/blend/CBlend_NotSupported";
    private static final String SYSTEM_CLASS = "java/lang/System";
    private static final String ERR_FIELD = "err";
    private static final String PRINT_STREAM_DESCRIPTOR = "Ljava/io/PrintStream;";
    private static final String STRING_CLASS = "java/lang/String";
    private static final String EQUALS_METHOD = "equals";
    private static final String EQUALS_DESCRIPTOR = "(Ljava/lang/Object;)Z";
    private static final String INIT_METHOD = "<init>";
    private static final String NO_ARG_VOID_DESCRIPTOR = "()V";
    private static final int KEY_LOCAL_SLOT = 1;
    private static final int EXPECTED_FALLBACK_SITES = 1;

    private static final Map<String, List<String>> REVIEWED_CLASSES = TargetClassTable.load(TABLE_NAME);

    private final ClassLoader loader;
    private final Path artifact;
    private final List<String> shape;
    private volatile String failure;
    private volatile int matches;

    /**
     * Creates a fail-closed transformer bound to one host loader, archive, and reviewed class bytes.
     *
     * @param loader admitted host class loader
     * @param artifact expected defining archive
     * @param reference original {@code ACBlend$a} class bytes from that archive
     * @throws IllegalArgumentException when the reviewed lookup method or fallback site is absent
     */
    public PsdPassThroughBlendTransformer(final ClassLoader loader, final Path artifact, final byte[] reference) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.artifact =
                Objects.requireNonNull(artifact, "artifact").toAbsolutePath().normalize();
        this.shape = ReviewedMethodShape.resolveExpected(CONTRACT_ID, "default", reference, OWNER, METHOD, DESCRIPTOR);
        if (shape == null) {
            throw new IllegalArgumentException("reviewed PSD blend lookup method absent");
        }
        verifyReferenceShape(reference);
    }

    /**
     * Returns reviewed target classes keyed by Cubism Editor version.
     *
     * @return the target classes
     */
    public static Map<String, List<String>> targetClasses() {
        return REVIEWED_CLASSES;
    }

    /**
     * Returns the most recent rejection reason, or null when no rejection occurred.
     *
     * @return the failure
     */
    public String failure() {
        return failure;
    }

    /**
     * Returns the number of successful transformations.
     *
     * @return the matches
     */
    public int matches() {
        return matches;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader actualLoader,
            final String name,
            final Class<?> type,
            final ProtectionDomain domain,
            final byte[] bytes) {
        if (actualLoader != loader || !OWNER.equals(name) || bytes == null) {
            return null;
        }
        try {
            if (!HostCodeSource.matchesArtifact(domain, artifact)) {
                failure = "psd blend source mismatch";
                return null;
            }
            if (!shape.equals(
                    ReviewedMethodShape.readObserved(CONTRACT_ID, "default", bytes, OWNER, METHOD, DESCRIPTOR))) {
                failure = "psd blend lookup method changed";
                return null;
            }
            final int[] injected = {0};
            final ClassReader reader = AdapterBytecode.newClassReader(bytes);
            final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
            reader.accept(
                    new ClassVisitor(Opcodes.ASM9, writer) {
                        @Override
                        public MethodVisitor visitMethod(
                                final int access,
                                final String method,
                                final String descriptor,
                                final String signature,
                                final String[] exceptions) {
                            final MethodVisitor original =
                                    super.visitMethod(access, method, descriptor, signature, exceptions);
                            return METHOD.equals(method) && DESCRIPTOR.equals(descriptor)
                                    ? new PassThroughFallbackVisitor(original, injected)
                                    : original;
                        }
                    },
                    ClassReader.EXPAND_FRAMES);
            if (injected[0] != EXPECTED_FALLBACK_SITES) {
                failure = "unexpected psd blend fallback site count: " + injected[0];
                return null;
            }
            matches++;
            return writer.toByteArray();
        } catch (final Exception | LinkageError rejected) {
            failure = rejected.toString();
            return null;
        }
    }

    /** Rejects class bytes that lack the exact single fallback site or already handle Pass Through. */
    private static void verifyReferenceShape(final byte[] reference) {
        final int[] errSites = {0};
        final int[] notSupportedSites = {0};
        final boolean[] alreadyHandlesPassThrough = {false};
        AdapterBytecode.newClassReader(reference)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!METHOD.equals(name) || !DESCRIPTOR.equals(descriptor)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitFieldInsn(
                                            final int opcode,
                                            final String owner,
                                            final String fieldName,
                                            final String fieldDescriptor) {
                                        if (isSystemErrLoad(opcode, owner, fieldName, fieldDescriptor)) {
                                            errSites[0]++;
                                        }
                                    }

                                    @Override
                                    public void visitTypeInsn(final int opcode, final String type) {
                                        if (opcode == Opcodes.NEW && NOT_SUPPORTED_CLASS.equals(type)) {
                                            notSupportedSites[0]++;
                                        }
                                        if (PASS_THROUGH_CLASS.equals(type)) {
                                            alreadyHandlesPassThrough[0] = true;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (alreadyHandlesPassThrough[0]) {
            throw new IllegalArgumentException("PSD blend lookup already references CBlend_PassThrough");
        }
        if (errSites[0] != EXPECTED_FALLBACK_SITES || notSupportedSites[0] != EXPECTED_FALLBACK_SITES) {
            throw new IllegalArgumentException("unexpected PSD blend fallback shape: errSites=" + errSites[0]
                    + " notSupportedSites=" + notSupportedSites[0]);
        }
    }

    private static boolean isSystemErrLoad(
            final int opcode, final String owner, final String name, final String descriptor) {
        return opcode == Opcodes.GETSTATIC
                && SYSTEM_CLASS.equals(owner)
                && ERR_FIELD.equals(name)
                && PRINT_STREAM_DESCRIPTOR.equals(descriptor);
    }

    private static final class PassThroughFallbackVisitor extends MethodVisitor {
        private final int[] injected;

        PassThroughFallbackVisitor(final MethodVisitor delegate, final int[] injected) {
            super(Opcodes.ASM9, delegate);
            this.injected = injected;
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            if (isSystemErrLoad(opcode, owner, name, descriptor)) {
                final Label notPassThrough = new Label();
                super.visitLdcInsn(PASS_THROUGH_KEY);
                super.visitVarInsn(Opcodes.ALOAD, KEY_LOCAL_SLOT);
                super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, STRING_CLASS, EQUALS_METHOD, EQUALS_DESCRIPTOR, false);
                super.visitJumpInsn(Opcodes.IFEQ, notPassThrough);
                super.visitTypeInsn(Opcodes.NEW, PASS_THROUGH_CLASS);
                super.visitInsn(Opcodes.DUP);
                super.visitMethodInsn(
                        Opcodes.INVOKESPECIAL, PASS_THROUGH_CLASS, INIT_METHOD, NO_ARG_VOID_DESCRIPTOR, false);
                super.visitInsn(Opcodes.ARETURN);
                super.visitLabel(notPassThrough);
                injected[0]++;
            }
            super.visitFieldInsn(opcode, owner, name, descriptor);
        }
    }
}
