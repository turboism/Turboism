package dev.turboism.adapter.cubism.partstree;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.LinkedHashSet;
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
 * Instruments the Parts palette builder and optional extra-column tree-table model to attach
 * synthetic custom object nodes without modifying native model sources.
 *
 * <p>Rewritten seams dispatch through reviewed per-version selectors in
 * {@link PartsTreeCustomObjectHostProfile} and never conflict with
 * {@code MemoryLeakMitigationTransformer}.</p>
 */
public final class PartsTreeCustomObjectTransformer implements TargetedClassFileTransformer {

    private static final BytecodeContractTable.BytecodeContract CONTRACT =
            BytecodeContractTable.load(PartsTreeCustomObjectHostProfile.TABLE);
    private static final PartsTreeCustomObjectHostProfile DEFAULT_PROFILE =
            PartsTreeCustomObjectHostProfile.defaultProfile();

    /** Internal name of the Cubism Parts palette controller class. */
    public static final String PARTS_PANEL_OWNER = DEFAULT_PROFILE.partsPanelOwner();

    /** Internal name of the Cubism 5.3+ Parts tree-table model class (5.2 uses this name for node). */
    public static final String PARTS_TABLE_MODEL_OWNER = DEFAULT_PROFILE.partsTableModelOwner();

    /** Internal name of the Cubism Inspector palette internal controller class. */
    public static final String INSPECTOR_CTRL_OWNER = DEFAULT_PROFILE.inspectorCtrlOwner();

    /** Internal name prefix covering native Parts tree-table renderer classes across Cubism releases. */
    public static final String PARTS_TREE_TABLE_PREFIX = DEFAULT_PROFILE.partsTreeTablePrefix();

    private static final String RENDER_CELL_METHOD = "getTreeCellRendererComponent";
    private static final String RENDER_CELL_DESC = "(Ljavax/swing/JTree;Ljava/lang/Object;ZZZIZ)Ljava/awt/Component;";
    private static final int EXTRA_COLUMN_START_INDEX = 3;
    private static final int SLOT_THIS = 0;
    private static final int SLOT_NODE_ARG = 1;
    private static final int SLOT_COL_ARG = 2;
    private static final int SLOT_RENDER_VALUE_ARG = 2;

    private static final String BICONSUMER_OWNER = "java/util/function/BiConsumer";
    private static final String BICONSUMER_ACCEPT = "accept";
    private static final String BICONSUMER_DESC = "(Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String CONSUMER_OWNER = "java/util/function/Consumer";
    private static final String CONSUMER_ACCEPT = "accept";
    private static final String CONSUMER_DESC = "(Ljava/lang/Object;)V";

    private final ClassLoader hostLoader;
    private final PartsTreeCustomObjectHostProfile profile;
    private final Set<String> wovenOwners = ConcurrentHashMap.newKeySet();
    private volatile int panelSites;

    /**
     * Creates a transformer bound strictly to {@code hostLoader} using the default profile.
     *
     * @param hostLoader admitted Cubism host class loader
     */
    public PartsTreeCustomObjectTransformer(final ClassLoader hostLoader) {
        this(hostLoader, PartsTreeCustomObjectHostProfile.defaultProfile());
    }

    /**
     * Creates a transformer bound strictly to {@code hostLoader} using a reviewed version profile.
     *
     * @param hostLoader admitted Cubism host class loader
     * @param profile reviewed Parts tree selector profile for the running Cubism version
     */
    public PartsTreeCustomObjectTransformer(
            final ClassLoader hostLoader, final PartsTreeCustomObjectHostProfile profile) {
        this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
        this.profile = Objects.requireNonNull(profile, "profile");
    }

    @Override
    public Set<String> targetInternalNames() {
        final Set<String> targets = new LinkedHashSet<>();
        targets.add(profile.partsPanelOwner());
        if (profile.partsTableModelOwner() != null) {
            targets.add(profile.partsTableModelOwner());
        }
        targets.add(profile.inspectorCtrlOwner());
        final String rendererClass = profile.treeCellRendererClass();
        if (rendererClass != null && !rendererClass.isBlank()) {
            targets.add(rendererClass);
        }
        return Set.copyOf(targets);
    }

    @Override
    public Set<String> targetPackagePrefixes() {
        return Set.of();
    }

    /**
     * Returns internal names of classes actually rewritten by this transformer.
     *
     * @return the woven owners
     */
    public Set<String> wovenOwners() {
        return Set.copyOf(wovenOwners);
    }

    /**
     * Returns the number of Parts panel hook sites instrumented.
     *
     * @return the panel sites
     */
    public int panelSites() {
        return panelSites;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] bytes) {
        if (loader != hostLoader || bytes == null || className == null) {
            return null;
        }
        if (profile.partsPanelOwner().equals(className)) {
            return transformPartsPanel(bytes);
        }
        if (profile.partsTableModelOwner() != null
                && profile.partsTableModelOwner().equals(className)) {
            return transformTableModel(bytes);
        }
        if (profile.inspectorCtrlOwner().equals(className)) {
            return transformInspectorController(bytes);
        }
        if (profile.treeCellRendererClass().equals(className)) {
            return transformTreeCellRenderer(className, bytes);
        }
        return null;
    }

    private byte[] transformPartsPanel(final byte[] bytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(bytes);
        final ClassWriter writer = AdapterBytecode.newFrameWriter(reader, hostLoader);
        final int[] sites = {0};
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
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (delegate == null) {
                            return null;
                        }
                        if ((access & Opcodes.ACC_STATIC) == 0
                                && profile.buildTreeMethod().equals(name)
                                && profile.buildTreeDesc().equals(descriptor)) {
                            sites[0]++;
                            return new AfterBuildTreeVisitor(delegate, classVersion);
                        }
                        if (profile.attachTableMethod().equals(name)
                                && profile.attachTableDesc().equals(descriptor)) {
                            sites[0]++;
                            return new AfterAttachTableVisitor(delegate, classVersion);
                        }
                        return delegate;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        if (sites[0] != 2) {
            return null;
        }
        panelSites = sites[0];
        wovenOwners.add(profile.partsPanelOwner());
        return writer.toByteArray();
    }

    private byte[] transformTableModel(final byte[] bytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(bytes);
        final ClassWriter writer = AdapterBytecode.newFrameWriter(reader, hostLoader);
        final boolean[] matched = {false};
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
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (delegate == null) {
                            return null;
                        }
                        if (profile.tableValueMethod().equals(name)
                                && profile.tableValueDesc().equals(descriptor)) {
                            matched[0] = true;
                            return new ExtraColumnGuardVisitor(delegate, classVersion);
                        }
                        return delegate;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        if (!matched[0]) {
            return null;
        }
        wovenOwners.add(profile.partsTableModelOwner());
        return writer.toByteArray();
    }

    private byte[] transformInspectorController(final byte[] bytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(bytes);
        final ClassWriter writer = AdapterBytecode.newFrameWriter(reader, hostLoader);
        final boolean[] matched = {false};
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
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (delegate == null) {
                            return null;
                        }
                        if (profile.inspectorSetSelectionMethod().equals(name)
                                && profile.inspectorSetSelectionDesc().equals(descriptor)) {
                            matched[0] = true;
                            return new BeforeInspectorUpdateVisitor(delegate, classVersion);
                        }
                        return delegate;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        if (!matched[0]) {
            return null;
        }
        wovenOwners.add(profile.inspectorCtrlOwner());
        return writer.toByteArray();
    }

    private byte[] transformTreeCellRenderer(final String className, final byte[] bytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(bytes);
        final ClassWriter writer = AdapterBytecode.newFrameWriter(reader, hostLoader);
        final boolean[] matched = {false};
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
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (delegate == null) {
                            return null;
                        }
                        if (RENDER_CELL_METHOD.equals(name) && RENDER_CELL_DESC.equals(descriptor)) {
                            matched[0] = true;
                            return new AfterRenderCellVisitor(delegate, classVersion);
                        }
                        return delegate;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        if (!matched[0]) {
            return null;
        }
        wovenOwners.add(className);
        return writer.toByteArray();
    }

    private static final class AfterBuildTreeVisitor extends MethodVisitor {

        private final int classVersion;

        private AfterBuildTreeVisitor(final MethodVisitor delegate, final int classVersion) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.ARETURN) {
                final Label fallback = new Label();
                final Label done = new Label();
                // Stack top holds the constructed root tree node; preserve it across slot dispatch.
                mv.visitInsn(Opcodes.DUP);
                SlotBridgeEmitter.emitGetSlot(mv, classVersion, PartsTreeCustomObjectBridge.AFTER_BUILD_TREE_SLOT);
                mv.visitInsn(Opcodes.DUP);
                mv.visitTypeInsn(Opcodes.INSTANCEOF, BICONSUMER_OWNER);
                mv.visitJumpInsn(Opcodes.IFEQ, fallback);
                mv.visitTypeInsn(Opcodes.CHECKCAST, BICONSUMER_OWNER);
                // Stack: [root, root, biConsumer] -> reorder to [root, biConsumer, this, root]
                mv.visitInsn(Opcodes.SWAP);
                mv.visitVarInsn(Opcodes.ALOAD, SLOT_THIS);
                mv.visitInsn(Opcodes.SWAP);
                mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, BICONSUMER_OWNER, BICONSUMER_ACCEPT, BICONSUMER_DESC, true);
                mv.visitJumpInsn(Opcodes.GOTO, done);
                mv.visitLabel(fallback);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.POP);
                mv.visitLabel(done);
            }
            super.visitInsn(opcode);
        }
    }

    private static final class AfterAttachTableVisitor extends MethodVisitor {

        private final int classVersion;

        private AfterAttachTableVisitor(final MethodVisitor delegate, final int classVersion) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.RETURN) {
                final Label fallback = new Label();
                final Label done = new Label();
                SlotBridgeEmitter.emitGetSlot(mv, classVersion, PartsTreeCustomObjectBridge.AFTER_ATTACH_TABLE_SLOT);
                mv.visitInsn(Opcodes.DUP);
                mv.visitTypeInsn(Opcodes.INSTANCEOF, CONSUMER_OWNER);
                mv.visitJumpInsn(Opcodes.IFEQ, fallback);
                mv.visitTypeInsn(Opcodes.CHECKCAST, CONSUMER_OWNER);
                mv.visitVarInsn(Opcodes.ALOAD, SLOT_THIS);
                mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, CONSUMER_OWNER, CONSUMER_ACCEPT, CONSUMER_DESC, true);
                mv.visitJumpInsn(Opcodes.GOTO, done);
                mv.visitLabel(fallback);
                mv.visitInsn(Opcodes.POP);
                mv.visitLabel(done);
            }
            super.visitInsn(opcode);
        }
    }

    private static final class ExtraColumnGuardVisitor extends MethodVisitor {

        private final int classVersion;

        private ExtraColumnGuardVisitor(final MethodVisitor delegate, final int classVersion) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label fallback = new Label();
            final Label continueNative = new Label();
            mv.visitVarInsn(Opcodes.ILOAD, SLOT_COL_ARG);
            mv.visitIntInsn(Opcodes.BIPUSH, EXTRA_COLUMN_START_INDEX);
            mv.visitJumpInsn(Opcodes.IF_ICMPLT, continueNative);
            SlotBridgeEmitter.emitPredicateConsult(
                    mv, classVersion, PartsTreeCustomObjectBridge.IS_SYNTHETIC_NODE_SLOT, fallback);
            mv.visitVarInsn(Opcodes.ALOAD, SLOT_NODE_ARG);
            SlotBridgeEmitter.emitTest(mv);
            mv.visitJumpInsn(Opcodes.IFEQ, continueNative);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitLabel(fallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(continueNative);
        }
    }

    private static final class BeforeInspectorUpdateVisitor extends MethodVisitor {

        private final int classVersion;

        private BeforeInspectorUpdateVisitor(final MethodVisitor delegate, final int classVersion) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label fallback = new Label();
            final Label done = new Label();
            SlotBridgeEmitter.emitGetSlot(mv, classVersion, PartsTreeCustomObjectBridge.BEFORE_INSPECTOR_UPDATE_SLOT);
            mv.visitInsn(Opcodes.DUP);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, BICONSUMER_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, fallback);
            mv.visitTypeInsn(Opcodes.CHECKCAST, BICONSUMER_OWNER);
            mv.visitVarInsn(Opcodes.ALOAD, SLOT_THIS);
            mv.visitVarInsn(Opcodes.ALOAD, SLOT_NODE_ARG);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, BICONSUMER_OWNER, BICONSUMER_ACCEPT, BICONSUMER_DESC, true);
            mv.visitJumpInsn(Opcodes.GOTO, done);
            mv.visitLabel(fallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(done);
        }
    }

    private static final class AfterRenderCellVisitor extends MethodVisitor {

        private final int classVersion;

        private AfterRenderCellVisitor(final MethodVisitor delegate, final int classVersion) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.ARETURN) {
                final Label fallback = new Label();
                final Label done = new Label();
                // Preserve the native renderer Component while styling synthetic rows without replacing the renderer.
                mv.visitInsn(Opcodes.DUP);
                SlotBridgeEmitter.emitGetSlot(mv, classVersion, PartsTreeCustomObjectBridge.AFTER_RENDER_CELL_SLOT);
                mv.visitInsn(Opcodes.DUP);
                mv.visitTypeInsn(Opcodes.INSTANCEOF, BICONSUMER_OWNER);
                mv.visitJumpInsn(Opcodes.IFEQ, fallback);
                mv.visitTypeInsn(Opcodes.CHECKCAST, BICONSUMER_OWNER);
                mv.visitInsn(Opcodes.SWAP);
                mv.visitVarInsn(Opcodes.ALOAD, SLOT_RENDER_VALUE_ARG);
                mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, BICONSUMER_OWNER, BICONSUMER_ACCEPT, BICONSUMER_DESC, true);
                mv.visitJumpInsn(Opcodes.GOTO, done);
                mv.visitLabel(fallback);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.POP);
                mv.visitLabel(done);
            }
            super.visitInsn(opcode);
        }
    }
}
