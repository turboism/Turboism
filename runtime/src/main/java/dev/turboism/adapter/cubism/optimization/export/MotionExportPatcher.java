package dev.turboism.adapter.cubism.optimization.export;

import static org.objectweb.asm.Opcodes.*;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.ExportPersistenceBindings;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

/**
 * Patches Cubism runtime motion3 and physics3 JSON exporters across supported releases using
 * structural bytecode matching.
 */
final class MotionExportPatcher {

    private static final String CONTRACT_ID = "export-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String ANIMATION_IO_PREFIX = "com/live2d/cubism/doc/animation/io/";
    static final String PHYSICS_IO_PREFIX = ExportPersistenceBindings.CLASS_PHYSICS_IO_ANCHOR.substring(
            0, ExportPersistenceBindings.CLASS_PHYSICS_IO_ANCHOR.lastIndexOf('/') + 1);
    private static final String HELPER_INTERNAL = Type.getInternalName(MotionExportFastSupport.class);
    private static final String DECIMAL_FORMAT_OWNER = "java/text/DecimalFormat";
    private static final String FORMAT_METHOD = "format";
    private static final String FORMAT_DOUBLE_DESC = "(D)Ljava/lang/String;";
    private static final String FORMAT_OBJECT_DESC = "(Ljava/lang/Object;)Ljava/lang/String;";
    private static final String FAST_FORMAT_DOUBLE_METHOD = "formatDouble";
    private static final String FAST_FORMAT_DOUBLE_DESC = "(Ljava/text/DecimalFormat;D)Ljava/lang/String;";
    private static final String FAST_FORMAT_OBJECT_METHOD = "formatObject";
    private static final String FAST_FORMAT_OBJECT_DESC =
            "(Ljava/text/DecimalFormat;Ljava/lang/Object;)Ljava/lang/String;";
    private static final String JSONIC_OWNER = "net/arnx/jsonic/JSON";
    private static final String JSONIC_DECODE_METHOD = "decode";
    private static final String JSONIC_DECODE_DESC = "(Ljava/lang/String;)Ljava/lang/Object;";
    private static final String JSONIC_ENCODE_METHOD = "encode";
    private static final String JSONIC_ENCODE_DESC = "(Ljava/lang/Object;Z)Ljava/lang/String;";
    private static final String FAST_PRETTY_PRINT_METHOD = "prettyPrintJsonic";
    private static final String FAST_PRETTY_PRINT_DESC = "(Ljava/lang/String;Ljava/lang/Class;)Ljava/lang/String;";
    private static final String STRING_CONCAT_OWNER = "java/lang/invoke/StringConcatFactory";
    private static final String MAKE_CONCAT_METHOD = "makeConcatWithConstants";
    private static final String STRING_INTERNAL = "java/lang/String";
    private static final String STRING_BUILDER_INTERNAL = "java/lang/StringBuilder";
    private static final String OBJECT_INTERNAL = "java/lang/Object";
    private static final String TO_STRING_METHOD = "toString";
    private static final String TO_STRING_DESC = "()Ljava/lang/String;";
    private static final String NEW_BUILDER_METHOD = "newBuilder";
    private static final String NEW_BUILDER_DESC = "(Ljava/lang/String;)Ljava/lang/StringBuilder;";
    private static final String APPEND_BUILDER_METHOD = "appendBuilder";
    private static final String APPEND_BUILDER_DESC =
            "(Ljava/lang/StringBuilder;Ljava/lang/String;)Ljava/lang/StringBuilder;";
    private static final String TRIM_COMMA_METHOD = "trimTrailingComma";
    private static final String TRIM_COMMA_DESC = "(Ljava/lang/StringBuilder;)Ljava/lang/StringBuilder;";
    private static final String APPEND_CONCAT_PREFIX = "appendConcat";
    private static final String SCENE_DOC_MARKER = "Lcom/live2d/cubism/doc/animation/CSceneDocument;";
    private static final String MOTION_EXPORTABLE_MARKER = "Lcom/live2d/cubism/doc/animation/io/IMotion3Exportable;";
    private static final String MUTABLE_SEQ_MARKER =
            "Lcom/live2d/cubism/doc/animation/movie/effect/attr/value/CMutableSequence;";
    private static final String ATTR_MARKER = "Lcom/live2d/cubism/doc/animation/movie/effect/attr/ICMvAttr;";
    private static final String EFFECT_MARKER = "Lcom/live2d/cubism/doc/animation/movie/effect/ICMvEffect;";
    private static final String PHYSICS_MARKER = "Lcom/live2d/cubism/doc/gameData/physics/CPhysicsSettingsSource";
    private static final String DECIMAL_FORMAT_MARKER = "Ljava/text/DecimalFormat;";
    private static final String RETURN_OBJ_ARRAY_SUFFIX = ")[Ljava/lang/Object;";
    private static final String STRING_TO_STRING_DESC = "(Ljava/lang/String;)Ljava/lang/String;";
    private static final String STRING_LENGTH_METHOD = "length";
    private static final String STRING_CHAR_AT_METHOD = "charAt";
    private static final String STRING_SUBSTRING_METHOD = "substring";
    private static final String EMPTY_STRING = "";
    private static final char RECIPE_PLACEHOLDER = '\u0001';
    private static final int COMMA_ASCII = 44;
    private static final int MAX_CONCAT_EXTRA_ARGS = 8;
    private static final int CURVE_HELPER_PROBE_WINDOW = 20;
    private static final int UNSET_INDEX = -1;

    private MotionExportPatcher() {}

    static boolean isSupportedTarget(final String internalName) {
        if (internalName == null || internalName.indexOf('$') >= 0) {
            return false;
        }
        return isDirectPackageMember(internalName, ANIMATION_IO_PREFIX)
                || isDirectPackageMember(internalName, PHYSICS_IO_PREFIX);
    }

    static byte[] patch(final String internalName, final byte[] classBytes) {
        if (!isSupportedTarget(internalName) || classBytes == null) {
            return null;
        }
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        final String owner = reader.getClassName();
        if (!internalName.equals(owner)) {
            return null;
        }
        final ClassScan scan = new ClassScan(owner, isDirectPackageMember(owner, ANIMATION_IO_PREFIX));
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (!scan.shouldPatch()) {
            return null;
        }

        final ClassWriter writer = AdapterBytecode.newMaxsWriter(reader);
        reader.accept(new PatchClassVisitor(writer, scan), ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static boolean isDirectPackageMember(final String internalName, final String prefix) {
        if (!internalName.startsWith(prefix)) {
            return false;
        }
        final String tail = internalName.substring(prefix.length());
        return !tail.isEmpty() && tail.indexOf('/') < 0;
    }

    private static String appendConcatDescriptor(final int extraArgCount) {
        final StringBuilder sb = new StringBuilder();
        sb.append("(L").append(STRING_BUILDER_INTERNAL).append(';');
        for (int i = 0; i < extraArgCount; i++) {
            sb.append('L').append(OBJECT_INTERNAL).append(';');
        }
        sb.append('L')
                .append(STRING_INTERNAL)
                .append(";)L")
                .append(STRING_BUILDER_INTERNAL)
                .append(';');
        return sb.toString();
    }

    private static String extractConcatRecipe(final Handle bsm, final Object[] bsmArgs) {
        if (!STRING_CONCAT_OWNER.equals(bsm.getOwner())
                || !MAKE_CONCAT_METHOD.equals(bsm.getName())
                || bsmArgs == null
                || bsmArgs.length < 1
                || !(bsmArgs[0] instanceof String)) {
            return null;
        }
        final String recipe = (String) bsmArgs[0];
        if (recipe.isEmpty() || recipe.charAt(0) != RECIPE_PLACEHOLDER) {
            return null;
        }
        return recipe;
    }

    private static boolean allObjectArgs(final Type[] args) {
        for (final Type arg : args) {
            if (arg.getSort() != Type.OBJECT) {
                return false;
            }
        }
        return true;
    }

    private static int findStringParamSlot(final int access, final String desc) {
        int slot = (access & ACC_STATIC) == 0 ? 1 : 0;
        final Type[] args = Type.getArgumentTypes(desc);
        for (final Type arg : args) {
            if (arg.getSort() == Type.OBJECT && STRING_INTERNAL.equals(arg.getInternalName())) {
                return slot;
            }
            slot += arg.getSize();
        }
        return UNSET_INDEX;
    }

    private static Object[] rewriteFrameLocals(
            final int numLocal,
            final Object[] local,
            final Set<Integer> builderSlots,
            final Map<Integer, Integer> slotInitIndices,
            final int currentOpIndex) {
        if (builderSlots.isEmpty() || local == null || numLocal <= 0) {
            return local;
        }
        Object[] copy = null;
        int slot = 0;
        for (int i = 0; i < numLocal; i++) {
            final Object entry = local[i];
            if (builderSlots.contains(slot)) {
                final Integer initIdx = slotInitIndices != null ? slotInitIndices.get(slot) : null;
                final boolean initialized = initIdx != null && currentOpIndex > initIdx;
                if (STRING_INTERNAL.equals(entry) || (initialized && TOP.equals(entry))) {
                    if (copy == null) {
                        copy = local.clone();
                    }
                    copy[i] = STRING_BUILDER_INTERNAL;
                }
            }
            slot += (entry == LONG || entry == DOUBLE) ? 2 : 1;
        }
        return copy != null ? copy : local;
    }

    private static final class SegmentLoopPlan {
        final int accSlot;
        final int initStoreIdx;
        final Set<Integer> concatIndyIndices;
        final Set<Integer> toStringLoadIndices;

        SegmentLoopPlan(
                final int accSlot,
                final int initStoreIdx,
                final Set<Integer> concatIndyIndices,
                final Set<Integer> toStringLoadIndices) {
            this.accSlot = accSlot;
            this.initStoreIdx = initStoreIdx;
            this.concatIndyIndices = concatIndyIndices;
            this.toStringLoadIndices = toStringLoadIndices;
        }
    }

    private static final class MainMethodPlan {
        final int jsonDecodeIdx;
        final int jsonEncodeIdx;
        final Set<Integer> builderSlots;
        final Map<Integer, Integer> slotInitIndices;
        final Set<Integer> initStoreIndices;
        final Set<Integer> replaceLoadWithEmptyIndices;
        final Set<Integer> appendStoreIndices;
        final Set<Integer> trimAloadZeroIndices;
        final Set<Integer> trimInvokeIndices;
        final Set<Integer> toStringLoadIndices;

        MainMethodPlan(
                final int jsonDecodeIdx,
                final int jsonEncodeIdx,
                final Set<Integer> builderSlots,
                final Map<Integer, Integer> slotInitIndices,
                final Set<Integer> initStoreIndices,
                final Set<Integer> replaceLoadWithEmptyIndices,
                final Set<Integer> appendStoreIndices,
                final Set<Integer> trimAloadZeroIndices,
                final Set<Integer> trimInvokeIndices,
                final Set<Integer> toStringLoadIndices) {
            this.jsonDecodeIdx = jsonDecodeIdx;
            this.jsonEncodeIdx = jsonEncodeIdx;
            this.builderSlots = builderSlots;
            this.slotInitIndices = slotInitIndices;
            this.initStoreIndices = initStoreIndices;
            this.replaceLoadWithEmptyIndices = replaceLoadWithEmptyIndices;
            this.appendStoreIndices = appendStoreIndices;
            this.trimAloadZeroIndices = trimAloadZeroIndices;
            this.trimInvokeIndices = trimInvokeIndices;
            this.toStringLoadIndices = toStringLoadIndices;
        }
    }

    private static final class ClassScan extends ClassVisitor {
        final String owner;
        final boolean isAnimationPackage;
        boolean alreadyPatched;
        boolean hasDecimalFormatCall;
        boolean hasJsonicDecode;
        boolean hasJsonicEncode;
        boolean hasMotionEntry;
        boolean hasPhysicsSignature;
        String trimMethodName;
        String mainMethodKey;
        final Map<String, SegmentLoopPlan> segmentLoopPlans = new HashMap<>();
        MainMethodPlan mainPlan;
        private RawMethodTrace mainTrace;

        ClassScan(final String owner, final boolean isAnimationPackage) {
            super(ASM9);
            this.owner = owner;
            this.isAnimationPackage = isAnimationPackage;
        }

        boolean shouldPatch() {
            if (alreadyPatched || !hasDecimalFormatCall) {
                return false;
            }
            if (isAnimationPackage) {
                return hasMotionEntry && hasJsonicDecode && hasJsonicEncode;
            }
            return hasPhysicsSignature && hasJsonicDecode;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if (isAnimationPackage) {
                if (desc.contains(SCENE_DOC_MARKER) && desc.contains(MOTION_EXPORTABLE_MARKER)) {
                    hasMotionEntry = true;
                    mainMethodKey = name + desc;
                    mainTrace = new RawMethodTrace();
                    return new MainMethodScanner(this, mainTrace);
                }
                if (STRING_TO_STRING_DESC.equals(desc) && (access & ACC_PRIVATE) != 0) {
                    return new TrimMethodScanner(this, name);
                }
                if (desc.contains(DECIMAL_FORMAT_MARKER)
                        && desc.contains(MUTABLE_SEQ_MARKER)
                        && desc.endsWith(RETURN_OBJ_ARRAY_SUFFIX)) {
                    final int strParamSlot = findStringParamSlot(access, desc);
                    if (strParamSlot >= 0) {
                        return new SegmentLoopScanner(this, name + desc, strParamSlot);
                    }
                }
            } else if (desc.contains(PHYSICS_MARKER)) {
                hasPhysicsSignature = true;
            }
            return new GeneralMethodScanner(this);
        }

        @Override
        public void visitEnd() {
            if (isAnimationPackage && mainTrace != null) {
                mainPlan = mainTrace.buildPlan(owner, trimMethodName);
            }
        }
    }

    private static class GeneralMethodScanner extends MethodVisitor {
        final ClassScan scan;

        GeneralMethodScanner(final ClassScan scan) {
            super(ASM9);
            this.scan = scan;
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            recordCommonCall(scan, opcode, owner, name, desc);
        }
    }

    private static void recordCommonCall(
            final ClassScan scan, final int opcode, final String owner, final String name, final String desc) {
        if (HELPER_INTERNAL.equals(owner)) {
            scan.alreadyPatched = true;
        }
        if (opcode == INVOKEVIRTUAL && DECIMAL_FORMAT_OWNER.equals(owner) && FORMAT_METHOD.equals(name)) {
            if (FORMAT_DOUBLE_DESC.equals(desc) || FORMAT_OBJECT_DESC.equals(desc)) {
                scan.hasDecimalFormatCall = true;
            }
        }
        if (opcode == INVOKESTATIC && JSONIC_OWNER.equals(owner)) {
            if (JSONIC_DECODE_METHOD.equals(name) && JSONIC_DECODE_DESC.equals(desc)) {
                scan.hasJsonicDecode = true;
            } else if (JSONIC_ENCODE_METHOD.equals(name) && JSONIC_ENCODE_DESC.equals(desc)) {
                scan.hasJsonicEncode = true;
            }
        }
    }

    private static final class TrimMethodScanner extends GeneralMethodScanner {
        private final String methodName;
        private boolean hasLength;
        private boolean hasCharAt;
        private boolean hasComma;
        private boolean hasSubstring;

        TrimMethodScanner(final ClassScan scan, final String methodName) {
            super(scan);
            this.methodName = methodName;
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            if (opcode == BIPUSH && operand == COMMA_ASCII) {
                hasComma = true;
            }
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            super.visitMethodInsn(opcode, owner, name, desc, itf);
            if (STRING_LENGTH_METHOD.equals(name)) {
                hasLength = true;
            } else if (STRING_INTERNAL.equals(owner) && STRING_CHAR_AT_METHOD.equals(name)) {
                hasCharAt = true;
            } else if (STRING_INTERNAL.equals(owner) && STRING_SUBSTRING_METHOD.equals(name)) {
                hasSubstring = true;
            }
        }

        @Override
        public void visitEnd() {
            if (hasLength && hasCharAt && hasComma && hasSubstring) {
                scan.trimMethodName = methodName;
            }
        }
    }

    private static final class SegmentLoopScanner extends GeneralMethodScanner {
        private final String methodKey;
        private final int strParamSlot;
        private final List<OpRecord> ops = new ArrayList<>();
        private int opIndex;

        SegmentLoopScanner(final ClassScan scan, final String methodKey, final int strParamSlot) {
            super(scan);
            this.methodKey = methodKey;
            this.strParamSlot = strParamSlot;
        }

        private void addOp(final int opcode, final int var, final String recipe, final int extraArgs) {
            ops.add(new OpRecord(opIndex++, opcode, var, null, null, null, recipe, extraArgs));
        }

        @Override
        public void visitInsn(final int opcode) {
            addOp(opcode, UNSET_INDEX, null, 0);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            addOp(opcode, operand, null, 0);
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            addOp(opcode, varIndex, null, 0);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            addOp(opcode, UNSET_INDEX, null, 0);
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String desc) {
            addOp(opcode, UNSET_INDEX, null, 0);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            super.visitMethodInsn(opcode, owner, name, desc, itf);
            addOp(opcode, UNSET_INDEX, null, 0);
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name, final String desc, final Handle bsm, final Object... bsmArgs) {
            final String recipe = extractConcatRecipe(bsm, bsmArgs);
            final Type[] argTypes = Type.getArgumentTypes(desc);
            final boolean eligible = recipe != null
                    && argTypes.length >= 1
                    && argTypes.length <= MAX_CONCAT_EXTRA_ARGS + 1
                    && allObjectArgs(argTypes);
            addOp(INVOKEDYNAMIC, UNSET_INDEX, eligible ? recipe : null, argTypes.length - 1);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            addOp(opcode, UNSET_INDEX, null, 0);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            addOp(LDC, UNSET_INDEX, null, 0);
        }

        @Override
        public void visitIincInsn(final int varIndex, final int increment) {
            addOp(IINC, varIndex, null, 0);
        }

        @Override
        public void visitTableSwitchInsn(final int min, final int max, final Label dflt, final Label... labels) {
            addOp(TABLESWITCH, UNSET_INDEX, null, 0);
        }

        @Override
        public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
            addOp(LOOKUPSWITCH, UNSET_INDEX, null, 0);
        }

        @Override
        public void visitMultiANewArrayInsn(final String desc, final int numDimensions) {
            addOp(MULTIANEWARRAY, UNSET_INDEX, null, 0);
        }

        @Override
        public void visitEnd() {
            int accSlot = UNSET_INDEX;
            int initStoreIdx = UNSET_INDEX;
            for (int i = 1; i < ops.size(); i++) {
                final OpRecord prev = ops.get(i - 1);
                final OpRecord cur = ops.get(i);
                if (prev.opcode == ALOAD && prev.var == strParamSlot && cur.opcode == ASTORE) {
                    accSlot = cur.var;
                    initStoreIdx = cur.index;
                    break;
                }
            }
            if (accSlot < 0) {
                return;
            }
            final Set<Integer> concatIndyIndices = new HashSet<>();
            final Set<Integer> toStringLoadIndices = new HashSet<>();
            int concatLoadCount = 0;

            for (int i = 0; i < ops.size(); i++) {
                final OpRecord cur = ops.get(i);
                if (cur.var != accSlot) {
                    continue;
                }
                if (cur.opcode == ASTORE) {
                    if (cur.index == initStoreIdx) {
                        continue;
                    }
                    if (i > 0 && ops.get(i - 1).opcode == ACONST_NULL && cur.index < initStoreIdx) {
                        continue;
                    }
                    if (i > 0 && ops.get(i - 1).opcode == INVOKEDYNAMIC && ops.get(i - 1).recipe != null) {
                        concatIndyIndices.add(ops.get(i - 1).index);
                        continue;
                    }
                    return;
                }
                if (cur.opcode == ALOAD) {
                    if (i + 1 < ops.size() && ops.get(i + 1).opcode == AASTORE) {
                        toStringLoadIndices.add(cur.index);
                    } else {
                        concatLoadCount++;
                    }
                    continue;
                }
                return;
            }
            if (!concatIndyIndices.isEmpty()
                    && concatLoadCount == concatIndyIndices.size()
                    && !toStringLoadIndices.isEmpty()) {
                scan.segmentLoopPlans.put(
                        methodKey, new SegmentLoopPlan(accSlot, initStoreIdx, concatIndyIndices, toStringLoadIndices));
            }
        }
    }

    private static final class RawMethodTrace {
        final List<OpRecord> ops = new ArrayList<>();
        int opIndex;

        void add(
                final int opcode,
                final int var,
                final String owner,
                final String name,
                final String desc,
                final String ldcString) {
            ops.add(new OpRecord(opIndex++, opcode, var, owner, name, desc, ldcString, 0));
        }

        MainMethodPlan buildPlan(final String owner, final String trimMethodName) {
            int jsonDecodeIdx = UNSET_INDEX;
            int jsonEncodeIdx = UNSET_INDEX;
            for (int i = 0; i + 4 < ops.size(); i++) {
                final OpRecord op0 = ops.get(i);
                final OpRecord op1 = ops.get(i + 1);
                final OpRecord op2 = ops.get(i + 2);
                final OpRecord op3 = ops.get(i + 3);
                final OpRecord op4 = ops.get(i + 4);
                if (op0.opcode == INVOKESTATIC
                        && JSONIC_OWNER.equals(op0.owner)
                        && JSONIC_DECODE_METHOD.equals(op0.name)
                        && JSONIC_DECODE_DESC.equals(op0.desc)
                        && op1.opcode == ASTORE
                        && op2.opcode == ALOAD
                        && op2.var == op1.var
                        && op3.opcode == ICONST_1
                        && op4.opcode == INVOKESTATIC
                        && JSONIC_OWNER.equals(op4.owner)
                        && JSONIC_ENCODE_METHOD.equals(op4.name)
                        && JSONIC_ENCODE_DESC.equals(op4.desc)
                        && isTempSlotDeadAfter(op1.var, i + 4)) {
                    jsonDecodeIdx = op0.index;
                    jsonEncodeIdx = op4.index;
                    break;
                }
            }

            final Set<Integer> builderSlots = new HashSet<>();
            final Map<Integer, Integer> slotInitIndices = new HashMap<>();
            final Set<Integer> initStoreIndices = new HashSet<>();
            final Set<Integer> replaceLoadWithEmptyIndices = new HashSet<>();
            final Set<Integer> appendStoreIndices = new HashSet<>();
            final Set<Integer> trimAloadZeroIndices = new HashSet<>();
            final Set<Integer> trimInvokeIndices = new HashSet<>();
            final Set<Integer> toStringLoadIndices = new HashSet<>();

            if (trimMethodName != null) {
                final Set<Integer> candidateSlots = findEmptyStringInitSlots();
                for (final int slot : candidateSlots) {
                    analyzeCategorySlot(
                            owner,
                            trimMethodName,
                            slot,
                            builderSlots,
                            slotInitIndices,
                            initStoreIndices,
                            replaceLoadWithEmptyIndices,
                            appendStoreIndices,
                            trimAloadZeroIndices,
                            trimInvokeIndices,
                            toStringLoadIndices);
                }
            }

            if (jsonDecodeIdx < 0 && builderSlots.isEmpty()) {
                return null;
            }
            return new MainMethodPlan(
                    jsonDecodeIdx,
                    jsonEncodeIdx,
                    builderSlots,
                    slotInitIndices,
                    initStoreIndices,
                    replaceLoadWithEmptyIndices,
                    appendStoreIndices,
                    trimAloadZeroIndices,
                    trimInvokeIndices,
                    toStringLoadIndices);
        }

        private boolean isTempSlotDeadAfter(final int tempSlot, final int afterPos) {
            for (int i = afterPos + 1; i < ops.size(); i++) {
                final OpRecord op = ops.get(i);
                if (op.var == tempSlot && op.opcode == ALOAD) {
                    return false;
                }
                if (op.var == tempSlot && op.opcode == ASTORE) {
                    return true;
                }
            }
            return true;
        }

        private Set<Integer> findEmptyStringInitSlots() {
            final Set<Integer> slots = new HashSet<>();
            for (int i = 1; i < ops.size(); i++) {
                final OpRecord prev = ops.get(i - 1);
                final OpRecord cur = ops.get(i);
                if (prev.opcode == LDC && EMPTY_STRING.equals(prev.recipe) && cur.opcode == ASTORE) {
                    slots.add(cur.var);
                }
            }
            return slots;
        }

        private void analyzeCategorySlot(
                final String owner,
                final String trimMethodName,
                final int slot,
                final Set<Integer> builderSlots,
                final Map<Integer, Integer> slotInitIndices,
                final Set<Integer> initStoreIndices,
                final Set<Integer> replaceLoadWithEmptyIndices,
                final Set<Integer> appendStoreIndices,
                final Set<Integer> trimAloadZeroIndices,
                final Set<Integer> trimInvokeIndices,
                final Set<Integer> toStringLoadIndices) {
            int initStore = UNSET_INDEX;
            int appendStore = UNSET_INDEX;
            int trimAloadZero = UNSET_INDEX;
            int trimLoad = UNSET_INDEX;
            int trimInvoke = UNSET_INDEX;
            int trimStore = UNSET_INDEX;
            final List<Integer> otherLoads = new ArrayList<>();

            for (int i = 0; i < ops.size(); i++) {
                final OpRecord cur = ops.get(i);
                if (cur.var != slot) {
                    continue;
                }
                if (cur.opcode == ASTORE) {
                    if (i > 0 && ops.get(i - 1).opcode == ACONST_NULL && initStore < 0) {
                        continue;
                    }
                    if (i > 0
                            && ops.get(i - 1).opcode == LDC
                            && EMPTY_STRING.equals(ops.get(i - 1).recipe)
                            && initStore < 0) {
                        initStore = cur.index;
                        continue;
                    }
                    if (i > 0
                            && ops.get(i - 1).opcode == CHECKCAST
                            && STRING_INTERNAL.equals(ops.get(i - 1).owner)
                            && appendStore < 0) {
                        appendStore = cur.index;
                        continue;
                    }
                    if (i >= 3
                            && ops.get(i - 3).opcode == ALOAD
                            && ops.get(i - 3).var == 0
                            && ops.get(i - 2).opcode == ALOAD
                            && ops.get(i - 2).var == slot
                            && ops.get(i - 1).opcode == INVOKESPECIAL
                            && owner.equals(ops.get(i - 1).owner)
                            && trimMethodName.equals(ops.get(i - 1).name)
                            && STRING_TO_STRING_DESC.equals(ops.get(i - 1).desc)
                            && trimStore < 0) {
                        trimAloadZero = ops.get(i - 3).index;
                        trimLoad = ops.get(i - 2).index;
                        trimInvoke = ops.get(i - 1).index;
                        trimStore = cur.index;
                        continue;
                    }
                    return;
                }
                if (cur.opcode == ALOAD) {
                    otherLoads.add(cur.index);
                    continue;
                }
                return;
            }
            if (initStore < 0 || appendStore < 0 || trimStore < 0) {
                return;
            }
            otherLoads.remove(Integer.valueOf(trimLoad));
            if (otherLoads.size() != 2) {
                return;
            }
            final int curveArgLoad = otherLoads.get(0);
            final int finalConcatLoad = otherLoads.get(1);
            if (!(curveArgLoad > initStore && curveArgLoad < appendStore && finalConcatLoad > trimStore)) {
                return;
            }
            if (!isCurveHelperCallNearby(owner, curveArgLoad)) {
                return;
            }
            builderSlots.add(slot);
            slotInitIndices.put(slot, initStore);
            initStoreIndices.add(initStore);
            replaceLoadWithEmptyIndices.add(curveArgLoad);
            appendStoreIndices.add(appendStore);
            trimAloadZeroIndices.add(trimAloadZero);
            trimInvokeIndices.add(trimInvoke);
            toStringLoadIndices.add(finalConcatLoad);
        }

        private boolean isCurveHelperCallNearby(final String owner, final int loadIdx) {
            final int limit = Math.min(ops.size(), loadIdx + CURVE_HELPER_PROBE_WINDOW);
            for (int i = loadIdx + 1; i < limit; i++) {
                final OpRecord op = ops.get(i);
                if (op.opcode == INVOKESPECIAL
                        && owner.equals(op.owner)
                        && op.desc != null
                        && op.desc.contains(DECIMAL_FORMAT_MARKER)
                        && op.desc.contains(ATTR_MARKER)
                        && op.desc.contains(EFFECT_MARKER)
                        && op.desc.endsWith(RETURN_OBJ_ARRAY_SUFFIX)) {
                    return true;
                }
            }
            return false;
        }
    }

    private static final class MainMethodScanner extends GeneralMethodScanner {
        private final RawMethodTrace trace;

        MainMethodScanner(final ClassScan scan, final RawMethodTrace trace) {
            super(scan);
            this.trace = trace;
        }

        @Override
        public void visitInsn(final int opcode) {
            trace.add(opcode, UNSET_INDEX, null, null, null, null);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            trace.add(opcode, operand, null, null, null, null);
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            trace.add(opcode, varIndex, null, null, null, null);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            trace.add(opcode, UNSET_INDEX, type, null, null, null);
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String desc) {
            trace.add(opcode, UNSET_INDEX, owner, name, desc, null);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            super.visitMethodInsn(opcode, owner, name, desc, itf);
            trace.add(opcode, UNSET_INDEX, owner, name, desc, null);
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name, final String desc, final Handle bsm, final Object... bsmArgs) {
            trace.add(INVOKEDYNAMIC, UNSET_INDEX, null, name, desc, null);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            trace.add(opcode, UNSET_INDEX, null, null, null, null);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            trace.add(LDC, UNSET_INDEX, null, null, null, value instanceof String ? (String) value : null);
        }

        @Override
        public void visitIincInsn(final int varIndex, final int increment) {
            trace.add(IINC, varIndex, null, null, null, null);
        }

        @Override
        public void visitTableSwitchInsn(final int min, final int max, final Label dflt, final Label... labels) {
            trace.add(TABLESWITCH, UNSET_INDEX, null, null, null, null);
        }

        @Override
        public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
            trace.add(LOOKUPSWITCH, UNSET_INDEX, null, null, null, null);
        }

        @Override
        public void visitMultiANewArrayInsn(final String desc, final int numDimensions) {
            trace.add(MULTIANEWARRAY, UNSET_INDEX, desc, null, null, null);
        }
    }

    private static final class OpRecord {
        final int index;
        final int opcode;
        final int var;
        final String owner;
        final String name;
        final String desc;
        final String recipe;
        final int extraArgs;

        OpRecord(
                final int index,
                final int opcode,
                final int var,
                final String owner,
                final String name,
                final String desc,
                final String recipe,
                final int extraArgs) {
            this.index = index;
            this.opcode = opcode;
            this.var = var;
            this.owner = owner;
            this.name = name;
            this.desc = desc;
            this.recipe = recipe;
            this.extraArgs = extraArgs;
        }
    }

    private static final class PatchClassVisitor extends ClassVisitor {
        private final ClassScan scan;

        PatchClassVisitor(final ClassVisitor cv, final ClassScan scan) {
            super(ASM9, cv);
            this.scan = scan;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            final MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
            final String key = name + desc;
            if (key.equals(scan.mainMethodKey) && scan.mainPlan != null) {
                return new MainMethodPatchVisitor(mv, scan.mainPlan);
            }
            final SegmentLoopPlan loopPlan = scan.segmentLoopPlans.get(key);
            if (loopPlan != null) {
                return new SegmentLoopPatchVisitor(mv, loopPlan);
            }
            return new DecimalFormatPatchVisitor(mv);
        }
    }

    private static class DecimalFormatPatchVisitor extends MethodVisitor {
        DecimalFormatPatchVisitor(final MethodVisitor mv) {
            super(ASM9, mv);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            if (opcode == INVOKEVIRTUAL && DECIMAL_FORMAT_OWNER.equals(owner) && FORMAT_METHOD.equals(name)) {
                if (FORMAT_DOUBLE_DESC.equals(desc)) {
                    super.visitMethodInsn(
                            INVOKESTATIC, HELPER_INTERNAL, FAST_FORMAT_DOUBLE_METHOD, FAST_FORMAT_DOUBLE_DESC, false);
                    return;
                }
                if (FORMAT_OBJECT_DESC.equals(desc)) {
                    super.visitMethodInsn(
                            INVOKESTATIC, HELPER_INTERNAL, FAST_FORMAT_OBJECT_METHOD, FAST_FORMAT_OBJECT_DESC, false);
                    return;
                }
            }
            super.visitMethodInsn(opcode, owner, name, desc, itf);
        }
    }

    private static final class SegmentLoopPatchVisitor extends DecimalFormatPatchVisitor {
        private final SegmentLoopPlan plan;
        private final Set<Integer> slotSet;
        private int opIndex;

        SegmentLoopPatchVisitor(final MethodVisitor mv, final SegmentLoopPlan plan) {
            super(mv);
            this.plan = plan;
            this.slotSet = Set.of(plan.accSlot);
        }

        @Override
        public void visitFrame(
                final int type, final int numLocal, final Object[] local, final int numStack, final Object[] stack) {
            super.visitFrame(
                    type,
                    numLocal,
                    rewriteFrameLocals(numLocal, local, slotSet, Map.of(plan.accSlot, plan.initStoreIdx), opIndex),
                    numStack,
                    stack);
        }

        @Override
        public void visitInsn(final int opcode) {
            opIndex++;
            super.visitInsn(opcode);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            opIndex++;
            super.visitIntInsn(opcode, operand);
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            final int idx = opIndex++;
            if (idx == plan.initStoreIdx && opcode == ASTORE && varIndex == plan.accSlot) {
                super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, NEW_BUILDER_METHOD, NEW_BUILDER_DESC, false);
                super.visitVarInsn(opcode, varIndex);
                return;
            }
            if (plan.toStringLoadIndices.contains(idx) && opcode == ALOAD && varIndex == plan.accSlot) {
                super.visitVarInsn(opcode, varIndex);
                super.visitMethodInsn(INVOKEVIRTUAL, STRING_BUILDER_INTERNAL, TO_STRING_METHOD, TO_STRING_DESC, false);
                return;
            }
            super.visitVarInsn(opcode, varIndex);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            opIndex++;
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String desc) {
            opIndex++;
            super.visitFieldInsn(opcode, owner, name, desc);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            opIndex++;
            super.visitMethodInsn(opcode, owner, name, desc, itf);
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name, final String desc, final Handle bsm, final Object... bsmArgs) {
            final int idx = opIndex++;
            if (plan.concatIndyIndices.contains(idx)) {
                final String recipe = (String) bsmArgs[0];
                final int extraArgs = Type.getArgumentTypes(desc).length - 1;
                super.visitLdcInsn(recipe);
                super.visitMethodInsn(
                        INVOKESTATIC,
                        HELPER_INTERNAL,
                        APPEND_CONCAT_PREFIX + extraArgs,
                        appendConcatDescriptor(extraArgs),
                        false);
                return;
            }
            super.visitInvokeDynamicInsn(name, desc, bsm, bsmArgs);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            opIndex++;
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            opIndex++;
            super.visitLdcInsn(value);
        }

        @Override
        public void visitIincInsn(final int varIndex, final int increment) {
            opIndex++;
            super.visitIincInsn(varIndex, increment);
        }

        @Override
        public void visitTableSwitchInsn(final int min, final int max, final Label dflt, final Label... labels) {
            opIndex++;
            super.visitTableSwitchInsn(min, max, dflt, labels);
        }

        @Override
        public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
            opIndex++;
            super.visitLookupSwitchInsn(dflt, keys, labels);
        }

        @Override
        public void visitMultiANewArrayInsn(final String desc, final int numDimensions) {
            opIndex++;
            super.visitMultiANewArrayInsn(desc, numDimensions);
        }
    }

    private static final class MainMethodPatchVisitor extends DecimalFormatPatchVisitor {
        private final MainMethodPlan plan;
        private int opIndex;

        MainMethodPatchVisitor(final MethodVisitor mv, final MainMethodPlan plan) {
            super(mv);
            this.plan = plan;
        }

        private boolean isInsideReplacedJsonicWindow(final int idx) {
            return plan.jsonDecodeIdx >= 0 && idx >= plan.jsonDecodeIdx && idx <= plan.jsonEncodeIdx;
        }

        @Override
        public void visitFrame(
                final int type, final int numLocal, final Object[] local, final int numStack, final Object[] stack) {
            super.visitFrame(
                    type,
                    numLocal,
                    rewriteFrameLocals(numLocal, local, plan.builderSlots, plan.slotInitIndices, opIndex),
                    numStack,
                    stack);
        }

        @Override
        public void visitInsn(final int opcode) {
            final int idx = opIndex++;
            if (isInsideReplacedJsonicWindow(idx)) {
                return;
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            final int idx = opIndex++;
            if (isInsideReplacedJsonicWindow(idx)) {
                return;
            }
            super.visitIntInsn(opcode, operand);
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            final int idx = opIndex++;
            if (isInsideReplacedJsonicWindow(idx)) {
                return;
            }
            if (plan.trimAloadZeroIndices.contains(idx)) {
                return;
            }
            if (plan.initStoreIndices.contains(idx)) {
                super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, NEW_BUILDER_METHOD, NEW_BUILDER_DESC, false);
                super.visitVarInsn(opcode, varIndex);
                return;
            }
            if (plan.replaceLoadWithEmptyIndices.contains(idx)) {
                super.visitLdcInsn(EMPTY_STRING);
                return;
            }
            if (plan.appendStoreIndices.contains(idx)) {
                super.visitVarInsn(ALOAD, varIndex);
                super.visitInsn(SWAP);
                super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, APPEND_BUILDER_METHOD, APPEND_BUILDER_DESC, false);
                super.visitVarInsn(opcode, varIndex);
                return;
            }
            if (plan.toStringLoadIndices.contains(idx)) {
                super.visitVarInsn(opcode, varIndex);
                super.visitMethodInsn(INVOKEVIRTUAL, STRING_BUILDER_INTERNAL, TO_STRING_METHOD, TO_STRING_DESC, false);
                return;
            }
            super.visitVarInsn(opcode, varIndex);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            final int idx = opIndex++;
            if (isInsideReplacedJsonicWindow(idx)) {
                return;
            }
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String desc) {
            final int idx = opIndex++;
            if (isInsideReplacedJsonicWindow(idx)) {
                return;
            }
            super.visitFieldInsn(opcode, owner, name, desc);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            final int idx = opIndex++;
            if (plan.jsonDecodeIdx >= 0 && idx == plan.jsonDecodeIdx) {
                super.visitLdcInsn(Type.getObjectType(JSONIC_OWNER));
                super.visitMethodInsn(
                        INVOKESTATIC, HELPER_INTERNAL, FAST_PRETTY_PRINT_METHOD, FAST_PRETTY_PRINT_DESC, false);
                return;
            }
            if (isInsideReplacedJsonicWindow(idx)) {
                return;
            }
            if (plan.trimInvokeIndices.contains(idx)) {
                super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, TRIM_COMMA_METHOD, TRIM_COMMA_DESC, false);
                return;
            }
            super.visitMethodInsn(opcode, owner, name, desc, itf);
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name, final String desc, final Handle bsm, final Object... bsmArgs) {
            final int idx = opIndex++;
            if (isInsideReplacedJsonicWindow(idx)) {
                return;
            }
            super.visitInvokeDynamicInsn(name, desc, bsm, bsmArgs);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            final int idx = opIndex++;
            if (isInsideReplacedJsonicWindow(idx)) {
                return;
            }
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            final int idx = opIndex++;
            if (isInsideReplacedJsonicWindow(idx)) {
                return;
            }
            super.visitLdcInsn(value);
        }

        @Override
        public void visitIincInsn(final int varIndex, final int increment) {
            final int idx = opIndex++;
            if (isInsideReplacedJsonicWindow(idx)) {
                return;
            }
            super.visitIincInsn(varIndex, increment);
        }

        @Override
        public void visitTableSwitchInsn(final int min, final int max, final Label dflt, final Label... labels) {
            final int idx = opIndex++;
            if (isInsideReplacedJsonicWindow(idx)) {
                return;
            }
            super.visitTableSwitchInsn(min, max, dflt, labels);
        }

        @Override
        public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
            final int idx = opIndex++;
            if (isInsideReplacedJsonicWindow(idx)) {
                return;
            }
            super.visitLookupSwitchInsn(dflt, keys, labels);
        }

        @Override
        public void visitMultiANewArrayInsn(final String desc, final int numDimensions) {
            final int idx = opIndex++;
            if (isInsideReplacedJsonicWindow(idx)) {
                return;
            }
            super.visitMultiANewArrayInsn(desc, numDimensions);
        }
    }
}
