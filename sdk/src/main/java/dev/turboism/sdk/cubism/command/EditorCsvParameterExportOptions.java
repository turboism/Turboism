package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Typed options for {@link EditorFileCommand#CSV_EXPORT_MODEL_IDS_PARAMETER}, controlling the CSV
 * character encoding used to write native 11-column parameter and parameter-group CSV files.
 *
 * @param encoding CSV character encoding ({@link EditorCsvEncoding#UTF_8} on {@code 5.0.00+},
 *     {@link EditorCsvEncoding#SHIFT_JIS} on {@code 5.2.00+})
 */
@CubismEditor
public record EditorCsvParameterExportOptions(EditorCsvEncoding encoding) implements EditorFileCommandOptions {

    /**
     * Validates that {@code encoding} is non-null.
     *
     * @param encoding CSV character encoding
     * @throws NullPointerException when {@code encoding} is {@code null}
     */
    public EditorCsvParameterExportOptions {
        Objects.requireNonNull(encoding, "encoding");
    }

    /**
     * Returns default parameter CSV export options using {@link EditorCsvEncoding#UTF_8}.
     *
     * @return default parameter CSV export options
     */
    public static EditorCsvParameterExportOptions defaults() {
        return new EditorCsvParameterExportOptions(EditorCsvEncoding.UTF_8);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER;
    }
}
