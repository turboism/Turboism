package dev.turboism.adapter.cubism.core.composition;

import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactByteArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactFloatArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactIndexArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactIntArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactNestedFloatArrays;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactNestedIntArrays;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactNonNegativeIntArray;

import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.mapping.verification.selector.CorePublicApiSelectorContract;
import dev.turboism.sdk.cubism.model.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads and validates Cubism 5.3 Core {@code OffscreenRendering} arrays using prebound
 * {@link VerifiedMethodCallSite} handles from the Core structural call-site map.
 */
public final class CoreOffscreenRenderingReader {

    private CoreOffscreenRenderingReader() {}

    /**
     * Projects immutable offscreen rendering definitions from {@code rawModel}.
     *
     * @param callSites prebound structural call-site map
     * @param rawModel raw Cubism Core model instance
     * @return immutable list of projected offscreen rendering definitions
     * @throws IllegalArgumentException if any Core array or field has an invalid representation
     */
    public static List<CoreOffscreenRenderingDefinition> read(
            final Map<String, VerifiedMethodCallSite> callSites, final Object rawModel) {
        Objects.requireNonNull(callSites, "callSites");
        Objects.requireNonNull(rawModel, "rawModel");
        final VerifiedMethodCallSite modelGetOffscreen =
                callSites.get(CorePublicApiSelectorContract.MODEL_GET_OFFSCREEN_RENDERING);
        if (modelGetOffscreen == null) {
            return List.of();
        }
        final Object offscreenRenderings = modelGetOffscreen.invoke(rawModel);
        if (offscreenRenderings == null) {
            throw new IllegalArgumentException("Core offscreen renderings are unavailable.");
        }
        final Object countValue = requireSite(callSites, CorePublicApiSelectorContract.OFFSCREEN_RENDERING_COUNT)
                .invoke(offscreenRenderings);
        if (!(countValue instanceof Integer count) || count < 0) {
            throw new IllegalArgumentException("Core OffscreenRendering count has an invalid representation.");
        }
        final int[] colorLengths = new int[count];
        Arrays.fill(colorLengths, 4);
        final byte[] constantFlags = exactByteArray(
                requireSite(callSites, CorePublicApiSelectorContract.OFFSCREEN_RENDERING_CONSTANT_FLAGS)
                        .invoke(offscreenRenderings),
                count,
                "Core OffscreenRendering constant flags have an invalid representation.");
        final int[] blendModes = exactIntArray(
                requireSite(callSites, CorePublicApiSelectorContract.OFFSCREEN_RENDERING_BLEND_MODES)
                        .invoke(offscreenRenderings),
                count,
                "Core OffscreenRendering blend modes have an invalid representation.");
        final float[] opacities = exactFloatArray(
                requireSite(callSites, CorePublicApiSelectorContract.OFFSCREEN_RENDERING_OPACITIES)
                        .invoke(offscreenRenderings),
                count,
                "Core OffscreenRendering opacities have an invalid representation.");
        final int[] ownerIndices = exactIndexArray(
                requireSite(callSites, CorePublicApiSelectorContract.OFFSCREEN_RENDERING_OWNER_INDICES)
                        .invoke(offscreenRenderings),
                count,
                "Core OffscreenRendering owner indices have an invalid representation.");
        final float[][] multiplyColors = exactNestedFloatArrays(
                requireSite(callSites, CorePublicApiSelectorContract.OFFSCREEN_RENDERING_MULTIPLY_COLORS)
                        .invoke(offscreenRenderings),
                count,
                colorLengths,
                "Core OffscreenRendering multiply colors have an invalid representation.");
        final float[][] screenColors = exactNestedFloatArrays(
                requireSite(callSites, CorePublicApiSelectorContract.OFFSCREEN_RENDERING_SCREEN_COLORS)
                        .invoke(offscreenRenderings),
                count,
                colorLengths,
                "Core OffscreenRendering screen colors have an invalid representation.");
        final int[] maskCounts = exactNonNegativeIntArray(
                requireSite(callSites, CorePublicApiSelectorContract.OFFSCREEN_RENDERING_MASK_COUNTS)
                        .invoke(offscreenRenderings),
                count,
                "Core OffscreenRendering mask counts have an invalid representation.");
        final int[][] masks = exactNestedIntArrays(
                requireSite(callSites, CorePublicApiSelectorContract.OFFSCREEN_RENDERING_MASKS)
                        .invoke(offscreenRenderings),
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

    private static VerifiedMethodCallSite requireSite(
            final Map<String, VerifiedMethodCallSite> callSites, final String alias) {
        final VerifiedMethodCallSite site = callSites.get(alias);
        if (site == null) {
            throw new IllegalArgumentException("Core structural call site is unavailable: " + alias);
        }
        return site;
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
