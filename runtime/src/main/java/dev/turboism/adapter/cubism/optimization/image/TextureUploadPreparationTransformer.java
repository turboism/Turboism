package dev.turboism.adapter.cubism.optimization.image;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.OptimizationRenderHostNames;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Substitutes only the image argument of one reviewed native texture-creation call. */
public final class TextureUploadPreparationTransformer implements ClassFileTransformer {
    private static final String CONTRACT_ID = "texture-upload-preparation";
    private static final BytecodeContractTable.MethodContract METHOD_CONTRACT =
            BytecodeContractTable.load(CONTRACT_ID).method("default");
    private static final int SCRATCH_SLOT_BUDGET =
            METHOD_CONTRACT.scratchSlots().budget();
    /** Exact 5.3.x native texture factory. */
    public static final String TARGET = OptimizationRenderHostNames.textureUploadPreparationTargetDefault();
    /** Same factory owner on Cubism 5.2.x, where the class kept its earlier name. */
    public static final String TARGET_52 = OptimizationRenderHostNames.textureUploadPreparationTargetValues().stream()
            .filter(owner -> !owner.equals(TARGET))
            .findFirst()
            .orElseThrow();
    /** The profiled factory overload; the other overload remains untouched. */
    public static final String METHOD_DESCRIPTOR = OptimizationRenderHostNames.METHOD_DESCRIPTOR;

    private static final String CALLEE = "com/jogamp/opengl/util/texture/awt/AWTTextureIO";
    private static final String CALL_DESCRIPTOR =
            "(Lcom/jogamp/opengl/GLProfile;Ljava/awt/image/BufferedImage;Z)Lcom/jogamp/opengl/util/texture/Texture;";
    private final ClassLoader expectedLoader;
    private final Path artifact;
    private final String owner;
    private final List<String> reviewedShape;
    private volatile int matches;
    private volatile String failure;

    /**
     * Reference bytes come from the installer's verified target-class snapshot.
     *
     * @param loader the loader
     * @param artifact the artifact
     * @param reference the reference
     */
    public TextureUploadPreparationTransformer(ClassLoader loader, Path artifact, byte[] reference) {
        this(loader, artifact, reference, TARGET);
    }

    /**
     * Reference bytes come from the installer's verified target-class snapshot for the
     * bound generation's factory owner ({@link #TARGET} on 5.3.x, {@link #TARGET_52} on
     * 5.2.x).
     *
     * @param loader the loader
     * @param artifact the artifact
     * @param reference the reference
     * @param owner the owner
     */
    public TextureUploadPreparationTransformer(ClassLoader loader, Path artifact, byte[] reference, String owner) {
        expectedLoader = loader;
        this.artifact = artifact == null ? null : artifact.toAbsolutePath().normalize();
        this.owner = Objects.requireNonNull(owner, "owner");
        reviewedShape = ReviewedMethodShape.resolveExpected(
                METHOD_CONTRACT, reference, owner, OptimizationRenderHostNames.REVIEWED_SHAPE, METHOD_DESCRIPTOR);
        if (reviewedShape == null) throw new IllegalArgumentException("reviewed texture factory absent");
    }

    /**
     * The factory owner named for one reviewed generation. Each block names exactly
     * one class — {@link #TARGET} on 5.3.x, {@link #TARGET_52} on 5.2.x — so the owner is
     * recovered from the table rather than restated here.
     *
     * @param version the version
     * @return the owner for version
     */
    public static String ownerForVersion(String version) {
        List<String> block = targetClasses().get(version);
        if (block == null || block.size() != 1) {
            throw new IllegalArgumentException("no single texture factory target class for version " + version);
        }
        return block.get(0);
    }

    @Override
    public byte[] transform(
            Module module, ClassLoader loader, String name, Class<?> redefined, ProtectionDomain domain, byte[] bytes) {
        if (loader != expectedLoader || !owner.equals(name) || bytes == null) return null;
        try {
            if (artifact != null && !HostCodeSource.matchesArtifact(domain, artifact)) return null;
            if (!reviewedShape.equals(ReviewedMethodShape.readObserved(
                    CONTRACT_ID, "default", bytes, owner, OptimizationRenderHostNames.METHOD_A2, METHOD_DESCRIPTOR))) {
                failure = "native texture factory body differs from reviewed artifact";
                return null;
            }
            int[] sites = {0}, locals = {0};
            ClassReader reader = AdapterBytecode.newClassReader(bytes);
            reader.accept(
                    new ClassVisitor(Opcodes.ASM9) {
                        @Override
                        public MethodVisitor visitMethod(
                                int access, String name, String desc, String signature, String[] exceptions) {
                            if (!name.equals(OptimizationRenderHostNames.METHOD_A3) || !desc.equals(METHOD_DESCRIPTOR))
                                return null;
                            return new MethodVisitor(Opcodes.ASM9) {
                                @Override
                                public void visitMethodInsn(
                                        int op, String owner, String method, String descriptor, boolean itf) {
                                    if (call(op, owner, method, descriptor)) sites[0]++;
                                }

                                @Override
                                public void visitMaxs(int stack, int localCount) {
                                    locals[0] = localCount;
                                }
                            };
                        }
                    },
                    ClassReader.SKIP_FRAMES);
            if (sites[0] != 1) {
                failure = "native texture factory call-site count differs";
                return null;
            }
            ClassWriter writer = HostClassWriters.newFrameWriter(reader, expectedLoader);
            reader.accept(
                    new ClassVisitor(Opcodes.ASM9, writer) {
                        private int classVersion;

                        @Override
                        public void visit(
                                int version,
                                int access,
                                String name,
                                String signature,
                                String superName,
                                String[] interfaces) {
                            this.classVersion = version;
                            super.visit(version, access, name, signature, superName, interfaces);
                        }

                        @Override
                        public MethodVisitor visitMethod(
                                int access, String name, String desc, String signature, String[] exceptions) {
                            MethodVisitor original = super.visitMethod(access, name, desc, signature, exceptions);
                            return name.equals(OptimizationRenderHostNames.METHOD_A4) && desc.equals(METHOD_DESCRIPTOR)
                                    ? new Preparation(original, classVersion, locals[0])
                                    : original;
                        }
                    },
                    ClassReader.EXPAND_FRAMES);
            byte[] output = writer.toByteArray();

            matches++;
            return output;
        } catch (Exception | LinkageError rejected) {
            failure = rejected.toString();
            return null;
        }
    }

    /**
     * Successful exact-owner transformations.
     *
     * @return the matches
     */
    public int matches() {
        return matches;
    }
    /**
     * Last admission/transform failure.
     *
     * @return the failure
     */
    public String failure() {
        return failure;
    }

    private static boolean call(int op, String owner, String name, String descriptor) {
        return op == Opcodes.INVOKESTATIC
                && owner.equals(CALLEE)
                && name.equals("newTexture")
                && descriptor.equals(CALL_DESCRIPTOR);
    }

    private static final class Preparation extends MethodVisitor {
        final int classVersion;
        final int base;
        final List<Handler> handlers = new ArrayList<>();

        Preparation(MethodVisitor original, int classVersion, int base) {
            super(Opcodes.ASM9, original);
            this.classVersion = classVersion;
            this.base = base;
        }

        @Override
        public void visitTryCatchBlock(Label start, Label end, Label target, String type) {
            handlers.add(new Handler(start, end, target, type));
        }

        @Override
        public void visitMethodInsn(int op, String owner, String name, String descriptor, boolean itf) {
            if (!call(op, owner, name, descriptor)) {
                super.visitMethodInsn(op, owner, name, descriptor, itf);
                return;
            }
            // Keep the original profile/mipmap inputs and the original native call itself.
            super.visitVarInsn(Opcodes.ISTORE, base);
            super.visitVarInsn(Opcodes.ASTORE, base + 1);
            super.visitVarInsn(Opcodes.ASTORE, base + 2);
            Label start = new Label(),
                    end = new Label(),
                    handler = new Label(),
                    discard = new Label(),
                    invoke = new Label();
            super.visitTryCatchBlock(start, end, handler, "java/lang/Throwable");
            super.visitLabel(start);
            SlotBridgeEmitter.emitGetSlot(this, classVersion, TextureUploadPreparationBridge.CALLBACK_PROPERTY);
            this.visitInsn(Opcodes.DUP);
            this.visitTypeInsn(Opcodes.INSTANCEOF, "java/util/function/BiFunction");
            super.visitJumpInsn(Opcodes.IFEQ, discard);
            super.visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/BiFunction");
            super.visitVarInsn(Opcodes.ALOAD, base + 1);
            super.visitVarInsn(Opcodes.ALOAD, base + 2);
            super.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    "java/util/function/BiFunction",
                    "apply",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                    true);
            super.visitInsn(Opcodes.DUP);
            super.visitTypeInsn(Opcodes.INSTANCEOF, "java/awt/image/BufferedImage");
            super.visitJumpInsn(Opcodes.IFEQ, discard);
            super.visitTypeInsn(Opcodes.CHECKCAST, "java/awt/image/BufferedImage");
            super.visitVarInsn(Opcodes.ASTORE, base + 3);
            for (String dimension : List.of("getWidth", "getHeight")) {
                super.visitVarInsn(Opcodes.ALOAD, base + 3);
                super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/awt/image/BufferedImage", dimension, "()I", false);
                super.visitVarInsn(Opcodes.ALOAD, base + 1);
                super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/awt/image/BufferedImage", dimension, "()I", false);
                super.visitJumpInsn(Opcodes.IF_ICMPNE, end);
            }
            super.visitVarInsn(Opcodes.ALOAD, base + 3);
            super.visitVarInsn(Opcodes.ASTORE, base + 1);
            super.visitLabel(end);
            super.visitJumpInsn(Opcodes.GOTO, invoke);
            super.visitLabel(discard);
            super.visitInsn(Opcodes.POP);
            super.visitJumpInsn(Opcodes.GOTO, invoke);
            super.visitLabel(handler);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(invoke);
            super.visitVarInsn(Opcodes.ALOAD, base + 2);
            super.visitVarInsn(Opcodes.ALOAD, base + 1);
            super.visitVarInsn(Opcodes.ILOAD, base);
            super.visitMethodInsn(op, owner, name, descriptor, itf);
        }

        @Override
        public void visitMaxs(int stack, int locals) {
            for (Handler handler : handlers)
                super.visitTryCatchBlock(handler.start(), handler.end(), handler.target(), handler.type());
            super.visitMaxs(stack, Math.max(locals, base + SCRATCH_SLOT_BUDGET));
        }
    }

    private record Handler(Label start, Label end, Label target, String type) {}

    /**
     * Target classes this hook rewrites, keyed by internal name, per reviewed generation. A
     * repackaged or differently-declared artifact binds this hook only when
     * one distinct contract's targets exist; identical contracts merge.
     *
     * @return the target classes
     */
    public static Map<String, List<String>> targetClasses() {
        return REVIEWED_CLASSES;
    }

    private static final Map<String, List<String>> REVIEWED_CLASSES =
            TargetClassTable.load("texture-upload-preparation");
}
