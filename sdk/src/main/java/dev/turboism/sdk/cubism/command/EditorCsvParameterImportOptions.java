package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Typed options for {@link EditorFileCommand#CSV_IMPORT_MODEL_IDS_PARAMETER}, controlling the CSV
 * character encoding used to read native 11-column parameter and parameter-group CSV files.
 *
 * @param encoding CSV character encoding ({@link EditorCsvEncoding#UTF_8} on {@code 5.0.00+},
 *     {@link EditorCsvEncoding#SHIFT_JIS} on {@code 5.2.00+})
 */
@CubismEditor
public record EditorCsvParameterImportOptions(EditorCsvEncoding encoding) implements EditorFileCommandOptions {

    /**
     * Validates that {@code encoding} is non-null.
     *
     * @param encoding CSV character encoding
     * @throws NullPointerException when {@code encoding} is {@code null}
     */
    public EditorCsvParameterImportOptions {
        Objects.requireNonNull(encoding, "encoding");
    }

    /**
     * Returns default parameter CSV import options using {@link EditorCsvEncoding#UTF_8}.
     *
     * @return default parameter CSV import options
     */
    public static EditorCsvParameterImportOptions defaults() {
        return new EditorCsvParameterImportOptions(EditorCsvEncoding.UTF_8);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER;
    }
}
