package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Typed options for {@link EditorFileCommand#CSV_EXPORT_MODEL_IDS_PARAMETER}, controlling the CSV
 * character encoding and whether exported GUID columns are left empty for reusable templates.
 *
 * @param encoding CSV character encoding ({@link EditorCsvEncoding#UTF_8} on {@code 5.0.00+},
 *     {@link EditorCsvEncoding#SHIFT_JIS} on {@code 5.2.00+})
 * @param emptyGuid when {@code true}, writes an empty string in the GUID column for all parameter
 *     and parameter-group rows so the CSV can be reused across models; when {@code false}, writes
 *     each entry's actual GUID
 */
@CubismEditor
public record EditorCsvParameterExportOptions(EditorCsvEncoding encoding, boolean emptyGuid)
        implements EditorFileCommandOptions {

    /**
     * Validates that {@code encoding} is non-null.
     *
     * @param encoding CSV character encoding
     * @param emptyGuid whether to write empty GUID strings for template export
     * @throws NullPointerException when {@code encoding} is {@code null}
     */
    public EditorCsvParameterExportOptions {
        Objects.requireNonNull(encoding, "encoding");
    }

    /**
     * Creates parameter CSV export options with {@code emptyGuid = false}.
     *
     * @param encoding CSV character encoding
     * @throws NullPointerException when {@code encoding} is {@code null}
     */
    public EditorCsvParameterExportOptions(final EditorCsvEncoding encoding) {
        this(encoding, false);
    }

    /**
     * Returns default parameter CSV export options using {@link EditorCsvEncoding#UTF_8} and
     * {@code emptyGuid = false}.
     *
     * @return default parameter CSV export options
     */
    public static EditorCsvParameterExportOptions defaults() {
        return new EditorCsvParameterExportOptions(EditorCsvEncoding.UTF_8, false);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER;
    }
}
