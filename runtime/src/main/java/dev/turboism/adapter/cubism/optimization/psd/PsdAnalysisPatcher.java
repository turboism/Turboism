package dev.turboism.adapter.cubism.optimization.psd;

import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.GETFIELD;
import static org.objectweb.asm.Opcodes.GETSTATIC;

import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.util.Set;

/**
 * Patches {@code Step001_PreAnalyze}, {@code com.live2d.graphics.image.a.a}, and
 * {@code Step003_EdgeBlur_A} to use direct buffer downscaling and unrolled 3x3 convolutions.
 */
final class PsdAnalysisPatcher {

    private static final String CONTRACT_ID = "psd-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String STEP001_PREANALYZE = "com/live2d/cubism/process/psd/algorithm/Step001_PreAnalyze";
    static final String EDGE_FILTER = OptimizationAtlasHostNames.EDGE_FILTER;
    static final String STEP003_BLUR = "com/live2d/cubism/process/psd/algorithm/Step003_EdgeBlur_A";

    private static final String IMAGE_OPS = "dev/turboism/adapter/cubism/optimization/psd/PsdImageOps";
    private static final String CREATE_REDUCED_METHOD = "createReduced";
    private static final String CREATE_REDUCED_DESC = "(II)Lcom/live2d/graphics/CWritableImage;";
    private static final String CONVOLVE_METHOD = OptimizationAtlasHostNames.CONVOLVE_METHOD;
    private static final String CONVOLVE_DESC =
            "(Lcom/live2d/graphics/CWritableImage;Lcom/live2d/graphics/CWritableImage;)Lcom/live2d/graphics/CWritableImage;";

    private static final Set<String> TARGETS = Set.of(STEP001_PREANALYZE, EDGE_FILTER, STEP003_BLUR);

    private PsdAnalysisPatcher() {}

    static boolean isSupportedTarget(final String internalName) {
        return internalName != null && TARGETS.contains(internalName);
    }

    static byte[] tryPatch(final String internalName, final ClassLoader loader, final byte[] classfileBuffer) {
        if (STEP001_PREANALYZE.equals(internalName)) {
            return patchStep001(loader, classfileBuffer);
        }
        if (EDGE_FILTER.equals(internalName)) {
            return patchStep002EdgeFilter(loader, classfileBuffer);
        }
        if (STEP003_BLUR.equals(internalName)) {
            return patchStep003Blur(loader, classfileBuffer);
        }
        return null;
    }

    private static byte[] patchStep001(final ClassLoader loader, final byte[] classfileBuffer) {
        return PsdAsmPatchSupport.patchClass(
                loader,
                classfileBuffer,
                null,
                null,
                (mv, markPatched) -> PsdAsmPatchSupport.replaceWritableImageVirtualCall(
                        mv,
                        markPatched,
                        CREATE_REDUCED_METHOD,
                        CREATE_REDUCED_DESC,
                        IMAGE_OPS,
                        "fastCreateReducedOrDefault",
                        "(Ljava/lang/Object;II)Ljava/lang/Object;"),
                IMAGE_OPS);
    }

    private static byte[] patchStep002EdgeFilter(final ClassLoader loader, final byte[] classfileBuffer) {
        return PsdAsmPatchSupport.patchClass(
                loader,
                classfileBuffer,
                CONVOLVE_METHOD,
                CONVOLVE_DESC,
                (mv, markPatched) -> PsdAsmPatchSupport.prependWritableImageFastPath(
                        mv,
                        markPatched,
                        visitor -> {
                            visitor.visitVarInsn(ALOAD, 0);
                            visitor.visitVarInsn(ALOAD, 1);
                            visitor.visitVarInsn(ALOAD, 2);
                            visitor.visitVarInsn(ALOAD, 0);
                            visitor.visitFieldInsn(
                                    GETFIELD, EDGE_FILTER, OptimizationAtlasHostNames.EDGE_FILTER_FIELD_B, "[I");
                            visitor.visitVarInsn(ALOAD, 0);
                            visitor.visitFieldInsn(
                                    GETFIELD, EDGE_FILTER, OptimizationAtlasHostNames.EDGE_FILTER_FIELD_C, "I");
                            visitor.visitVarInsn(ALOAD, 0);
                            visitor.visitFieldInsn(
                                    GETFIELD, EDGE_FILTER, OptimizationAtlasHostNames.EDGE_FILTER_FIELD_D, "I");
                        },
                        IMAGE_OPS,
                        "tryFastStep002EdgeFilter",
                        "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;[III)Ljava/lang/Object;"),
                IMAGE_OPS);
    }

    private static byte[] patchStep003Blur(final ClassLoader loader, final byte[] classfileBuffer) {
        return PsdAsmPatchSupport.patchClass(
                loader,
                classfileBuffer,
                CONVOLVE_METHOD,
                CONVOLVE_DESC,
                (mv, markPatched) -> PsdAsmPatchSupport.prependWritableImageFastPath(
                        mv,
                        markPatched,
                        visitor -> {
                            visitor.visitVarInsn(ALOAD, 1);
                            visitor.visitVarInsn(ALOAD, 2);
                            visitor.visitFieldInsn(
                                    GETSTATIC, STEP003_BLUR, OptimizationAtlasHostNames.STEP003_BLUR_FIELD_C, "[I");
                            visitor.visitFieldInsn(
                                    GETSTATIC, STEP003_BLUR, OptimizationAtlasHostNames.STEP003_BLUR_FIELD_D, "I");
                        },
                        IMAGE_OPS,
                        "tryFastStep003Blur",
                        "(Ljava/lang/Object;Ljava/lang/Object;[II)Ljava/lang/Object;"),
                IMAGE_OPS);
    }
}
