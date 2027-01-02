package dev.turboism.kernel.context.capability;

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
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import java.util.Objects;

/**
 * Unintercepted bundle of core Cubism SDK services assembled by {@link DefaultCubismServicesFactory}.
 *
 * @param cubismFacade Cubism facade
 * @param selectionQueryService selection query service
 * @param modelHierarchyQueryService model hierarchy query service
 * @param cubismReadCapabilityService Cubism read capability service
 * @param modelObjectService model object service
 * @param modelSelectionService model selection service
 * @param physicsEditorService deprecated physics editor service slot
 * @param hostTableSurfaceService host table surface service
 * @param hostPanelSurfaceService host panel surface service
 * @param cubismClipMaskService Cubism clip-mask service
 * @param editorCommandService editor command service
 * @param backupService editor auto-backup service
 */
public record CubismServicesBundle(
        CubismFacade cubismFacade,
        SelectionQueryService selectionQueryService,
        ModelHierarchyQueryService modelHierarchyQueryService,
        CubismReadCapabilityService cubismReadCapabilityService,
        ModelObjectService modelObjectService,
        ModelSelectionService modelSelectionService,
        @SuppressWarnings("deprecation") // Retains deprecated PhysicsEditorService slot for plugin compatibility
        PhysicsEditorService physicsEditorService,
        HostTableSurfaceService hostTableSurfaceService,
        HostPanelSurfaceService hostPanelSurfaceService,
        CubismClipMaskService cubismClipMaskService,
        EditorCommandService editorCommandService,
        EditorAutoBackupService backupService) {

    /**
     * Validates that every assembled service slot is non-null.
     *
     * @param cubismFacade Cubism facade
     * @param selectionQueryService selection query service
     * @param modelHierarchyQueryService model hierarchy query service
     * @param cubismReadCapabilityService Cubism read capability service
     * @param modelObjectService model object service
     * @param modelSelectionService model selection service
     * @param physicsEditorService deprecated physics editor service slot
     * @param hostTableSurfaceService host table surface service
     * @param hostPanelSurfaceService host panel surface service
     * @param cubismClipMaskService Cubism clip-mask service
     * @param editorCommandService editor command service
     * @param backupService editor auto-backup service
     */
    public CubismServicesBundle {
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
}
