package dev.turboism.adapter.cubism.service.read;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.CubismReadPermissionGate;
import dev.turboism.adapter.cubism.workspace.ClipMaskReadAdapter;
import dev.turboism.adapter.cubism.workspace.ProjectWorkspaceAdapter;
import dev.turboism.adapter.cubism.workspace.RenderStatusAdapter;
import dev.turboism.adapter.ui.ThemeStatusAdapter;
import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import dev.turboism.internal.Requirements;
import dev.turboism.sdk.cubism.ArtMeshSnapshot;
import dev.turboism.sdk.cubism.ClipMaskSnapshot;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DeformerSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelObjectSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ParameterSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.PsdDocumentSnapshot;
import dev.turboism.sdk.cubism.RenderStatusSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.TextureAtlasSnapshot;
import dev.turboism.sdk.cubism.WorkspaceSnapshot;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.theme.ThemeStatusSnapshot;
import dev.turboism.ui.surface.BoundedKeyedStore;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Runtime implementation of the SDK read-service aggregation surface. It
 * composes the base facade with supplemental and host-specific adapter sources
 * for selected read families.
 */
public final class CubismReadCapabilityServiceImpl implements CubismReadCapabilityService {

    private static final int MAX_DIAGNOSTICS = 64;

    private final CubismFacade facade;
    private final M12ReadSnapshotSource m12Source;
    private final ThemeStatusAdapter themeStatusAdapter;
    private final RenderStatusAdapter renderStatusAdapter;
    private final ProjectWorkspaceAdapter projectWorkspaceAdapter;
    private final ClipMaskReadAdapter clipMaskReadAdapter;
    private final String ownerPluginId;
    private final CubismReadPermissionGate permissionGate;
    private final BooleanSupplier scopeActive;

    private final BoundedKeyedStore<String, SafeModeDiagnostic> themeStatusDiagnostics =
            new BoundedKeyedStore<>(MAX_DIAGNOSTICS);
    private final BoundedKeyedStore<String, SafeModeDiagnostic> renderStatusDiagnostics =
            new BoundedKeyedStore<>(MAX_DIAGNOSTICS);
    private final BoundedKeyedStore<String, SafeModeDiagnostic> projectWorkspaceDiagnostics =
            new BoundedKeyedStore<>(MAX_DIAGNOSTICS);
    private final BoundedKeyedStore<String, SafeModeDiagnostic> clipMaskDiagnostics =
            new BoundedKeyedStore<>(MAX_DIAGNOSTICS);

    /**
     * Creates a new {@code CubismReadCapabilityServiceImpl} instance.
     *
     * @param facade the facade
     * @param m12Source the m12 source
     * @param themeStatusAdapter the theme status adapter
     * @param renderStatusAdapter the render status adapter
     * @param projectWorkspaceAdapter the project workspace adapter
     * @param clipMaskReadAdapter the clip mask read adapter
     * @param ownerPluginId the owner plugin id
     * @param permissionGate the permission gate
     */
    public CubismReadCapabilityServiceImpl(
            final CubismFacade facade,
            final M12ReadSnapshotSource m12Source,
            final ThemeStatusAdapter themeStatusAdapter,
            final RenderStatusAdapter renderStatusAdapter,
            final ProjectWorkspaceAdapter projectWorkspaceAdapter,
            final ClipMaskReadAdapter clipMaskReadAdapter,
            final String ownerPluginId,
            final CubismReadPermissionGate permissionGate) {
        this(
                facade,
                m12Source,
                themeStatusAdapter,
                renderStatusAdapter,
                projectWorkspaceAdapter,
                clipMaskReadAdapter,
                ownerPluginId,
                permissionGate,
                () -> true);
    }

    /**
     * @param scopeActive liveness of the owning plugin scope; every gated read fails
     *     closed before touching a source or adapter once the scope is closed
     * @param facade the facade
     * @param m12Source the m12 source
     * @param themeStatusAdapter the theme status adapter
     * @param renderStatusAdapter the render status adapter
     * @param projectWorkspaceAdapter the project workspace adapter
     * @param clipMaskReadAdapter the clip mask read adapter
     * @param ownerPluginId the owner plugin id
     * @param permissionGate the permission gate
     */
    public CubismReadCapabilityServiceImpl(
            final CubismFacade facade,
            final M12ReadSnapshotSource m12Source,
            final ThemeStatusAdapter themeStatusAdapter,
            final RenderStatusAdapter renderStatusAdapter,
            final ProjectWorkspaceAdapter projectWorkspaceAdapter,
            final ClipMaskReadAdapter clipMaskReadAdapter,
            final String ownerPluginId,
            final CubismReadPermissionGate permissionGate,
            final BooleanSupplier scopeActive) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.m12Source = Objects.requireNonNull(m12Source, "m12Source");
        this.themeStatusAdapter = Objects.requireNonNull(themeStatusAdapter, "themeStatusAdapter");
        this.renderStatusAdapter = Objects.requireNonNull(renderStatusAdapter, "renderStatusAdapter");
        this.projectWorkspaceAdapter = Objects.requireNonNull(projectWorkspaceAdapter, "projectWorkspaceAdapter");
        this.clipMaskReadAdapter = Objects.requireNonNull(clipMaskReadAdapter, "clipMaskReadAdapter");
        this.ownerPluginId = Requirements.text(ownerPluginId, "ownerPluginId");
        this.permissionGate = Objects.requireNonNull(permissionGate, "permissionGate");
        this.scopeActive = Objects.requireNonNull(scopeActive, "scopeActive");
    }

    @Override
    @SuppressWarnings("deprecation") // Implements deprecated CubismReadCapabilityService compatibility accessor
    public Optional<ProjectSnapshot> activeProject() {
        return facade.activeProject();
    }

    @Override
    @SuppressWarnings("deprecation") // Implements deprecated CubismReadCapabilityService compatibility accessor
    public Optional<DocumentSnapshot> activeDocument() {
        return facade.activeDocument();
    }

    @Override
    public List<dev.turboism.sdk.cubism.CanvasHintSnapshot> activeCanvasHints() {
        return facade.activeCanvasHints();
    }

    @Override
    @SuppressWarnings("deprecation") // Implements deprecated CubismReadCapabilityService compatibility accessor
    public Optional<ModelSnapshot> activeModel() {
        return facade.activeModel();
    }

    @Override
    public SelectionSnapshot selection() {
        requireModelRead("selection");
        return selectionSlice();
    }

    @Override
    public List<ParameterSnapshot> parameters() {
        requireModelRead("parameters");
        return activeModelSlice().map(ModelSnapshot::parameters).orElseGet(List::of);
    }

    @Override
    public List<ModelObjectSnapshot> modelObjects() {
        requireModelRead("modelObjects");
        return activeModelSlice().map(ModelSnapshot::objects).orElseGet(List::of);
    }

    @Override
    public List<ArtMeshSnapshot> meshes() {
        requireModelRead("meshes");
        return activeModelSlice().map(ModelSnapshot::artMeshes).orElseGet(List::of);
    }

    @Override
    public List<DeformerSnapshot> deformers() {
        requireModelRead("deformers");
        return activeModelSlice().map(ModelSnapshot::deformers).orElseGet(List::of);
    }

    @Override
    public List<PsdDocumentSnapshot> psdDocuments() {
        requireModelRead("psdDocuments");
        return List.copyOf(m12Source.psdDocuments());
    }

    @Override
    public List<ClipMaskSnapshot> clipMasks() {
        requireModelRead("clipMasks");
        final AdapterResult<List<ClipMaskSnapshot>> adapterResult = clipMaskReadAdapter.clipMasks();
        if (adapterResult.isAvailable()) {
            return List.copyOf(adapterResult.value().orElseThrow());
        }
        adapterResult.diagnostic().ifPresent(diagnostic -> record(clipMaskDiagnostics, diagnostic));
        return List.copyOf(m12Source.clipMasks());
    }

    @Override
    public List<TextureAtlasSnapshot> textureAtlases() {
        requireModelRead("textureAtlases");
        return List.copyOf(m12Source.textureAtlases());
    }

    @Override
    public Optional<RenderStatusSnapshot> renderStatus() {
        requireModelRead("renderStatus");
        final AdapterResult<Optional<RenderStatusSnapshot>> adapterResult = renderStatusAdapter.renderStatus();
        if (adapterResult.isAvailable()) {
            return adapterResult.value().orElseThrow();
        }
        adapterResult.diagnostic().ifPresent(diagnostic -> record(renderStatusDiagnostics, diagnostic));
        return m12Source.renderStatus();
    }

    @Override
    public Optional<WorkspaceSnapshot> workspace() {
        requireProjectRead("workspace");
        final AdapterResult<Optional<WorkspaceSnapshot>> adapterResult = projectWorkspaceAdapter.workspace();
        if (adapterResult.isAvailable()) {
            return adapterResult.value().orElseThrow();
        }
        adapterResult.diagnostic().ifPresent(diagnostic -> record(projectWorkspaceDiagnostics, diagnostic));
        return m12Source.workspace();
    }

    @Override
    public Optional<ThemeStatusSnapshot> themeStatus() {
        requireProjectRead("themeStatus");
        final AdapterResult<Optional<ThemeStatusSnapshot>> adapterResult = themeStatusAdapter.themeStatus();
        if (adapterResult.isAvailable()) {
            return adapterResult.value().orElseThrow();
        }
        adapterResult.diagnostic().ifPresent(diagnostic -> record(themeStatusDiagnostics, diagnostic));
        return m12Source.themeStatus();
    }

    /**
     * @return an immutable snapshot of the safe-mode diagnostics recorded while the theme-status
     *     adapter was unavailable and reads fell back to the minimum snapshot source; capped at 64
     *     entries and empty when the adapter has always answered
     */
    public List<SafeModeDiagnostic> themeStatusDiagnostics() {
        return themeStatusDiagnostics.snapshot();
    }

    /**
     * @return an immutable snapshot of the safe-mode diagnostics recorded while the render-status
     *     adapter was unavailable and reads fell back to the minimum snapshot source; capped at 64
     *     entries
     */
    public List<SafeModeDiagnostic> renderStatusDiagnostics() {
        return renderStatusDiagnostics.snapshot();
    }

    /**
     * @return an immutable snapshot of the safe-mode diagnostics recorded while the project-workspace
     *     adapter was unavailable and reads fell back to the minimum snapshot source; capped at 64
     *     entries
     */
    public List<SafeModeDiagnostic> projectWorkspaceDiagnostics() {
        return projectWorkspaceDiagnostics.snapshot();
    }

    /**
     * @return an immutable snapshot of the safe-mode diagnostics recorded while the clip-mask read
     *     adapter was unavailable and reads fell back to the minimum snapshot source; capped at 64
     *     entries
     */
    public List<SafeModeDiagnostic> clipMaskDiagnostics() {
        return clipMaskDiagnostics.snapshot();
    }

    private void record(
            final BoundedKeyedStore<String, SafeModeDiagnostic> store, final SafeModeDiagnostic diagnostic) {
        store.put(ownerPluginId + "|" + diagnostic.code().name() + "|" + diagnostic.capability(), diagnostic);
    }

    private SelectionSnapshot selectionSlice() {
        if (facade instanceof CubismFacadeImpl runtimeFacade) {
            return runtimeFacade.selectionSnapshot();
        }
        return facade.runtime().selection();
    }

    private Optional<ModelSnapshot> activeModelSlice() {
        if (facade instanceof CubismFacadeImpl runtimeFacade) {
            return runtimeFacade.activeModelSlice();
        }
        return facade.runtime().model();
    }

    private void requireModelRead(final String operation) {
        requireCapability(CubismFacadeImpl.MODEL_READ_PERMISSION, operation, capabilityIdFor(operation));
    }

    private void requireProjectRead(final String operation) {
        requireCapability(CubismFacadeImpl.PROJECT_READ_PERMISSION, operation, capabilityIdFor(operation));
    }

    private void requireCapability(final String permissionId, final String operation, final String capabilityId) {
        if (!scopeActive.getAsBoolean()) {
            throw new IllegalStateException(
                    "Cubism read service reference is stale because the owning plugin is disabled.");
        }
        permissionGate.require(permissionId, "cubismRead." + operation, capabilityId);
    }

    private static String capabilityIdFor(final String operation) {
        return switch (operation) {
            case "selection" -> "cubism.selection.read";
            case "parameters" -> "cubism.parameter.read";
            case "modelObjects" -> "cubism.model-tree.read";
            case "workspace" -> ProjectWorkspaceAdapter.WORKSPACE_CAPABILITY_ID;
            case "meshes" -> "cubism.mesh.read";
            case "deformers" -> "cubism.deformer.read";
            case "psdDocuments" -> "cubism.psd.read";
            case "clipMasks" -> ClipMaskReadAdapter.CAPABILITY_ID;
            case "textureAtlases" -> "cubism.texture-atlas.read";
            case "renderStatus" -> RenderStatusAdapter.CAPABILITY_ID;
            case "themeStatus" -> ThemeStatusAdapter.CAPABILITY_ID;
            default -> throw new IllegalArgumentException("Unknown Cubism read operation " + operation);
        };
    }
}
