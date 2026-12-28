package dev.turboism.sdk.cubism.archive;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable snapshot of Turboism's document archive persistence settings.
 *
 * @param writeConfigToProjectFile whether Turboism writes {@code turboism/*.json} extension entries into saved project archives
 * @param useStandaloneFormat whether Turboism uses standalone {@code .tcmo3}/{@code .tcan3}/{@code .tmoc3} formats
 */
@CubismEditor(from = "5.0.00")
public record DocumentArchiveSettings(boolean writeConfigToProjectFile, boolean useStandaloneFormat) {

    /** Default value for writing Turboism configuration entries into project files. */
    public static final boolean DEFAULT_WRITE_CONFIG_TO_PROJECT_FILE = false;

    /** Default value for saving and exporting with standalone formats ({@code .tcmo3}/{@code .tcan3}/{@code .tmoc3}). */
    public static final boolean DEFAULT_USE_STANDALONE_FORMAT = false;

    /** Default archive settings snapshot. */
    public static final DocumentArchiveSettings DEFAULT =
            new DocumentArchiveSettings(DEFAULT_WRITE_CONFIG_TO_PROJECT_FILE, DEFAULT_USE_STANDALONE_FORMAT);
}
