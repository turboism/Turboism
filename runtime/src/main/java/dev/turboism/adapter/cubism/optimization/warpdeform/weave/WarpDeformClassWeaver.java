package dev.turboism.adapter.cubism.optimization.warpdeform.weave;

import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.CONTRACT_ID;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.LIST_OWNER;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.scratchAllocator;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.OptimizationDeformHostNames;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformHostDescriptors;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformSlotNames;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.ActionLegacyAnchors;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.ActionOffsetAnchors;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.SelectionDrawScan;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.SoftSelectionAnchor;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditMethodCatalog.MethodSpec;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.util.List;
import java.util.Objects;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Non-ASM bytecode-weaving entry point for {@code WarpDeformEditTransformer}.
 *
 * <p>Keeps all ASM {@code MethodVisitor} adapters and weaving helpers package-private inside
 * {@code warpdeform.weave} so production APIs never expose {@code org.objectweb.asm} types.</p>
 */
public final class WarpDeformClassWeaver {

    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    private static final String MH_FORM_IS_INSIDE_DESC = "(Ljava/lang/Object;Ljava/lang/Object;)I";
    private static final String MH_CANVAS_TO_LOCAL_DESC = "(Ljava/lang/Object;[F[FI)Z";
    private static final String MH_CORNER_TRIANGLE_DESC = "(Ljava/lang/Object;[FIIFFLjava/lang/Object;)Z";
    private static final String MH_LINES_DESC = "(Ljava/lang/Object;[FIILjava/lang/Object;Z)Z";
    private static final String MH_EXT_BEZIER_DRAG_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;II[F)Ljava/util/List;";
    private static final String MH_EXT_COONS_EVAL_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;FF)Ljava/lang/Object;";
    private static final String MH_EXT_COONS_INVERT_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;FF)"
                    + "Ljava/lang/Object;";
    private static final String MH_EXT_BICUBIC_EVAL_DESC = "([FIIFF)Ljava/lang/Object;";
    private static final String EXT_RESULT_J_OWNER = OptimizationDeformHostNames.extResultJOwnerDefault();

    private WarpDeformClassWeaver() {}

    /**
     * Resolved per-target weaving metadata passed from {@code WarpDeformEditTransformer}.
     *
     * @param updaterOwner resolved model-updater class internal name
     * @param coreUpdateDescriptor reviewed {@code updateCore} method descriptor
     * @param artMeshAppearanceDescriptor reviewed {@code updateArtMeshAppearance} method descriptor
     * @param overlayOwner resolved overlay loop owner internal name
     * @param overlayMethodDescriptor reviewed overlay loop method descriptor
     * @param resolvedOverlayMethodName resolved overlay loop method name
     * @param selectionViewOwner resolved selection-draw view owner internal name
     * @param resolvedSelectionDrawMethodName resolved selection-draw method name
     * @param selectionDrawScan scanned selection-draw local slots
     * @param softSelectionAnchor scanned soft-selection local slots
     * @param actionLegacyAnchors scanned legacy action transform anchors
     * @param actionOffsetAnchors scanned action offset anchors
     * @param rotTransformNextFreeLocal first free local index for rotation transform scratch
     * @param rotHelperNextFreeLocal first free local index for rotation helper scratch
     */
    public record WeaveContext(
            String updaterOwner,
            String coreUpdateDescriptor,
            String artMeshAppearanceDescriptor,
            String overlayOwner,
            String overlayMethodDescriptor,
            String resolvedOverlayMethodName,
            String selectionViewOwner,
            String resolvedSelectionDrawMethodName,
            SelectionDrawScan selectionDrawScan,
            SoftSelectionAnchor softSelectionAnchor,
            ActionLegacyAnchors actionLegacyAnchors,
            ActionOffsetAnchors actionOffsetAnchors,
            int rotTransformNextFreeLocal,
            int rotHelperNextFreeLocal) {}

    /**
     * Result of weaving one reviewed host class.
     *
     * @param transformedBytes woven class bytecode, or {@code null} when matched count did not equal expected size
     * @param matchedCount number of reviewed methods matched in the class
     */
    public record WeaveResult(byte[] transformedBytes, int matchedCount) {}

    /**
     * Rewrites all reviewed methods in {@code owner} using the package-private ASM adapters.
     *
     * @param loader host class loader used by frame computation
     * @param owner internal name of the class being transformed
     * @param bytes original class bytecode
     * @param expectedMethods reviewed method specifications expected in {@code owner}
     * @param context resolved per-target weaving metadata
     * @return woven bytecode and matched method count
     */
    public static WeaveResult weaveClass(
            final ClassLoader loader,
            final String owner,
            final byte[] bytes,
            final List<MethodSpec> expectedMethods,
            final WeaveContext context) {
        final ClassReader reader = AdapterBytecode.newClassReader(bytes);
        final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
        final int[] matched = {0};
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, writer) {
                    private int classVersion;

                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String clsName,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        this.classVersion = version;
                        super.visit(version, access, clsName, signature, superName, interfaces);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String methodName,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor out = super.visitMethod(access, methodName, desc, signature, exceptions);
                        for (final MethodSpec spec : expectedMethods) {
                            if (spec.name().equals(methodName)
                                    && spec.descriptor().equals(desc)) {
                                matched[0]++;
                                return adaptMethod(owner, methodName, desc, out, classVersion, bytes, context);
                            }
                        }
                        return out;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        if (matched[0] != expectedMethods.size()) {
            return new WeaveResult(null, matched[0]);
        }
        return new WeaveResult(writer.toByteArray(), matched[0]);
    }

    private static MethodVisitor adaptMethod(
            final String owner,
            final String methodName,
            final String desc,
            final MethodVisitor out,
            final int classVersion,
            final byte[] ownerBytes,
            final WeaveContext context) {
        if (WarpDeformHostDescriptors.WARP_FORM_OWNER.equals(owner)) {
            if (WarpDeformHostDescriptors.FORM_IS_INSIDE_METHOD.equals(methodName)) {
                return new WarpDeformCoreMethodAdapters.EntrySlotIntBoolAdapter(
                        out,
                        classVersion,
                        WarpDeformSlotNames.FORM_IS_INSIDE_PROPERTY,
                        MH_FORM_IS_INSIDE_DESC,
                        new int[] {0, 1});
            }
        }
        if (WarpDeformHostDescriptors.WARP_DEFORMER_OWNER.equals(owner)) {
            if (WarpDeformHostDescriptors.TRANSFORM_CANVAS_TO_LOCAL_METHOD.equals(methodName)) {
                return new WarpDeformCoreMethodAdapters.EntryVoidBoolGateAdapter(
                        out,
                        classVersion,
                        WarpDeformSlotNames.TRANSFORM_CANVAS_TO_LOCAL_PROPERTY,
                        MH_CANVAS_TO_LOCAL_DESC,
                        new int[] {0, 1, 2, 3},
                        new int[] {Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.ILOAD});
            }
            final boolean guardFastTransform = WarpDeformHostDescriptors.SET_INTERPOLATED_FORM_METHOD.equals(methodName)
                    || WarpDeformHostDescriptors.SET_DEFORMED_FORM_METHOD.equals(methodName);
            return new EditSubtreeEpochAndKeyformWeavers.LocalDeformerEpochEntryAdapter(
                    out, classVersion, guardFastTransform);
        }
        if (WarpDeformHostDescriptors.ROT_DEFORMER_OWNER.equals(owner)) {
            final boolean guardFastTransform = WarpDeformHostDescriptors.SET_INTERPOLATED_FORM_METHOD.equals(methodName)
                    || WarpDeformHostDescriptors.SET_DEFORMED_FORM_METHOD.equals(methodName);
            return new EditSubtreeEpochAndKeyformWeavers.LocalDeformerEpochEntryAdapter(
                    out, classVersion, guardFastTransform);
        }
        if (WarpDeformHostDescriptors.AC_DEFORMER_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.LocalDeformerEpochEntryAdapter(out, classVersion, true);
        }
        if (WarpDeformHostDescriptors.AC_PARAMETER_CONTROLLABLE_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.LocalDeformerEpochEntryAdapter(out, classVersion, false, true);
        }
        if (WarpDeformHostDescriptors.SIMPLE_GRID_OWNER.equals(owner)) {
            return new WarpDeformCoreMethodAdapters.Get01ExQuadAdapter(out, classVersion);
        }
        if (WarpDeformHostDescriptors.GRID_TRANSFORM_OWNER.equals(owner)) {
            if (WarpDeformHostDescriptors.INVERSE_TRANSFORM_3_3_QUAD_METHOD.equals(methodName)) {
                return new WarpDeformCoreMethodAdapters.InverseQuadAdapter(out, classVersion);
            }
            if (WarpDeformHostDescriptors.GRID_TRANSFORM_IS_INSIDE_METHOD.equals(methodName)) {
                return new WarpDeformCoreMethodAdapters.GridIsInsideAdapter(out, classVersion);
            }
        }
        if (WarpDeformHostDescriptors.BEZIER_GRID_OWNER.equals(owner)) {
            return new WarpDeformCoreMethodAdapters.CreatePointsOnBezierAdapter(out, classVersion);
        }
        if (WarpDeformHostDescriptors.EXTENSION_BEZIER_EVAL_OWNER.equals(owner)) {
            return new WarpDeformCoreMethodAdapters.EntryNonNullResultAdapter(
                    out,
                    classVersion,
                    WarpDeformSlotNames.EXTENSION_BEZIER_DRAG_PROPERTY,
                    MH_EXT_BEZIER_DRAG_DESC,
                    new int[] {0, 1, 2, 3, 4, 5, 6},
                    new int[] {
                        Opcodes.ALOAD,
                        Opcodes.ALOAD,
                        Opcodes.ALOAD,
                        Opcodes.ALOAD,
                        Opcodes.ILOAD,
                        Opcodes.ILOAD,
                        Opcodes.ALOAD
                    },
                    LIST_OWNER);
        }
        if (WarpDeformHostDescriptors.EXTENSION_BEZIER_MATH_OWNER.equals(owner)) {
            if (WarpDeformHostDescriptors.EXTENSION_COONS_EVAL_DESCRIPTOR.equals(desc)) {
                return new WarpDeformCoreMethodAdapters.EntryNonNullResultAdapter(
                        out,
                        classVersion,
                        WarpDeformSlotNames.EXTENSION_COONS_EVAL_PROPERTY,
                        MH_EXT_COONS_EVAL_DESC,
                        new int[] {0, 1, 2, 3, 4, 5},
                        new int[] {
                            Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.FLOAD, Opcodes.FLOAD
                        },
                        WarpDeformHostDescriptors.GVECTOR2_OWNER);
            }
            if (WarpDeformHostDescriptors.EXTENSION_COONS_INVERT_DESCRIPTOR.equals(desc)) {
                return new WarpDeformCoreMethodAdapters.EntryNonNullResultAdapter(
                        out,
                        classVersion,
                        WarpDeformSlotNames.EXTENSION_COONS_INVERT_PROPERTY,
                        MH_EXT_COONS_INVERT_DESC,
                        new int[] {0, 1, 2, 3, 4, 5, 6},
                        new int[] {
                            Opcodes.ALOAD,
                            Opcodes.ALOAD,
                            Opcodes.ALOAD,
                            Opcodes.ALOAD,
                            Opcodes.ALOAD,
                            Opcodes.FLOAD,
                            Opcodes.FLOAD
                        },
                        EXT_RESULT_J_OWNER);
            }
            if (WarpDeformHostDescriptors.EXTENSION_BICUBIC_EVAL_DESCRIPTOR.equals(desc)) {
                return new WarpDeformCoreMethodAdapters.EntryNonNullResultAdapter(
                        out,
                        classVersion,
                        WarpDeformSlotNames.EXTENSION_BICUBIC_EVAL_PROPERTY,
                        MH_EXT_BICUBIC_EVAL_DESC,
                        new int[] {0, 1, 2, 3, 4},
                        new int[] {Opcodes.ALOAD, Opcodes.ILOAD, Opcodes.ILOAD, Opcodes.FLOAD, Opcodes.FLOAD},
                        WarpDeformHostDescriptors.GVECTOR2_OWNER);
            }
        }
        if (WarpDeformHostDescriptors.WARP_DRAW_OWNER.equals(owner)) {
            return switch (methodName) {
                case WarpDeformHostDescriptors.DRAW_CORNER_TRIANGLE_METHOD ->
                    new WarpDeformCoreMethodAdapters.EntryVoidBoolGateAdapter(
                            out,
                            classVersion,
                            WarpDeformSlotNames.DRAW_CORNER_TRIANGLE_PROPERTY,
                            MH_CORNER_TRIANGLE_DESC,
                            new int[] {0, 1, 2, 3, 4, 5, 6},
                            new int[] {
                                Opcodes.ALOAD,
                                Opcodes.ALOAD,
                                Opcodes.ILOAD,
                                Opcodes.ILOAD,
                                Opcodes.FLOAD,
                                Opcodes.FLOAD,
                                Opcodes.ALOAD
                            });
                case WarpDeformHostDescriptors.DRAW_MAJOR_LINES_METHOD ->
                    new WarpDeformCoreMethodAdapters.EntryVoidBoolGateAdapter(
                            out,
                            classVersion,
                            WarpDeformSlotNames.DRAW_MAJOR_LINES_PROPERTY,
                            MH_LINES_DESC,
                            new int[] {0, 1, 2, 3, 4, 5},
                            new int[] {
                                Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.ILOAD, Opcodes.ILOAD, Opcodes.ALOAD, Opcodes.ILOAD
                            });
                case WarpDeformHostDescriptors.DRAW_DETAIL_LINES_METHOD ->
                    new WarpDeformCoreMethodAdapters.EntryVoidBoolGateAdapter(
                            out,
                            classVersion,
                            WarpDeformSlotNames.DRAW_DETAIL_LINES_PROPERTY,
                            MH_LINES_DESC,
                            new int[] {0, 1, 2, 3, 4, 5},
                            new int[] {
                                Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.ILOAD, Opcodes.ILOAD, Opcodes.ALOAD, Opcodes.ILOAD
                            });
                case WarpDeformHostDescriptors.DRAW_SELECTED_POINT_METHOD ->
                    new WarpDeformOverlayAndBrushAdapters.DrawSelectedPointAdapter(
                            out, classVersion, scratchAllocator(ownerBytes, methodName, desc, "drawSelectedPoint"));
                case WarpDeformHostDescriptors.DRAW_SOFT_SELECTION_METHOD ->
                    new WarpDeformOverlayAndBrushAdapters.DrawSoftSelectionAdapter(
                            out,
                            classVersion,
                            context.softSelectionAnchor().selectionSlot(),
                            context.softSelectionAnchor().colorSlot());
                default -> out;
            };
        }
        if (owner.startsWith(WarpDeformHostDescriptors.ACTION_PACKAGE_PREFIX)) {
            if (WarpDeformHostDescriptors.ACTION_DEFORM_LIST_TO_FLOATS_METHOD.equals(methodName)) {
                return new WarpDeformOverlayAndBrushAdapters.ActionListToFloatsAdapter(
                        out, classVersion, scratchAllocator(ownerBytes, methodName, desc, "actionListToFloats"));
            }
            if (WarpDeformHostDescriptors.ACTION_LEGACY_TRANSFORM_FLOATS_METHOD.equals(methodName)) {
                return new WarpDeformOverlayAndBrushAdapters.ActionLegacyTransformAdapter(
                        out,
                        classVersion,
                        Objects.requireNonNull(context.actionLegacyAnchors(), "actionLegacyAnchors"),
                        scratchAllocator(ownerBytes, methodName, desc, "actionLegacyTransform"));
            }
            if (WarpDeformHostDescriptors.ACTION_OFFSET_FLOATS_METHOD.equals(methodName)) {
                return new WarpDeformOverlayAndBrushAdapters.ActionOffsetFloatsAdapter(
                        out,
                        classVersion,
                        Objects.requireNonNull(context.actionOffsetAnchors(), "actionOffsetAnchors"),
                        scratchAllocator(ownerBytes, methodName, desc, "actionOffsetFloats"));
            }
        }
        if (context.updaterOwner().equals(owner) && WarpDeformHostDescriptors.UPDATE_MODEL_METHOD.equals(methodName)) {
            if (context.coreUpdateDescriptor().equals(desc)) {
                return EditSubtreeCoreWeavers.coreUpdateAdapter(out, classVersion);
            }
            if (context.artMeshAppearanceDescriptor().equals(desc)) {
                return EditSubtreeCoreWeavers.artMeshAppearanceAdapter(out, classVersion);
            }
        }
        if (WarpDeformHostDescriptors.WARP_SOURCE_OWNER.equals(owner)) {
            if (WarpDeformHostDescriptors.SET_KEYFORMS_METHOD.equals(methodName)) {
                return new EditSubtreeEpochAndKeyformWeavers.DeformerSourceMutationAdapter(out, classVersion);
            }
        }
        if (WarpDeformHostDescriptors.ROT_FORM_OWNER.equals(owner)
                && WarpDeformHostDescriptors.ROT_TRANSFORM_EXE_METHOD.equals(methodName)) {
            return EditSubtreeCoreWeavers.rotationScratchAdapter(
                    out,
                    classVersion,
                    CONTRACT.method("default").scratchSlots().slotGroup("rotTransform"),
                    context.rotTransformNextFreeLocal());
        }
        if (WarpDeformHostDescriptors.ROT_HELPER_OWNER.equals(owner)
                && WarpDeformHostDescriptors.ROT_HELPER_METHOD.equals(methodName)) {
            return EditSubtreeCoreWeavers.rotationScratchAdapter(
                    out,
                    classVersion,
                    CONTRACT.method("default").scratchSlots().slotGroup("rotHelper"),
                    context.rotHelperNextFreeLocal());
        }
        if (context.selectionViewOwner().equals(owner)
                && context.resolvedSelectionDrawMethodName().equals(methodName)
                && WarpDeformHostDescriptors.SELECTION_DRAW_DESCRIPTOR.equals(desc)) {
            final SelectionDrawScan scan = context.selectionDrawScan();
            return EditSubtreeSelectionWeavers.selectionDrawAdapter(
                    out,
                    classVersion,
                    scan.meshSlot(),
                    scan.packSlot(),
                    scan.selectedSlot(),
                    scan.gluedSlot(),
                    scan.nextFreeLocal());
        }
        if (WarpDeformHostDescriptors.ACFORM_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.AcFormMutationAdapter(
                    out, classVersion, WarpDeformHostDescriptors.REINIT_METHOD.equals(methodName));
        }
        if (WarpDeformHostDescriptors.AC_DEFORMER_SOURCE_OWNER.equals(owner)) {
            if (WarpDeformHostDescriptors.SET_TARGET_DEFORMER_GUID_METHOD.equals(methodName)) {
                return new EditSubtreeEpochAndKeyformWeavers.EpochIncrementEntryAdapter(
                        out, classVersion, WarpDeformSlotNames.TOPOLOGY_MUTATION_EPOCH_PROPERTY, false);
            }
            return new EditSubtreeEpochAndKeyformWeavers.DeformerSourceMutationAdapter(
                    out, classVersion, WarpDeformHostDescriptors.REINIT_METHOD.equals(methodName));
        }
        if (WarpDeformHostDescriptors.ART_MESH_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.LocalMeshEpochEntryAdapter(
                    out,
                    classVersion,
                    WarpDeformHostDescriptors.SET_DEFORMED_FORM_METHOD.equals(methodName),
                    false,
                    false);
        }
        if (WarpDeformHostDescriptors.ART_MESH_SOURCE_OWNER.equals(owner)) {
            final boolean isKeyformMutation = WarpDeformHostDescriptors.SET_KEYFORMS_METHOD.equals(methodName)
                    || WarpDeformHostDescriptors.REINIT_METHOD.equals(methodName);
            return new EditSubtreeEpochAndKeyformWeavers.LocalMeshEpochEntryAdapter(
                    out,
                    classVersion,
                    false,
                    isKeyformMutation,
                    WarpDeformHostDescriptors.SET_POSITIONS_METHOD.equals(methodName));
        }
        if (WarpDeformHostDescriptors.CART_MESH_FORM_OWNER.equals(owner)
                || WarpDeformHostDescriptors.AC_DRAWABLE_FORM_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.LocalMeshEpochEntryAdapter(
                    out, classVersion, true, false, true);
        }
        if (WarpDeformHostDescriptors.AC_CONTROLLABLE_SOURCE_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.LocalMeshEpochEntryAdapter(
                    out, classVersion, false, false, false, true);
        }
        if (WarpDeformHostDescriptors.GMESH_CONTAINER_OWNER.equals(owner)
                || WarpDeformHostDescriptors.GMESH2_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.LocalMeshEpochEntryAdapter(
                    out, classVersion, false, false, false);
        }
        if (WarpDeformHostDescriptors.GLUE_OWNER.equals(owner)) {
            final boolean guardFastTransform =
                    WarpDeformHostDescriptors.SET_INTERPOLATED_FORM_METHOD.equals(methodName);
            return new EditSubtreeEpochAndKeyformWeavers.LocalGlueEpochEntryAdapter(
                    out, classVersion, guardFastTransform, false);
        }
        if (WarpDeformHostDescriptors.GLUE_FORM_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.LocalGlueEpochEntryAdapter(out, classVersion, true, false);
        }
        if (WarpDeformHostDescriptors.GLUE_SOURCE_OWNER.equals(owner)) {
            final boolean isTopologyMethod =
                    WarpDeformHostDescriptors.SET_TARGET_ARTMESH_A_GUID_METHOD.equals(methodName)
                            || WarpDeformHostDescriptors.SET_TARGET_ARTMESH_B_GUID_METHOD.equals(methodName)
                            || WarpDeformHostDescriptors.REINIT_METHOD.equals(methodName);
            final boolean guardFastTransform = WarpDeformHostDescriptors.REINIT_INSTANCE_METHOD.equals(methodName);
            return new EditSubtreeEpochAndKeyformWeavers.LocalGlueEpochEntryAdapter(
                    out, classVersion, guardFastTransform, isTopologyMethod);
        }
        if (WarpDeformHostDescriptors.isTopologyHookOwner(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.EpochIncrementEntryAdapter(
                    out, classVersion, WarpDeformSlotNames.TOPOLOGY_MUTATION_EPOCH_PROPERTY, false);
        }
        if (WarpDeformHostDescriptors.KEYFORM_BINDING_SOURCE_OWNER.equals(owner)) {
            if (WarpDeformHostDescriptors.GET_KEY_INDICES_IN_RANGE_METHOD.equals(methodName)) {
                return new EditSubtreeEpochAndKeyformWeavers.KeyIndicesInRangeAdapter(out, classVersion);
            }
            return new EditSubtreeEpochAndKeyformWeavers.EpochIncrementEntryAdapter(
                    out, classVersion, WarpDeformSlotNames.GRID_MUTATION_EPOCH_PROPERTY, false);
        }
        if (WarpDeformHostDescriptors.KEYFORM_GRID_SOURCE_OWNER.equals(owner)) {
            if (WarpDeformHostDescriptors.FIND_KEYFORM_METHOD.equals(methodName)) {
                return new EditSubtreeEpochAndKeyformWeavers.FindKeyformAdapter(
                        out, classVersion, WarpDeformHostDescriptors.FIND_KEYFORM_SEARCH_DESCRIPTOR.equals(desc));
            }
            return new EditSubtreeEpochAndKeyformWeavers.EpochIncrementEntryAdapter(
                    out, classVersion, WarpDeformSlotNames.GRID_MUTATION_EPOCH_PROPERTY, false);
        }
        if (context.overlayOwner().equals(owner)
                && context.resolvedOverlayMethodName().equals(methodName)
                && context.overlayMethodDescriptor().equals(desc)) {
            return WarpDeformHostDescriptors.LEGACY_OVERLAY_VIEW_OWNER.equals(owner)
                    ? EditSubtreeCoreWeavers.legacyOverlayViewAdapter(out, classVersion)
                    : EditSubtreeCoreWeavers.overlayHelperAdapter(out, classVersion);
        }
        return out;
    }
}
