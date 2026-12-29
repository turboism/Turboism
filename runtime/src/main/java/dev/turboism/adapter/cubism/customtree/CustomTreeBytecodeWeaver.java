package dev.turboism.adapter.cubism.customtree;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import java.util.Objects;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Shared ASM bytecode weaver for Cubism custom-tree palette controllers, tree-cell renderers,
 * optional table-model guards, and Inspector selection hooks.
 *
 * <p>All {@code org.objectweb.asm.*} types remain strictly encapsulated inside private helper
 * classes so public signatures expose only JDK types and descriptor records.</p>
 */
public final class CustomTreeBytecodeWeaver {

    private static final String RENDER_CELL_METHOD = "getTreeCellRendererComponent";
    private static final String RENDER_CELL_DESC = "(Ljavax/swing/JTree;Ljava/lang/Object;ZZZIZ)Ljava/awt/Component;";
    private static final int EXPECTED_PANEL_SITES = 2;
    private static final int SLOT_THIS = 0;
    private static final int SLOT_ARG_1 = 1;
    private static final int SLOT_ARG_2 = 2;

    private static final String BICONSUMER_OWNER = "java/util/function/BiConsumer";
    private static final String BICONSUMER_ACCEPT = "accept";
    private static final String BICONSUMER_DESC = "(Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String CONSUMER_OWNER = "java/util/function/Consumer";
    private static final String CONSUMER_ACCEPT = "accept";
    private static final String CONSUMER_DESC = "(Ljava/lang/Object;)V";

    /**
     * Configuration describing the two palette controller hook sites ({@code buildTree} and
     * {@code attachTable}) and their corresponding property slot keys.
     *
     * @param buildTreeMethod obfuscated method name that builds the tree model
     * @param buildTreeDesc JVM method descriptor of {@code buildTreeMethod}
     * @param requireNonStaticAttachTable whether {@code attachTableMethod} must be non-static
     * @param attachTableMethod obfuscated method name that attaches the tree table
     * @param attachTableDesc JVM method descriptor of {@code attachTableMethod}
     * @param afterBuildTreeSlot property slot key for post-build-tree {@code BiConsumer}
     * @param afterAttachTableSlot property slot key for post-attach-table {@code Consumer}
     */
    public record PanelWeaveSpec(
            String buildTreeMethod,
            String buildTreeDesc,
            boolean requireNonStaticAttachTable,
            String attachTableMethod,
            String attachTableDesc,
            String afterBuildTreeSlot,
            String afterAttachTableSlot) {

        /**
         * Validates that all panel weaving specification strings are non-null.
         *
         * @param buildTreeMethod obfuscated method name that builds the tree model
         * @param buildTreeDesc JVM method descriptor of {@code buildTreeMethod}
         * @param requireNonStaticAttachTable whether {@code attachTableMethod} must be non-static
         * @param attachTableMethod obfuscated method name that attaches the tree table
         * @param attachTableDesc JVM method descriptor of {@code attachTableMethod}
         * @param afterBuildTreeSlot property slot key for post-build-tree {@code BiConsumer}
         * @param afterAttachTableSlot property slot key for post-attach-table {@code Consumer}
         */
        public PanelWeaveSpec {
            Objects.requireNonNull(buildTreeMethod, "buildTreeMethod");
            Objects.requireNonNull(buildTreeDesc, "buildTreeDesc");
            Objects.requireNonNull(attachTableMethod, "attachTableMethod");
            Objects.requireNonNull(attachTableDesc, "attachTableDesc");
            Objects.requireNonNull(afterBuildTreeSlot, "afterBuildTreeSlot");
            Objects.requireNonNull(afterAttachTableSlot, "afterAttachTableSlot");
        }
    }

    private CustomTreeBytecodeWeaver() {}

    /**
     * Instruments a palette controller class at both {@code buildTree} and {@code attachTable}
     * sites. Returns {@code null} unless both sites match.
     *
     * @param hostLoader admitted Cubism host class loader
     * @param bytes original class bytecode
     * @param spec panel weaving specification
     * @return transformed bytecode, or {@code null} if both sites were not matched
     */
    public static byte[] weavePanel(final ClassLoader hostLoader, final byte[] bytes, final PanelWeaveSpec spec) {
        Objects.requireNonNull(hostLoader, "hostLoader");
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(spec, "spec");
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
                                && spec.buildTreeMethod().equals(name)
                                && spec.buildTreeDesc().equals(descriptor)) {
                            sites[0]++;
                            return new AfterBuildTreeVisitor(delegate, classVersion, spec.afterBuildTreeSlot());
                        }
                        if ((!spec.requireNonStaticAttachTable() || (access & Opcodes.ACC_STATIC) == 0)
                                && spec.attachTableMethod().equals(name)
                                && spec.attachTableDesc().equals(descriptor)) {
                            sites[0]++;
                            return new AfterAttachTableVisitor(delegate, classVersion, spec.afterAttachTableSlot());
                        }
                        return delegate;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return sites[0] == EXPECTED_PANEL_SITES ? writer.toByteArray() : null;
    }

    /**
     * Instruments a {@link javax.swing.tree.TreeCellRenderer} implementation's
     * {@code getTreeCellRendererComponent} method to invoke {@code afterRenderCellSlot} before
     * returning the rendered component.
     *
     * @param hostLoader admitted Cubism host class loader
     * @param bytes original class bytecode
     * @param afterRenderCellSlot property slot key for post-render {@code BiConsumer}
     * @return transformed bytecode, or {@code null} if {@code getTreeCellRendererComponent} was not found
     */
    public static byte[] weaveTreeCellRenderer(
            final ClassLoader hostLoader, final byte[] bytes, final String afterRenderCellSlot) {
        Objects.requireNonNull(hostLoader, "hostLoader");
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(afterRenderCellSlot, "afterRenderCellSlot");
        return weaveSingleMethod(
                hostLoader,
                bytes,
                RENDER_CELL_METHOD,
                RENDER_CELL_DESC,
                (delegate, version) -> new AfterRenderCellVisitor(delegate, version, afterRenderCellSlot));
    }

    /**
     * Instruments a tree-table model getter method to return {@code null} for synthetic nodes when
     * the requested column index is at or above {@code extraColumnStartIndex}.
     *
     * @param hostLoader admitted Cubism host class loader
     * @param bytes original class bytecode
     * @param methodName target table-value method name
     * @param methodDesc target table-value method descriptor
     * @param extraColumnStartIndex first column index guarded for synthetic rows
     * @param isSyntheticNodeSlot property slot key for {@code Predicate<Object>}
     * @return transformed bytecode, or {@code null} if the target method was not found
     */
    public static byte[] weaveExtraColumnGuard(
            final ClassLoader hostLoader,
            final byte[] bytes,
            final String methodName,
            final String methodDesc,
            final int extraColumnStartIndex,
            final String isSyntheticNodeSlot) {
        Objects.requireNonNull(hostLoader, "hostLoader");
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(methodName, "methodName");
        Objects.requireNonNull(methodDesc, "methodDesc");
        Objects.requireNonNull(isSyntheticNodeSlot, "isSyntheticNodeSlot");
        return weaveSingleMethod(
                hostLoader,
                bytes,
                methodName,
                methodDesc,
                (delegate, version) ->
                        new ExtraColumnGuardVisitor(delegate, version, extraColumnStartIndex, isSyntheticNodeSlot));
    }

    /**
     * Instruments a method entry to invoke a {@code BiConsumer<Object, Object>} slot with
     * {@code (this, arg1)} before the original method body executes.
     *
     * @param hostLoader admitted Cubism host class loader
     * @param bytes original class bytecode
     * @param methodName target method name
     * @param methodDesc target method descriptor
     * @param slotKey property slot key for {@code BiConsumer<Object, Object>}
     * @return transformed bytecode, or {@code null} if the target method was not found
     */
    public static byte[] weaveBeforeMethodBiConsumer(
            final ClassLoader hostLoader,
            final byte[] bytes,
            final String methodName,
            final String methodDesc,
            final String slotKey) {
        Objects.requireNonNull(hostLoader, "hostLoader");
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(methodName, "methodName");
        Objects.requireNonNull(methodDesc, "methodDesc");
        Objects.requireNonNull(slotKey, "slotKey");
        return weaveSingleMethod(
                hostLoader,
                bytes,
                methodName,
                methodDesc,
                (delegate, version) -> new BeforeMethodBiConsumerVisitor(delegate, version, slotKey));
    }

    @FunctionalInterface
    private interface MethodVisitorFactory {
        MethodVisitor wrap(MethodVisitor delegate, int classVersion);
    }

    private static byte[] weaveSingleMethod(
            final ClassLoader hostLoader,
            final byte[] bytes,
            final String targetMethod,
            final String targetDesc,
            final MethodVisitorFactory factory) {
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
                        if (targetMethod.equals(name) && targetDesc.equals(descriptor)) {
                            matched[0] = true;
                            return factory.wrap(delegate, classVersion);
                        }
                        return delegate;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return matched[0] ? writer.toByteArray() : null;
    }

    private static final class AfterBuildTreeVisitor extends MethodVisitor {

        private final int classVersion;
        private final String slotKey;

        private AfterBuildTreeVisitor(final MethodVisitor delegate, final int classVersion, final String slotKey) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.slotKey = slotKey;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.ARETURN) {
                final Label fallback = new Label();
                final Label done = new Label();
                mv.visitInsn(Opcodes.DUP);
                SlotBridgeEmitter.emitGetSlot(mv, classVersion, slotKey);
                mv.visitInsn(Opcodes.DUP);
                mv.visitTypeInsn(Opcodes.INSTANCEOF, BICONSUMER_OWNER);
                mv.visitJumpInsn(Opcodes.IFEQ, fallback);
                mv.visitTypeInsn(Opcodes.CHECKCAST, BICONSUMER_OWNER);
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
        private final String slotKey;

        private AfterAttachTableVisitor(final MethodVisitor delegate, final int classVersion, final String slotKey) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.slotKey = slotKey;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.RETURN) {
                final Label fallback = new Label();
                final Label done = new Label();
                SlotBridgeEmitter.emitGetSlot(mv, classVersion, slotKey);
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

    private static final class AfterRenderCellVisitor extends MethodVisitor {

        private final int classVersion;
        private final String slotKey;

        private AfterRenderCellVisitor(final MethodVisitor delegate, final int classVersion, final String slotKey) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.slotKey = slotKey;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.ARETURN) {
                final Label fallback = new Label();
                final Label done = new Label();
                mv.visitInsn(Opcodes.DUP);
                SlotBridgeEmitter.emitGetSlot(mv, classVersion, slotKey);
                mv.visitInsn(Opcodes.DUP);
                mv.visitTypeInsn(Opcodes.INSTANCEOF, BICONSUMER_OWNER);
                mv.visitJumpInsn(Opcodes.IFEQ, fallback);
                mv.visitTypeInsn(Opcodes.CHECKCAST, BICONSUMER_OWNER);
                mv.visitInsn(Opcodes.SWAP);
                mv.visitVarInsn(Opcodes.ALOAD, SLOT_ARG_2);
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

    private static final class ExtraColumnGuardVisitor extends MethodVisitor {

        private final int classVersion;
        private final int extraColumnStartIndex;
        private final String slotKey;

        private ExtraColumnGuardVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final int extraColumnStartIndex,
                final String slotKey) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.extraColumnStartIndex = extraColumnStartIndex;
            this.slotKey = slotKey;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label fallback = new Label();
            final Label continueNative = new Label();
            mv.visitVarInsn(Opcodes.ILOAD, SLOT_ARG_2);
            mv.visitIntInsn(Opcodes.BIPUSH, extraColumnStartIndex);
            mv.visitJumpInsn(Opcodes.IF_ICMPLT, continueNative);
            SlotBridgeEmitter.emitPredicateConsult(mv, classVersion, slotKey, fallback);
            mv.visitVarInsn(Opcodes.ALOAD, SLOT_ARG_1);
            SlotBridgeEmitter.emitTest(mv);
            mv.visitJumpInsn(Opcodes.IFEQ, continueNative);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitLabel(fallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(continueNative);
        }
    }

    private static final class BeforeMethodBiConsumerVisitor extends MethodVisitor {

        private final int classVersion;
        private final String slotKey;

        private BeforeMethodBiConsumerVisitor(
                final MethodVisitor delegate, final int classVersion, final String slotKey) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.slotKey = slotKey;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label fallback = new Label();
            final Label done = new Label();
            SlotBridgeEmitter.emitGetSlot(mv, classVersion, slotKey);
            mv.visitInsn(Opcodes.DUP);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, BICONSUMER_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, fallback);
            mv.visitTypeInsn(Opcodes.CHECKCAST, BICONSUMER_OWNER);
            mv.visitVarInsn(Opcodes.ALOAD, SLOT_THIS);
            mv.visitVarInsn(Opcodes.ALOAD, SLOT_ARG_1);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, BICONSUMER_OWNER, BICONSUMER_ACCEPT, BICONSUMER_DESC, true);
            mv.visitJumpInsn(Opcodes.GOTO, done);
            mv.visitLabel(fallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(done);
        }
    }
}
