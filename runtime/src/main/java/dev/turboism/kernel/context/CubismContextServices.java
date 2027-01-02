package dev.turboism.kernel.context;

import dev.turboism.kernel.context.capability.CubismServicesBundle;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupService;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import java.util.Objects;

record CubismContextServices(CubismServicesBundle bundle) implements PluginCapabilityBundle {
    CubismContextServices {
        bundle = Objects.requireNonNull(bundle, "bundle");
    }

    static CubismContextServices fromBundle(final CubismServicesBundle bundle) {
        return new CubismContextServices(bundle);
    }

    CubismFacade cubismFacade() {
        return bundle.cubismFacade();
    }

    SelectionQueryService selectionQueryService() {
        return bundle.selectionQueryService();
    }

    ModelHierarchyQueryService modelHierarchyQueryService() {
        return bundle.modelHierarchyQueryService();
    }

    CubismReadCapabilityService cubismReadCapabilityService() {
        return bundle.cubismReadCapabilityService();
    }

    ModelObjectService modelObjectService() {
        return bundle.modelObjectService();
    }

    ModelSelectionService modelSelectionService() {
        return bundle.modelSelectionService();
    }

    HostTableSurfaceService hostTableSurfaceService() {
        return bundle.hostTableSurfaceService();
    }

    HostPanelSurfaceService hostPanelSurfaceService() {
        return bundle.hostPanelSurfaceService();
    }

    CubismClipMaskService cubismClipMaskService() {
        return bundle.cubismClipMaskService();
    }

    EditorCommandService editorCommandService() {
        return bundle.editorCommandService();
    }

    EditorAutoBackupService backupService() {
        return bundle.backupService();
    }

    @Override
    public void registerServices(final RuntimePluginServiceDirectory directory) {
        bundle.registerServices(directory);
    }
}
