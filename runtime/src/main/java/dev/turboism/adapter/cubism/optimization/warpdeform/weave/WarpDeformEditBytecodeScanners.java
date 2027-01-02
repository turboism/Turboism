package dev.turboism.adapter.cubism.optimization.warpdeform.weave;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.DynamicLocalAllocator;
import dev.turboism.adapter.cubism.optimization.OptimizationDeformHostNames;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformHostDescriptors;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformSlotNames;
import dev.turboism.adapter.cubism.weaving.SlotBridgeEmitter;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Structural bytecode scanners, anchor records, and shared bytecode constants for {@code WarpDeformEditTransformer}.
 */
public final class WarpDeformEditBytecodeScanners {

    /** Field {@code CONTRACT_ID}. */
    public static final String CONTRACT_ID = "warp-deform-edit-acceleration";
    /** Field {@code CONTRACT}. */
    public static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    /** Field {@code THROWABLE_OWNER}. */
    public static final String THROWABLE_OWNER = "java/lang/Throwable";
    /** Field {@code METHOD_HANDLE_OWNER}. */
    public static final String METHOD_HANDLE_OWNER = "java/lang/invoke/MethodHandle";
    /** Field {@code INVOKE_EXACT_METHOD}. */
    public static final String INVOKE_EXACT_METHOD = "invokeExact";
    /** Field {@code ARRAYS_OWNER}. */
    public static final String ARRAYS_OWNER = "java/util/Arrays";
    /** Field {@code ARRAYS_COPY_OF_METHOD}. */
    public static final String ARRAYS_COPY_OF_METHOD = "copyOf";
    /** Field {@code ARRAYS_COPY_OF_DESCRIPTOR}. */
    public static final String ARRAYS_COPY_OF_DESCRIPTOR = "([FI)[F";
    /** Field {@code LIST_OWNER}. */
    public static final String LIST_OWNER = "java/util/List";
    /** Field {@code WEIGHT_MAP_FIELD}. */
    public static final String WEIGHT_MAP_FIELD = "eWarpDeformerWeightMap";
    /** Field {@code SET_ENABLED_METHOD}. */
    public static final String SET_ENABLED_METHOD = "setEnabled";
    /** Field {@code SET_ENABLED_DESCRIPTOR}. */
    public static final String SET_ENABLED_DESCRIPTOR = "(Z)V";
    /** Field {@code BUFFER_UPLOAD_METHOD}. */
    public static final String BUFFER_UPLOAD_METHOD = OptimizationDeformHostNames.BUFFER_UPLOAD_METHOD2;
    /** Field {@code BUFFER_UPLOAD_DESCRIPTOR}. */
    public static final String BUFFER_UPLOAD_DESCRIPTOR = "()V";

    private static final String ATOMIC_BOOLEAN_OWNER = "java/util/concurrent/atomic/AtomicBoolean";
    private static final String ATOMIC_GET_METHOD = "get";
    private static final String ATOMIC_GET_DESCRIPTOR = "()Z";
    private static final String GET_SELECTION_METHOD = "getSelection";
    private static final String ACTION_PACK_OWNER = OptimizationDeformHostNames.ACTION_PACK_OWNER;
    private static final String ACTION_PACK_DEFORMERS_METHOD =
            OptimizationDeformHostNames.ACTION_PACK_BASE_DEFORMERS_METHOD;
    private static final String ACTION_PACK_DEFORMERS_DESC = "()Ljava/util/List;";
    private static final String CANVAS_SETTING_OWNER = "com/live2d/cubism/setting/AppSetting$CanvasSetting";
    private static final String HIDE_SELECTED_METHOD = "getHideSelectedState";
    private static final String HIDE_SELECTED_DESC = "()Z";

    /** Internal type {@code SelectionDrawScan}. */
    public record SelectionDrawScan(
            String methodName,
            int newCount,
            int updateCalls,
            int setVolatileAfterUpdateCalls,
            int meshSlot,
            int packSlot,
            int selectedSlot,
            int gluedSlot,
            int nextFreeLocal) {}

    /** Internal type {@code SoftSelectionAnchor}. */
    public record SoftSelectionAnchor(String descriptor, int selectionSlot, int colorSlot) {}

    /** Internal type {@code ActionTransformAnchors}. */
    public record ActionTransformAnchors(
            String helperFieldOwner,
            String helperFieldName,
            String helperFieldDesc,
            String helperCallOwner,
            String helperCallName,
            String helperCallDesc,
            String sampleMethodName,
            String sampleMethodDesc,
            String offsetOwner,
            String offsetFieldName,
            String offsetFieldDesc,
            String offsetGetterOwner,
            String offsetGetterName,
            String offsetGetterDesc) {}

    /** Internal type {@code ActionLegacyAnchors}. */
    public record ActionLegacyAnchors(
            String owner,
            String helperFieldOwner,
            String helperFieldName,
            String helperFieldDesc,
            String helperCallOwner,
            String helperCallName,
            String helperCallDesc,
            String sampleMethodName,
            String sampleMethodDesc) {}

    /** Internal type {@code ActionOffsetAnchors}. */
    public record ActionOffsetAnchors(
            String owner,
            String offsetFieldName,
            String offsetFieldDesc,
            String offsetGetterOwner,
            String offsetGetterName,
            String offsetGetterDesc) {}

    private WarpDeformEditBytecodeScanners() {}

    /**
     * Executes {@code scratchAllocator}.
     * @param classBytes classBytes
     * @param methodName methodName
     * @param desc desc
     * @param contractMethodKey contractMethodKey
     * @return result
     */
    public static DynamicLocalAllocator scratchAllocator(
            final byte[] classBytes, final String methodName, final String desc, final String contractMethodKey) {
        final int hostMaxLocals = DynamicLocalAllocator.scanMaxLocals(classBytes, methodName, desc);
        return DynamicLocalAllocator.above(
                hostMaxLocals, CONTRACT.method(contractMethodKey).scratchSlots());
    }

    /**
     * Executes {@code localSafetyMargin}.
     * @return result
     */
    public static int localSafetyMargin() {
        return CONTRACT.method("default").scratchSlots().safetyMargin();
    }

    /**
     * Executes {@code inspectCopyOfAndMaxLocal}.
     * @param bytes bytes
     * @param methodName methodName
     * @param methodDesc methodDesc
     * @return result
     */
    public static int[] inspectCopyOfAndMaxLocal(final byte[] bytes, final String methodName, final String methodDesc) {
        final int safetyMargin = localSafetyMargin();
        final int[] res = {0, safetyMargin};
        AdapterBytecode.newClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String sig,
                                    final String[] ex) {
                                if (!methodName.equals(name) || !methodDesc.equals(desc)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    private int maxLocal = 2;

                                    @Override
                                    public void visitVarInsn(final int opcode, final int varIndex) {
                                        maxLocal = Math.max(maxLocal, varIndex + 2);
                                    }

                                    @Override
                                    public void visitIincInsn(final int varIndex, final int increment) {
                                        maxLocal = Math.max(maxLocal, varIndex + 2);
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int op,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        if (op == Opcodes.INVOKESTATIC
                                                && ARRAYS_OWNER.equals(owner)
                                                && ARRAYS_COPY_OF_METHOD.equals(mName)
                                                && ARRAYS_COPY_OF_DESCRIPTOR.equals(mDesc)) {
                                            res[0]++;
                                        }
                                    }

                                    @Override
                                    public void visitEnd() {
                                        res[1] = maxLocal + safetyMargin;
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return res;
    }

    /**
     * Executes {@code inspectFloat2AllocsAndMaxLocal}.
     * @param bytes bytes
     * @param methodName methodName
     * @param methodDesc methodDesc
     * @return result
     */
    public static int[] inspectFloat2AllocsAndMaxLocal(
            final byte[] bytes, final String methodName, final String methodDesc) {
        final int safetyMargin = localSafetyMargin();
        final int[] res = {0, safetyMargin};
        AdapterBytecode.newClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String sig,
                                    final String[] ex) {
                                if (!methodName.equals(name) || !methodDesc.equals(desc)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    private int maxLocal = 5;
                                    private boolean prevIconst2;

                                    @Override
                                    public void visitInsn(final int opcode) {
                                        prevIconst2 = opcode == Opcodes.ICONST_2;
                                    }

                                    @Override
                                    public void visitIntInsn(final int opcode, final int operand) {
                                        if (prevIconst2 && opcode == Opcodes.NEWARRAY && operand == Opcodes.T_FLOAT) {
                                            res[0]++;
                                        }
                                        prevIconst2 = false;
                                    }

                                    @Override
                                    public void visitVarInsn(final int opcode, final int varIndex) {
                                        prevIconst2 = false;
                                        maxLocal = Math.max(maxLocal, varIndex + 2);
                                    }

                                    @Override
                                    public void visitIincInsn(final int varIndex, final int increment) {
                                        prevIconst2 = false;
                                        maxLocal = Math.max(maxLocal, varIndex + 2);
                                    }

                                    @Override
                                    public void visitFieldInsn(
                                            final int op, final String o, final String n, final String d) {
                                        prevIconst2 = false;
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int op,
                                            final String o,
                                            final String n,
                                            final String d,
                                            final boolean itf) {
                                        prevIconst2 = false;
                                    }

                                    @Override
                                    public void visitJumpInsn(final int op, final Label label) {
                                        prevIconst2 = false;
                                    }

                                    @Override
                                    public void visitLabel(final Label label) {
                                        prevIconst2 = false;
                                    }

                                    @Override
                                    public void visitLdcInsn(final Object value) {
                                        prevIconst2 = false;
                                    }

                                    @Override
                                    public void visitTypeInsn(final int op, final String type) {
                                        prevIconst2 = false;
                                    }

                                    @Override
                                    public void visitEnd() {
                                        res[1] = maxLocal + safetyMargin;
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return res;
    }

    /**
     * Executes {@code inspectSelectionDrawMethod}.
     * @param bytes bytes
     * @return result
     */
    public static SelectionDrawScan inspectSelectionDrawMethod(final byte[] bytes) {
        final int safetyMargin = localSafetyMargin();
        final SelectionDrawScan[] res = {null};
        AdapterBytecode.newClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String sig,
                                    final String[] ex) {
                                if (!WarpDeformHostDescriptors.SELECTION_DRAW_DESCRIPTOR.equals(desc)
                                        || name.length() != 1) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    private boolean sawKey;
                                    private int newCount;
                                    private int updateCalls;
                                    private int setVolatileAfterUpdateCalls;
                                    private boolean inMeshCtor;
                                    private boolean awaitingSetVolatile;
                                    private int lastAloadInCtor = -1;
                                    private int meshSlot = -1;
                                    private int packSlot = -1;
                                    private int selectedSlot = -1;
                                    private int gluedSlot = -1;
                                    private final int[] recentOps = new int[3];
                                    private final int[] recentVars = {-1, -1, -1};
                                    private int maxLocal = 1;

                                    @Override
                                    public void visitLdcInsn(final Object value) {
                                        if (WarpDeformHostDescriptors.SELECTION_DRAW_KEY.equals(value)) {
                                            sawKey = true;
                                        }
                                    }

                                    @Override
                                    public void visitTypeInsn(final int opcode, final String type) {
                                        if (opcode == Opcodes.NEW
                                                && WarpDeformHostDescriptors.DRAW_ENTITY_ARTMESH_SELECTION_OWNER.equals(
                                                        type)) {
                                            newCount++;
                                            inMeshCtor = true;
                                            lastAloadInCtor = -1;
                                        }
                                    }

                                    @Override
                                    public void visitVarInsn(final int opcode, final int varIndex) {
                                        maxLocal = Math.max(maxLocal, varIndex + 2);
                                        if (opcode == Opcodes.ALOAD && inMeshCtor) {
                                            lastAloadInCtor = varIndex;
                                        }
                                        if (opcode == Opcodes.ALOAD || opcode == Opcodes.ILOAD) {
                                            recentOps[0] = recentOps[1];
                                            recentOps[1] = recentOps[2];
                                            recentOps[2] = opcode;
                                            recentVars[0] = recentVars[1];
                                            recentVars[1] = recentVars[2];
                                            recentVars[2] = varIndex;
                                        }
                                    }

                                    @Override
                                    public void visitIincInsn(final int varIndex, final int increment) {
                                        maxLocal = Math.max(maxLocal, varIndex + 2);
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int op,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        if (op == Opcodes.INVOKESPECIAL
                                                && inMeshCtor
                                                && WarpDeformHostDescriptors.DRAW_ENTITY_ARTMESH_SELECTION_OWNER.equals(
                                                        owner)
                                                && WarpDeformHostDescriptors.INIT_METHOD.equals(mName)
                                                && WarpDeformHostDescriptors.DRAW_ENTITY_ARTMESH_CTOR_DESCRIPTOR.equals(
                                                        mDesc)) {
                                            inMeshCtor = false;
                                            meshSlot = lastAloadInCtor;
                                        } else if (op == Opcodes.INVOKEVIRTUAL
                                                && WarpDeformHostDescriptors.DRAW_ENTITY_ARTMESH_SELECTION_OWNER.equals(
                                                        owner)
                                                && WarpDeformHostDescriptors.DRAW_ENTITY_ARTMESH_UPDATE_METHOD.equals(
                                                        mName)
                                                && WarpDeformHostDescriptors.DRAW_ENTITY_ARTMESH_UPDATE_DESCRIPTOR
                                                        .equals(mDesc)) {
                                            updateCalls++;
                                            if (recentOps[0] == Opcodes.ALOAD
                                                    && recentOps[1] == Opcodes.ILOAD
                                                    && recentOps[2] == Opcodes.ILOAD) {
                                                packSlot = recentVars[0];
                                                selectedSlot = recentVars[1];
                                                gluedSlot = recentVars[2];
                                            }
                                            awaitingSetVolatile = true;
                                        } else if (awaitingSetVolatile
                                                && op == Opcodes.INVOKEVIRTUAL
                                                && WarpDeformHostDescriptors.SCENE_GRAPH_SET_VOLATILE_METHOD.equals(
                                                        mName)
                                                && WarpDeformHostDescriptors.SCENE_GRAPH_SET_VOLATILE_DESCRIPTOR.equals(
                                                        mDesc)) {
                                            awaitingSetVolatile = false;
                                            setVolatileAfterUpdateCalls++;
                                        }
                                    }

                                    @Override
                                    public void visitEnd() {
                                        if (sawKey) {
                                            res[0] = new SelectionDrawScan(
                                                    name,
                                                    newCount,
                                                    updateCalls,
                                                    setVolatileAfterUpdateCalls,
                                                    meshSlot,
                                                    packSlot,
                                                    selectedSlot,
                                                    gluedSlot,
                                                    maxLocal + safetyMargin);
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return res[0];
    }

    /**
     * Executes {@code detectLegacyOverlayMethod}.
     * @param bytes bytes
     * @return result
     */
    public static String detectLegacyOverlayMethod(final byte[] bytes) {
        final String[] found = {null};
        AdapterBytecode.newClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String sig,
                                    final String[] ex) {
                                if (!WarpDeformHostDescriptors.LEGACY_OVERLAY_DESCRIPTOR.equals(desc)
                                        || !WarpDeformHostDescriptors.LEGACY_OVERLAY_METHODS.contains(name)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    private boolean readsDeformers;
                                    private boolean checksHideSelected;

                                    @Override
                                    public void visitMethodInsn(
                                            final int op,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        if (ACTION_PACK_OWNER.equals(owner)
                                                && ACTION_PACK_DEFORMERS_METHOD.equals(mName)
                                                && ACTION_PACK_DEFORMERS_DESC.equals(mDesc)) {
                                            readsDeformers = true;
                                        }
                                        if (CANVAS_SETTING_OWNER.equals(owner)
                                                && HIDE_SELECTED_METHOD.equals(mName)
                                                && HIDE_SELECTED_DESC.equals(mDesc)) {
                                            checksHideSelected = true;
                                        }
                                    }

                                    @Override
                                    public void visitEnd() {
                                        if (readsDeformers && checksHideSelected) {
                                            found[0] = name;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found[0];
    }

    /**
     * Executes {@code detectActionMethod}.
     * @param bytes bytes
     * @return result
     */
    public static WarpDeformEditMethodCatalog.MethodSpec detectActionMethod(final byte[] bytes) {
        final WarpDeformEditMethodCatalog.MethodSpec[] found = {null};
        AdapterBytecode.newClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String signature,
                                    final String[] exceptions) {
                                if (WarpDeformHostDescriptors.ACTION_DEFORM_LIST_TO_FLOATS_METHOD.equals(name)
                                        && WarpDeformHostDescriptors.ACTION_DEFORM_LIST_TO_FLOATS_DESCRIPTOR.equals(
                                                desc)) {
                                    found[0] = new WarpDeformEditMethodCatalog.MethodSpec(name, desc);
                                } else if (WarpDeformHostDescriptors.ACTION_LEGACY_TRANSFORM_FLOATS_METHOD.equals(name)
                                        && WarpDeformHostDescriptors.ACTION_LEGACY_TRANSFORM_FLOATS_DESCRIPTOR.equals(
                                                desc)) {
                                    found[0] = new WarpDeformEditMethodCatalog.MethodSpec(name, desc);
                                } else if (WarpDeformHostDescriptors.ACTION_OFFSET_FLOATS_METHOD.equals(name)
                                        && WarpDeformHostDescriptors.ACTION_OFFSET_FLOATS_DESCRIPTOR.equals(desc)) {
                                    found[0] = new WarpDeformEditMethodCatalog.MethodSpec(name, desc);
                                }
                                return null;
                            }
                        },
                        ClassReader.SKIP_CODE);
        return found[0];
    }

    /**
     * Executes {@code inspectActionAnchors}.
     * @param owner owner
     * @param method method
     * @param bytes bytes
     * @param prior prior
     * @return result
     */
    public static ActionTransformAnchors inspectActionAnchors(
            final String owner,
            final WarpDeformEditMethodCatalog.MethodSpec method,
            final byte[] bytes,
            final ActionTransformAnchors prior) {
        if (WarpDeformHostDescriptors.ACTION_LEGACY_TRANSFORM_FLOATS_METHOD.equals(method.name())) {
            final String[] captured = new String[8];
            AdapterBytecode.newClassReader(bytes)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public MethodVisitor visitMethod(
                                        final int access,
                                        final String name,
                                        final String desc,
                                        final String sig,
                                        final String[] ex) {
                                    if (!method.name().equals(name)
                                            || !method.descriptor().equals(desc)) {
                                        return null;
                                    }
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitFieldInsn(
                                                final int opcode,
                                                final String fOwner,
                                                final String fName,
                                                final String fDesc) {
                                            if (opcode == Opcodes.GETSTATIC && captured[0] == null) {
                                                captured[0] = fOwner;
                                                captured[1] = fName;
                                                captured[2] = fDesc;
                                            }
                                        }

                                        @Override
                                        public void visitMethodInsn(
                                                final int opcode,
                                                final String mOwner,
                                                final String mName,
                                                final String mDesc,
                                                final boolean itf) {
                                            if (opcode == Opcodes.INVOKEVIRTUAL && captured[3] == null) {
                                                captured[3] = mOwner;
                                                captured[4] = mName;
                                                captured[5] = mDesc;
                                            } else if (opcode == Opcodes.INVOKESPECIAL
                                                    && owner.equals(mOwner)
                                                    && captured[6] == null) {
                                                captured[6] = mName;
                                                captured[7] = mDesc;
                                            }
                                        }
                                    };
                                }
                            },
                            ClassReader.SKIP_FRAMES);
            for (final String s : captured) {
                if (s == null) {
                    throw new IllegalArgumentException("missing legacy action anchor in " + owner);
                }
            }
            return new ActionTransformAnchors(
                    captured[0],
                    captured[1],
                    captured[2],
                    captured[3],
                    captured[4],
                    captured[5],
                    captured[6],
                    captured[7],
                    prior.offsetOwner(),
                    prior.offsetFieldName(),
                    prior.offsetFieldDesc(),
                    prior.offsetGetterOwner(),
                    prior.offsetGetterName(),
                    prior.offsetGetterDesc());
        }
        if (WarpDeformHostDescriptors.ACTION_OFFSET_FLOATS_METHOD.equals(method.name())) {
            final String[] captured = new String[6];
            AdapterBytecode.newClassReader(bytes)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public MethodVisitor visitMethod(
                                        final int access,
                                        final String name,
                                        final String desc,
                                        final String sig,
                                        final String[] ex) {
                                    if (!method.name().equals(name)
                                            || !method.descriptor().equals(desc)) {
                                        return null;
                                    }
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitFieldInsn(
                                                final int opcode,
                                                final String fOwner,
                                                final String fName,
                                                final String fDesc) {
                                            if (opcode == Opcodes.GETFIELD && captured[0] == null) {
                                                captured[0] = fOwner;
                                                captured[1] = fName;
                                                captured[2] = fDesc;
                                            }
                                        }

                                        @Override
                                        public void visitMethodInsn(
                                                final int opcode,
                                                final String mOwner,
                                                final String mName,
                                                final String mDesc,
                                                final boolean itf) {
                                            if (opcode == Opcodes.INVOKEVIRTUAL && captured[3] == null) {
                                                captured[3] = mOwner;
                                                captured[4] = mName;
                                                captured[5] = mDesc;
                                            }
                                        }
                                    };
                                }
                            },
                            ClassReader.SKIP_FRAMES);
            for (final String s : captured) {
                if (s == null) {
                    throw new IllegalArgumentException("missing offset action anchor in " + owner);
                }
            }
            return new ActionTransformAnchors(
                    prior.helperFieldOwner(),
                    prior.helperFieldName(),
                    prior.helperFieldDesc(),
                    prior.helperCallOwner(),
                    prior.helperCallName(),
                    prior.helperCallDesc(),
                    prior.sampleMethodName(),
                    prior.sampleMethodDesc(),
                    captured[0],
                    captured[1],
                    captured[2],
                    captured[3],
                    captured[4],
                    captured[5]);
        }
        return prior;
    }

    /**
     * Executes {@code inspectSoftSelection}.
     * @param bytes bytes
     * @return result
     */
    public static SoftSelectionAnchor inspectSoftSelection(final byte[] bytes) {
        final String[] methodDesc = {null};
        final int[] slots = {-1, -1, 0};
        AdapterBytecode.newClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String sig,
                                    final String[] ex) {
                                if (!WarpDeformHostDescriptors.DRAW_SOFT_SELECTION_METHOD.equals(name)
                                        || !desc.startsWith(
                                                WarpDeformHostDescriptors.DRAW_SOFT_SELECTION_DESCRIPTOR_PREFIX)) {
                                    return null;
                                }
                                methodDesc[0] = desc;
                                return new MethodVisitor(Opcodes.ASM9) {
                                    private boolean sawGetSelection;
                                    private int lastAstore = -1;
                                    private boolean sawWeightField;
                                    private boolean sawIcon1;

                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        if (opcode == Opcodes.INVOKEVIRTUAL
                                                && WarpDeformHostDescriptors.WARP_SOURCE_OWNER.equals(owner)
                                                && GET_SELECTION_METHOD.equals(mName)) {
                                            sawGetSelection = true;
                                        } else if (opcode == Opcodes.INVOKEVIRTUAL
                                                && WarpDeformHostDescriptors.SIMPLE_MESH_ENTITY_OWNER.equals(owner)
                                                && SET_ENABLED_METHOD.equals(mName)
                                                && SET_ENABLED_DESCRIPTOR.equals(mDesc)
                                                && sawWeightField
                                                && sawIcon1) {
                                            slots[1] = lastAstore;
                                            slots[2]++;
                                        }
                                        sawWeightField = false;
                                        sawIcon1 = false;
                                    }

                                    @Override
                                    public void visitFieldInsn(
                                            final int opcode,
                                            final String fOwner,
                                            final String fName,
                                            final String fDesc) {
                                        sawGetSelection = false;
                                        sawIcon1 = false;
                                        sawWeightField = opcode == Opcodes.GETFIELD
                                                && WarpDeformHostDescriptors.WARP_DRAW_OWNER.equals(fOwner)
                                                && WEIGHT_MAP_FIELD.equals(fName);
                                    }

                                    @Override
                                    public void visitInsn(final int opcode) {
                                        sawGetSelection = false;
                                        sawIcon1 = sawWeightField && opcode == Opcodes.ICONST_1;
                                        if (!sawIcon1) {
                                            sawWeightField = false;
                                        }
                                    }

                                    @Override
                                    public void visitVarInsn(final int opcode, final int varIndex) {
                                        if (opcode == Opcodes.ASTORE) {
                                            if (sawGetSelection && slots[0] == -1) {
                                                slots[0] = varIndex;
                                            }
                                            lastAstore = varIndex;
                                        }
                                        sawGetSelection = false;
                                        sawWeightField = false;
                                        sawIcon1 = false;
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_FRAMES);
        if (methodDesc[0] == null || slots[0] < 0 || slots[1] < 0 || slots[2] != 1) {
            return null;
        }
        return new SoftSelectionAnchor(methodDesc[0], slots[0], slots[1]);
    }

    /**
     * Executes {@code countBufferUploadsInSelectedPoint}.
     * @param bytes bytes
     * @return result
     */
    public static int countBufferUploadsInSelectedPoint(final byte[] bytes) {
        final int[] count = {0};
        AdapterBytecode.newClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String sig,
                                    final String[] ex) {
                                if (!WarpDeformHostDescriptors.DRAW_SELECTED_POINT_METHOD.equals(name)
                                        || !WarpDeformHostDescriptors.DRAW_SELECTED_POINT_DESCRIPTOR.equals(desc)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        if (opcode == Opcodes.INVOKEVIRTUAL
                                                && WarpDeformHostDescriptors.FLOAT_BUFFER_OWNER.equals(owner)
                                                && BUFFER_UPLOAD_METHOD.equals(mName)
                                                && BUFFER_UPLOAD_DESCRIPTOR.equals(mDesc)) {
                                            count[0]++;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_FRAMES);
        return count[0];
    }

    /**
     * Executes {@code emitActiveSlotCheck}.
     * @param out out
     * @param classVersion classVersion
     * @param fallback fallback
     */
    public static void emitActiveSlotCheck(final MethodVisitor out, final int classVersion, final Label fallback) {
        SlotBridgeEmitter.emitGetSlot(out, classVersion, WarpDeformSlotNames.ACTIVE_PROPERTY);
        out.visitInsn(Opcodes.DUP);
        out.visitTypeInsn(Opcodes.INSTANCEOF, ATOMIC_BOOLEAN_OWNER);
        final Label castOk = new Label();
        out.visitJumpInsn(Opcodes.IFNE, castOk);
        out.visitInsn(Opcodes.POP);
        out.visitJumpInsn(Opcodes.GOTO, fallback);
        out.visitLabel(castOk);
        out.visitTypeInsn(Opcodes.CHECKCAST, ATOMIC_BOOLEAN_OWNER);
        out.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, ATOMIC_BOOLEAN_OWNER, ATOMIC_GET_METHOD, ATOMIC_GET_DESCRIPTOR, false);
        out.visitJumpInsn(Opcodes.IFEQ, fallback);
    }
}
