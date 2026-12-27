package dev.turboism.exportsettings;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.adapter.cubism.profile.CubismExportHostProfile;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.StaticSelector;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Exact reviewed selectors for the embedded-model exporter chooser seam.
 *
 * <p>Pinned from classfile observation of {@code com/live2d/cubism/doc/model/exporter/b}: the
 * continuation methods {@code b} and {@code c} each invoke one private chooser once. The
 * installer refuses mismatched tuples, and the transformer fails closed on cardinality drift.</p>
 *
 * <p>Reviewed builds take one of three abstract window panels: {@code com/live2d/ui/window/Y}
 * before 5.0.03, {@code com/live2d/ui/window/X} from 5.0.03 through 5.2.03, and
 * {@code com/live2d/ui/window/V} from 5.3.00 onward. The {@code protected-export} target-class
 * table states the panel per release, so the chooser descriptors follow reviewed bytes.
 * Only releases that carry a protected-export record are admitted.</p>
 */
public record ProtectedExportChooserProfile(
        String hostVersion,
        StaticSelector exporterOwner,
        StaticSelector exportEntry,
        StaticSelector moc3Continuation,
        StaticSelector moc3Chooser,
        StaticSelector gatedContinuation,
        StaticSelector gatedChooser) {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_EXPORT_ENTRY_METHOD = hostSymbol("exportEntryMethod");

    private static final String HOST_GATED_CHOOSER_METHOD = hostSymbol("gatedChooserMethod");

    private static final String HOST_GATED_CONTINUATION_METHOD = hostSymbol("gatedContinuationMethod");
    private static final String HOST_MOC3_CHOOSER_METHOD = hostSymbol("moc3ChooserMethod");
    private static final String HOST_MOC3_CONTINUATION_METHOD = hostSymbol("moc3ContinuationMethod");
    /** Catalog slice key the chooser-redirect contract is admitted under. */
    public static final String ADAPTER_SLICE_ID = "protected-export";

    /** Capability id the chooser-redirect record declares for its orchestration seam. */
    public static final String CAPABILITY_ID = "cubism.protected-export.orchestration";

    /** Alias of the exporter owner class selector. */
    public static final String EXPORTER_OWNER_ALIAS = "cubism.protected-export.exporter.owner";
    /** Alias of the exporter entry method selector. */
    public static final String EXPORTER_ENTRY_ALIAS = "cubism.protected-export.exporter.entry";
    /** Alias of the moc3 export continuation selector. */
    public static final String MOC3_CONTINUATION_ALIAS = "cubism.protected-export.exporter.moc3-continuation";
    /** Alias of the moc3 chooser selector. */
    public static final String MOC3_CHOOSER_ALIAS = "cubism.protected-export.exporter.moc3-chooser";
    /** Alias of the save-gated export continuation selector. */
    public static final String GATED_CONTINUATION_ALIAS = "cubism.protected-export.exporter.gated-continuation";
    /** Alias of the save-gated chooser selector. */
    public static final String GATED_CHOOSER_ALIAS = "cubism.protected-export.exporter.gated-chooser";

    private static final int ACCESS_PUBLIC = 0x0001;
    private static final int ACCESS_PRIVATE = 0x0002;
    private static final int FORBID_STATIC = StaticSelector.ACCESS_STATIC;

    private static final String EXPORTER = CubismExportHostProfile.CHOOSER_EXPORTER;
    private static final String MODEL_SOURCE = CubismExportHostProfile.SETTINGS_MODEL_SOURCE;

    /** Target-class table stating the reviewed window panel and callback contract of every release. */
    private static final String TABLE = "protected-export";

    /** Table value id naming the abstract window panel the chooser signatures carry. */
    private static final String WINDOW_PANEL_VALUE = "windowPanel";

    /** Table value id naming the Kotlin Function interface the continuation signatures carry. */
    private static final String EXPORT_CALLBACK_VALUE = "exportCallback";

    private static final Map<HostArtifactDigest, ProtectedExportChooserProfile> BY_ARTIFACT = buildProfilesByArtifact();

    private static ProtectedExportChooserProfile reviewedProfile(
            final String hostVersion,
            final String windowPanel,
            final String exportCallback,
            final String mappingIdPrefix) {
        return new ProtectedExportChooserProfile(
                hostVersion,
                new StaticSelector(
                        mappingIdPrefix + "exporter_owner",
                        EXPORTER_OWNER_ALIAS,
                        StaticSelector.Kind.CLASS,
                        EXPORTER,
                        "",
                        "",
                        0,
                        0),
                new StaticSelector(
                        mappingIdPrefix + "exporter_entry",
                        EXPORTER_ENTRY_ALIAS,
                        StaticSelector.Kind.METHOD,
                        EXPORTER,
                        HOST_EXPORT_ENTRY_METHOD,
                        "(" + descriptor(windowPanel) + descriptor(MODEL_SOURCE) + descriptor(exportCallback) + ")V",
                        ACCESS_PUBLIC,
                        FORBID_STATIC),
                new StaticSelector(
                        mappingIdPrefix + "exporter_moc3_continuation",
                        MOC3_CONTINUATION_ALIAS,
                        StaticSelector.Kind.METHOD,
                        EXPORTER,
                        HOST_MOC3_CONTINUATION_METHOD,
                        "(" + descriptor(windowPanel) + descriptor(MODEL_SOURCE) + descriptor(exportCallback) + ")Z",
                        ACCESS_PRIVATE,
                        FORBID_STATIC),
                new StaticSelector(
                        mappingIdPrefix + "exporter_moc3_chooser",
                        MOC3_CHOOSER_ALIAS,
                        StaticSelector.Kind.METHOD,
                        EXPORTER,
                        HOST_MOC3_CHOOSER_METHOD,
                        "(" + descriptor(windowPanel) + "Ljava/lang/String;)Ljava/io/File;",
                        ACCESS_PRIVATE,
                        FORBID_STATIC),
                new StaticSelector(
                        mappingIdPrefix + "exporter_gated_continuation",
                        GATED_CONTINUATION_ALIAS,
                        StaticSelector.Kind.METHOD,
                        EXPORTER,
                        HOST_GATED_CONTINUATION_METHOD,
                        "(" + descriptor(windowPanel) + descriptor(MODEL_SOURCE) + descriptor(exportCallback) + ")Z",
                        ACCESS_PRIVATE,
                        FORBID_STATIC),
                new StaticSelector(
                        mappingIdPrefix + "exporter_gated_chooser",
                        GATED_CHOOSER_ALIAS,
                        StaticSelector.Kind.METHOD,
                        EXPORTER,
                        HOST_GATED_CHOOSER_METHOD,
                        "(Ljava/lang/String;Z" + descriptor(windowPanel) + ")Ljava/io/File;",
                        ACCESS_PRIVATE,
                        FORBID_STATIC));
    }

    public ProtectedExportChooserProfile {
        hostVersion = Requirements.text(hostVersion, "hostVersion");
        exporterOwner = Objects.requireNonNull(exporterOwner, "exporterOwner");
        exportEntry = Objects.requireNonNull(exportEntry, "exportEntry");
        moc3Continuation = Objects.requireNonNull(moc3Continuation, "moc3Continuation");
        moc3Chooser = Objects.requireNonNull(moc3Chooser, "moc3Chooser");
        gatedContinuation = Objects.requireNonNull(gatedContinuation, "gatedContinuation");
        gatedChooser = Objects.requireNonNull(gatedChooser, "gatedChooser");
    }

    /** @return every pinned selector of this profile in installer order */
    public List<StaticSelector> selectors() {
        return List.of(exporterOwner, exportEntry, moc3Continuation, moc3Chooser, gatedContinuation, gatedChooser);
    }

    /**
     * Resolves the reviewed chooser-redirect selectors for a host artifact.
     *
     * <p>Only the exact reviewed builds carrying a protected-export record are recognised. Any other
     * artifact yields empty, so an unreviewed or unexpectedly replaced host never receives the
     * transformer.</p>
     */
    public static Optional<ProtectedExportChooserProfile> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return Optional.ofNullable(BY_ARTIFACT.get(artifact));
    }

    /**
     * Reports whether the reviewed table carries a chooser-redirect profile for a
     * Cubism version. Profile presence is the whole admission rule, so callers must
     * not restate the version window as a range.
     *
     * @param hostVersion exact Cubism version string, or {@code null}
     * @return {@code true} only when a reviewed profile exists for that version
     */
    public static boolean supportsHostVersion(final String hostVersion) {
        return hostVersion != null && forReviewedVersion(hostVersion).isPresent();
    }

    /**
     * Resolves the reviewed chooser-redirect selectors for a reviewed Cubism version.
     *
     * <p>The {@code protected-export} table states the window panel each release carries, so the
     * chooser descriptors follow the reviewed bytes rather than a Java version range. Admission
     * stays on the export-settings review window, which is the record that authorizes this
     * chooser seam.</p>
     *
     * @param hostVersion exact reviewed Cubism version string
     * @return the matching profile, or empty when unsupported
     * @throws NullPointerException if {@code hostVersion} is {@code null}
     */
    public static Optional<ProtectedExportChooserProfile> forReviewedVersion(final String hostVersion) {
        Objects.requireNonNull(hostVersion, "hostVersion");
        if (!ExportSettingsHostProfile.supportsHostVersion(hostVersion)) {
            return Optional.empty();
        }
        return Optional.of(reviewedProfile(
                hostVersion,
                TargetClassTable.value(TABLE, hostVersion, WINDOW_PANEL_VALUE),
                TargetClassTable.value(TABLE, hostVersion, EXPORT_CALLBACK_VALUE),
                "cubism.mapping.v" + hostVersion.replace(".", "") + ".protected_export."));
    }

    private static Map<HostArtifactDigest, ProtectedExportChooserProfile> buildProfilesByArtifact() {
        final Map<HostArtifactDigest, ProtectedExportChooserProfile> profiles = new LinkedHashMap<>();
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
