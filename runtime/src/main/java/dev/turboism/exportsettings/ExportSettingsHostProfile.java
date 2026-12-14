package dev.turboism.exportsettings;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.adapter.cubism.profile.CubismExportHostProfile;
import dev.turboism.compatibility.policy.ReviewedReleaseTable;
import dev.turboism.internal.Requirements;
import dev.turboism.internal.ReviewedVersions;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.StaticSelector;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Exact reviewed Embedded-Model Export Settings dialog selectors for supported Cubism artifacts.
 *
 * <p>The seven members below pin {@code com/live2d/cubism/doc/model/exporter/e} and its window
 * base {@code com/live2d/ui/window/y}. The installer refuses any host whose dialog mismatches its
 * exact tuple, and the transformer fails closed on unexpected method cardinality.</p>
 *
 * <p>Reviewed builds take one of three abstract window panels: {@code com/live2d/ui/window/Y}
 * before 5.0.03, {@code com/live2d/ui/window/X} from 5.0.03 through 5.2.03, and
 * {@code com/live2d/ui/window/V} from 5.3.00 onward. The {@code export-settings} target-class
 * table states the panel per release, and only releases that carry a reviewed
 * export-settings record are admitted.</p>
 */
public record ExportSettingsHostProfile(
        String hostVersion,
        StaticSelector dialogOwner,
        StaticSelector dialogConstructor,
        StaticSelector dialogShow,
        StaticSelector dialogContentBuilder,
        StaticSelector dialogWindowField,
        StaticSelector windowClass,
        StaticSelector windowJDialog) {

    /** Alias of the dialog owner class selector. */
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_DIALOG_CONTENT_BUILDER_METHOD = hostSymbol("dialogContentBuilderMethod");

    private static final String HOST_DIALOG_SHOW_METHOD = hostSymbol("dialogShowMethod");
    private static final String HOST_DIALOG_WINDOW_FIELD = hostSymbol("dialogWindowField");
    private static final String HOST_WINDOW_J_DIALOG_METHOD = hostSymbol("windowJDialogMethod");
    public static final String DIALOG_OWNER_ALIAS = "cubism.export-settings.dialog.owner";
    /** Alias of the dialog constructor selector. */
    public static final String DIALOG_CONSTRUCTOR_ALIAS = "cubism.export-settings.dialog.constructor";
    /** Alias of the post-modal decision gate selector. */
    public static final String DIALOG_SHOW_ALIAS = "cubism.export-settings.dialog.show";
    /** Alias of the single-{@code RETURN} content builder selector. */
    public static final String DIALOG_CONTENT_BUILDER_ALIAS = "cubism.export-settings.dialog.content-builder";
    /** Alias of the dialog window field selector. */
    public static final String DIALOG_WINDOW_FIELD_ALIAS = "cubism.export-settings.dialog.window-field";
    /** Alias of the window base class selector. */
    public static final String WINDOW_CLASS_ALIAS = "cubism.export-settings.window.class";
    /** Alias of the window's {@code JDialog} accessor selector. */
    public static final String WINDOW_JDIALOG_ALIAS = "cubism.export-settings.window.jdialog";

    private static final int ACCESS_PUBLIC = StaticSelector.ACCESS_PUBLIC;
    private static final int FORBID_STATIC = StaticSelector.ACCESS_STATIC;

    private static final String DIALOG_OWNER = CubismExportHostProfile.SETTINGS_DIALOG_OWNER;
    private static final String DIALOG_SETTING_DATA = CubismExportHostProfile.SETTINGS_DIALOG_SETTING_DATA;
    private static final String MODEL_SOURCE = CubismExportHostProfile.SETTINGS_MODEL_SOURCE;
    private static final String WINDOW_BASE = CubismExportHostProfile.SETTINGS_WINDOW_BASE;

    /** Target-class table stating the reviewed window panel of every release. */
    private static final String TABLE = "export-settings";

    /** Table value id naming the abstract window panel the dialog signature carries. */
    private static final String WINDOW_PANEL_VALUE = "windowPanel";

    /** Reviewed releases whose artifacts carry an export-settings record. */
    private static final Set<String> SUPPORTED_HOST_VERSIONS = ReviewedVersions.since("5.1.00");

    private static final Map<HostArtifactDigest, ExportSettingsHostProfile> BY_ARTIFACT = buildProfilesByArtifact();

    private static ExportSettingsHostProfile reviewedProfile(
            final String hostVersion, final String windowPanel, final String mappingIdPrefix) {
        return new ExportSettingsHostProfile(
                hostVersion,
                new StaticSelector(
                        mappingIdPrefix + "dialog_owner",
                        DIALOG_OWNER_ALIAS,
                        StaticSelector.Kind.CLASS,
                        DIALOG_OWNER,
                        "",
                        "",
                        ACCESS_PUBLIC,
                        0),
                new StaticSelector(
                        mappingIdPrefix + "dialog_constructor",
                        DIALOG_CONSTRUCTOR_ALIAS,
                        StaticSelector.Kind.CONSTRUCTOR,
                        DIALOG_OWNER,
                        "<init>",
                        "(" + descriptor(MODEL_SOURCE) + ")V",
                        ACCESS_PUBLIC,
                        FORBID_STATIC),
                StaticSelector.method(
                        mappingIdPrefix + "dialog_show",
                        DIALOG_SHOW_ALIAS,
                        DIALOG_OWNER,
                        HOST_DIALOG_SHOW_METHOD,
                        "(" + descriptor(windowPanel) + descriptor(DIALOG_SETTING_DATA)
                                + descriptor(DIALOG_SETTING_DATA) + ")Z",
                        ACCESS_PUBLIC),
                StaticSelector.method(
                        mappingIdPrefix + "dialog_content_builder",
                        DIALOG_CONTENT_BUILDER_ALIAS,
                        DIALOG_OWNER,
                        HOST_DIALOG_CONTENT_BUILDER_METHOD,
                        "()V",
                        0),
                new StaticSelector(
                        mappingIdPrefix + "dialog_window_field",
                        DIALOG_WINDOW_FIELD_ALIAS,
                        StaticSelector.Kind.FIELD,
                        DIALOG_OWNER,
                        HOST_DIALOG_WINDOW_FIELD,
                        descriptor(WINDOW_BASE),
                        0,
                        FORBID_STATIC),
                new StaticSelector(
                        mappingIdPrefix + "window_class",
                        WINDOW_CLASS_ALIAS,
                        StaticSelector.Kind.CLASS,
                        WINDOW_BASE,
                        "",
                        "",
                        ACCESS_PUBLIC,
                        0),
                StaticSelector.method(
                        mappingIdPrefix + "window_jdialog",
                        WINDOW_JDIALOG_ALIAS,
                        WINDOW_BASE,
                        HOST_WINDOW_J_DIALOG_METHOD,
                        "()Ljavax/swing/JDialog;",
                        ACCESS_PUBLIC));
    }

    public ExportSettingsHostProfile {
        hostVersion = Requirements.text(hostVersion, "hostVersion");
        dialogOwner = Objects.requireNonNull(dialogOwner, "dialogOwner");
        dialogConstructor = Objects.requireNonNull(dialogConstructor, "dialogConstructor");
        dialogShow = Objects.requireNonNull(dialogShow, "dialogShow");
        dialogContentBuilder = Objects.requireNonNull(dialogContentBuilder, "dialogContentBuilder");
        dialogWindowField = Objects.requireNonNull(dialogWindowField, "dialogWindowField");
        windowClass = Objects.requireNonNull(windowClass, "windowClass");
        windowJDialog = Objects.requireNonNull(windowJDialog, "windowJDialog");
    }

    /** @return every pinned selector of this profile in installer order */
    public List<StaticSelector> selectors() {
        return List.of(
                dialogOwner,
                dialogConstructor,
                dialogShow,
                dialogContentBuilder,
                dialogWindowField,
                windowClass,
                windowJDialog);
    }

    /**
     * Reports whether the reviewed table carries an export-settings profile for a
     * Cubism version. Profile presence is the whole admission rule, so callers must
     * not restate the version window as a range.
     *
     * @param hostVersion exact Cubism version string, or {@code null}
     * @return {@code true} only when a reviewed profile exists for that version
     */
    public static boolean supportsHostVersion(final String hostVersion) {
        return hostVersion != null && forReviewedVersion(hostVersion).isPresent();
    }

    /** @return the host versions whose reviewed artifacts carry an export-settings profile */
    public static List<String> supportedHostVersions() {
        return ReviewedReleaseTable.versions().stream()
                .filter(SUPPORTED_HOST_VERSIONS::contains)
                .toList();
    }

    /**
     * Resolves the reviewed export-settings selectors for a host artifact.
     *
     * @param artifact digest of the host jar actually loaded
     * @return the matching profile, or empty when the artifact is not a reviewed supported build
     * @throws NullPointerException if {@code artifact} is {@code null}
     */
    public static Optional<ExportSettingsHostProfile> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return Optional.ofNullable(BY_ARTIFACT.get(artifact));
    }

    /**
     * Resolves the reviewed export-settings selectors for a reviewed Cubism version.
     *
     * <p>The {@code export-settings} table states the window panel each release carries, so the
     * dialog descriptor follows the reviewed bytes rather than a Java version range. A release
     * outside the supported window fails closed.</p>
     *
     * @param hostVersion exact reviewed Cubism version string
     * @return the matching profile, or empty when unsupported
     * @throws NullPointerException if {@code hostVersion} is {@code null}
     */
    public static Optional<ExportSettingsHostProfile> forReviewedVersion(final String hostVersion) {
        Objects.requireNonNull(hostVersion, "hostVersion");
        if (!SUPPORTED_HOST_VERSIONS.contains(hostVersion)) {
            return Optional.empty();
        }
        return Optional.of(reviewedProfile(
                hostVersion,
                TargetClassTable.value(TABLE, hostVersion, WINDOW_PANEL_VALUE),
                "cubism.mapping.v" + hostVersion.replace('.', '_') + ".export_settings."));
    }

    private static Map<HostArtifactDigest, ExportSettingsHostProfile> buildProfilesByArtifact() {
        final Map<HostArtifactDigest, ExportSettingsHostProfile> profiles = new LinkedHashMap<>();
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version = ReviewedHostArtifacts.cubismVersionOf(artifact)
                    .orElseThrow(() -> new IllegalStateException("Missing Cubism version for reviewed artifact"));
            forReviewedVersion(version).ifPresent(profile -> profiles.put(artifact, profile));
        }
        return Map.copyOf(profiles);
    }

    private static String descriptor(final String internalName) {
        return "L" + internalName + ";";
    }
}
