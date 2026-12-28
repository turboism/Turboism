package dev.turboism.adapter.cubism.optimization.lineupload;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.List;
import java.util.Objects;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Rewrites {@code GLineRenderer.updateMeshData()} with a guarded entry consult so the
 * selected buffer wrappers can be marked dirty from their actual content instead of
 * unconditionally marking positions, colors and indices.
 *
 * <p>The woven code only references JDK functional interfaces and
 * {@link System#getProperties()}; no Turboism class is visible to the host loader.
 * Any absent slot, shape drift, extraction failure or thrown callback falls through
 * to the untouched native body, which marks all three buffers as before.</p>
 */
public final class LineRendererUploadSplitTransformer implements ClassFileTransformer {

    private static final String CONTRACT_ID = "line-renderer-upload-split";

    private final ClassLoader loader;
    private final Path artifact;
    private final List<String> shape;
    private volatile String failure;
    private volatile int matches;

    /**
     * @param loader the admitted host class loader
     * @param artifact the exact reviewed JAR
     * @param reference the official {@code GLineRenderer} bytes
     */
    public LineRendererUploadSplitTransformer(final ClassLoader loader, final Path artifact, final byte[] reference) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.artifact =
                Objects.requireNonNull(artifact, "artifact").toAbsolutePath().normalize();
        Objects.requireNonNull(reference, "reference");
        shape = ReviewedMethodShape.resolveExpected(
                CONTRACT_ID,
                "default",
                reference,
                LineRendererUploadSplitTarget.OWNER,
                LineRendererUploadSplitTarget.METHOD,
                LineRendererUploadSplitTarget.DESCRIPTOR);
        if (shape == null) {
            throw new IllegalArgumentException("reviewed line-renderer update method absent");
        }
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
     * Returns the number of rewritten classes.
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
        if (actualLoader != loader || !LineRendererUploadSplitTarget.OWNER.equals(name) || bytes == null) {
            return null;
        }
        try {
            if (!HostCodeSource.matchesArtifact(domain, artifact)) {
                failure = "line-renderer source mismatch: " + name;
                return null;
            }
            if (!shape.equals(ReviewedMethodShape.readObserved(
                    CONTRACT_ID,
                    "default",
                    bytes,
                    name,
                    LineRendererUploadSplitTarget.METHOD,
                    LineRendererUploadSplitTarget.DESCRIPTOR))) {
                failure = "GLineRenderer.updateMeshData shape changed";
                return null;
            }
            final ClassReader reader = AdapterBytecode.newClassReader(bytes);
            final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
            final boolean[] applied = {false};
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
                            if (!LineRendererUploadSplitTarget.METHOD.equals(method)
                                    || !LineRendererUploadSplitTarget.DESCRIPTOR.equals(descriptor)) {
                                return visitor;
                            }
                            applied[0] = true;
                            return new MethodVisitor(Opcodes.ASM9, visitor) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    emitEntryGuard();
                                }

                                private void emitEntryGuard() {
                                    final Label start = new Label(), end = new Label(), handler = new Label();
                                    final Label discard = new Label(), nativePath = new Label();
                                    visitTryCatchBlock(start, end, handler, "java/lang/Throwable");
                                    visitLabel(start);
                                    SlotBridgeEmitter.emitGetSlot(
                                            this, classVersion, LineRendererUploadSplitBridge.PREDICATE_PROPERTY);
                                    visitInsn(Opcodes.DUP);
                                    visitTypeInsn(Opcodes.INSTANCEOF, "java/util/function/Predicate");
                                    visitJumpInsn(Opcodes.IFEQ, discard);
                                    visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/Predicate");
                                    visitVarInsn(Opcodes.ALOAD, 0);
                                    visitMethodInsn(
                                            Opcodes.INVOKEINTERFACE,
                                            "java/util/function/Predicate",
                                            "test",
                                            "(Ljava/lang/Object;)Z",
                                            true);
                                    visitJumpInsn(Opcodes.IFEQ, nativePath);
                                    visitInsn(Opcodes.RETURN);
                                    visitLabel(end);
                                    visitLabel(discard);
                                    visitInsn(Opcodes.POP);
                                    visitJumpInsn(Opcodes.GOTO, nativePath);
                                    visitLabel(handler);
                                    visitInsn(Opcodes.POP);
                                    visitLabel(nativePath);
                                }
                            };
                        }
                    },
                    ClassReader.EXPAND_FRAMES);
            if (!applied[0]) {
                failure = "GLineRenderer.updateMeshData absent";
                return null;
            }
            final byte[] result = writer.toByteArray();

            matches++;
            return result;
        } catch (Exception | LinkageError rejected) {
            final StackTraceElement[] trace = rejected.getStackTrace();
            failure = rejected + " at " + (trace.length == 0 ? "<no frames>" : trace[0].toString());
            return null;
        }
    }
}
