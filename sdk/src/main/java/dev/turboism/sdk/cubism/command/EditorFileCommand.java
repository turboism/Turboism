package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.Set;

/**
 * Typed Editor operations whose source or destination is an opaque user-file grant.
 *
 * <p>A constant declares exactly the reviewed releases whose verification record resolves the
 * native selectors the runtime operation replays. The {@code editor-file-commands} records pin
 * those selectors on every reviewed release, so save and open are declared for all of them. A
 * constant with no recorded selector declares an empty set and is never advertised: the runtime
 * reports {@code UNSUPPORTED_VERSION} instead of claiming a capability it cannot deliver.</p>
 */
@CubismEditor
public enum EditorFileCommand {
    // Record scope: cubism.editor-command.file.open-model is pinned on every reviewed release.
    /** Open option. */
    OPEN(UserFileMode.READ, ReviewedVersions.since("5.0.00")),
    // Record scope: scene-document, scene-content, save-scene and save-model are pinned on every
    // reviewed release.
    /** Save as option. */
    SAVE_AS(UserFileMode.WRITE, ReviewedVersions.since("5.0.00")),
    // Record scope: native CSV model ID and parameter engine selectors are pinned on every reviewed release.
    /**
     * Imports a native 5-column Cubism model object CSV ({@code GUID, Types, ID, Name, Label color})
     * with GUID-driven batch ID conversion, non-modal native validation, and a single native Undo
     * group. Optionally accepts {@link EditorCsvModelIdsImportOptions}.
     */
    CSV_IMPORT_MODEL_IDS(UserFileMode.READ, ReviewedVersions.since("5.0.00")),
    /**
     * Imports a native 11-column Cubism parameter/group CSV ({@code GUID, Types, ID, Name, Group,
     * Min, Default, Max, Repeat, Description, Label color}) with non-modal native validation and a
     * single native Undo group. Optionally accepts {@link EditorCsvParameterImportOptions}.
     */
    CSV_IMPORT_MODEL_IDS_PARAMETER(UserFileMode.READ, ReviewedVersions.since("5.0.00")),
    /**
     * Exports a native 5-column Cubism model object CSV ({@code GUID, Types, ID, Name, Label color})
     * without modal dialogs. Optionally accepts {@link EditorCsvModelIdsExportOptions}.
     */
    CSV_EXPORT_MODEL_IDS(UserFileMode.WRITE, ReviewedVersions.since("5.0.00")),
    /**
     * Exports a native 11-column Cubism parameter/group CSV ({@code GUID, Types, ID, Name, Group,
     * Min, Default, Max, Repeat, Description, Label color}) without modal dialogs. Optionally
     * accepts {@link EditorCsvParameterExportOptions}.
     */
    CSV_EXPORT_MODEL_IDS_PARAMETER(UserFileMode.WRITE, ReviewedVersions.since("5.0.00")),
    // Record scope: timeline scene import exists on Cubism 5.0.03 and later.
    /**
     * Imports one or more scenes from an authorized {@code .can3} animation file into the active
     * animation document under a single animation-document Undo group without modal dialogs.
     *
     * <p>Accepts optional {@link EditorSceneImportOptions} to filter source scenes by name or
     * GUID, append a space-delimited tag suffix, and optionally open imported scenes in editor
     * tabs. When omitted, all source scenes are imported with tags unchanged and without opening
     * tabs. Undoing the recorded Undo entry removes all scenes added by the import and refreshes
     * the scene list and document dirty state; redoing re-adds the copied scenes.</p>
     */
    IMPORT_SCENE_FROM_ANIMATION(UserFileMode.READ, ReviewedVersions.since("5.0.03")),
    // Record scope: modeling template export exists on Cubism 5.1.00 and later.
    /** Export as template option. */
    EXPORT_AS_TEMPLATE(UserFileMode.WRITE, ReviewedVersions.since("5.1.00")),
    // Record scope: official MOC export, motion export, physics export, modeling template load,
    // and animation model/resource replacement selectors are pinned on every reviewed release.
    /** Export embedded model option. */
    EXPORT_EMBEDDED_MODEL(UserFileMode.WRITE, ReviewedVersions.since("5.0.00")),
    /** Export motion option. */
    EXPORT_MOTION(UserFileMode.WRITE, ReviewedVersions.since("5.0.00")),
    /**
     * Export physics settings option.
     *
     * <p>Accepts optional {@link EditorFileCommandOptions.PhysicsSettingsExportOptions} to control
     * whether model physics FPS settings are omitted from the exported {@code .physics3.json}
     * (defaults to {@code false}, retaining FPS settings).</p>
     */
    EXPORT_PHYSICS_SETTINGS(UserFileMode.WRITE, ReviewedVersions.since("5.0.00")),
    // Record scope: modeling template apply (chooser/merge packages) exists on Cubism 5.1.00 and later.
    /** Modeling template option. */
    MODELING_TEMPLATE(UserFileMode.READ, ReviewedVersions.since("5.0.00")),
    /** Replace model option. */
    REPLACE_MODEL(UserFileMode.READ, ReviewedVersions.since("5.0.00")),
    /** Replace model resource option. */
    REPLACE_MODEL_RESOURCE(UserFileMode.READ, ReviewedVersions.since("5.0.00")),
    /**
     * Re-imports an authorized external PSD into the active modeling document, either replacing
     * matched layers on existing raw images or adding it as a new layered image.
     */
    // Record scope: PSD re-import into an active model uses verified PSD replace and import
    // selectors pinned on every reviewed release.
    REIMPORT_PSD(UserFileMode.READ, ReviewedVersions.since("5.0.00")),
    /** Export the active animation scene as a video file (MP4, MOV, or WebM). */
    EXPORT_VIDEO(UserFileMode.WRITE, ReviewedVersions.since("5.0.00")),
    /** Export the active animation scene as an animated GIF file. */
    EXPORT_ANIMATED_GIF(UserFileMode.WRITE, ReviewedVersions.since("5.0.00")),
    /** Export the active animation scene as a PNG image sequence. */
    EXPORT_PNG_SEQUENCE(UserFileMode.WRITE, ReviewedVersions.since("5.0.00")),
    /**
     * Imports a {@code .motion3.json} or legacy Cubism 2.x {@code .mtn} motion file into a target
     * Live2D model track inside the active animation scene without modal dialogs.
     */
    // Record scope: native .motion3.json importer selectors are pinned on every reviewed release.
    IMPORT_MOTION(UserFileMode.READ, ReviewedVersions.since("5.0.00")),
    /**
     * Export the active animation document together with its linked resources into a self-contained
     * directory package or deterministic ZIP archive without UI dialogs.
     */
    // Record scope: collected animation export selectors are pinned on every reviewed release.
    EXPORT_COLLECTED_ANIMATION(UserFileMode.WRITE, ReviewedVersions.since("5.0.00")),
    /**
     * Exports one or more Parts (and optionally their subtrees, linked parameters, deformers,
     * brushes, and textures) from the active modeling document as a native {@code .cmp3} part
     * package without modal dialogs.
     */
    // Record scope: native .cmp3 part package export selectors are pinned on every reviewed release.
    EXPORT_MODEL_PART_PACKAGE(UserFileMode.WRITE, ReviewedVersions.since("5.0.00")),
    /**
     * Imports a native {@code .cmp3} part package into the active modeling document under a single
     * native Undo group without modal dialogs, rejecting packages written by a newer Cubism build.
     */
    // Record scope: native .cmp3 part package import selectors are pinned on every reviewed release.
    IMPORT_MODEL_PART_PACKAGE(UserFileMode.READ, ReviewedVersions.since("5.0.00"));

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
