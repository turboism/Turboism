package dev.turboism.adapter.cubism.optimization.uniform;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.GlFrameLifecycleOwners;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.OptimizationRenderHostNames;
import dev.turboism.adapter.cubism.weaving.HostClassWriters;
import dev.turboism.adapter.cubism.weaving.ReviewedMethodShape;
import dev.turboism.adapter.cubism.weaving.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Observes render ownership, native errors and concrete JOGL program mutations.
 * Only method bodies are changed. Every callback is guarded; native operations,
 * return values and failures remain outside the observer's exception guards.
 */
public final class UniformLocationLifecycleTransformer implements ClassFileTransformer {
    private static final String CONTRACT_ID = "uniform-location-lifecycle";

    static {
        BytecodeContractTable.load(CONTRACT_ID);
    }

    /** Reviewed target-class table that owns the per-generation owner names. */
    private static final String TARGET_TABLE_NAME = "uniform-location-lifecycle";

    /** Table value id naming the render-scope owner for a reviewed generation. */
    private static final String FRAME_OWNER_ID = "frameOwner";

    /** Table value id naming the shader error-query owner for a reviewed generation. */
    private static final String ERROR_OWNER_ID = "errorOwner";

    /** The fixed, individually attested class and method families. */
    public enum Role {
        /** Render scope with cleanup on both normal and exceptional exit. */
        FRAME(FRAME_OWNER_ID, null, Map.of("render3d", OptimizationRenderHostNames.FRAME_HOST_DESCRIPTOR)),
        /** Existing native shader error observation, not an additional query. */
        ERROR(
                ERROR_OWNER_ID,
                null,
                Map.of(OptimizationRenderHostNames.ERROR_MEMBER_A, "(Lcom/jogamp/opengl/GL;Ljava/lang/String;Z)I")),
        /** Concrete core and ARB program lifecycle operations used by this host. */
        MUTATIONS(
                null,
                "jogamp/opengl/gl4/GL4bcImpl",
                Map.of(
                        "glLinkProgram",
                        "(I)V",
                        "glDeleteProgram",
                        "(I)V",
                        "glProgramBinary",
                        "(IILjava/nio/Buffer;I)V",
                        "glLinkProgramARB",
                        "(J)V",
                        "glDeleteObjectARB",
                        "(J)V")),
        /** Other bundled implementation capable of mutating a shared GLSL program. */
        MUTATIONS_ES(
                null,
                "jogamp/opengl/es3/GLES3Impl",
                Map.of(
                        "glLinkProgram",
                        "(I)V",
                        "glDeleteProgram",
                        "(I)V",
                        "glProgramBinary",
                        "(IILjava/nio/Buffer;I)V"));
        private final String ownerId;
        private final String bundledOwner;
        private final Map<String, String> methods;

        Role(String ownerId, String bundledOwner, Map<String, String> methods) {
            this.ownerId = ownerId;
            this.bundledOwner = bundledOwner;
            this.methods = methods;
        }

        /**
         * Returns the owner of a bundled third-party role. Editor roles carry no bundled
         * owner because their internal name is per-version reviewed data.
         *
         * @return the owner
         */
        public String owner() {
            if (bundledOwner == null) {
                throw new IllegalStateException(
                        "an Editor role owner requires a reviewed Editor generation; table id " + ownerId);
            }
            return bundledOwner;
        }

        /**
         * Returns this role's independently verified exact-version class name.
         *
         * @param editor the editor
         * @return the owner
         */
        public String owner(HostArtifactDigest editor) {
            return ReviewedHostArtifacts.cubismVersionOf(editor)
                    .map(this::ownerForVersion)
                    .orElseThrow(() -> new IllegalArgumentException("unreviewed uniform lifecycle Editor"));
        }

        /**
         * Returns this role's owner for a declared reviewed version, independent of
         * the whole-artifact digest. The reviewed target-class table declares the
         * per-generation internal name, so no version range lives here.
         *
         * @param editorVersion the editor version
         * @return the owner for version
         */
        public String ownerForVersion(String editorVersion) {
            if (!supportedEditorVersion(editorVersion)) {
                throw new IllegalArgumentException("unreviewed uniform lifecycle Editor");
            }
            return bundledOwner != null ? bundledOwner : GlFrameLifecycleOwners.ownerForVersion(editorVersion, ownerId);
        }
        /**
         * Returns the fixed target method descriptors.
         *
         * @return the methods
         */
        public Map<String, String> methods() {
            return methods;
        }
        /**
         * Whether this role needs begin/finally-end program mutation accounting.
         *
         * @return {@code true} if program mutations succeeds
         */
        public boolean programMutations() {
            return this == MUTATIONS || this == MUTATIONS_ES;
        }
    }

    private final ClassLoader loader;
    private final Path artifact;
    private final Role role;
    private final String owner;
    private final Map<String, List<String>> shapes = new HashMap<>();
    private final Map<String, List<String>> composedShapes = new HashMap<>();
    private final Map<String, Integer> locals = new HashMap<>();
    private final int errorReceiver;
    private volatile String failure;
    private volatile int matches;
    private Runnable onRejection = () -> {};

    /**
     * Creates an inert companion transform from official reference bytes.
     * @param loader the exact defining loader
     * @param artifact the exact code-source path, digest admitted by the installer
     * @param reference the official class bytes
     * @param role the fixed lifecycle family
     * @throws IllegalArgumentException if a required body or error-query site is absent
     */
    public UniformLocationLifecycleTransformer(ClassLoader loader, Path artifact, byte[] reference, Role role) {
        this(role, role.owner(), loader, artifact, reference);
    }

    /**
     * Selects the lifecycle owner from an independently verified Editor identity.
     * @param loader the exact defining loader
     * @param artifact the attested source archive
     * @param reference the matching original class bytes
     * @param role the lifecycle operation family
     * @param editor the reviewed Editor identity
     */
    public UniformLocationLifecycleTransformer(
            ClassLoader loader, Path artifact, byte[] reference, Role role, HostArtifactDigest editor) {
        this(role, role.owner(editor), loader, artifact, reference);
    }

    /**
     * Selects the lifecycle owner from an admitted declared Editor version.
     * @param loader the exact defining loader
     * @param artifact the attested source archive
     * @param reference the matching original class bytes
     * @param role the lifecycle operation family
     * @param editorVersion the reviewed Editor version the host's contract bound to
     */
    public UniformLocationLifecycleTransformer(
            ClassLoader loader, Path artifact, byte[] reference, Role role, String editorVersion) {
        this(role, role.ownerForVersion(editorVersion), loader, artifact, reference);
    }

    /**
     * Returns whether an Editor artifact has a reviewed lifecycle mapping.
     *
     * @param editor the editor
     * @return {@code true} if supported editor succeeds
     */
    public static boolean supportedEditor(HostArtifactDigest editor) {
        // Digest and declared-version admission cover the same reviewed
        // generations; deriving one from the other keeps them from drifting.
        return ReviewedHostArtifacts.cubismVersionOf(editor)
                .map(UniformLocationLifecycleTransformer::supportedEditorVersion)
                .orElse(false);
    }

    /**
     * Returns whether a declared Editor version has a reviewed lifecycle mapping.
     *
     * @param editorVersion the editor version
     * @return {@code true} if supported editor version succeeds
     */
    public static boolean supportedEditorVersion(String editorVersion) {
        return GlFrameLifecycleOwners.supportedEditorVersion(editorVersion);
    }

    /**
     * Every Editor-side host class this hook rewrites or verifies, keyed by internal
     * name, per reviewed generation. The bundled JOGL artifact keeps its own
     * whole-artifact pin and is not part of this map.
     *
     * @return the target classes
     */
    public static Map<String, List<String>> targetClasses() {
        return REVIEWED_CLASSES;
    }

    private UniformLocationLifecycleTransformer(
            Role role, String owner, ClassLoader loader, Path artifact, byte[] reference) {
        this.owner = owner;
        this.loader = Objects.requireNonNull(loader, "loader");
        this.artifact =
                Objects.requireNonNull(artifact, "artifact").toAbsolutePath().normalize();
        this.role = Objects.requireNonNull(role, "role");
        for (var target : role.methods.entrySet()) {
            List<String> shape = ReviewedMethodShape.resolveExpected(
                    CONTRACT_ID,
                    contractMethodKey(role, target.getKey()),
                    reference,
                    owner,
                    target.getKey(),
                    target.getValue());
            if (shape == null) throw new IllegalArgumentException("lifecycle method absent: " + target.getKey());
            shapes.put(target.getKey(), shape);
        }
        int[] errorCalls = {0};
        int[] receiver = {-1};
        AdapterBytecode.newClassReader(reference)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int access, String name, String descriptor, String signature, String[] exceptions) {
                                if (!descriptor.equals(role.methods.get(name))) return null;
                                if ((access & (Opcodes.ACC_NATIVE | Opcodes.ACC_ABSTRACT | Opcodes.ACC_STATIC)) != 0) {
                                    throw new IllegalArgumentException("unsupported lifecycle access");
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    /**
                                     * The local index when the immediately preceding instruction
                                     * pushed a reference, else -1. The elision replaces the error
                                     * query with {@code pop; iconst_0}, so the composed-body probe
                                     * must re-read the receiver from its local; only a preceding
                                     * plain {@code aload} makes that derivation exact.
                                     */
                                    int previous = -1;

                                    void advance(int state) {
                                        previous = state;
                                    }

                                    @Override
                                    public void visitCode() {
                                        previous = -1;
                                    }

                                    @Override
                                    public void visitInsn(int opcode) {
                                        advance(-1);
                                    }

                                    @Override
                                    public void visitIntInsn(int opcode, int operand) {
                                        advance(-1);
                                    }

                                    @Override
                                    public void visitVarInsn(int opcode, int variable) {
                                        advance(opcode == Opcodes.ALOAD ? variable : -1);
                                    }

                                    @Override
                                    public void visitTypeInsn(int opcode, String type) {
                                        advance(-1);
                                    }

                                    @Override
                                    public void visitFieldInsn(int opcode, String type, String field, String desc) {
                                        advance(-1);
                                    }

                                    @Override
                                    public void visitJumpInsn(int opcode, Label label) {
                                        advance(-1);
                                    }

                                    @Override
                                    public void visitLdcInsn(Object value) {
                                        advance(-1);
                                    }

                                    @Override
                                    public void visitIincInsn(int variable, int increment) {
                                        advance(-1);
                                    }

                                    @Override
                                    public void visitTableSwitchInsn(
                                            int min, int max, Label fallback, Label... targets) {
                                        advance(-1);
                                    }

                                    @Override
                                    public void visitLookupSwitchInsn(Label fallback, int[] keys, Label[] targets) {
                                        advance(-1);
                                    }

                                    @Override
                                    public void visitInvokeDynamicInsn(
                                            String name, String desc, Handle bootstrap, Object... args) {
                                        advance(-1);
                                    }

                                    @Override
                                    public void visitMultiANewArrayInsn(String desc, int dimensions) {
                                        advance(-1);
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            int opcode, String owner, String method, String desc, boolean itf) {
                                        if (errorQuery(opcode, owner, method, desc, itf)) {
                                            errorCalls[0]++;
                                            receiver[0] = previous;
                                        }
                                        advance(-1);
                                    }

                                    @Override
                                    public void visitMaxs(int stack, int maxLocals) {
                                        locals.put(name, maxLocals);
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG);
        if (locals.size() != shapes.size() || (role == Role.ERROR && errorCalls[0] != 1)) {
            throw new IllegalArgumentException("incomplete lifecycle method bodies");
        }
        this.errorReceiver = role == Role.ERROR ? receiver[0] : -1;
    }
    /**
     * Verifies that every bundled public GLSL program-mutating implementation is covered.
     * @param jar the separately digest-attested bundled JOGL reference archive
     * @throws java.io.IOException when a reference class cannot be read
     * @throws IllegalArgumentException when the concrete writer inventory differs
     */
    public static void verifyMutationInventory(java.util.jar.JarFile jar) throws java.io.IOException {
        java.util.Set<String> expected = new java.util.HashSet<>(), observed = new java.util.HashSet<>();
        for (var role : Role.values())
            if (role.programMutations()) {
                role.methods().forEach((name, descriptor) -> expected.add(role.owner() + ":" + name + descriptor));
            }
        java.util.Set<String> names = java.util.Set.of(
                "glLinkProgram",
                "glDeleteProgram",
                "glProgramBinary",
                "glLinkProgramARB",
                "glDeleteObjectARB",
                "glProgramBinaryOES");
        for (var entry : java.util.Collections.list(jar.entries())) {
            if (!entry.getName().startsWith("jogamp/opengl/")
                    || !entry.getName().endsWith("Impl.class")) continue;
            byte[] bytes;
            try (var input = jar.getInputStream(entry)) {
                bytes = input.readAllBytes();
            }
            String owner = entry.getName().substring(0, entry.getName().length() - 6);
            AdapterBytecode.newClassReader(bytes)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public MethodVisitor visitMethod(
                                        int access,
                                        String name,
                                        String descriptor,
                                        String signature,
                                        String[] exceptions) {
                                    if (names.contains(name) && (access & Opcodes.ACC_ABSTRACT) == 0) {
                                        observed.add(owner + ":" + name + descriptor);
                                    }
                                    return null;
                                }
                            },
                            ClassReader.SKIP_CODE);
        }
        if (!expected.equals(observed))
            throw new IllegalArgumentException("incomplete JOGL shared program mutation coverage");
    }

    /**
     * Additionally admits one exact reviewed shape for a method — the output a
     * registered upstream retransform (the reviewed glGetError elision) is known
     * to produce. The installer computes the shape from the attested reference
     * bytes and only registers it while that upstream transform is installed;
     * anything else still fails the official-shape check below.
     *
     * @param method the method
     * @param shape the shape
     */
    public void acceptComposedShape(String method, List<String> shape) {
        composedShapes.put(Objects.requireNonNull(method, "method"), List.copyOf(shape));
    }

    /**
     * Registers a fail-closed action before installing this transformer.
     *
     * @param action the action
     */
    public void onRejection(Runnable action) {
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
     * Returns successful class rewrites, not target method counts.
     *
     * @return the matches
     */
    public int matches() {
        return matches;
    }

    @Override
    public byte[] transform(
            Module module,
            ClassLoader actualLoader,
            String name,
            Class<?> type,
            ProtectionDomain domain,
            byte[] bytes) {
        if (actualLoader != loader || !owner.equals(name) || bytes == null) return null;
        try {
            if (!HostCodeSource.matchesArtifact(domain, artifact)) {
                throw new IllegalArgumentException("lifecycle artifact mismatch");
            }
            boolean composed = false;
            for (var target : role.methods.entrySet()) {
                List<String> observed = ReviewedMethodShape.readObserved(
                        CONTRACT_ID,
                        contractMethodKey(role, target.getKey()),
                        bytes,
                        owner,
                        target.getKey(),
                        target.getValue());
                if (!shapes.get(target.getKey()).equals(observed)) {
                    if (!composedShapes.getOrDefault(target.getKey(), List.of()).equals(observed)) {
                        throw new IllegalArgumentException("lifecycle method shape mismatch: " + target.getKey());
                    }
                    composed = true;
                }
            }
            if (composed && errorReceiver < 0) {
                throw new IllegalArgumentException(
                        "lifecycle composed body without a derivable error receiver: " + owner);
            }
            ClassReader reader = AdapterBytecode.newClassReader(bytes);
            ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
            final boolean elidedError = composed && role == Role.ERROR;
            final Observer[] observer = {null};
            reader.accept(
                    new ClassVisitor(Opcodes.ASM9, writer) {
                        private int classVersion;

                        @Override
                        public void visit(
                                int version,
                                int access,
                                String className,
                                String signature,
                                String superName,
                                String[] interfaces) {
                            this.classVersion = version;
                            super.visit(version, access, className, signature, superName, interfaces);
                        }

                        @Override
                        public MethodVisitor visitMethod(
                                int access, String method, String desc, String signature, String[] exceptions) {
                            MethodVisitor original = super.visitMethod(access, method, desc, signature, exceptions);
                            if (!desc.equals(role.methods.get(method))) return original;
                            return observer[0] = new Observer(
                                    original, classVersion, role, locals.get(method), elidedError, errorReceiver);
                        }
                    },
                    ClassReader.EXPAND_FRAMES);
            // The elided body must expose exactly one reviewed pop;iconst_0
            // site, and the replacement error callback must actually emit —
            // anything else would silently reintroduce the unconfirmed-pending
            // failure this composition exists to remove.
            if (elidedError && (observer[0] == null || observer[0].elisionSites != 1)) {
                throw new IllegalArgumentException("lifecycle composed error site absent or ambiguous: " + owner);
            }
            byte[] changed = writer.toByteArray();

            matches++;
            return changed;
        } catch (Exception | LinkageError problem) {
            failure = problem.toString();
            onRejection.run();
            return null;
        }
    }

    private static String contractMethodKey(Role role, String method) {
        return switch (role) {
            case FRAME -> "frameRender3d";
            case ERROR -> "errorQuery";
            case MUTATIONS -> "gl4bc" + method.substring(2);
            case MUTATIONS_ES -> "gles3" + method.substring(2);
        };
    }

    private static boolean errorQuery(int opcode, String owner, String method, String desc, boolean itf) {
        return opcode == Opcodes.INVOKEINTERFACE
                && itf
                && owner.equals("com/jogamp/opengl/GL")
                && method.equals("glGetError")
                && desc.equals("()I");
    }

    private record Handler(Label start, Label end, Label target, String type) {}

    private static final class Observer extends MethodVisitor {
        private final int classVersion;
        private final Role role;
        private final int base;
        /**
         * When the upstream glGetError elision composed this body, its reviewed
         * {@code pop; iconst_0} pair stands in for the elided query: the
         * synthetic result is the constant {@code GL_NO_ERROR} the elision
         * guarantees, so a separate nonconfirming callback is emitted after the
         * constant is pushed. Inert unless {@link #elision} is set.
         */
        private final boolean elision;

        private final int errorGl;
        private int previousInsn = -1;
        int elisionSites;
        private final List<Handler> originalHandlers = new ArrayList<>();
        private final Label bodyStart = new Label(), bodyEnd = new Label(), exceptionalExit = new Label();

        Observer(MethodVisitor visitor, int classVersion, Role role, int base) {
            this(visitor, classVersion, role, base, false, -1);
        }

        Observer(MethodVisitor visitor, int classVersion, Role role, int base, boolean elision, int errorGl) {
            super(Opcodes.ASM9, visitor);
            this.classVersion = classVersion;
            this.role = role;
            this.base = base;
            this.elision = elision;
            this.errorGl = errorGl;
        }

        @Override
        public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
            originalHandlers.add(new Handler(start, end, handler, type));
        }

        @Override
        public void visitCode() {
            super.visitCode();
            if (role == Role.FRAME || role.programMutations()) {
                super.visitInsn(Opcodes.LCONST_0);
                super.visitVarInsn(Opcodes.LSTORE, base);
                if (role == Role.FRAME) {
                    guarded(
                            UniformLocationHookBridge.BEGIN_PROPERTY,
                            "(Ljava/lang/Object;)J",
                            () -> super.visitVarInsn(Opcodes.ALOAD, 1),
                            () -> super.visitVarInsn(Opcodes.LSTORE, base));
                } else {
                    guarded(
                            UniformLocationHookBridge.MUTATION_BEGIN_PROPERTY,
                            "()J",
                            () -> {},
                            () -> super.visitVarInsn(Opcodes.LSTORE, base));
                }
                super.visitLabel(bodyStart);
            }
        }

        @Override
        public void visitInsn(int opcode) {
            if (elision && opcode == Opcodes.ICONST_0 && previousInsn == Opcodes.POP) {
                super.visitInsn(opcode);
                super.visitVarInsn(Opcodes.ISTORE, base + 1);
                guarded(
                        UniformLocationHookBridge.SYNTHETIC_ERROR_PROPERTY,
                        "(Ljava/lang/Object;I)V",
                        () -> {
                            super.visitVarInsn(Opcodes.ALOAD, errorGl);
                            super.visitVarInsn(Opcodes.ILOAD, base + 1);
                        },
                        () -> {});
                super.visitVarInsn(Opcodes.ILOAD, base + 1);
                elisionSites++;
                previousInsn = opcode;
                return;
            }
            previousInsn = opcode;
            if ((role == Role.FRAME || role.programMutations()) && opcode == Opcodes.RETURN) endFrame();
            super.visitInsn(opcode);
        }
        /**
         * Every instruction kind other than a bare {@code visitInsn} breaks a
         * pending {@code pop; iconst_0} pair; a missed clear can only produce an
         * extra site, and the installer rejects any count other than one.
         */
        private void breakPair() {
            previousInsn = -1;
        }

        @Override
        public void visitIntInsn(int opcode, int operand) {
            breakPair();
            super.visitIntInsn(opcode, operand);
        }

        @Override
        public void visitVarInsn(int opcode, int variable) {
            breakPair();
            super.visitVarInsn(opcode, variable);
        }

        @Override
        public void visitTypeInsn(int opcode, String type) {
            breakPair();
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitFieldInsn(int opcode, String owner, String name, String desc) {
            breakPair();
            super.visitFieldInsn(opcode, owner, name, desc);
        }

        @Override
        public void visitJumpInsn(int opcode, Label label) {
            breakPair();
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitLdcInsn(Object value) {
            breakPair();
            super.visitLdcInsn(value);
        }

        @Override
        public void visitIincInsn(int variable, int increment) {
            breakPair();
            super.visitIincInsn(variable, increment);
        }

        @Override
        public void visitTableSwitchInsn(int min, int max, Label fallback, Label... targets) {
            breakPair();
            super.visitTableSwitchInsn(min, max, fallback, targets);
        }

        @Override
        public void visitLookupSwitchInsn(Label fallback, int[] keys, Label[] targets) {
            breakPair();
            super.visitLookupSwitchInsn(fallback, keys, targets);
        }

        @Override
        public void visitInvokeDynamicInsn(String name, String desc, Handle bootstrap, Object... args) {
            breakPair();
            super.visitInvokeDynamicInsn(name, desc, bootstrap, args);
        }

        @Override
        public void visitMultiANewArrayInsn(String desc, int dimensions) {
            breakPair();
            super.visitMultiANewArrayInsn(desc, dimensions);
        }

        @Override
        public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean itf) {
            breakPair();
            if (role != Role.ERROR || !errorQuery(opcode, owner, method, desc, itf)) {
                super.visitMethodInsn(opcode, owner, method, desc, itf);
                return;
            }
            super.visitVarInsn(Opcodes.ASTORE, base);
            super.visitVarInsn(Opcodes.ALOAD, base);
            super.visitMethodInsn(opcode, owner, method, desc, itf);
            super.visitVarInsn(Opcodes.ISTORE, base + 1);
            guarded(
                    UniformLocationHookBridge.ERROR_PROPERTY,
                    "(Ljava/lang/Object;I)V",
                    () -> {
                        super.visitVarInsn(Opcodes.ALOAD, base);
                        super.visitVarInsn(Opcodes.ILOAD, base + 1);
                    },
                    () -> {});
            super.visitVarInsn(Opcodes.ILOAD, base + 1);
        }

        private void endFrame() {
            guarded(
                    role == Role.FRAME
                            ? UniformLocationHookBridge.END_PROPERTY
                            : UniformLocationHookBridge.MUTATION_END_PROPERTY,
                    "(J)V",
                    () -> super.visitVarInsn(Opcodes.LLOAD, base),
                    () -> {});
        }

        @Override
        public void visitMaxs(int stack, int localCount) {
            if (role == Role.FRAME || role.programMutations()) {
                super.visitLabel(bodyEnd);
                super.visitLabel(exceptionalExit);
                super.visitVarInsn(Opcodes.ASTORE, base + 2);
                endFrame();
                super.visitVarInsn(Opcodes.ALOAD, base + 2);
                super.visitInsn(Opcodes.ATHROW);
            }
            for (Handler handler : originalHandlers)
                super.visitTryCatchBlock(handler.start, handler.end, handler.target, handler.type);
            if (role == Role.FRAME || role.programMutations())
                super.visitTryCatchBlock(bodyStart, bodyEnd, exceptionalExit, null);
            super.visitMaxs(stack, Math.max(localCount, base + 3));
        }

        private void guarded(String property, String signature, Runnable arguments, Runnable consumeResult) {
            Label start = new Label(),
                    end = new Label(),
                    failure = new Label(),
                    discard = new Label(),
                    done = new Label();
            super.visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
            super.visitLabel(start);
            SlotBridgeEmitter.emitGetSlot(this, classVersion, property);
            this.visitInsn(Opcodes.DUP);
            this.visitTypeInsn(Opcodes.INSTANCEOF, "java/lang/invoke/MethodHandle");
            super.visitJumpInsn(Opcodes.IFEQ, discard);
            super.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/invoke/MethodHandle");
            arguments.run();
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, "java/lang/invoke/MethodHandle", "invokeExact", signature, false);
            consumeResult.run();
            super.visitLabel(end);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(discard);
            super.visitInsn(Opcodes.POP);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(failure);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(done);
        }
    }

    private static final Map<String, List<String>> REVIEWED_CLASSES = TargetClassTable.load(TARGET_TABLE_NAME);
}
