package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Typed options for {@link EditorFileCommand#EXPORT_COLLECTED_ANIMATION}, configuring whether to
 * produce a self-contained directory package or a deterministic ZIP archive, whether to include
 * unreferenced resources, and whether missing source files fail the export.
 *
 * @param archiveAsZip when {@code true}, writes a deterministic ZIP archive to a non-bundle file
 *     write grant; when {@code false}, writes a self-contained directory package ({@code .can3} and
 *     {@code src/}) to a bundle-scoped directory write grant
 * @param includeUnusedResources whether to include linked resources in {@code CResourceManager}
 *     even when not currently referenced by any scene track
 * @param failOnMissingResources whether to abort the export when any linked resource source file or
 *     directory is missing on disk
 */
@CubismEditor
public record EditorCollectedAnimationExportOptions(
        boolean archiveAsZip, boolean includeUnusedResources, boolean failOnMissingResources)
        implements EditorFileCommandOptions {

    /**
     * Returns default collected animation export options (self-contained directory package,
     * including all registered resources, failing on missing source files).
     *
     * @return default collected animation export options
     */
    public static EditorCollectedAnimationExportOptions defaults() {
        return directoryDefaults();
    }

    /**
     * Returns default options for directory-package collected animation export.
     *
     * @return directory collected animation export options
     */
    public static EditorCollectedAnimationExportOptions directoryDefaults() {
        return new EditorCollectedAnimationExportOptions(false, true, true);
    }

    /**
     * Returns default options for deterministic ZIP collected animation export.
     *
     * @return ZIP collected animation export options
     */
    public static EditorCollectedAnimationExportOptions zipDefaults() {
        return new EditorCollectedAnimationExportOptions(true, true, true);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.EXPORT_COLLECTED_ANIMATION;
    }
}
