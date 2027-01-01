package dev.turboism.automesh.host;

import dev.turboism.compatibility.policy.ReviewedReleaseTable;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.compat.MaterializedVerificationRecords;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.StaticSelector;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Exact reviewed Auto Mesh Generate funnel selectors loaded from materialized {@code automesh}
 * static verification records.
 *
 * <p>All funnel owners, descriptors, and container constructor selectors are externalized in
 * {@code compatibility/cubism/verification-src/automesh.json} and statically verified against
 * every reviewed Cubism Editor jar.</p>
 *
 * @param hostVersion the host version
 * @param modelingFunnelOwner the modeling funnel owner
 * @param modelingFunnel the modeling funnel
 * @param meshEditorFunnelOwner the mesh editor funnel owner
 * @param meshEditorFunnel the mesh editor funnel
 * @param modelingDialogPanelConstructor the modeling dialog panel constructor
 * @param modelingPopupDialogConstructor the modeling popup dialog constructor
 * @param meshEditorPopupDialogConstructor the mesh editor popup dialog constructor
 */
public record AutoMeshHostProfile(
        String hostVersion,
        StaticSelector modelingFunnelOwner,
        StaticSelector modelingFunnel,
        StaticSelector meshEditorFunnelOwner,
        StaticSelector meshEditorFunnel,
        StaticSelector modelingDialogPanelConstructor,
        StaticSelector modelingPopupDialogConstructor,
        StaticSelector meshEditorPopupDialogConstructor) {

    /** Verification family name backing this profile. */
    private static final String VERIFICATION_FAMILY = "automesh";

    /** Alias of the modeling-mode funnel owner class selector. */
    public static final String MODELING_FUNNEL_OWNER_ALIAS = "cubism.automesh.funnel.modeling-mode.owner";

    /** Alias of the modeling-mode funnel method selector. */
    public static final String MODELING_FUNNEL_ALIAS = "cubism.automesh.funnel.modeling-mode.method";

    /** Alias of the mesh-editor funnel owner class selector. */
    public static final String MESH_EDITOR_FUNNEL_OWNER_ALIAS = "cubism.automesh.funnel.mesh-editor-mode.owner";

    /** Alias of the mesh-editor funnel method selector. */
    public static final String MESH_EDITOR_FUNNEL_ALIAS = "cubism.automesh.funnel.mesh-editor-mode.method";

    /** Alias of the top-toolbar dialog panel constructor selector. */
    public static final String MODELING_DIALOG_PANEL_CONSTRUCTOR_ALIAS =
            "cubism.automesh.container.modeling-dialog-panel.constructor";

    /** Alias of the modeling-mode popup dialog constructor selector. */
    public static final String MODELING_POPUP_DIALOG_CONSTRUCTOR_ALIAS =
            "cubism.automesh.container.modeling-popup-dialog.constructor";

    /** Alias of the mesh-editor popup dialog constructor selector. */
    public static final String MESH_EDITOR_POPUP_DIALOG_CONSTRUCTOR_ALIAS =
            "cubism.automesh.container.mesh-editor-popup-dialog.constructor";

    /**
     * Creates a new {@code AutoMeshHostProfile} instance.
     *
     * @param hostVersion the host version
     * @param modelingFunnelOwner the modeling funnel owner
     * @param modelingFunnel the modeling funnel
     * @param meshEditorFunnelOwner the mesh editor funnel owner
     * @param meshEditorFunnel the mesh editor funnel
     * @param modelingDialogPanelConstructor the modeling dialog panel constructor
     * @param modelingPopupDialogConstructor the modeling popup dialog constructor
     * @param meshEditorPopupDialogConstructor the mesh editor popup dialog constructor
     */
    public AutoMeshHostProfile {
        hostVersion = Requirements.text(hostVersion, "hostVersion");
        modelingFunnelOwner = Objects.requireNonNull(modelingFunnelOwner, "modelingFunnelOwner");
        modelingFunnel = Objects.requireNonNull(modelingFunnel, "modelingFunnel");
        meshEditorFunnelOwner = Objects.requireNonNull(meshEditorFunnelOwner, "meshEditorFunnelOwner");
        meshEditorFunnel = Objects.requireNonNull(meshEditorFunnel, "meshEditorFunnel");
        modelingDialogPanelConstructor =
                Objects.requireNonNull(modelingDialogPanelConstructor, "modelingDialogPanelConstructor");
        modelingPopupDialogConstructor =
                Objects.requireNonNull(modelingPopupDialogConstructor, "modelingPopupDialogConstructor");
        meshEditorPopupDialogConstructor =
                Objects.requireNonNull(meshEditorPopupDialogConstructor, "meshEditorPopupDialogConstructor");
    }

    /** @return every pinned selector of this profile in installer order */
    public List<StaticSelector> selectors() {
        return List.of(
                modelingFunnelOwner,
                modelingFunnel,
                meshEditorFunnelOwner,
                meshEditorFunnel,
                modelingDialogPanelConstructor,
                modelingPopupDialogConstructor,
                meshEditorPopupDialogConstructor);
    }

    /**
     * Returns the container constructor selector of one container.
     *
     * @param container the container to resolve
     * @return the exact constructor selector this profile pins for that container
     */
    public StaticSelector containerConstructor(final AutoMeshContainer container) {
        return switch (Objects.requireNonNull(container, "container")) {
            case MODELING_DIALOG_PANEL -> modelingDialogPanelConstructor;
            case MODELING_POPUP_DIALOG -> modelingPopupDialogConstructor;
            case MESH_EDITOR_POPUP_DIALOG -> meshEditorPopupDialogConstructor;
        };
    }

    /** @return the host versions whose reviewed artifacts carry an Auto Mesh funnel profile */
    public static List<String> supportedHostVersions() {
        return ReviewedReleaseTable.versions();
    }

    /**
     * Resolves the reviewed funnel selectors for a host artifact from its materialized static
     * verification record.
     *
     * @param artifact digest of the host jar actually loaded
     * @return the matching profile, or empty when the artifact is not a reviewed build
     * @throws NullPointerException if {@code artifact} is {@code null}
     */
    public static Optional<AutoMeshHostProfile> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return MaterializedVerificationRecords.loadForArtifact(VERIFICATION_FAMILY, artifact)
                .map(AutoMeshHostProfile::fromRecord);
    }

    /**
     * Resolves the reviewed funnel selectors for a reviewed Cubism version from its materialized
     * static verification record.
     *
     * @param hostVersion exact reviewed Cubism version string
     * @return the matching profile, or empty when the version is not reviewed
     * @throws NullPointerException if {@code hostVersion} is {@code null}
     */
    public static Optional<AutoMeshHostProfile> forReviewedVersion(final String hostVersion) {
        Objects.requireNonNull(hostVersion, "hostVersion");
        return MaterializedVerificationRecords.loadForVersion(VERIFICATION_FAMILY, hostVersion)
                .map(AutoMeshHostProfile::fromRecord);
    }

    private static AutoMeshHostProfile fromRecord(final MaterializedVerificationRecords.Loaded record) {
        return new AutoMeshHostProfile(
                record.cubismVersion(),
                record.requireSelector(MODELING_FUNNEL_OWNER_ALIAS),
                record.requireSelector(MODELING_FUNNEL_ALIAS),
                record.requireSelector(MESH_EDITOR_FUNNEL_OWNER_ALIAS),
                record.requireSelector(MESH_EDITOR_FUNNEL_ALIAS),
                record.requireSelector(MODELING_DIALOG_PANEL_CONSTRUCTOR_ALIAS),
                record.requireSelector(MODELING_POPUP_DIALOG_CONSTRUCTOR_ALIAS),
                record.requireSelector(MESH_EDITOR_POPUP_DIALOG_CONSTRUCTOR_ALIAS));
    }
}
