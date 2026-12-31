package dev.turboism.mapping.verification;

import dev.turboism.mapping.verification.selector.CorePublicApiSelectorContract;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Registry of reviewed Cubism slice descriptors.
 */
public final class SliceRegistry {

    /** Auto-backup slice descriptor. */
    public static final SliceDescriptor AUTO_BACKUP = new SliceDescriptor(
            AutoBackupVerificationManifest.ADAPTER_SLICE_ID, AutoBackupVerificationManifest::forArtifact);

    /** Bounding-box overlay button slice descriptor. */
    public static final SliceDescriptor BOUNDING_BOX_OVERLAY_BUTTON = new SliceDescriptor(
            BoundingBoxOverlayButtonVerificationManifest.ADAPTER_SLICE_ID,
            BoundingBoxOverlayButtonVerificationManifest::forArtifact);

    /** Modeling-canvas overlay rendering and pointer dispatch slice descriptor. */
    public static final SliceDescriptor CANVAS_OVERLAY = new SliceDescriptor(
            CanvasOverlayVerificationManifest.ADAPTER_SLICE_ID, CanvasOverlayVerificationManifest::forArtifact);

    /** Clip-mask slice descriptor. */
    public static final SliceDescriptor CLIP_MASK = new SliceDescriptor(
            ClipMaskVerificationManifest.ADAPTER_SLICE_ID, ClipMaskVerificationManifest::forArtifact);

    /** Control appearance slice descriptor. */
    public static final SliceDescriptor CONTROL_APPEARANCE = new SliceDescriptor(
            ControlAppearanceVerificationManifest.ADAPTER_SLICE_ID, ControlAppearanceVerificationManifest::forArtifact);

    /** Cubism Core public-API read slice descriptor. */
    public static final SliceDescriptor CORE_PUBLIC_API = new SliceDescriptor(
            CorePublicApiSelectorContract.ADAPTER_SLICE_ID,
            artifact ->
                    CorePublicApiVerificationManifest.require(CorePublicApiVerificationManifest.profileFor(artifact)));

    /** Deformer lifecycle slice descriptor. */
    public static final SliceDescriptor DEFORMER_LIFECYCLE = new SliceDescriptor(
            DeformerLifecycleVerificationManifest.ADAPTER_SLICE_ID, DeformerLifecycleVerificationManifest::forArtifact);

    /** Typed Editor animation command slice descriptor. */
    public static final SliceDescriptor EDITOR_COMMAND_ANIMATION = new SliceDescriptor(
            EditorCommandAnimationVerificationManifest.ADAPTER_SLICE_ID,
            EditorCommandAnimationVerificationManifest::forArtifact);

    /** Typed Editor model export command slice descriptor. */
    public static final SliceDescriptor EDITOR_COMMAND_EXPORT = new SliceDescriptor(
            EditorCommandExportVerificationManifest.ADAPTER_SLICE_ID,
            EditorCommandExportVerificationManifest::forArtifact);

    /** Typed Editor extended Wave 2/3 parameterized command slice descriptor. */
    public static final SliceDescriptor EDITOR_COMMAND_EXTENDED = new SliceDescriptor(
            EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
            EditorCommandExtendedVerificationManifest::forArtifact);

    /** Typed Editor modeling command slice descriptor. */
    public static final SliceDescriptor EDITOR_COMMAND_MODELING = new SliceDescriptor(
            EditorCommandModelingVerificationManifest.ADAPTER_SLICE_ID,
            EditorCommandModelingVerificationManifest::forArtifact);

    /** Typed Editor file-command slice descriptor. */
    public static final SliceDescriptor EDITOR_FILE_COMMANDS = new SliceDescriptor(
            EditorFileCommandsVerificationManifest.ADAPTER_SLICE_ID,
            EditorFileCommandsVerificationManifest::forArtifact);

    /** External-application WebSocket integration slice descriptor. */
    public static final SliceDescriptor EXTERNAL_APP_INTEGRATION = new SliceDescriptor(
            ExternalAppIntegrationVerificationManifest.ADAPTER_SLICE_ID,
            ExternalAppIntegrationVerificationManifest::forArtifact);

    /** Editor model slice descriptor. */
    public static final SliceDescriptor EDITOR_MODEL = new SliceDescriptor(
            EditorModelVerificationManifest.ADAPTER_SLICE_ID,
            EditorModelVerificationManifest::forArtifact,
            EditorModelRuntimeScope::runtimeScopeFor);

    /** Native Model Template slice descriptor. */
    public static final SliceDescriptor EDITOR_MODEL_TEMPLATE = new SliceDescriptor(
            EditorModelTemplateVerificationManifest.ADAPTER_SLICE_ID,
            EditorModelTemplateVerificationManifest::forArtifact);

    /** Embedded panel slice descriptor. */
    public static final SliceDescriptor EMBEDDED_PANEL = new SliceDescriptor(
            EmbeddedPanelVerificationManifest.ADAPTER_SLICE_ID, EmbeddedPanelVerificationManifest::forArtifact);

    /** Host conflict-polygon diagnostics slice descriptor. */
    public static final SliceDescriptor HOST_CONFLICT_POLYGONS = new SliceDescriptor(
            HostConflictPolygonsVerificationManifest.ADAPTER_SLICE_ID,
            HostConflictPolygonsVerificationManifest::forArtifact);

    /** Main toolbar slice descriptor. */
    public static final SliceDescriptor MAIN_TOOLBAR = new SliceDescriptor(
            MainToolbarVerificationManifest.ADAPTER_SLICE_ID, MainToolbarVerificationManifest::forArtifact);

    /** Modeling-view solo mode slice descriptor. */
    public static final SliceDescriptor MODELING_SOLO = new SliceDescriptor(
            ModelingSoloVerificationManifest.ADAPTER_SLICE_ID, ModelingSoloVerificationManifest::forArtifact);

    /** Modeling-view temporary snapshot slice descriptor. */
    public static final SliceDescriptor MODELING_TEMP_SNAPSHOT = new SliceDescriptor(
            ModelingTempSnapshotVerificationManifest.ADAPTER_SLICE_ID,
            ModelingTempSnapshotVerificationManifest::forArtifact);

    /** Project workspace slice descriptor. */
    public static final SliceDescriptor PROJECT_WORKSPACE = new SliceDescriptor(
            ProjectWorkspaceVerificationManifest.ADAPTER_SLICE_ID, ProjectWorkspaceVerificationManifest::forArtifact);

    /** Protected export orchestration slice descriptor. */
    public static final SliceDescriptor PROTECTED_EXPORT = new SliceDescriptor(
            ProtectedExportVerificationManifest.ADAPTER_SLICE_ID, ProtectedExportVerificationManifest::forArtifact);

    /** Headless shape copy/paste slice descriptor. */
    public static final SliceDescriptor SHAPE_COPY_PASTE = new SliceDescriptor(
            ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_3, ShapeCopyPasteVerificationManifest::forArtifact);

    /** Native deformation brush settings slice descriptor. */
    public static final SliceDescriptor DEFORM_BRUSH = new SliceDescriptor(
            DeformBrushVerificationManifest.ADAPTER_SLICE_ID_V5_3_04, DeformBrushVerificationManifest::forArtifact);

    /** Status bar slice descriptor. */
    public static final SliceDescriptor STATUS_BAR = new SliceDescriptor(
            StatusBarVerificationManifest.ADAPTER_SLICE_ID, StatusBarVerificationManifest::forArtifact);

    /** Modeling-view temporary snapshot slice descriptor. */
    public static final SliceDescriptor TEMP_SNAPSHOT = new SliceDescriptor(
            TempSnapshotVerificationManifest.ADAPTER_SLICE_ID, TempSnapshotVerificationManifest::forArtifact);

    /** Top menu slice descriptor. */
    public static final SliceDescriptor TOP_MENU =
            new SliceDescriptor(TopMenuVerificationManifest.ADAPTER_SLICE_ID, TopMenuVerificationManifest::forArtifact);

    /** Workspace control slice descriptor. */
    public static final SliceDescriptor WORKSPACE_CONTROL =
            new SliceDescriptor("adapter.workspace.control.v5_3", WorkspaceControlVerificationManifest::forArtifact);

    private static final List<SliceDescriptor> ALL = List.of(
            AUTO_BACKUP,
            BOUNDING_BOX_OVERLAY_BUTTON,
            CANVAS_OVERLAY,
            CLIP_MASK,
            CONTROL_APPEARANCE,
            CORE_PUBLIC_API,
            DEFORM_BRUSH,
            DEFORMER_LIFECYCLE,
            EDITOR_COMMAND_ANIMATION,
            EDITOR_COMMAND_EXPORT,
            EDITOR_COMMAND_EXTENDED,
            EDITOR_COMMAND_MODELING,
            EDITOR_FILE_COMMANDS,
            EDITOR_MODEL,
            EDITOR_MODEL_TEMPLATE,
            EMBEDDED_PANEL,
            EXTERNAL_APP_INTEGRATION,
            HOST_CONFLICT_POLYGONS,
            MAIN_TOOLBAR,
            MODELING_SOLO,
            MODELING_TEMP_SNAPSHOT,
            PROJECT_WORKSPACE,
            PROTECTED_EXPORT,
            SHAPE_COPY_PASTE,
            STATUS_BAR,
            TEMP_SNAPSHOT,
            TOP_MENU,
            WORKSPACE_CONTROL);

    private SliceRegistry() {}

    /**
     * Resolves the Core profile from its reviewed digest, not an Editor release label.
     * Byte-identical Core artifacts intentionally share a profile.
     *
     * @param artifact exact Core artifact
     * @return reviewed Core profile
     * @throws IOException if the artifact cannot be read
     */
    public static String corePublicApiProfileForArtifact(final Path artifact) throws IOException {
        return CorePublicApiVerificationManifest.profileFor(HostArtifactDigest.cached(artifact));
    }

    /**
     * Selects a Core profile explicitly without relaxing record, artifact or attestation checks.
     *
     * @param profile reviewed Core profile
     * @return the generic factory pinned to that profile
     * @throws IllegalArgumentException if the profile is unsupported
     */
    public static SliceResolverFactory corePublicApiForProfile(final String profile) {
        final var manifest = CorePublicApiVerificationManifest.require(profile);
        return new SliceDescriptor(CorePublicApiSelectorContract.ADAPTER_SLICE_ID, ignored -> manifest)
                .resolverFactory();
    }

    /**
     * Returns an unmodifiable list of all registered slice descriptors.
     *
     * @return all registered slice descriptors
     */
    public static List<SliceDescriptor> all() {
        return ALL;
    }

    /**
     * Finds a registered slice descriptor by its slice identifier.
     *
     * @param sliceId slice identifier
     * @return optional containing the matching descriptor, or empty
     */
    public static Optional<SliceDescriptor> find(final String sliceId) {
        Objects.requireNonNull(sliceId, "sliceId");
        for (final SliceDescriptor descriptor : ALL) {
            if (descriptor.sliceId().equals(sliceId)) {
                return Optional.of(descriptor);
            }
        }
        return Optional.empty();
    }
}
