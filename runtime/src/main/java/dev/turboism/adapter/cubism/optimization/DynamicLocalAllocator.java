package dev.turboism.adapter.cubism.optimization;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.util.Objects;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Dynamic scratch local-variable allocator layered above a host method's {@code maxLocals}.
 *
 * <p>Prevents silent local-variable slot collisions when Cubism compiler updates shift host local
 * indices, without requiring {@code asm-commons} or reflection in hot ASM transformation paths.</p>
 */
public final class DynamicLocalAllocator {

    private final int baseMaxLocals;
    private final int startSlot;
    private final int budget;
    private int nextSlot;
    private int allocatedSlots;

    /**
     * Creates an allocator starting at {@code baseMaxLocals + safetyMargin} with an optional slot budget.
     *
     * @param baseMaxLocals host method {@code maxLocals} (must be non-negative)
     * @param safetyMargin extra slot gap above {@code baseMaxLocals} (must be non-negative)
     * @param budget maximum number of scratch slots permitted (0 means unbounded)
     */
    public DynamicLocalAllocator(final int baseMaxLocals, final int safetyMargin, final int budget) {
        if (baseMaxLocals < 0) {
            throw new IllegalArgumentException("baseMaxLocals must be non-negative: " + baseMaxLocals);
        }
        if (safetyMargin < 0) {
            throw new IllegalArgumentException("safetyMargin must be non-negative: " + safetyMargin);
        }
        if (budget < 0) {
            throw new IllegalArgumentException("budget must be non-negative: " + budget);
        }
        this.baseMaxLocals = baseMaxLocals;
        this.startSlot = baseMaxLocals + safetyMargin;
        this.budget = budget;
        this.nextSlot = this.startSlot;
    }

    /**
     * Creates an allocator bounded by a contract's {@link BytecodeContractTable.ScratchSlotSpec}.
     *
     * @param hostMaxLocals the host max locals
     * @param spec the spec
     * @return the above
     */
    public static DynamicLocalAllocator above(
            final int hostMaxLocals, final BytecodeContractTable.ScratchSlotSpec spec) {
        Objects.requireNonNull(spec, "spec");
        return new DynamicLocalAllocator(hostMaxLocals, spec.safetyMargin(), spec.budget());
    }

    /**
     * Allocates a single-slot local variable ({@code int}, {@code boolean}, {@code float}, or reference).
     *
     * @return the allocate single
     */
    public int allocateSingle() {
        return allocate(1);
    }

    /**
     * Allocates a single-slot {@code int}/{@code boolean} local variable.
     *
     * @return the allocate int
     */
    public int allocateInt() {
        return allocate(1);
    }

    /**
     * Allocates a single-slot {@code float} local variable.
     *
     * @return the allocate float
     */
    public int allocateFloat() {
        return allocate(1);
    }

    /**
     * Allocates a single-slot reference local variable.
     *
     * @return the allocate ref
     */
    public int allocateRef() {
        return allocate(1);
    }

    /**
     * Allocates a 2-slot wide local variable ({@code double} or {@code long}).
     *
     * @return the allocate wide
     */
    public int allocateWide() {
        return allocate(2);
    }

    /**
     * Allocates a 2-slot {@code double} local variable.
     *
     * @return the allocate double
     */
    public int allocateDouble() {
        return allocate(2);
    }

    /**
     * Allocates a 2-slot {@code long} local variable.
     *
     * @return the allocate long
     */
    public int allocateLong() {
        return allocate(2);
    }

    /**
     * Allocates {@code size} contiguous JVM local-variable slots (1 or 2).
     *
     * @param size the size
     * @return the allocate
     */
    public int allocate(final int size) {
        if (size != 1 && size != 2) {
            throw new IllegalArgumentException("JVM local slot size must be 1 or 2: " + size);
        }
        if (budget > 0 && allocatedSlots + size > budget) {
            throw new IllegalStateException("scratch local allocation exceeded contract budget " + budget
                    + " (requested " + (allocatedSlots + size) + ")");
        }
        final int slot = nextSlot;
        nextSlot += size;
        allocatedSlots += size;
        return slot;
    }

    /**
     * Returns the first scratch slot index allocated by this allocator.
     *
     * @return the start slot
     */
    public int startSlot() {
        return startSlot;
    }

    /**
     * Returns the total number of scratch slots allocated so far.
     *
     * @return the allocated slots
     */
    public int allocatedSlots() {
        return allocatedSlots;
    }

    /**
     * Returns the minimum {@code maxLocals} value covering both host and allocated scratch locals.
     *
     * @return the max locals
     */
    public int maxLocals() {
        return Math.max(baseMaxLocals, nextSlot);
    }

    /**
     * Scans a classfile's target method to determine its exact host {@code maxLocals}.
     *
     * <p>Accounts for receiver ({@code this}), parameter descriptor widths, all {@code visitVarInsn}
     * and {@code visitIincInsn} references (including 2-slot {@code LLOAD}/{@code DLOAD}/{@code LSTORE}/{@code DSTORE}),
     * and {@code visitMaxs}.</p>
     *
     * @param classBytes classfile bytes
     * @param methodName exact method name
     * @param descriptor exact JVM descriptor
     * @return host {@code maxLocals} (at least the parameter slot count)
     * @throws IllegalArgumentException if the method is absent
     */
    public static int scanMaxLocals(final byte[] classBytes, final String methodName, final String descriptor) {
        Objects.requireNonNull(classBytes, "classBytes");
        Objects.requireNonNull(methodName, "methodName");
        Objects.requireNonNull(descriptor, "descriptor");
        final int[] result = {-1};
        AdapterBytecode.newClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!methodName.equals(name) || !descriptor.equals(desc)) {
                                    return null;
                                }
                                final int paramSlots = parameterSlots(access, desc);
                                result[0] = Math.max(result[0], paramSlots);
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitVarInsn(final int opcode, final int varIndex) {
                                        final int width = isWideVarOpcode(opcode) ? 2 : 1;
                                        result[0] = Math.max(result[0], varIndex + width);
                                    }

                                    @Override
                                    public void visitIincInsn(final int varIndex, final int increment) {
                                        result[0] = Math.max(result[0], varIndex + 1);
                                    }

                                    @Override
                                    public void visitMaxs(final int maxStack, final int maxLocals) {
                                        result[0] = Math.max(result[0], maxLocals);
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (result[0] < 0) {
            throw new IllegalArgumentException("method absent while scanning maxLocals: " + methodName + descriptor);
        }
        return result[0];
    }

    /**
     * Computes the JVM local-variable slot count occupied by parameters (and {@code this} if non-static).
     *
     * @param access the access
     * @param descriptor the descriptor
     * @return the parameter slots
     */
    public static int parameterSlots(final int access, final String descriptor) {
        int slots = (access & Opcodes.ACC_STATIC) == 0 ? 1 : 0;
        for (final Type arg : Type.getArgumentTypes(descriptor)) {
            slots += arg.getSize();
        }
        return slots;
    }

    private static boolean isWideVarOpcode(final int opcode) {
        return opcode == Opcodes.LLOAD
                || opcode == Opcodes.DLOAD
                || opcode == Opcodes.LSTORE
                || opcode == Opcodes.DSTORE;
    }
}
