package dev.turboism.adapter.cubism;

import java.util.List;

/** Package-private delegate for skinning, deform-path, template, and physics simulator facade services. */
final class CubismFacadePhysicsAndSkinningDelegate {

    private static final String SKINNING_INSPECT = "skinning.inspect";
    private static final String SKINNING_APPLY = "skinning.apply";
    private static final String TEMPLATE_LIST = "templates.list";
    private static final String TEMPLATE_CREATE = "templates.create";
    private static final String TEMPLATE_IMPORT = "templates.import";
    private static final String TEMPLATE_DELETE = "templates.delete";
    private static final String TEMPLATE_PREVIEW = "templates.preview";
    private static final String TEMPLATE_APPLY = "templates.apply";
    private static final String PHYSICS_PRESET_LIST = "physics.presets.list";
    private static final String PHYSICS_PRESET_CREATE = "physics.presets.create";
    private static final String PHYSICS_PRESET_UPDATE = "physics.presets.update";
    private static final String PHYSICS_PRESET_RENAME = "physics.presets.rename";
    private static final String PHYSICS_PRESET_DELETE = "physics.presets.delete";
    private static final String PHYSICS_PRESET_IMPORT = "physics.presets.import";
    private static final String PHYSICS_PRESET_EXPORT = "physics.presets.export";
    private static final String PHYSICS_PRESET_RESET = "physics.presets.reset";
    private static final String PHYSICS_PRESET_APPLY = "physics.presets.apply";
    private static final String PHYSICS_SIMULATE = "physics.simulate";
    private static final String PHYSICS_OUTPUT_SCALE = "physics.output-scale";
    private static final String PHYSICS_JSON_IMPORT = "physics.json.import";
    private static final String PHYSICS_JSON_EXPORT = "physics.json.export";
    private static final String PHYSICS_RESET_FPS = "physics.reset-fps";
    private static final String PHYSICS_CURSOR_READ = "physics.cursor.read";
    private static final String PHYSICS_CURSOR_WRITE = "physics.cursor.write";
    private static final String PHYSICS_RESET_PARAMETERS = "physics.parameters.reset";
    private static final String PHYSICS_CLEAN_PARAMETERS = "physics.parameters.clean";
    private static final String PHYSICS_WINDOW_STATE = "physics.window.state";
    private static final String PHYSICS_WINDOW_OPEN = "physics.window.open";
    private static final String PHYSICS_WINDOW_CLOSE = "physics.window.close";
    private static final String PHYSICS_WINDOW_CONFIGURE = "physics.window.configure";
    private static final String PHYSICS_PLAYLIST_READ = "physics.playlists.read";
    private static final String PHYSICS_PLAYLIST_WRITE = "physics.playlists.write";
    private static final String PHYSICS_RANDOM_POSE_READ = "physics.random_pose.read";
    private static final String PHYSICS_RANDOM_POSE_WRITE = "physics.random_pose.write";

    private final CubismFacadeImpl facade;

    CubismFacadePhysicsAndSkinningDelegate(final CubismFacadeImpl facade) {
        this.facade = facade;
    }

    dev.turboism.sdk.cubism.skinning.SkinningService skinning() {
        facade.requireActiveScope();
        return new dev.turboism.sdk.cubism.skinning.SkinningService() {
            @Override
            public Inspection inspect() {
                facade.requireModelRead(SKINNING_INSPECT);
                if (!facade.source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.skinning.SkinningService.unavailable()
                            .inspect();
                }
                return facade.skinningService.inspect();
            }

            @Override
            public java.util.List<String> apply(final String artMeshId, final java.util.List<String> chain) {
                facade.requireModelRead(SKINNING_APPLY);
                facade.requireModelWrite(SKINNING_APPLY);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, SKINNING_APPLY);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(SKINNING_APPLY);
                return facade.skinningService.apply(artMeshId, chain);
            }

            @Override
            public java.util.List<String> apply(final ApplyRequest request) {
                facade.requireModelRead(SKINNING_APPLY);
                facade.requireModelWrite(SKINNING_APPLY);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, SKINNING_APPLY);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(SKINNING_APPLY);
                return facade.skinningService.apply(request);
            }

            @Override
            public DeformPathSkinningResult applyFromDeformPath(final DeformPathSkinningRequest request) {
                facade.requireModelRead(SKINNING_APPLY);
                facade.requireModelWrite(SKINNING_APPLY);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, SKINNING_APPLY);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(SKINNING_APPLY);
                return facade.skinningService.applyFromDeformPath(request);
            }

            @Override
            public MultiApplyResult applyMulti(final MultiApplyRequest request) {
                facade.requireModelRead(SKINNING_APPLY);
                facade.requireModelWrite(SKINNING_APPLY);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, SKINNING_APPLY);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(SKINNING_APPLY);
                return facade.skinningService.applyMulti(request);
            }
        };
    }

    dev.turboism.sdk.cubism.deformpath.DeformPathService deformPaths() {
        facade.requireActiveScope();
        return new dev.turboism.sdk.cubism.deformpath.DeformPathService() {
            private static final String INSPECT_OP = "deformPaths.inspect";
            private static final String CREATE_OP = "deformPaths.create";
            private static final String UPDATE_OP = "deformPaths.updatePoints";
            private static final String REMOVE_OP = "deformPaths.remove";

            @Override
            public Inspection inspect(final java.util.Optional<String> artMeshId) {
                facade.requireModelRead(INSPECT_OP);
                if (!facade.source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.deformpath.DeformPathService.unavailable()
                            .inspect(artMeshId);
                }
                return facade.deformPathService.inspect(artMeshId);
            }

            @Override
            public TargetInspection inspectTarget(final InspectRequest request) {
                facade.requireModelRead(INSPECT_OP);
                if (!facade.source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.deformpath.DeformPathService.unavailable()
                            .inspectTarget(request);
                }
                return facade.deformPathService.inspectTarget(request);
            }

            @Override
            public CreatedCurve create(final CreateRequest request) {
                facade.requireModelRead(CREATE_OP);
                facade.requireModelWrite(CREATE_OP);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, CREATE_OP);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(CREATE_OP);
                return facade.deformPathService.create(request);
            }

            @Override
            public TargetCreatedCurve createTarget(final TargetCreateRequest request) {
                facade.requireModelRead(CREATE_OP);
                facade.requireModelWrite(CREATE_OP);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, CREATE_OP);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(CREATE_OP);
                return facade.deformPathService.createTarget(request);
            }

            @Override
            public UpdatedCurve updatePoints(final UpdatePointsRequest request) {
                facade.requireModelRead(UPDATE_OP);
                facade.requireModelWrite(UPDATE_OP);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, UPDATE_OP);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(UPDATE_OP);
                return facade.deformPathService.updatePoints(request);
            }

            @Override
            public TargetUpdatedCurve updateTargetPoints(final TargetUpdatePointsRequest request) {
                facade.requireModelRead(UPDATE_OP);
                facade.requireModelWrite(UPDATE_OP);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, UPDATE_OP);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(UPDATE_OP);
                return facade.deformPathService.updateTargetPoints(request);
            }

            @Override
            public RemoveResult remove(final String artMeshId, final java.util.Optional<String> curveId) {
                facade.requireModelRead(REMOVE_OP);
                facade.requireModelWrite(REMOVE_OP);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, REMOVE_OP);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(REMOVE_OP);
                return facade.deformPathService.remove(artMeshId, curveId);
            }

            @Override
            public TargetRemoveResult removeTarget(final Target target, final java.util.Optional<String> curveId) {
                facade.requireModelRead(REMOVE_OP);
                facade.requireModelWrite(REMOVE_OP);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, REMOVE_OP);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(REMOVE_OP);
                return facade.deformPathService.removeTarget(target, curveId);
            }
        };
    }

    dev.turboism.sdk.cubism.template.ModelTemplateService templates() {
        facade.requireActiveScope();
        return new dev.turboism.sdk.cubism.template.ModelTemplateService() {
            @Override
            public TemplateCatalog list() {
                facade.requireModelRead(TEMPLATE_LIST);
                if (!facade.source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.template.ModelTemplateService.unavailable()
                            .list();
                }
                return facade.modelTemplateService.list();
            }

            @Override
            public TemplateEntry create(final CreateRequest request) {
                facade.requireModelRead(TEMPLATE_CREATE);
                facade.requireModelWrite(TEMPLATE_CREATE);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(TEMPLATE_CREATE);
                return facade.modelTemplateService.create(request);
            }

            @Override
            public TemplateEntry importTemplate(final ImportRequest request) {
                facade.requireModelRead(TEMPLATE_IMPORT);
                facade.requireModelWrite(TEMPLATE_IMPORT);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(TEMPLATE_IMPORT);
                return facade.modelTemplateService.importTemplate(request);
            }

            @Override
            public boolean delete(final String templateId) {
                facade.requireModelRead(TEMPLATE_DELETE);
                facade.requireModelWrite(TEMPLATE_DELETE);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(TEMPLATE_DELETE);
                return facade.modelTemplateService.delete(templateId);
            }

            @Override
            public TemplatePreview preview(final PreviewRequest request) {
                facade.requireModelRead(TEMPLATE_PREVIEW);
                if (!facade.source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.template.ModelTemplateService.unavailable()
                            .preview(request);
                }
                return facade.modelTemplateService.preview(request);
            }

            @Override
            public ApplyResult apply(final ApplyRequest request) {
                facade.requireModelRead(TEMPLATE_APPLY);
                facade.requireModelWrite(TEMPLATE_APPLY);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(TEMPLATE_APPLY);
                return facade.modelTemplateService.apply(request);
            }
        };
    }

    dev.turboism.sdk.cubism.physics.PhysicsSimulatorService physicsSimulator() {
        facade.requireActiveScope();
        final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService live =
                facade.editorBridgeServices.physicsSimulator();
        final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService unavailable =
                dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.unavailable();
        return new dev.turboism.sdk.cubism.physics.PhysicsSimulatorService() {
            @Override
            public PresetCatalog listPresets() {
                facade.requireModelRead(PHYSICS_PRESET_LIST);
                if (!facade.source.isHostPresent()) return unavailable.listPresets();
                return live.listPresets();
            }

            @Override
            public PresetEntry createPreset(final CreatePresetRequest request) {
                requirePhysicsWrite(PHYSICS_PRESET_CREATE);
                if (!facade.source.isHostPresent()) return unavailable.createPreset(request);
                return live.createPreset(request);
            }

            @Override
            public PresetEntry updatePreset(final CreatePresetRequest request) {
                requirePhysicsWrite(PHYSICS_PRESET_UPDATE);
                if (!facade.source.isHostPresent()) return unavailable.updatePreset(request);
                return live.updatePreset(request);
            }

            @Override
            public PresetEntry renamePreset(
                    final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind kind,
                    final String currentName,
                    final String newName) {
                requirePhysicsWrite(PHYSICS_PRESET_RENAME);
                if (!facade.source.isHostPresent()) return unavailable.renamePreset(kind, currentName, newName);
                return live.renamePreset(kind, currentName, newName);
            }

            @Override
            public boolean deletePreset(
                    final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind kind, final String name) {
                requirePhysicsWrite(PHYSICS_PRESET_DELETE);
                if (!facade.source.isHostPresent()) return unavailable.deletePreset(kind, name);
                return live.deletePreset(kind, name);
            }

            @Override
            public PresetCatalog importPresetsXml(final byte[] xmlBytes) {
                requirePhysicsWrite(PHYSICS_PRESET_IMPORT);
                if (!facade.source.isHostPresent()) return unavailable.importPresetsXml(xmlBytes);
                return live.importPresetsXml(xmlBytes);
            }

            @Override
            public byte[] exportPresetsXml() {
                facade.requireModelRead(PHYSICS_PRESET_EXPORT);
                if (!facade.source.isHostPresent()) return unavailable.exportPresetsXml();
                return live.exportPresetsXml();
            }

            @Override
            public PresetCatalog resetPresets(
                    final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind kind) {
                requirePhysicsWrite(PHYSICS_PRESET_RESET);
                if (!facade.source.isHostPresent()) return unavailable.resetPresets(kind);
                return live.resetPresets(kind);
            }

            @Override
            public dev.turboism.sdk.cubism.model.PhysicsSettings applyPreset(final ApplyPresetRequest request) {
                requirePhysicsWrite(PHYSICS_PRESET_APPLY);
                if (!facade.source.isHostPresent()) return unavailable.applyPreset(request);
                return live.applyPreset(request);
            }

            @Override
            public SimulationResult simulate(final SimulationRequest request) {
                requirePhysicsWrite(PHYSICS_SIMULATE);
                if (!facade.source.isHostPresent()) return unavailable.simulate(request);
                return live.simulate(request);
            }

            @Override
            public OutputAdjustmentResult adjustOutputScale(final OutputAdjustmentRequest request) {
                requirePhysicsWrite(PHYSICS_OUTPUT_SCALE);
                if (!facade.source.isHostPresent()) return unavailable.adjustOutputScale(request);
                return live.adjustOutputScale(request);
            }

            @Override
            public PhysicsJsonImportResult importPhysicsJson(final byte[] jsonBytes) {
                requirePhysicsWrite(PHYSICS_JSON_IMPORT);
                if (!facade.source.isHostPresent()) return unavailable.importPhysicsJson(jsonBytes);
                return live.importPhysicsJson(jsonBytes);
            }

            @Override
            public PhysicsJsonExportResult exportPhysicsJson(final boolean includeFps) {
                facade.requireModelRead(PHYSICS_JSON_EXPORT);
                if (!facade.source.isHostPresent()) return unavailable.exportPhysicsJson(includeFps);
                return live.exportPhysicsJson(includeFps);
            }

            @Override
            public int resetCalculationFps() {
                requirePhysicsWrite(PHYSICS_RESET_FPS);
                if (!facade.source.isHostPresent()) return unavailable.resetCalculationFps();
                return live.resetCalculationFps();
            }

            @Override
            public List<CursorTrackingBinding> cursorTrackingSettings() {
                facade.requireModelRead(PHYSICS_CURSOR_READ);
                if (!facade.source.isHostPresent()) return unavailable.cursorTrackingSettings();
                return live.cursorTrackingSettings();
            }

            @Override
            public List<CursorTrackingBinding> replaceCursorTrackingSettings(
                    final List<CursorTrackingBinding> bindings) {
                requirePhysicsWrite(PHYSICS_CURSOR_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.replaceCursorTrackingSettings(bindings);
                return live.replaceCursorTrackingSettings(bindings);
            }

            @Override
            public void resetParametersToDefault() {
                requirePhysicsWrite(PHYSICS_RESET_PARAMETERS);
                if (!facade.source.isHostPresent()) {
                    unavailable.resetParametersToDefault();
                    return;
                }
                live.resetParametersToDefault();
            }

            @Override
            public int cleanInvalidParameters() {
                requirePhysicsWrite(PHYSICS_CLEAN_PARAMETERS);
                if (!facade.source.isHostPresent()) return unavailable.cleanInvalidParameters();
                return live.cleanInvalidParameters();
            }

            @Override
            public SimulatorWindowState windowState() {
                facade.requireModelRead(PHYSICS_WINDOW_STATE);
                if (!facade.source.isHostPresent()) return unavailable.windowState();
                return live.windowState();
            }

            @Override
            public SimulatorWindowState openWindow() {
                requirePhysicsWrite(PHYSICS_WINDOW_OPEN);
                if (!facade.source.isHostPresent()) return unavailable.openWindow();
                return live.openWindow();
            }

            @Override
            public boolean closeWindow() {
                requirePhysicsWrite(PHYSICS_WINDOW_CLOSE);
                if (!facade.source.isHostPresent()) return unavailable.closeWindow();
                return live.closeWindow();
            }

            @Override
            public SimulatorWindowState configureWindow(final WindowControlRequest request) {
                requirePhysicsWrite(PHYSICS_WINDOW_CONFIGURE);
                if (!facade.source.isHostPresent()) return unavailable.configureWindow(request);
                return live.configureWindow(request);
            }

            @Override
            public PlaylistCatalog playlists() {
                facade.requireModelRead(PHYSICS_PLAYLIST_READ);
                if (!facade.source.isHostPresent()) return unavailable.playlists();
                return live.playlists();
            }

            @Override
            public PlaylistCatalog managePlaylists(final PlaylistMutationRequest request) {
                requirePhysicsWrite(PHYSICS_PLAYLIST_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.managePlaylists(request);
                return live.managePlaylists(request);
            }

            @Override
            public RandomPoseCatalog randomPoseConfig() {
                facade.requireModelRead(PHYSICS_RANDOM_POSE_READ);
                if (!facade.source.isHostPresent()) return unavailable.randomPoseConfig();
                return live.randomPoseConfig();
            }

            @Override
            public RandomPoseCatalog updateRandomPoseConfig(final RandomPoseUpdateRequest request) {
                requirePhysicsWrite(PHYSICS_RANDOM_POSE_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.updateRandomPoseConfig(request);
                return live.updateRandomPoseConfig(request);
            }

            @Override
            public List<String> executeRandomPose(final Integer presetIndex) {
                requirePhysicsWrite(PHYSICS_RANDOM_POSE_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.executeRandomPose(presetIndex);
                return live.executeRandomPose(presetIndex);
            }

            /** Requires the facade.model read and write grants plus the authoring permission. */
            private void requirePhysicsWrite(final String operation) {
                facade.requireModelRead(operation);
                facade.requireModelWrite(operation);
            }
        };
    }
}
