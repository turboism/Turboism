package dev.turboism.adapter.cubism.optimization.physicsviewer;

import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Rewrites the two reviewed Physics Settings window seams: the render-rate value the viewer pushes to
 * its OpenGL panel, and the value and repaint loop of the attribute panel the physics substeps drive.
 */
public final class PhysicsViewerTransformer implements ClassFileTransformer {
    private static final String CONTRACT_ID = "physics-viewer";

    static {
        BytecodeContractTable.load(CONTRACT_ID);
    }

    private static final String FAILURE_SOURCE_MISMATCH = "physics viewer source is not the reviewed artifact";
    private static final String FAILURE_METHOD_ABSENT = "reviewed physics viewer method absent";
    private static final String FAILURE_SHAPE_MISMATCH = "physics viewer method shape mismatch";
    private static final String FAILURE_NOT_APPLIED = "physics viewer weave was not applied";
    private static final String FAILURE_LOCATOR_SEPARATOR = " at ";
    private static final String NO_FRAMES_MARKER = "<no frames>";
    private static final int NO_LOCAL_SLOT = -1;

    private final ClassLoader loader;
    private final Path artifact;
    private final PhysicsViewerTarget target;
    private final Set<String> allowedOwners;
    private final List<String> fpsApplyShape;
    private final List<String> parameterMapShape;
    private final int parameterMapLocals;
    private final Set<String> transformedOwners = ConcurrentHashMap.newKeySet();
    private volatile String failure;
    private volatile int matches;
    private volatile int sites;

    /**
     * Constructs a fail-closed transformer validated against the reference bytes of both owners.
     *
     * @param loader permitted host class loader
     * @param artifact normalized path to the admitted host JAR
     * @param references unmodified bytecode of each rewritten class, keyed by internal name
     * @param target reviewed physics-viewer contract
     * @throws IllegalArgumentException when a reviewed method is absent from its reference class
     */
    public PhysicsViewerTransformer(
            final ClassLoader loader,
            final Path artifact,
            final Map<String, byte[]> references,
            final PhysicsViewerTarget target) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.artifact =
                Objects.requireNonNull(artifact, "artifact").toAbsolutePath().normalize();
        this.target = Objects.requireNonNull(target, "target");
        Objects.requireNonNull(references, "references");
        this.allowedOwners = Set.copyOf(target.rewrittenOwners());
        final boolean reviewedContract = PhysicsViewerTarget.VIEWER_OWNER.equals(target.viewerOwner());
        fpsApplyShape = requireShape(
                reviewedContract,
                "viewerFpsApply",
                reference(references, target.viewerOwner()),
                target.viewerOwner(),
                target.fpsApplyMethod(),
                PhysicsViewerTarget.FPS_APPLY_DESCRIPTOR);
        final byte[] panelBytes = reference(references, target.attributePanelOwner());
        parameterMapShape = requireShape(
                reviewedContract,
                "attributePanelParameterMap",
                panelBytes,
                target.attributePanelOwner(),
                target.parameterMapMethod(),
                PhysicsViewerTarget.PARAMETER_MAP_DESCRIPTOR);
        parameterMapLocals = requireLocals(
                panelBytes,
                target.attributePanelOwner(),
                target.parameterMapMethod(),
                PhysicsViewerTarget.PARAMETER_MAP_DESCRIPTOR);
    }

    private static byte[] reference(final Map<String, byte[]> references, final String owner) {
        final byte[] bytes = references.get(owner);
        if (bytes == null) {
            throw new IllegalArgumentException(FAILURE_METHOD_ABSENT + ": " + owner);
        }
        return bytes;
    }

    private static List<String> requireShape(
            final boolean reviewedContract,
            final String methodKey,
            final byte[] bytes,
            final String owner,
            final String method,
            final String descriptor) {
        final List<String> shape = reviewedContract
                ? ReviewedMethodShape.resolveExpected(CONTRACT_ID, methodKey, bytes, owner, method, descriptor)
                : ReviewedMethodShape.read(bytes, owner, method, descriptor);
        if (shape == null) {
            throw new IllegalArgumentException(FAILURE_METHOD_ABSENT + ": " + owner + "." + method + descriptor);
        }
        return shape;
    }

    private static int requireLocals(
            final byte[] bytes, final String owner, final String method, final String descriptor) {
        final int locals = localSlots(bytes, owner, method, descriptor);
        if (locals == NO_LOCAL_SLOT) {
            throw new IllegalArgumentException(FAILURE_METHOD_ABSENT + ": " + owner + "." + method + descriptor);
        }
        return locals;
    }

    /**
     * Reads the declared local slot count of one reviewed method.
     *
     * <p>The attribute-panel fast path appends its own locals past this count, so it never reuses a
     * slot the original body reads before it writes one.</p>
     *
     * @param bytes classfile bytes to read
     * @param owner internal name the bytes are expected to define
     * @param method reviewed method name
     * @param descriptor reviewed method descriptor
     * @return the declared local slot count, or {@link #NO_LOCAL_SLOT} when the method does not qualify
     */
    static int localSlots(final byte[] bytes, final String owner, final String method, final String descriptor) {
        final ClassReader reader = HostClassWriters.newClassReader(bytes);
        if (!owner.equals(reader.getClassName())) {
            return NO_LOCAL_SLOT;
        }
        final int[] found = {0};
        final int[] locals = {NO_LOCAL_SLOT};
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        if (!method.equals(name) || !descriptor.equals(desc)) {
                            return null;
                        }
                        found[0]++;
                        if ((access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitMaxs(final int maxStack, final int maxLocals) {
                                locals[0] = maxLocals;
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found[0] == 1 ? locals[0] : NO_LOCAL_SLOT;
    }

    /**
     * Returns the most recent refusal reason recorded during transformation.
     *
     * @return failure detail, or {@code null} if every transform succeeded
     */
    public String failure() {
        return failure;
    }

    /**
     * Returns the number of rewritten class definitions.
     *
     * @return rewritten class count
     */
    public int matches() {
        return matches;
    }

    /**
     * Returns {@code 1} when {@code internalName} has already been woven, else {@code 0}.
     *
     * @param internalName internal name of the rewritten class
     * @return whether this transformer rewrote that class
     */
    public int matchesFor(final String internalName) {
        return transformedOwners.contains(internalName) ? 1 : 0;
    }

    /**
     * Returns the total number of rewritten methods.
     *
     * @return rewritten method site count
     */
    public int sites() {
        return sites;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader actualLoader,
            final String name,
            final Class<?> type,
            final ProtectionDomain domain,
            final byte[] bytes) {
        if (actualLoader != loader || bytes == null || name == null || !allowedOwners.contains(name)) {
            return null;
        }
        try {
            if (!HostCodeSource.matchesArtifact(domain, artifact)) {
                failure = FAILURE_SOURCE_MISMATCH;
                return null;
            }
            final boolean reviewedContract = PhysicsViewerTarget.VIEWER_OWNER.equals(target.viewerOwner());
            final boolean viewer = target.viewerOwner().equals(name);
            final String methodKey = viewer ? "viewerFpsApply" : "attributePanelParameterMap";
            final String method = viewer ? target.fpsApplyMethod() : target.parameterMapMethod();
            final String descriptor =
                    viewer ? PhysicsViewerTarget.FPS_APPLY_DESCRIPTOR : PhysicsViewerTarget.PARAMETER_MAP_DESCRIPTOR;
            final List<String> expected = viewer ? fpsApplyShape : parameterMapShape;
            final List<String> actual = reviewedContract
                    ? ReviewedMethodShape.readObserved(CONTRACT_ID, methodKey, bytes, name, method, descriptor)
                    : ReviewedMethodShape.read(bytes, name, method, descriptor);
            if (actual == null) {
                failure = FAILURE_METHOD_ABSENT;
                return null;
            }
            if (!expected.equals(actual)) {
                failure = FAILURE_SHAPE_MISMATCH;
                return null;
            }
            final ClassReader reader = HostClassWriters.newClassReader(bytes);
            final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
            final int[] appliedSites = {0};
            final ClassVisitor visitor =
                    HostClassWriters.preservingClassVersion(bytes, new ClassVisitor(Opcodes.ASM9, writer) {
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
                                final String methodName,
                                final String methodDescriptor,
                                final String signature,
                                final String[] exceptions) {
                            final MethodVisitor delegate =
                                    super.visitMethod(access, methodName, methodDescriptor, signature, exceptions);
                            if (!method.equals(methodName) || !descriptor.equals(methodDescriptor)) {
                                return delegate;
                            }
                            return viewer
                                    ? new FpsCapMethodVisitor(delegate, classVersion, appliedSites)
                                    : new ParameterMapMethodVisitor(
                                            delegate, classVersion, target, parameterMapLocals, appliedSites);
                        }
                    });
            reader.accept(visitor, ClassReader.EXPAND_FRAMES);
            if (appliedSites[0] != 1) {
                failure = FAILURE_NOT_APPLIED + " (" + appliedSites[0] + ")";
                return null;
            }
            sites += appliedSites[0];
            matches++;
            transformedOwners.add(name);
            return writer.toByteArray();
        } catch (final Exception | LinkageError rejected) {
            final StackTraceElement[] trace = rejected.getStackTrace();
            failure =
                    rejected + FAILURE_LOCATOR_SEPARATOR + (trace.length == 0 ? NO_FRAMES_MARKER : trace[0].toString());
            return null;
        }
    }

    /** Inserts the render-rate cap below the frames-per-second argument of the panel setter. */
    private static final class FpsCapMethodVisitor extends MethodVisitor {

        private final int classVersion;
        private final int[] appliedSites;

        private FpsCapMethodVisitor(final MethodVisitor delegate, final int classVersion, final int[] appliedSites) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.appliedSites = appliedSites;
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            if (opcode == Opcodes.INVOKEVIRTUAL
                    && PhysicsViewerTarget.GL_PANEL_OWNER.equals(owner)
                    && PhysicsViewerTarget.GL_FPS_SETTER_METHOD.equals(name)
                    && PhysicsViewerTarget.GL_FPS_SETTER_DESCRIPTOR.equals(descriptor)) {
                PhysicsViewerEmitters.emitGlFpsCap(mv, classVersion);
                appliedSites[0]++;
            }
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        }
    }

    /** Replaces the unconditional value loop with a change-detecting loop and repaint gate. */
    private static final class ParameterMapMethodVisitor extends MethodVisitor {

        private final int classVersion;
        private final PhysicsViewerTarget target;
        private final int localBase;
        private final int[] appliedSites;
        private final Label fallback = new Label();

        private ParameterMapMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final PhysicsViewerTarget target,
                final int localBase,
                final int[] appliedSites) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.target = target;
            this.localBase = localBase;
            this.appliedSites = appliedSites;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            PhysicsViewerEmitters.emitParameterMapFastPath(mv, classVersion, target, localBase, fallback);
            appliedSites[0]++;
            mv.visitLabel(fallback);
        }

        @Override
        public void visitFrame(
                final int type, final int numLocal, final Object[] local, final int numStack, final Object[] stack) {
            // ClassWriter recomputes all frames cleanly across the inserted fast path and original body.
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            super.visitMaxs(0, 0);
        }
    }
}
