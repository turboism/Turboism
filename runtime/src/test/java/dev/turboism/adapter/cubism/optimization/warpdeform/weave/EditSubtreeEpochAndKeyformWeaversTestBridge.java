package dev.turboism.adapter.cubism.optimization.warpdeform.weave;

import org.objectweb.asm.MethodVisitor;

/**
 * Test-only factory bridge for package-private ASM adapters in {@link EditSubtreeEpochAndKeyformWeavers}.
 */
public final class EditSubtreeEpochAndKeyformWeaversTestBridge {

    private EditSubtreeEpochAndKeyformWeaversTestBridge() {}

    public static MethodVisitor acFormMutationAdapter(
            final MethodVisitor out, final int classVersion, final boolean isReinit) {
        return new EditSubtreeEpochAndKeyformWeavers.AcFormMutationAdapter(out, classVersion, isReinit);
    }

    public static MethodVisitor localDeformerEpochEntryAdapter(
            final MethodVisitor out, final int classVersion, final boolean guardFastTransform) {
        return new EditSubtreeEpochAndKeyformWeavers.LocalDeformerEpochEntryAdapter(
                out, classVersion, guardFastTransform);
    }

    public static MethodVisitor localDeformerEpochEntryAdapter(
            final MethodVisitor out,
            final int classVersion,
            final boolean guardFastTransform,
            final boolean guardGlueFastTransform) {
        return new EditSubtreeEpochAndKeyformWeavers.LocalDeformerEpochEntryAdapter(
                out, classVersion, guardFastTransform, guardGlueFastTransform);
    }

    public static MethodVisitor localGlueEpochEntryAdapter(
            final MethodVisitor out,
            final int classVersion,
            final boolean guardFastTransform,
            final boolean isTopologyMethod) {
        return new EditSubtreeEpochAndKeyformWeavers.LocalGlueEpochEntryAdapter(
                out, classVersion, guardFastTransform, isTopologyMethod);
    }

    public static MethodVisitor localMeshEpochEntryAdapter(
            final MethodVisitor out,
            final int classVersion,
            final boolean guardFastTransform,
            final boolean isKeyformMutation,
            final boolean isPositionMutation,
            final boolean isControllableSource) {
        return new EditSubtreeEpochAndKeyformWeavers.LocalMeshEpochEntryAdapter(
                out, classVersion, guardFastTransform, isKeyformMutation, isPositionMutation, isControllableSource);
    }

    public static MethodVisitor deformerSourceMutationAdapter(
            final MethodVisitor out, final int classVersion, final boolean isReinit) {
        return new EditSubtreeEpochAndKeyformWeavers.DeformerSourceMutationAdapter(out, classVersion, isReinit);
    }

    public static MethodVisitor epochIncrementEntryAdapter(
            final MethodVisitor out,
            final int classVersion,
            final String epochProperty,
            final boolean guardFastTransform) {
        return new EditSubtreeEpochAndKeyformWeavers.EpochIncrementEntryAdapter(
                out, classVersion, epochProperty, guardFastTransform);
    }
}
