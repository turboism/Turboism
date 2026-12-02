package dev.turboism.automesh.host;

import dev.turboism.compatibility.policy.ReviewedReleaseTable;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.ReviewedResourceTable;
import dev.turboism.mapping.verification.StaticSelector;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Exact reviewed Auto Mesh Generate funnel selectors for every supported Cubism artifact.
 *
 * <p>The four funnel members pin {@code AutoMeshUtil.updateMeshFromInspector_inModelingMode} and
 * {@code AutoMeshUtil_InMeshEditor.updateMeshFromInspector_inMeshEditorMode}. The guard refuses any
 * host whose funnel mismatches its tuple, and the transformer fails closed on unexpected method
 * cardinality.</p>
 *
 * <p>The funnel package and both method names stay identical across all reviewed builds. Builds
 * that predate the undo-group funnel pass the extension list only; later builds also pass
 * {@code GroupUndo} and {@code Function0}. Each artifact keeps its own mapping identities.</p>
 *
 * <p>Three container constructor selectors anchor each profile because every reviewed build
 * declares one public {@code (CECompletePack)V} constructor per container, whereas private panel
 * fields changed generic ownership between 5.2.03 and 5.3.00.</p>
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

    private static final int ACCESS_PUBLIC = StaticSelector.ACCESS_PUBLIC;

    /** Reviewed table that scopes the funnel and container owners of every build. */
    private static final String FUNNEL_TABLE = "automesh-funnel";

    /** Table value naming the modeling-mode funnel owner. */
    private static final String FUNNEL_OWNER_ID = "funnelOwner";

    /** Table value naming the modeling-mode funnel member. */
    private static final String MODELING_FUNNEL_NAME_ID = "modelingFunnelName";

    /** Table value naming the mesh-editor funnel owner. */
    private static final String MESH_EDITOR_FUNNEL_OWNER_ID = "meshEditorFunnelOwner";

    /** Table value naming the mesh-editor funnel member. */
    private static final String MESH_EDITOR_FUNNEL_NAME_ID = "meshEditorFunnelName";

    /** Table value naming the pack parameter type shared by every funnel. */
    private static final String COMPLETE_PACK_TYPE_ID = "completePackType";

    /** Table value naming the UI event parameter type shared by every funnel. */
    private static final String EVENT_TYPE_ID = "eventType";

    /** Table value naming the mesh-target list parameter type shared by every funnel. */
    private static final String MESH_LIST_TYPE_ID = "meshListType";

    /** Table value naming the undo-group parameter type of the grouped modeling funnel. */
    private static final String UNDO_GROUP_TYPE_ID = "undoGroupType";

    /** Table value naming the completion-callback parameter type of the grouped funnel. */
    private static final String COMPLETION_CALLBACK_TYPE_ID = "completionCallbackType";

    /** Table value naming the top-toolbar dialog panel owner. */
    private static final String MODELING_DIALOG_PANEL_ID = "modelingDialogPanelOwner";

    /** Table value naming the modeling-mode popup dialog owner. */
    private static final String MODELING_POPUP_DIALOG_ID = "modelingPopupDialogOwner";

    /** Table value naming the mesh-editor popup dialog owner. */
    private static final String MESH_EDITOR_POPUP_DIALOG_ID = "meshEditorPopupDialogOwner";

    /** Table value naming the only container constructor every build declares. */
    private static final String CONTAINER_CONSTRUCTOR_DESCRIPTOR_ID = "containerConstructorDescriptor";

    /** Table flag stating the funnel takes the undo group and completion callback. */
    private static final String UNDO_GROUP_FLAG = "includesUndoGroup";

    /** Reviewed versions the funnel table declares. */
    private static final Set<String> REVIEWED_VERSIONS =
            ReviewedResourceTable.load(FUNNEL_TABLE).keySet();

    /** Opening token of a JVM method descriptor. */
    private static final String DESCRIPTOR_PREFIX = "(";

    /** Closing token of a JVM method descriptor, stating the void return. */
    private static final String DESCRIPTOR_SUFFIX = ")V";

    /** Exact artifact-to-profile table derived from {@link ReviewedHostArtifacts#all()}. */
    private static final Map<HostArtifactDigest, AutoMeshHostProfile> BY_ARTIFACT = buildProfilesByArtifact();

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
     * Resolves the reviewed funnel selectors for a host artifact.
     *
     * @param artifact digest of the host jar actually loaded
     * @return the matching profile, or empty when the artifact is not a reviewed build
     * @throws NullPointerException if {@code artifact} is {@code null}
     */
    public static Optional<AutoMeshHostProfile> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return Optional.ofNullable(BY_ARTIFACT.get(artifact));
    }

    /**
     * Resolves the reviewed funnel selectors for a reviewed Cubism version.
     *
     * @param hostVersion exact reviewed Cubism version string
     * @return the matching profile, or empty when the version is not reviewed
     * @throws NullPointerException if {@code hostVersion} is {@code null}
     */
    public static Optional<AutoMeshHostProfile> forReviewedVersion(final String hostVersion) {
        Objects.requireNonNull(hostVersion, "hostVersion");
        if (!REVIEWED_VERSIONS.contains(hostVersion)) return Optional.empty();
        return Optional.of(
                reviewedProfile(hostVersion, "cubism.mapping.v" + hostVersion.replace('.', '_') + ".automesh."));
    }

    /**
     * Builds the modeling-mode funnel descriptor the table declares for one version.
     *
     * <p>The {@code includesUndoGroup} flag decides whether the caller also passes the undo group
     * it began and the completion callback it runs after the mesh update.</p>
     */
    private static String modelingFunnelDescriptor(final String hostVersion) {
        final String parameters = value(hostVersion, COMPLETE_PACK_TYPE_ID)
                + value(hostVersion, EVENT_TYPE_ID)
                + value(hostVersion, MESH_LIST_TYPE_ID);
        final String grouped = ReviewedResourceTable.flag(FUNNEL_TABLE, hostVersion, UNDO_GROUP_FLAG)
                ? value(hostVersion, UNDO_GROUP_TYPE_ID) + value(hostVersion, COMPLETION_CALLBACK_TYPE_ID)
                : "";
        return DESCRIPTOR_PREFIX + parameters + grouped + DESCRIPTOR_SUFFIX;
    }

    private static String value(final String hostVersion, final String id) {
        return ReviewedResourceTable.value(FUNNEL_TABLE, hostVersion, id);
    }

    /**
     * Builds the mesh-editor funnel descriptor: pack, event and the mesh targets, and nothing else.
     */
    private static String meshEditorFunnelDescriptor(final String hostVersion) {
        return DESCRIPTOR_PREFIX
                + value(hostVersion, COMPLETE_PACK_TYPE_ID)
                + value(hostVersion, EVENT_TYPE_ID)
                + value(hostVersion, MESH_LIST_TYPE_ID)
                + DESCRIPTOR_SUFFIX;
    }

    private static Map<HostArtifactDigest, AutoMeshHostProfile> buildProfilesByArtifact() {
        final Map<HostArtifactDigest, AutoMeshHostProfile> profiles = new LinkedHashMap<>();
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version = ReviewedHostArtifacts.cubismVersionOf(artifact)
                    .orElseThrow(() -> new IllegalStateException("Missing Cubism version for reviewed artifact"));
            final AutoMeshHostProfile profile = forReviewedVersion(version)
                    .orElseThrow(() -> new IllegalStateException("Unsupported reviewed AutoMesh version: " + version));
            profiles.put(artifact, profile);
        }
        return Map.copyOf(profiles);
    }

    private static AutoMeshHostProfile reviewedProfile(final String hostVersion, final String mappingIdPrefix) {
        final String funnelOwner = value(hostVersion, FUNNEL_OWNER_ID);
        final String modelingFunnelName = value(hostVersion, MODELING_FUNNEL_NAME_ID);
        final String meshEditorFunnelOwner = value(hostVersion, MESH_EDITOR_FUNNEL_OWNER_ID);
        final String meshEditorFunnelName = value(hostVersion, MESH_EDITOR_FUNNEL_NAME_ID);
        return new AutoMeshHostProfile(
                hostVersion,
                StaticSelector.classSelector(
                        mappingIdPrefix + "modeling_mode_owner", MODELING_FUNNEL_OWNER_ALIAS, funnelOwner),
                StaticSelector.method(
                        mappingIdPrefix + "modeling_mode_funnel",
                        MODELING_FUNNEL_ALIAS,
                        funnelOwner,
                        modelingFunnelName,
                        modelingFunnelDescriptor(hostVersion),
                        ACCESS_PUBLIC),
                StaticSelector.classSelector(
                        mappingIdPrefix + "mesh_editor_mode_owner",
                        MESH_EDITOR_FUNNEL_OWNER_ALIAS,
                        meshEditorFunnelOwner),
                StaticSelector.method(
                        mappingIdPrefix + "mesh_editor_mode_funnel",
                        MESH_EDITOR_FUNNEL_ALIAS,
                        meshEditorFunnelOwner,
                        meshEditorFunnelName,
                        meshEditorFunnelDescriptor(hostVersion),
                        ACCESS_PUBLIC),
                containerConstructor(
                        mappingIdPrefix + "modeling_dialog_panel_constructor",
                        MODELING_DIALOG_PANEL_CONSTRUCTOR_ALIAS,
                        hostVersion,
                        MODELING_DIALOG_PANEL_ID),
                containerConstructor(
                        mappingIdPrefix + "modeling_popup_dialog_constructor",
                        MODELING_POPUP_DIALOG_CONSTRUCTOR_ALIAS,
                        hostVersion,
                        MODELING_POPUP_DIALOG_ID),
                containerConstructor(
                        mappingIdPrefix + "mesh_editor_popup_dialog_constructor",
                        MESH_EDITOR_POPUP_DIALOG_CONSTRUCTOR_ALIAS,
                        hostVersion,
                        MESH_EDITOR_POPUP_DIALOG_ID));
    }

    /**
     * Builds the constructor selector of one container.
     *
     * <p>The constructor every reviewed build declares takes the complete pack and nothing else,
     * so the table states that single descriptor once per row.</p>
     */
    private static StaticSelector containerConstructor(
            final String mappingId, final String alias, final String hostVersion, final String ownerId) {
        return new StaticSelector(
                mappingId,
                alias,
                StaticSelector.Kind.CONSTRUCTOR,
                value(hostVersion, ownerId),
                "<init>",
                value(hostVersion, CONTAINER_CONSTRUCTOR_DESCRIPTOR_ID),
                ACCESS_PUBLIC,
                StaticSelector.ACCESS_STATIC);
    }
}
