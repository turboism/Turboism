package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.Set;

/**
 * Typed Editor operations whose source or destination is an opaque user-file grant.
 *
 * <p>A constant declares exactly the reviewed releases whose verification record resolves the
 * native selectors the runtime operation uses. The ui-top-menu records are the only records that
 * carry {@code cubism.editor-command.file.*} selectors, so no release outside their scope can
 * execute a file command. A constant with no recorded selector declares an empty set and is never
 * advertised: the runtime reports {@code UNSUPPORTED_VERSION} instead of claiming a capability it
 * cannot deliver.</p>
 */
@CubismEditor
public enum EditorFileCommand {
    // Record scope: cubism.editor-command.file.open-model is pinned to one reviewed release.
    OPEN(UserFileMode.READ, ReviewedVersions.between("5.3.03", "5.3.03")),
    // Record scope: the scene-document, scene-content, save-scene and save-model selectors start
    // at the first ui-top-menu record; earlier releases have no record for this family.
    SAVE_AS(UserFileMode.WRITE, ReviewedVersions.since("5.1.00")),
    // No verification record declares a selector for the commands below, and the typed dispatcher
    // has no operation for them. They stay declared for source compatibility only.
    CSV_IMPORT_MODEL_IDS(UserFileMode.READ, Set.of()),
    CSV_IMPORT_MODEL_IDS_PARAMETER(UserFileMode.READ, Set.of()),
    CSV_EXPORT_MODEL_IDS(UserFileMode.WRITE, Set.of()),
    CSV_EXPORT_MODEL_IDS_PARAMETER(UserFileMode.WRITE, Set.of()),
    IMPORT_SCENE_FROM_ANIMATION(UserFileMode.READ, Set.of()),
    EXPORT_AS_TEMPLATE(UserFileMode.WRITE, Set.of()),
    EXPORT_EMBEDDED_MODEL(UserFileMode.WRITE, Set.of()),
    EXPORT_MOTION(UserFileMode.WRITE, Set.of()),
    EXPORT_PHYSICS_SETTINGS(UserFileMode.WRITE, Set.of()),
    MODELING_TEMPLATE(UserFileMode.READ, Set.of()),
    REPLACE_MODEL(UserFileMode.READ, Set.of()),
    REPLACE_MODEL_RESOURCE(UserFileMode.READ, Set.of());

    private final UserFileMode mode;
    private final Set<String> supportedVersions;

    EditorFileCommand(final UserFileMode mode, final Set<String> supportedVersions) {
        this.mode = mode;
        this.supportedVersions = Set.copyOf(supportedVersions);
    }

    /**
     * @return the host command identifier: the constant name lowercased and dot-separated,
     *     computed with {@code Locale.ROOT} so it is locale-independent
     */
    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT).replace('_', '.');
    }

    /**
     * @return whether this command consumes a file or produces one; a request is rejected unless
     *     the user's file grant was issued in this same mode, so a read grant can never be spent
     *     on an export
     */
    public UserFileMode mode() {
        return mode;
    }

    /**
     * @return the exact reviewed Editor releases whose verification record resolves this command;
     *     immutable, and empty for a command no record can resolve
     */
    public Set<String> supportedVersions() {
        return supportedVersions;
    }

    /**
     * @param cubismVersion an exact Editor version string; compared for equality, not range-matched
     * @return whether this command was observed on that version
     */
    public boolean supports(final String cubismVersion) {
        return supportedVersions.contains(cubismVersion);
    }
}
