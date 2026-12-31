package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Typed options for {@link EditorFileCommand#CSV_IMPORT_MODEL_IDS_PARAMETER}, controlling the CSV
 * character encoding and whether existing parameters and non-root parameter groups are replaced.
 *
 * @param encoding CSV character encoding ({@link EditorCsvEncoding#UTF_8} on {@code 5.0.00+},
 *     {@link EditorCsvEncoding#SHIFT_JIS} on {@code 5.2.00+})
 * @param replaceExisting when {@code true}, ignores GUIDs in the CSV and atomically deletes all
 *     existing parameters and non-root parameter groups before importing; when {@code false},
 *     performs incremental GUID-based merge
 */
@CubismEditor
public record EditorCsvParameterImportOptions(EditorCsvEncoding encoding, boolean replaceExisting)
        implements EditorFileCommandOptions {

    /**
     * Validates that {@code encoding} is non-null.
     *
     * @param encoding CSV character encoding
     * @param replaceExisting whether to replace existing parameters and non-root parameter groups
     * @throws NullPointerException when {@code encoding} is {@code null}
     */
    public EditorCsvParameterImportOptions {
        Objects.requireNonNull(encoding, "encoding");
    }

    /**
     * Creates parameter CSV import options with {@code replaceExisting = false}.
     *
     * @param encoding CSV character encoding
     * @throws NullPointerException when {@code encoding} is {@code null}
     */
    public EditorCsvParameterImportOptions(final EditorCsvEncoding encoding) {
        this(encoding, false);
    }

    /**
     * Returns default parameter CSV import options using {@link EditorCsvEncoding#UTF_8} and
     * {@code replaceExisting = false}.
     *
     * @return default parameter CSV import options
     */
    public static EditorCsvParameterImportOptions defaults() {
        return new EditorCsvParameterImportOptions(EditorCsvEncoding.UTF_8, false);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER;
    }
}
