package dev.turboism.kernel.context;

import dev.turboism.kernel.context.capability.CubismServicesBundle;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupService;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.physics.PhysicsEditorService;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import java.util.Objects;

@SuppressWarnings("deprecation") // Retains and installs deprecated PhysicsEditorService for plugin compatibility
record CubismContextServices(
        CubismFacade cubismFacade,
        SelectionQueryService selectionQueryService,
        ModelHierarchyQueryService modelHierarchyQueryService,
        CubismReadCapabilityService cubismReadCapabilityService,
        ModelObjectService modelObjectService,
        ModelSelectionService modelSelectionService,
        PhysicsEditorService physicsEditorService,
        HostTableSurfaceService hostTableSurfaceService,
        HostPanelSurfaceService hostPanelSurfaceService,
        CubismClipMaskService cubismClipMaskService,
        EditorCommandService editorCommandService,
        EditorAutoBackupService backupService)
        implements PluginCapabilityBundle {
    CubismContextServices {
        cubismFacade = Objects.requireNonNull(cubismFacade, "cubismFacade");
        selectionQueryService = Objects.requireNonNull(selectionQueryService, "selectionQueryService");
        modelHierarchyQueryService = Objects.requireNonNull(modelHierarchyQueryService, "modelHierarchyQueryService");
        cubismReadCapabilityService =
                Objects.requireNonNull(cubismReadCapabilityService, "cubismReadCapabilityService");
        modelObjectService = Objects.requireNonNull(modelObjectService, "modelObjectService");
        modelSelectionService = Objects.requireNonNull(modelSelectionService, "modelSelectionService");
        physicsEditorService = Objects.requireNonNull(physicsEditorService, "physicsEditorService");
        hostTableSurfaceService = Objects.requireNonNull(hostTableSurfaceService, "hostTableSurfaceService");
        hostPanelSurfaceService = Objects.requireNonNull(hostPanelSurfaceService, "hostPanelSurfaceService");
        cubismClipMaskService = Objects.requireNonNull(cubismClipMaskService, "cubismClipMaskService");
        editorCommandService = Objects.requireNonNull(editorCommandService, "editorCommandService");
        backupService = Objects.requireNonNull(backupService, "backupService");
    }

    static CubismContextServices fromBundle(final CubismServicesBundle bundle) {
        Objects.requireNonNull(bundle, "bundle");
        return new CubismContextServices(
                bundle.cubismFacade(),
                bundle.selectionQueryService(),
                bundle.modelHierarchyQueryService(),
                bundle.cubismReadCapabilityService(),
                bundle.modelObjectService(),
                bundle.modelSelectionService(),
                bundle.physicsEditorService(),
                bundle.hostTableSurfaceService(),
                bundle.hostPanelSurfaceService(),
                bundle.cubismClipMaskService(),
                bundle.editorCommandService(),
                bundle.backupService());
    }

    @Override
    public void registerServices(final RuntimePluginServiceDirectory directory) {
        directory.installWhenPresent(PluginService.SELECTION_QUERY, this::selectionQueryService);
        directory.installWhenPresent(PluginService.MODEL_HIERARCHY_QUERY, this::modelHierarchyQueryService);
        directory.installWhenPresent(PluginService.CUBISM_READ, this::cubismReadCapabilityService);
        directory.install(PluginService.MODEL_OBJECTS, this::modelObjectService, ModelObjectService::unavailable);
        directory.install(
                PluginService.MODEL_SELECTION, this::modelSelectionService, ModelSelectionService::unavailable);
        directory.installWhenPresent(PluginService.CUBISM_CLIP_MASKS, this::cubismClipMaskService);
        directory.install(PluginService.PHYSICS_EDITOR, this::physicsEditorService, PhysicsEditorService::unavailable);
        directory.install(
                PluginService.HOST_TABLE_SURFACES, this::hostTableSurfaceService, HostTableSurfaceService::unavailable);
        directory.install(
                PluginService.HOST_PANEL_SURFACES, this::hostPanelSurfaceService, HostPanelSurfaceService::unavailable);
        directory.install(PluginService.EDITOR_COMMANDS, this::editorCommandService, EditorCommandService::unavailable);
        directory.install(PluginService.BACKUP, this::backupService, EditorAutoBackupService::unavailable);
    }
}
