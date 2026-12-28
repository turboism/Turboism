package dev.turboism.adapter.cubism.optimization.clipmaskpicker;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Rewrites the Clipping Mask object-picker popup, its window-opened expander, and its tree cell
 * renderer to enable large-model tree layout, skip leaf expansion, defer ArtMesh thumbnail
 * generation off the EDT, and eliminate redundant per-cell component re-attachment.
 */
public final class ClipMaskPickerTransformer implements ClassFileTransformer {

    private static final String CONTRACT_ID = "clip-mask-picker";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    /** Total number of instrumentation sites required across all three rewritten classes. */
    public static final int EXPECTED_SITES = ClipMaskPickerTarget.EXPECTED_SITES;

    private static final String CTOR_NAME = "<init>";
    private static final String METHOD_HANDLE_OWNER = "java/lang/invoke/MethodHandle";
    private static final String INVOKE_EXACT_METHOD = "invokeExact";
    private static final String TREE_INIT_INVOKE_DESCRIPTOR = "(Ljava/lang/Object;)V";
    private static final String ICON_INVOKE_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String LIST_OWNER = "java/util/List";
    private static final String LIST_IS_EMPTY_METHOD = "isEmpty";
    private static final String BOOLEAN_GETTER_DESCRIPTOR = "()Z";
    private static final String CONTAINER_OWNER = "java/awt/Container";
    private static final String GET_COMPONENT_COUNT_METHOD = "getComponentCount";
    private static final String INT_GETTER_DESCRIPTOR = "()I";
    private static final String REMOVE_ALL_METHOD = "removeAll";
    private static final String VOID_METHOD_DESCRIPTOR = "()V";
    private static final int RENDERER_JTREE_LOCAL_SLOT = 1;

    private final ClassLoader loader;
    private final Path artifact;
    private final ClipMaskPickerTarget target;
    private final Set<String> allowedOwners;
    private final Set<String> transformedOwners = ConcurrentHashMap.newKeySet();
    private final AtomicInteger sites = new AtomicInteger();

    private volatile String failure;

    /**
     * Creates a transformer scoped to the reviewed Clipping Mask picker classes.
     *
     * @param loader admitted host class loader
     * @param artifact official host JAR path
     * @param target reviewed version target descriptors
     */
    public ClipMaskPickerTransformer(final ClassLoader loader, final Path artifact, final ClipMaskPickerTarget target) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.artifact =
                Objects.requireNonNull(artifact, "artifact").toAbsolutePath().normalize();
        this.target = Objects.requireNonNull(target, "target");
        this.allowedOwners = Set.copyOf(target.rewrittenOwners());
    }

    @Override
    public byte[] transform(
            final ClassLoader classLoader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (classLoader != loader || className == null || !allowedOwners.contains(className)) {
            return null;
        }
        if (!HostCodeSource.matchesArtifact(protectionDomain, artifact)) {
            failure = "unmatched-code-source:" + className;
            return null;
        }
        try {
            final byte[] rewritten = rewrite(className, classfileBuffer);
            if (rewritten != null) {
                transformedOwners.add(className);
            }
            return rewritten;
        } catch (final RuntimeException ex) {
            failure = "transform-failed:" + className + ":" + ex.getMessage();
            return null;
        }
    }

    /**
     * Returns {@code 1} when {@code owner} has been transformed, or {@code 0} otherwise.
     *
     * @param owner the owner
     * @return the matches for
     */
    public int matchesFor(final String owner) {
        return transformedOwners.contains(owner) ? 1 : 0;
    }

    /**
     * Returns the total number of woven sites recorded so far.
     *
     * @return the sites
     */
    public int sites() {
        return sites.get();
    }

    /**
     * Returns the first recorded failure message, or {@code null} when clean.
     *
     * @return the failure
     */
    public String failure() {
        return failure;
    }

    byte[] rewrite(final String className, final byte[] classBytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
        final AtomicInteger classSites = new AtomicInteger();

        final ClassVisitor visitor = new ClassVisitor(Opcodes.ASM9, writer) {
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
                final MethodVisitor delegate = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (className.equals(target.popupOwner())
                        && CTOR_NAME.equals(name)
                        && descriptor.startsWith(ClipMaskPickerTarget.POPUP_CTOR_DESCRIPTOR_PREFIX)) {
                    return new PopupCtorVisitor(delegate, classVersion, target.popupOwner(), classSites);
                }
                if (className.equals(target.openedOwner())) {
                    return new OpenedExpandVisitor(delegate, target.treeNodeChildrenMethod(), classSites);
                }
                if (className.equals(target.rendererOwner())
                        && ClipMaskPickerTarget.RENDERER_METHOD.equals(name)
                        && ClipMaskPickerTarget.RENDERER_DESCRIPTOR.equals(descriptor)) {
                    return new RendererMethodVisitor(delegate, classVersion, classSites);
                }
                return delegate;
            }
        };

        reader.accept(visitor, ClassReader.EXPAND_FRAMES);
        final int added = classSites.get();
        if (added <= 0) {
            failure = "no-sites-matched:" + className;
            return null;
        }
        sites.addAndGet(added);
        return writer.toByteArray();
    }

    private static final class PopupCtorVisitor extends MethodVisitor {

        private final int classVersion;
        private final String popupOwner;
        private final AtomicInteger classSites;

        PopupCtorVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final String popupOwner,
                final AtomicInteger classSites) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.popupOwner = popupOwner;
            this.classSites = classSites;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.RETURN) {
                final Label skip = new Label();
                SlotBridgeEmitter.emitGetSlot(mv, classVersion, ClipMaskPickerBridge.TREE_INIT_SLOT_KEY);
                mv.visitInsn(Opcodes.DUP);
                mv.visitTypeInsn(Opcodes.INSTANCEOF, METHOD_HANDLE_OWNER);
                mv.visitJumpInsn(Opcodes.IFEQ, skip);
                mv.visitTypeInsn(Opcodes.CHECKCAST, METHOD_HANDLE_OWNER);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(
                        Opcodes.GETFIELD,
                        popupOwner,
                        ClipMaskPickerTarget.POPUP_TREE_FIELD,
                        ClipMaskPickerTarget.CTREE_DESCRIPTOR);
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        METHOD_HANDLE_OWNER,
                        INVOKE_EXACT_METHOD,
                        TREE_INIT_INVOKE_DESCRIPTOR,
                        false);
                final Label done = new Label();
                mv.visitJumpInsn(Opcodes.GOTO, done);
                mv.visitLabel(skip);
                mv.visitInsn(Opcodes.POP);
                mv.visitLabel(done);
                classSites.incrementAndGet();
            }
            super.visitInsn(opcode);
        }
    }

    private static final class OpenedExpandVisitor extends MethodVisitor {

        private final String treeNodeChildrenMethod;
        private final AtomicInteger classSites;

        OpenedExpandVisitor(
                final MethodVisitor delegate, final String treeNodeChildrenMethod, final AtomicInteger classSites) {
            super(Opcodes.ASM9, delegate);
            this.treeNodeChildrenMethod = treeNodeChildrenMethod;
            this.classSites = classSites;
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            if (opcode == Opcodes.INVOKEVIRTUAL
                    && ClipMaskPickerTarget.CTREE_OWNER.equals(owner)
                    && ClipMaskPickerTarget.CTREE_SET_EXPANDED_METHOD.equals(name)
                    && ClipMaskPickerTarget.CTREE_SET_EXPANDED_DESCRIPTOR.equals(descriptor)) {
                final Label restoreAndExpand = new Label();
                final Label doSetExpanded = new Label();
                final Label done = new Label();
                mv.visitInsn(Opcodes.DUP);
                mv.visitJumpInsn(Opcodes.IFEQ, doSetExpanded);
                mv.visitInsn(Opcodes.SWAP);
                mv.visitInsn(Opcodes.DUP);
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        ClipMaskPickerTarget.TREE_NODE_OWNER,
                        treeNodeChildrenMethod,
                        ClipMaskPickerTarget.LIST_GETTER_DESCRIPTOR,
                        false);
                mv.visitMethodInsn(
                        Opcodes.INVOKEINTERFACE, LIST_OWNER, LIST_IS_EMPTY_METHOD, BOOLEAN_GETTER_DESCRIPTOR, true);
                mv.visitJumpInsn(Opcodes.IFEQ, restoreAndExpand);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.POP);
                mv.visitJumpInsn(Opcodes.GOTO, done);
                mv.visitLabel(restoreAndExpand);
                mv.visitInsn(Opcodes.SWAP);
                mv.visitLabel(doSetExpanded);
                super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                mv.visitLabel(done);
                classSites.incrementAndGet();
                return;
            }
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        }
    }

    private static final class RendererMethodVisitor extends MethodVisitor {

        private final int classVersion;
        private final AtomicInteger classSites;

        RendererMethodVisitor(final MethodVisitor delegate, final int classVersion, final AtomicInteger classSites) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.classSites = classSites;
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            if (opcode == Opcodes.INVOKEVIRTUAL
                    && ClipMaskPickerTarget.CONTROLLABLE_SOURCE_OWNER.equals(owner)
                    && ClipMaskPickerTarget.GET_ICON16_METHOD.equals(name)
                    && ClipMaskPickerTarget.GET_ICON16_DESCRIPTOR.equals(descriptor)) {
                // Stack: [source]
                final Label fallback = new Label();
                final Label done = new Label();
                SlotBridgeEmitter.emitGetSlot(mv, classVersion, ClipMaskPickerBridge.ICON_SLOT_KEY);
                mv.visitInsn(Opcodes.DUP);
                mv.visitTypeInsn(Opcodes.INSTANCEOF, METHOD_HANDLE_OWNER);
                mv.visitJumpInsn(Opcodes.IFEQ, fallback);
                mv.visitTypeInsn(Opcodes.CHECKCAST, METHOD_HANDLE_OWNER);
                mv.visitInsn(Opcodes.SWAP);
                mv.visitVarInsn(Opcodes.ALOAD, RENDERER_JTREE_LOCAL_SLOT);
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, ICON_INVOKE_DESCRIPTOR, false);
                mv.visitTypeInsn(Opcodes.CHECKCAST, ClipMaskPickerTarget.CICON_OWNER);
                mv.visitJumpInsn(Opcodes.GOTO, done);
                mv.visitLabel(fallback);
                mv.visitInsn(Opcodes.POP);
                super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                mv.visitLabel(done);
                classSites.incrementAndGet();
                return;
            }
            if (opcode == Opcodes.INVOKEVIRTUAL
                    && REMOVE_ALL_METHOD.equals(name)
                    && VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                // Stack: [this]
                final Label doRemoveAll = new Label();
                mv.visitInsn(Opcodes.DUP);
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        CONTAINER_OWNER,
                        GET_COMPONENT_COUNT_METHOD,
                        INT_GETTER_DESCRIPTOR,
                        false);
                mv.visitInsn(Opcodes.ICONST_2);
                mv.visitJumpInsn(Opcodes.IF_ICMPNE, doRemoveAll);
                mv.visitInsn(Opcodes.ARETURN);
                mv.visitLabel(doRemoveAll);
                super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                classSites.incrementAndGet();
                return;
            }
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        }
    }
}
