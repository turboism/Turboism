package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Set;

/**
 * Typed options for {@link EditorFileCommand#CSV_EXPORT_MODEL_IDS}, controlling native Cubism
 * object-type filters and CSV character encoding.
 *
 * @param includeParts whether to export Part rows
 * @param includeArtMeshes whether to export ArtMesh rows
 * @param includeArtPaths whether to export ArtPath rows
 * @param includeWarpDeformers whether to export WarpDeformer rows
 * @param includeRotationDeformers whether to export RotationDeformer rows
 * @param includeGlues whether to export Glue rows
 * @param includeAliases whether to export Alias rows (Cubism Editor {@code 5.3.00+}; requesting
 *     {@code true} on older versions returns
 *     {@link EditorCommandResult.Status#UNSUPPORTED_VERSION})
 * @param encoding CSV character encoding ({@link EditorCsvEncoding#UTF_8} on {@code 5.0.00+},
 *     {@link EditorCsvEncoding#SHIFT_JIS} on {@code 5.2.00+})
 */
@CubismEditor
public record EditorCsvModelIdsExportOptions(
        boolean includeParts,
        boolean includeArtMeshes,
        boolean includeArtPaths,
        boolean includeWarpDeformers,
        boolean includeRotationDeformers,
        boolean includeGlues,
        boolean includeAliases,
        EditorCsvEncoding encoding)
        implements EditorFileCommandOptions {

    /** Cubism Editor versions that natively support Alias object CSV export ({@code 5.3.00+}). */
    public static final Set<String> ALIAS_SUPPORTED_VERSIONS = ReviewedVersions.since("5.3.00");

    /**
     * Validates that at least one object type is selected and {@code encoding} is non-null.
     *
     * @param includeParts whether to export Part rows
     * @param includeArtMeshes whether to export ArtMesh rows
     * @param includeArtPaths whether to export ArtPath rows
     * @param includeWarpDeformers whether to export WarpDeformer rows
     * @param includeRotationDeformers whether to export RotationDeformer rows
     * @param includeGlues whether to export Glue rows
     * @param includeAliases whether to export Alias rows ({@code 5.3.00+})
     * @param encoding CSV character encoding
     * @throws NullPointerException when {@code encoding} is {@code null}
     * @throws IllegalArgumentException when all object-type flags are {@code false}
     */
    public EditorCsvModelIdsExportOptions {
        Objects.requireNonNull(encoding, "encoding");
        if (!includeParts
                && !includeArtMeshes
                && !includeArtPaths
                && !includeWarpDeformers
                && !includeRotationDeformers
                && !includeGlues
                && !includeAliases) {
            throw new IllegalArgumentException("At least one model object type must be included in CSV export");
        }
    }

    /**
     * Returns portable default options supported across all reviewed Cubism versions
     * ({@code 5.0.00+}): all six base object types enabled, {@code includeAliases = false}, and
     * {@link EditorCsvEncoding#UTF_8}.
     *
     * <p>When options are omitted from {@link EditorFileCommandRequest}, Cubism exports all object
     * types supported by the running editor version (including Aliases on {@code 5.3.00+}) in
     * UTF-8.</p>
     *
     * @return default model-ID CSV export options
     */
    public static EditorCsvModelIdsExportOptions defaults() {
        return new EditorCsvModelIdsExportOptions(
                true, true, true, true, true, true, false, EditorCsvEncoding.UTF_8);
    }

    /**
     * Returns options exporting all seven native object types including Aliases (Cubism
     * {@code 5.3.00+}) in {@link EditorCsvEncoding#UTF_8}.
     *
     * @return all-types model-ID CSV export options including Aliases
     */
    public static EditorCsvModelIdsExportOptions allTypesIncludingAliases() {
        return new EditorCsvModelIdsExportOptions(
                true, true, true, true, true, true, true, EditorCsvEncoding.UTF_8);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.CSV_EXPORT_MODEL_IDS;
    }
}
