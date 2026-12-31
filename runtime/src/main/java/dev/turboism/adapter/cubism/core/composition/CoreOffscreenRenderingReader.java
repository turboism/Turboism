package dev.turboism.adapter.cubism.core.composition;

import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactByteArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactFloatArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactIndexArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactIntArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactNestedFloatArrays;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactNestedIntArrays;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactNonNegativeIntArray;

import dev.turboism.adapter.cubism.core.GeneratedCoreStructuralCallSites;
import dev.turboism.sdk.cubism.model.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Reads and validates Cubism 5.3 Core {@code OffscreenRendering} arrays using prebound
 * {@link GeneratedCoreStructuralCallSites} handles.
 */
public final class CoreOffscreenRenderingReader {

    private CoreOffscreenRenderingReader() {}

    /**
     * Projects immutable offscreen rendering definitions from {@code rawModel}.
     *
     * @param callSites prebound structural call-site bundle
     * @param offscreenEnabled whether the admitted artifact profile includes offscreen rendering selectors
     * @param rawModel raw Cubism Core model instance
     * @return immutable list of projected offscreen rendering definitions
     * @throws IllegalArgumentException if any Core array or field has an invalid representation
     */
    public static List<CoreOffscreenRenderingDefinition> read(
            final GeneratedCoreStructuralCallSites callSites, final boolean offscreenEnabled, final Object rawModel) {
        Objects.requireNonNull(callSites, "callSites");
        Objects.requireNonNull(rawModel, "rawModel");
        if (!offscreenEnabled || !callSites.hasModelGetOffscreenRendering()) {
            return List.of();
        }
        final Object offscreenRenderings =
                callSites.modelGetOffscreenRendering().invoke(rawModel);
        if (offscreenRenderings == null) {
            throw new IllegalArgumentException("Core offscreen renderings are unavailable.");
        }
        final Object countValue = callSites.offscreenRenderingCount().invoke(offscreenRenderings);
        if (!(countValue instanceof Integer count) || count < 0) {
            throw new IllegalArgumentException("Core OffscreenRendering count has an invalid representation.");
        }
        final int[] colorLengths = new int[count];
        Arrays.fill(colorLengths, 4);
        final byte[] constantFlags = exactByteArray(
                callSites.offscreenRenderingConstantFlags().invoke(offscreenRenderings),
                count,
                "Core OffscreenRendering constant flags have an invalid representation.");
        final int[] blendModes = exactIntArray(
                callSites.offscreenRenderingBlendModes().invoke(offscreenRenderings),
                count,
                "Core OffscreenRendering blend modes have an invalid representation.");
        final float[] opacities = exactFloatArray(
                callSites.offscreenRenderingOpacities().invoke(offscreenRenderings),
                count,
                "Core OffscreenRendering opacities have an invalid representation.");
        final int[] ownerIndices = exactIndexArray(
                callSites.offscreenRenderingOwnerIndices().invoke(offscreenRenderings),
                count,
                "Core OffscreenRendering owner indices have an invalid representation.");
        final float[][] multiplyColors = exactNestedFloatArrays(
                callSites.offscreenRenderingMultiplyColors().invoke(offscreenRenderings),
                count,
                colorLengths,
                "Core OffscreenRendering multiply colors have an invalid representation.");
        final float[][] screenColors = exactNestedFloatArrays(
                callSites.offscreenRenderingScreenColors().invoke(offscreenRenderings),
                count,
                colorLengths,
                "Core OffscreenRendering screen colors have an invalid representation.");
        final int[] maskCounts = exactNonNegativeIntArray(
                callSites.offscreenRenderingMaskCounts().invoke(offscreenRenderings),
                count,
                "Core OffscreenRendering mask counts have an invalid representation.");
        final int[][] masks = exactNestedIntArrays(
                callSites.offscreenRenderingMasks().invoke(offscreenRenderings),
                count,
                maskCounts,
                "Core OffscreenRendering masks have an invalid representation.");

        final List<CoreOffscreenRenderingDefinition> values = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            validateConstantFlags(constantFlags[index]);
            final CoreBlendModeDecoder.DecodedBlendMode decoded =
                    CoreBlendModeDecoder.decodeOffscreen(blendModes[index]);
            values.add(new CoreOffscreenRenderingDefinition(
                    index,
                    constantFlags[index],
                    decoded.blendMode(),
                    decoded.colorComposition(),
                    decoded.alphaComposition(),
                    opacities[index],
                    ownerIndices[index],
                    new Color(
                            multiplyColors[index][0],
                            multiplyColors[index][1],
                            multiplyColors[index][2],
                            multiplyColors[index][3]),
                    new Color(
                            screenColors[index][0],
                            screenColors[index][1],
                            screenColors[index][2],
                            screenColors[index][3]),
                    Arrays.stream(masks[index]).boxed().toList()));
        }
        return List.copyOf(values);
    }

    /**
     * Validates owner-part and drawable-mask indices across all projected offscreen renderings.
     *
     * @param offscreenRenderings projected offscreen rendering definitions
     * @param partCount number of parts in the model
     * @param drawableCount number of drawables in the model
     * @throws IllegalArgumentException if any referenced part or drawable index is out of range
     */
    public static void validateReferences(
            final List<CoreOffscreenRenderingDefinition> offscreenRenderings,
            final int partCount,
            final int drawableCount) {
        for (CoreOffscreenRenderingDefinition offscreen : offscreenRenderings) {
            final int ownerIndex = offscreen.ownerIndex();
            if (ownerIndex < -1 || ownerIndex >= partCount) {
                throw new IllegalArgumentException("Core OffscreenRendering owner Part index is out of range.");
            }
            for (int maskIndex : offscreen.masks()) {
                if (maskIndex < 0 || maskIndex >= drawableCount) {
                    throw new IllegalArgumentException("Core OffscreenRendering mask index is out of range.");
                }
            }
        }
    }

    private static void validateConstantFlags(final byte constantFlags) {
        final int flags = Byte.toUnsignedInt(constantFlags);
        if ((flags & ~0x0F) != 0) {
            throw new IllegalArgumentException("Core OffscreenRendering constant flags contain unknown bits.");
        }
        if ((flags & 0x03) == 0x03) {
            throw new IllegalArgumentException("Core OffscreenRendering blend flags are contradictory.");
        }
    }
}
