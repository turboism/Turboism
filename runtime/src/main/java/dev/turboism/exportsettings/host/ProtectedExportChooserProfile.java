package dev.turboism.exportsettings.host;

import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.compat.MaterializedVerificationRecords;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.StaticSelector;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Exact reviewed selectors for the embedded-model exporter chooser seam loaded from materialized
 * {@code protected-export} static verification records.
 *
 * <p>All exporter owner, continuation, and chooser descriptors are externalized in
 * {@code compatibility/cubism/verification-src/protected-export.json} and statically verified
 * against every reviewed Cubism Editor jar.</p>
 *
 * @param hostVersion the host version
 * @param exporterOwner the exporter owner
 * @param exportEntry the export entry
 * @param moc3Continuation the moc3 continuation
 * @param moc3Chooser the moc3 chooser
 * @param gatedContinuation the gated continuation
 * @param gatedChooser the gated chooser
 */
public record ProtectedExportChooserProfile(
        String hostVersion,
        StaticSelector exporterOwner,
        StaticSelector exportEntry,
        StaticSelector moc3Continuation,
        StaticSelector moc3Chooser,
        StaticSelector gatedContinuation,
        StaticSelector gatedChooser) {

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

    /**
     * Creates a new {@code ProtectedExportChooserProfile} instance.
     *
     * @param hostVersion the host version
     * @param exporterOwner the exporter owner
     * @param exportEntry the export entry
     * @param moc3Continuation the moc3 continuation
     * @param moc3Chooser the moc3 chooser
     * @param gatedContinuation the gated continuation
     * @param gatedChooser the gated chooser
     */
    public ProtectedExportChooserProfile {
        hostVersion = Requirements.text(hostVersion, "hostVersion");
        exporterOwner = Objects.requireNonNull(exporterOwner, "exporterOwner");
        exportEntry = Objects.requireNonNull(exportEntry, "exportEntry");
        moc3Continuation = Objects.requireNonNull(moc3Continuation, "moc3Continuation");
        moc3Chooser = Objects.requireNonNull(moc3Chooser, "moc3Chooser");
        gatedContinuation = Objects.requireNonNull(gatedContinuation, "gatedContinuation");
        gatedChooser = Objects.requireNonNull(gatedChooser, "gatedChooser");
    }

    /**
     * Returns every pinned selector of this profile in installer order.
     *
     * @return every pinned selector of this profile in installer order
     */
    public List<StaticSelector> selectors() {
        return List.of(exporterOwner, exportEntry, moc3Continuation, moc3Chooser, gatedContinuation, gatedChooser);
    }

    /**
     * Resolves the reviewed chooser-redirect selectors for a host artifact from its materialized
     * {@code protected-export} static verification record.
     *
     * @param artifact digest of the host jar actually loaded
     * @return the matching profile, or empty when the artifact is not a reviewed build
     * @throws NullPointerException if {@code artifact} is {@code null}
     */
    public static Optional<ProtectedExportChooserProfile> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return MaterializedVerificationRecords.loadForArtifact(ADAPTER_SLICE_ID, artifact)
                .map(ProtectedExportChooserProfile::fromRecord);
    }

    /**
     * Reports whether a materialized {@code protected-export} verification record exists for a
     * Cubism version.
     *
     * @param hostVersion exact Cubism version string, or {@code null}
     * @return {@code true} only when a reviewed profile exists for that version
     */
    public static boolean supportsHostVersion(final String hostVersion) {
        return hostVersion != null && forReviewedVersion(hostVersion).isPresent();
    }

    /**
     * Resolves the reviewed chooser-redirect selectors for a reviewed Cubism version from its
     * materialized {@code protected-export} static verification record.
     *
     * @param hostVersion exact reviewed Cubism version string
     * @return the matching profile, or empty when unsupported
     * @throws NullPointerException if {@code hostVersion} is {@code null}
     */
    public static Optional<ProtectedExportChooserProfile> forReviewedVersion(final String hostVersion) {
        Objects.requireNonNull(hostVersion, "hostVersion");
        return MaterializedVerificationRecords.loadForVersion(ADAPTER_SLICE_ID, hostVersion)
                .map(ProtectedExportChooserProfile::fromRecord);
    }

    private static ProtectedExportChooserProfile fromRecord(final MaterializedVerificationRecords.Loaded record) {
        return new ProtectedExportChooserProfile(
                record.cubismVersion(),
                record.requireSelector(EXPORTER_OWNER_ALIAS),
                record.requireSelector(EXPORTER_ENTRY_ALIAS),
                record.requireSelector(MOC3_CONTINUATION_ALIAS),
                record.requireSelector(MOC3_CHOOSER_ALIAS),
                record.requireSelector(GATED_CONTINUATION_ALIAS),
                record.requireSelector(GATED_CHOOSER_ALIAS));
    }
}
