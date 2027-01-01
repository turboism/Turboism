package dev.turboism.adapter.cubism.optimization.export;

import static org.objectweb.asm.Opcodes.*;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

/**
 * Weaves event-driven {@link MutationEpochTracked} tracking into {@code com/live2d/type/CArrayList}.
 *
 * <p>Across all reviewed Cubism releases, {@code CDrawableSourceSet.getSources()} returns its
 * backing {@code CArrayList} directly. Every mutating method on {@code CArrayList} receives a
 * single branchless instance-field increment, and {@code subList(int, int)} marks the instance as
 * untracked so callers fail closed to full-list fingerprinting if a {@code SubList} view escapes.</p>
 */
final class CArrayListMutationEpochPatcher {

    private static final String CONTRACT_ID = "export-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String TARGET = "com/live2d/type/CArrayList";

    private static final String ARRAY_LIST_SUPER = "java/util/ArrayList";
    private static final String TRACKED_INTERFACE = Type.getInternalName(MutationEpochTracked.class);
    private static final String EPOCH_FIELD = "turboism$mutationEpoch";
    private static final String EPOCH_FIELD_DESC = "I";
    private static final String UNTRACKED_FIELD = "turboism$epochUntracked";
    private static final String UNTRACKED_FIELD_DESC = "Z";
    private static final String METHOD_EPOCH = "turboism$mutationEpoch";
    private static final String DESC_EPOCH = "()I";
    private static final String METHOD_IS_TRACKED = "turboism$isMutationEpochTracked";
    private static final String DESC_IS_TRACKED = "()Z";
    private static final String SUB_LIST_KEY = "subList(II)Ljava/util/List;";

    /** Core {@code CArrayList} mutating methods required for sound epoch tracking. */
    private static final Set<String> REQUIRED_MUTATOR_KEYS = Set.of(
            "add(Ljava/lang/Object;)Z",
            "add(ILjava/lang/Object;)V",
            "addOrInsertAt(Ljava/lang/Object;I)V",
            "addIfNotExists(Ljava/lang/Object;)Z",
            "addAll(Ljava/util/Collection;)Z",
            "addAll(ILjava/util/Collection;)Z",
            "set(ILjava/lang/Object;)Ljava/lang/Object;",
            "replaceAll(Ljava/util/function/UnaryOperator;)V",
            "retainAll(Ljava/util/Collection;)Z",
            "removeIf(Ljava/util/function/Predicate;)Z",
            "removeAt(I)Ljava/lang/Object;",
            "remove(I)Ljava/lang/Object;",
            "remove(Ljava/lang/Object;)Z",
            "removeRange(II)V",
            "removeAll(Ljava/util/Collection;)Z",
            "clear()V",
            "sort(Ljava/util/Comparator;)V");

    private CArrayListMutationEpochPatcher() {}

    static byte[] patch(final byte[] classBytes) {
        if (classBytes == null) {
            return null;
        }
        final ClassReader reader;
        try {
            reader = AdapterBytecode.newClassReader(classBytes);
        } catch (RuntimeException malformed) {
            return null;
        }
        final ScanVisitor scan = new ScanVisitor();
        reader.accept(scan, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!scan.isPatchable()) {
            return null;
        }
        final ClassWriter writer = AdapterBytecode.newMaxsWriter(reader);
        reader.accept(new WeavingVisitor(writer), 0);
        return writer.toByteArray();
    }

    private static String methodKey(final String name, final String descriptor) {
        return name + descriptor;
    }

    private static final class ScanVisitor extends ClassVisitor {
        private boolean validHeader;
        private boolean alreadyPatched;
        private boolean hasSubList;
        private final Set<String> seenMutators = new HashSet<>();

        ScanVisitor() {
            super(ASM9);
        }

        @Override
        public void visit(
                final int version,
                final int access,
                final String name,
                final String signature,
                final String superName,
                final String[] interfaces) {
            validHeader = TARGET.equals(name)
                    && ARRAY_LIST_SUPER.equals(superName)
                    && (access & (ACC_INTERFACE | ACC_ABSTRACT)) == 0;
            if (interfaces != null) {
                for (final String iface : interfaces) {
                    if (TRACKED_INTERFACE.equals(iface)) {
                        alreadyPatched = true;
                        break;
                    }
                }
            }
        }

        @Override
        public FieldVisitor visitField(
                final int access,
                final String name,
                final String descriptor,
                final String signature,
                final Object value) {
            if (EPOCH_FIELD.equals(name) || UNTRACKED_FIELD.equals(name)) {
                alreadyPatched = true;
            }
            return null;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access,
                final String name,
                final String descriptor,
                final String signature,
                final String[] exceptions) {
            if (METHOD_EPOCH.equals(name) || METHOD_IS_TRACKED.equals(name)) {
                alreadyPatched = true;
            }
            if ((access & (ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE)) != 0) {
                return null;
            }
            final String key = methodKey(name, descriptor);
            if (REQUIRED_MUTATOR_KEYS.contains(key)) {
                seenMutators.add(key);
            } else if (SUB_LIST_KEY.equals(key)) {
                hasSubList = true;
            }
            return null;
        }

        boolean isPatchable() {
            return validHeader && !alreadyPatched && hasSubList && seenMutators.size() == REQUIRED_MUTATOR_KEYS.size();
        }
    }

    private static final class WeavingVisitor extends ClassVisitor {
        WeavingVisitor(final ClassVisitor delegate) {
            super(ASM9, delegate);
        }

        @Override
        public void visit(
                final int version,
                final int access,
                final String name,
                final String signature,
                final String superName,
                final String[] interfaces) {
            final String[] updatedInterfaces;
            if (interfaces == null || interfaces.length == 0) {
                updatedInterfaces = new String[] {TRACKED_INTERFACE};
            } else {
                updatedInterfaces = Arrays.copyOf(interfaces, interfaces.length + 1);
                updatedInterfaces[interfaces.length] = TRACKED_INTERFACE;
            }
            super.visit(version, access, name, signature, superName, updatedInterfaces);
        }

        @Override
        public MethodVisitor visitMethod(
                final int access,
                final String name,
                final String descriptor,
                final String signature,
                final String[] exceptions) {
            final MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
            if (mv == null || (access & (ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE)) != 0) {
                return mv;
            }
            final String key = methodKey(name, descriptor);
            if (REQUIRED_MUTATOR_KEYS.contains(key)) {
                return new EpochIncrementVisitor(mv);
            }
            if (SUB_LIST_KEY.equals(key)) {
                return new SubListUntrackedVisitor(mv);
            }
            return mv;
        }

        @Override
        public void visitEnd() {
            final FieldVisitor epochFv = super.visitField(
                    ACC_PRIVATE | ACC_TRANSIENT | ACC_SYNTHETIC, EPOCH_FIELD, EPOCH_FIELD_DESC, null, null);
            if (epochFv != null) {
                epochFv.visitEnd();
            }
            final FieldVisitor untrackedFv = super.visitField(
                    ACC_PRIVATE | ACC_TRANSIENT | ACC_SYNTHETIC, UNTRACKED_FIELD, UNTRACKED_FIELD_DESC, null, null);
            if (untrackedFv != null) {
                untrackedFv.visitEnd();
            }

            final MethodVisitor epochMv =
                    super.visitMethod(ACC_PUBLIC | ACC_SYNTHETIC, METHOD_EPOCH, DESC_EPOCH, null, null);
            if (epochMv != null) {
                epochMv.visitCode();
                epochMv.visitVarInsn(ALOAD, 0);
                epochMv.visitFieldInsn(GETFIELD, TARGET, EPOCH_FIELD, EPOCH_FIELD_DESC);
                epochMv.visitInsn(IRETURN);
                epochMv.visitMaxs(1, 1);
                epochMv.visitEnd();
            }

            final MethodVisitor trackedMv =
                    super.visitMethod(ACC_PUBLIC | ACC_SYNTHETIC, METHOD_IS_TRACKED, DESC_IS_TRACKED, null, null);
            if (trackedMv != null) {
                trackedMv.visitCode();
                trackedMv.visitVarInsn(ALOAD, 0);
                trackedMv.visitFieldInsn(GETFIELD, TARGET, UNTRACKED_FIELD, UNTRACKED_FIELD_DESC);
                trackedMv.visitInsn(ICONST_1);
                trackedMv.visitInsn(IXOR);
                trackedMv.visitInsn(IRETURN);
                trackedMv.visitMaxs(2, 1);
                trackedMv.visitEnd();
            }

            super.visitEnd();
        }
    }

    private static final class EpochIncrementVisitor extends MethodVisitor {
        EpochIncrementVisitor(final MethodVisitor delegate) {
            super(ASM9, delegate);
        }

        @Override
        public void visitCode() {
            super.visitCode();
            super.visitVarInsn(ALOAD, 0);
            super.visitInsn(DUP);
            super.visitFieldInsn(GETFIELD, TARGET, EPOCH_FIELD, EPOCH_FIELD_DESC);
            super.visitInsn(ICONST_1);
            super.visitInsn(IADD);
            super.visitFieldInsn(PUTFIELD, TARGET, EPOCH_FIELD, EPOCH_FIELD_DESC);
        }
    }

    private static final class SubListUntrackedVisitor extends MethodVisitor {
        SubListUntrackedVisitor(final MethodVisitor delegate) {
            super(ASM9, delegate);
        }

        @Override
        public void visitCode() {
            super.visitCode();
            super.visitVarInsn(ALOAD, 0);
            super.visitInsn(ICONST_1);
            super.visitFieldInsn(PUTFIELD, TARGET, UNTRACKED_FIELD, UNTRACKED_FIELD_DESC);
        }
    }
}
