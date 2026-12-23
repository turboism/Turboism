package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import java.util.Objects;

/**
 * Typed options for {@link EditorFileCommand#EXPORT_EMBEDDED_MODEL}, wrapping explicit
 * {@link CubismMocExportSettings}.
 *
 * @param settings explicit MOC3 bundle export settings
 */
@CubismEditor
public record EditorEmbeddedModelExportOptions(CubismMocExportSettings settings) implements EditorFileCommandOptions {

    /**
     * Validates that export settings are non-null.
     *
     * @param settings explicit MOC3 bundle export settings
     * @throws NullPointerException when {@code settings} is {@code null}
     */
    public EditorEmbeddedModelExportOptions {
        settings = Objects.requireNonNull(settings, "settings");
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.EXPORT_EMBEDDED_MODEL;
    }
}
