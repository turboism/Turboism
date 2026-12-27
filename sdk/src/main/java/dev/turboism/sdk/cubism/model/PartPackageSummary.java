package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Read-only preflight summary of a Cubism {@code .cmp3} reusable part package.
 *
 * @param formatBuildVersion file format build number recorded in the {@code .cmp3} archive header
 *     ({@code -1} if absent)
 * @param hostFormatBuildVersion format build number of the running Cubism Editor host
 * @param compatibleWithHost whether {@code formatBuildVersion} is known and backward-compatible
 *     with the running Cubism host ({@code formatBuildVersion >= 0 && formatBuildVersion <= hostFormatBuildVersion})
 * @param objectCount total number of parameter-controllable objects packaged in the archive
 * @param partCount number of Parts packaged in the archive
 * @param deformerCount number of target deformers referenced in the archive
 * @param parameterCount number of unique parameters referenced in the archive
 * @param modelImageCount number of model images packaged in the archive
 * @param rawImageCount number of layered raw images packaged in the archive
 * @param textureAtlasCount number of texture atlases packaged in the archive
 * @param brushCount number of ArtPath brushes packaged in the archive
 * @param partIds ordered list of Part IDs contained in the archive
 * @param parameterIds ordered list of unique Parameter IDs referenced in the archive
 */
@CubismEditor(from = "5.0.00")
public record PartPackageSummary(
        long formatBuildVersion,
        int hostFormatBuildVersion,
        boolean compatibleWithHost,
        int objectCount,
        int partCount,
        int deformerCount,
        int parameterCount,
        int modelImageCount,
        int rawImageCount,
        int textureAtlasCount,
        int brushCount,
        List<PartId> partIds,
        List<String> parameterIds) {

    /**
     * Validates non-negative counts and defensively copies identifier lists.
     *
     * @param formatBuildVersion file format build number recorded in the {@code .cmp3} archive header
     * @param hostFormatBuildVersion format build number of the running Cubism Editor host
     * @param compatibleWithHost whether {@code formatBuildVersion} is compatible with the running host
     * @param objectCount total number of parameter-controllable objects packaged in the archive
     * @param partCount number of Parts packaged in the archive
     * @param deformerCount number of target deformers referenced in the archive
     * @param parameterCount number of unique parameters referenced in the archive
     * @param modelImageCount number of model images packaged in the archive
     * @param rawImageCount number of layered raw images packaged in the archive
     * @param textureAtlasCount number of texture atlases packaged in the archive
     * @param brushCount number of ArtPath brushes packaged in the archive
     * @param partIds ordered list of Part IDs contained in the archive
     * @param parameterIds ordered list of unique Parameter IDs referenced in the archive
     */
    public PartPackageSummary {
        if (objectCount < 0
                || partCount < 0
                || deformerCount < 0
                || parameterCount < 0
                || modelImageCount < 0
                || rawImageCount < 0
                || textureAtlasCount < 0
                || brushCount < 0) {
            throw new IllegalArgumentException("PartPackageSummary counts must be non-negative");
        }
        Objects.requireNonNull(partIds, "partIds");
        Objects.requireNonNull(parameterIds, "parameterIds");
        partIds = List.copyOf(partIds);
        parameterIds = List.copyOf(parameterIds);
    }
}
