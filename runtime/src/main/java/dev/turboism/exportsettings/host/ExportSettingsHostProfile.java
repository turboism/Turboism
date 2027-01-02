package dev.turboism.exportsettings.host;

import dev.turboism.compatibility.policy.ReviewedReleaseTable;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.compat.MaterializedVerificationRecords;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.StaticSelector;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Exact reviewed Embedded-Model Export Settings dialog selectors loaded from materialized
 * {@code export-settings} static verification records.
 *
 * <p>The seven selectors pin the export settings dialog owner, constructor, show/content hooks,
 * window field, window base class, and {@code JDialog} accessor. All obfuscated host names and
 * version-specific window panel descriptors are externalized in
 * {@code compatibility/cubism/verification-src/export-settings.json} and verified statically
 * against every reviewed Cubism Editor jar.</p>
 *
 * @param hostVersion the host version
 * @param dialogOwner the dialog owner
 * @param dialogConstructor the dialog constructor
 * @param dialogShow the dialog show
 * @param dialogContentBuilder the dialog content builder
 * @param dialogWindowField the dialog window field
 * @param windowClass the window class
 * @param windowJDialog the window j dialog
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

    /** Verification family name backing this profile. */
    private static final String VERIFICATION_FAMILY = "export-settings";

    /** Alias of the dialog owner class selector. */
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

    /**
     * Creates a new {@code ExportSettingsHostProfile} instance.
     *
     * @param hostVersion the host version
     * @param dialogOwner the dialog owner
     * @param dialogConstructor the dialog constructor
     * @param dialogShow the dialog show
     * @param dialogContentBuilder the dialog content builder
     * @param dialogWindowField the dialog window field
     * @param windowClass the window class
     * @param windowJDialog the window j dialog
     */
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

    /**
     * Returns every pinned selector of this profile in installer order.
     *
     * @return every pinned selector of this profile in installer order
     */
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
     * Reports whether a materialized export-settings verification record exists for a Cubism
     * version.
     *
     * @param hostVersion exact Cubism version string, or {@code null}
     * @return {@code true} only when a reviewed static verification record exists for that version
     */
    public static boolean supportsHostVersion(final String hostVersion) {
        return hostVersion != null && forReviewedVersion(hostVersion).isPresent();
    }

    /**
     * Returns the host versions whose reviewed artifacts carry an export-settings record.
     *
     * @return the host versions whose reviewed artifacts carry an export-settings record
     */
    public static List<String> supportedHostVersions() {
        return ReviewedReleaseTable.versions().stream()
                .filter(ExportSettingsHostProfile::supportsHostVersion)
                .toList();
    }

    /**
     * Resolves the reviewed export-settings selectors for a host artifact from its materialized
     * static verification record.
     *
     * @param artifact digest of the host jar actually loaded
     * @return the matching profile, or empty when the artifact is not a reviewed supported build
     * @throws NullPointerException if {@code artifact} is {@code null}
     */
    public static Optional<ExportSettingsHostProfile> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return MaterializedVerificationRecords.loadForArtifact(VERIFICATION_FAMILY, artifact)
                .map(ExportSettingsHostProfile::fromRecord);
    }

    /**
     * Resolves the reviewed export-settings selectors for a reviewed Cubism version from its
     * materialized static verification record.
     *
     * @param hostVersion exact reviewed Cubism version string
     * @return the matching profile, or empty when unsupported
     * @throws NullPointerException if {@code hostVersion} is {@code null}
     */
    public static Optional<ExportSettingsHostProfile> forReviewedVersion(final String hostVersion) {
        Objects.requireNonNull(hostVersion, "hostVersion");
        return MaterializedVerificationRecords.loadForVersion(VERIFICATION_FAMILY, hostVersion)
                .map(ExportSettingsHostProfile::fromRecord);
    }

    private static ExportSettingsHostProfile fromRecord(final MaterializedVerificationRecords.Loaded record) {
        return new ExportSettingsHostProfile(
                record.cubismVersion(),
                record.requireSelector(DIALOG_OWNER_ALIAS),
                record.requireSelector(DIALOG_CONSTRUCTOR_ALIAS),
                record.requireSelector(DIALOG_SHOW_ALIAS),
                record.requireSelector(DIALOG_CONTENT_BUILDER_ALIAS),
                record.requireSelector(DIALOG_WINDOW_FIELD_ALIAS),
                record.requireSelector(WINDOW_CLASS_ALIAS),
                record.requireSelector(WINDOW_JDIALOG_ALIAS));
    }
}
