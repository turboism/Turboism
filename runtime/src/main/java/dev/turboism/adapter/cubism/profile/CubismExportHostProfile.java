package dev.turboism.adapter.cubism.profile;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Preserves existing host contracts without expanding selector admission.
 *
 * <p>The reviewed {@code export-host-profile} target-class table owns every host class name this
 * profile publishes, so a generation that renames an exporter class changes data only. The
 * extension-class roster and the model family prefixes describe host API packages rather than
 * obfuscated members; the table states them with the same generation-independent row.</p>
 */
public final class CubismExportHostProfile {

    private static final String TABLE = "export-host-profile";

    private static final String DIALOG_PROPERTY_PREFIX = "turboism.export-settings.dialog.";
    private static final String CHOOSER_PROPERTY_PREFIX = "turboism.export-settings.chooser.";

    /** System property key publishing the Export Settings content-attach callback. */
    public static final String DIALOG_ATTACH_KEY = DIALOG_PROPERTY_PREFIX + "attach";

    /** System property key publishing the Export Settings dialog-cancel callback. */
    public static final String DIALOG_CANCEL_KEY = DIALOG_PROPERTY_PREFIX + "cancel";

    /** System property key publishing the Export Settings export-decision callback. */
    public static final String DIALOG_DECIDE_KEY = DIALOG_PROPERTY_PREFIX + "decide";

    /** System property key publishing the Protected Export picked-file redirect callback. */
    public static final String CHOOSER_REDIRECT_KEY = CHOOSER_PROPERTY_PREFIX + "redirect";

    /** System property key publishing the native embedded-model export settlement callback. */
    public static final String EXPORT_SETTLE_KEY = CHOOSER_PROPERTY_PREFIX + "settle";

    private CubismExportHostProfile() {}

    /** Settings dialog owner. */
    public static final String SETTINGS_DIALOG_OWNER = value("settingsDialogOwner");
    /** Settings dialog setting data. */
    public static final String SETTINGS_DIALOG_SETTING_DATA = value("settingsDialogSettingData");
    /** Settings model source. */
    public static final String SETTINGS_MODEL_SOURCE = value("settingsModelSource");
    /** Settings window base. */
    public static final String SETTINGS_WINDOW_BASE = latestValue("settingsWindowBase");
    /** Chooser exporter. */
    public static final String CHOOSER_EXPORTER = value("chooserExporter");

    /**
     * Resolves the reviewed Export Settings window base internal class name for a specific Cubism
     * Editor version from the reviewed {@code export-host-profile} target-class table.
     *
     * @param hostVersion exact reviewed Cubism version string
     * @return the declared internal class name for {@code hostVersion}
     */
    public static String settingsWindowBase(final String hostVersion) {
        return TargetClassTable.value(TABLE, hostVersion, "settingsWindowBase");
    }

    /** Standard extension classes. */
    public static final Set<String> STANDARD_EXTENSION_CLASSES = Set.of(
            value("standardTextureInputExtension"),
            value("standardEditableMeshExtension"),
            value("standardMeshGeneratorExtension"),
            value("standardWarpBezierExtension"),
            latestValue("standardDeformerOriginalShapeExtension"));
    /** Family prefixes. */
    public static final List<Map.Entry<String, String>> FAMILY_PREFIXES = List.of(
            Map.entry(value("familyDeformPathPrefix"), value("familyDeformPathLabel")),
            Map.entry(value("familyGluePrefix"), value("familyGlueLabel")),
            Map.entry(value("familyArtPathPrefix"), value("familyArtPathLabel")),
            Map.entry(value("familyAliasPrefix"), value("familyAliasLabel")),
            Map.entry(value("familyMotionSyncPrefix"), value("familyMotionSyncLabel")),
            Map.entry(value("familyPhysicsPrefix"), value("familyPhysicsLabel")));

    /**
     * Reads one fact the table declares without per-version overrides.
     *
     * @param id the value id the table declares
     * @return the declared value
     * @throws IllegalStateException if the table or its baseline row does not declare {@code id}
     */
    private static String value(final String id) {
        return TargetClassTable.baselineValue(TABLE, id);
    }

    /** Reads one version-scoped fact from the newest reviewed row that declares it. */
    private static String latestValue(final String id) {
        String resolved = null;
        for (final String version : TargetClassTable.load(TABLE).keySet()) {
            final String candidate = TargetClassTable.values(TABLE, version).get(id);
            if (candidate != null) {
                resolved = candidate;
            }
        }
        if (resolved == null) {
            throw new IllegalStateException("target class table '" + TABLE + "' has no value for '" + id + "'");
        }
        return resolved;
    }
}
