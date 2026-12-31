package dev.turboism.adapter.cubism;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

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
    private static final String PHYSICS_SIMULATE_TRANSIENT = "physics.simulate.transient";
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
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        facade.skinningService,
                        CubismOperation.CREATE_SKINNING,
                        artMeshId,
                        () -> facade.skinningService.apply(artMeshId, chain),
                        result -> result != null && !result.isEmpty());
            }

            @Override
            public java.util.List<String> apply(final ApplyRequest request) {
                facade.requireModelRead(SKINNING_APPLY);
                facade.requireModelWrite(SKINNING_APPLY);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, SKINNING_APPLY);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(SKINNING_APPLY);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        facade.skinningService,
                        CubismOperation.CREATE_SKINNING,
                        request == null ? null : request.artMeshId(),
                        () -> facade.skinningService.apply(request),
                        result -> result != null && !result.isEmpty());
            }

            @Override
            public DeformPathSkinningResult applyFromDeformPath(final DeformPathSkinningRequest request) {
                facade.requireModelRead(SKINNING_APPLY);
                facade.requireModelWrite(SKINNING_APPLY);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, SKINNING_APPLY);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(SKINNING_APPLY);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        facade.skinningService,
                        CubismOperation.CREATE_SKINNING,
                        request == null ? null : request.artMeshId(),
                        () -> facade.skinningService.applyFromDeformPath(request),
                        result -> result != null);
            }

            @Override
            public MultiApplyResult applyMulti(final MultiApplyRequest request) {
                facade.requireModelRead(SKINNING_APPLY);
                facade.requireModelWrite(SKINNING_APPLY);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, SKINNING_APPLY);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(SKINNING_APPLY);
                final String subject = request != null && !request.artMeshIds().isEmpty()
                        ? request.artMeshIds().get(0)
                        : null;
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        facade.skinningService,
                        CubismOperation.CREATE_SKINNING,
                        subject,
                        () -> facade.skinningService.applyMulti(request),
                        result -> result != null);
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
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        facade.deformPathService,
                        CubismOperation.CREATE_DEFORM_PATH,
                        request == null ? null : request.artMeshId(),
                        () -> facade.deformPathService.create(request),
                        result -> result != null);
            }

            @Override
            public TargetCreatedCurve createTarget(final TargetCreateRequest request) {
                facade.requireModelRead(CREATE_OP);
                facade.requireModelWrite(CREATE_OP);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, CREATE_OP);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(CREATE_OP);
                final String subject = request == null || request.target() == null
                        ? null
                        : request.target().id();
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        facade.deformPathService,
                        CubismOperation.CREATE_DEFORM_PATH,
                        subject,
                        () -> facade.deformPathService.createTarget(request),
                        result -> result != null);
            }

            @Override
            public UpdatedCurve updatePoints(final UpdatePointsRequest request) {
                facade.requireModelRead(UPDATE_OP);
                facade.requireModelWrite(UPDATE_OP);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, UPDATE_OP);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(UPDATE_OP);
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.UPDATE_DEFORM_PATH,
                        request == null ? null : request.artMeshId(),
                        () -> facade.deformPathService.updatePoints(request),
                        result -> result != null);
            }

            @Override
            public TargetUpdatedCurve updateTargetPoints(final TargetUpdatePointsRequest request) {
                facade.requireModelRead(UPDATE_OP);
                facade.requireModelWrite(UPDATE_OP);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, UPDATE_OP);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(UPDATE_OP);
                final String subject = request == null || request.target() == null
                        ? null
                        : request.target().id();
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.UPDATE_DEFORM_PATH,
                        subject,
                        () -> facade.deformPathService.updateTargetPoints(request),
                        result -> result != null);
            }

            @Override
            public RemoveResult remove(final String artMeshId, final java.util.Optional<String> curveId) {
                facade.requireModelRead(REMOVE_OP);
                facade.requireModelWrite(REMOVE_OP);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, REMOVE_OP);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(REMOVE_OP);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        facade.deformPathService,
                        CubismOperation.DELETE_DEFORM_PATH,
                        artMeshId,
                        () -> facade.deformPathService.remove(artMeshId, curveId),
                        result -> result != null && (result.removedCurves() > 0 || result.extensionRemoved()));
            }

            @Override
            public TargetRemoveResult removeTarget(final Target target, final java.util.Optional<String> curveId) {
                facade.requireModelRead(REMOVE_OP);
                facade.requireModelWrite(REMOVE_OP);
                facade.permissionGate.require(CubismFacadeImpl.EDIT_PERMISSION, REMOVE_OP);
                if (!facade.source.isHostPresent()) throw new UnsupportedOperationException(REMOVE_OP);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        facade.deformPathService,
                        CubismOperation.DELETE_DEFORM_PATH,
                        target == null ? null : target.id(),
                        () -> facade.deformPathService.removeTarget(target, curveId),
                        result -> result != null && (result.removedCurves() > 0 || result.extensionRemoved()));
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
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        PHYSICS_PRESET_CREATE,
                        () -> live.createPreset(request),
                        Objects::nonNull);
            }

            @Override
            public PresetEntry updatePreset(final CreatePresetRequest request) {
                requirePhysicsWrite(PHYSICS_PRESET_UPDATE);
                if (!facade.source.isHostPresent()) return unavailable.updatePreset(request);
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        PHYSICS_PRESET_UPDATE,
                        () -> live.updatePreset(request),
                        Objects::nonNull);
            }

            @Override
            public PresetEntry renamePreset(
                    final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind kind,
                    final String currentName,
                    final String newName) {
                requirePhysicsWrite(PHYSICS_PRESET_RENAME);
                if (!facade.source.isHostPresent()) return unavailable.renamePreset(kind, currentName, newName);
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        PHYSICS_PRESET_RENAME,
                        () -> live.renamePreset(kind, currentName, newName),
                        Objects::nonNull);
            }

            @Override
            public boolean deletePreset(
                    final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind kind, final String name) {
                requirePhysicsWrite(PHYSICS_PRESET_DELETE);
                if (!facade.source.isHostPresent()) return unavailable.deletePreset(kind, name);
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        PHYSICS_PRESET_DELETE,
                        () -> live.deletePreset(kind, name),
                        Boolean::booleanValue);
            }

            @Override
            public PresetCatalog importPresetsXml(final byte[] xmlBytes) {
                requirePhysicsWrite(PHYSICS_PRESET_IMPORT);
                if (!facade.source.isHostPresent()) return unavailable.importPresetsXml(xmlBytes);
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        PHYSICS_PRESET_IMPORT,
                        () -> live.importPresetsXml(xmlBytes),
                        Objects::nonNull);
            }

            @Override
            public byte[] exportPresetsXml() {
                facade.requireModelRead(PHYSICS_PRESET_EXPORT);
                if (!facade.source.isHostPresent()) return unavailable.exportPresetsXml();
                return facade.runProgrammaticExport(
                        ExportLifecycleEvent.Kind.PHYSICS_SETTINGS,
                        null,
                        Optional.empty(),
                        PHYSICS_PRESET_EXPORT,
                        live::exportPresetsXml,
                        result -> result != null && result.length > 0);
            }

            @Override
            public PresetCatalog resetPresets(
                    final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind kind) {
                requirePhysicsWrite(PHYSICS_PRESET_RESET);
                if (!facade.source.isHostPresent()) return unavailable.resetPresets(kind);
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        PHYSICS_PRESET_RESET,
                        () -> live.resetPresets(kind),
                        Objects::nonNull);
            }

            @Override
            public dev.turboism.sdk.cubism.model.PhysicsSettings applyPreset(final ApplyPresetRequest request) {
                requirePhysicsWrite(PHYSICS_PRESET_APPLY);
                if (!facade.source.isHostPresent()) return unavailable.applyPreset(request);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        PHYSICS_PRESET_APPLY,
                        () -> live.applyPreset(request),
                        Objects::nonNull);
            }

            @Override
            public SimulationResult simulate(final SimulationRequest request) {
                requirePhysicsWrite(PHYSICS_SIMULATE);
                if (!facade.source.isHostPresent()) return unavailable.simulate(request);
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        PHYSICS_SIMULATE,
                        () -> live.simulate(request),
                        result -> result != null && result.available());
            }

            @Override
            public TransientSimulationResult simulateTransient(final TransientSimulationRequest request) {
                if (request != null && request.applyToLiveOutputs()) {
                    requirePhysicsWrite(PHYSICS_SIMULATE_TRANSIENT);
                    if (!facade.source.isHostPresent()) return unavailable.simulateTransient(request);
                    return CubismFacadeAdapters.runVetoGuardedSemantic(
                            facade,
                            live,
                            CubismOperation.UPDATE_PHYSICS_SETTINGS,
                            PHYSICS_SIMULATE_TRANSIENT,
                            () -> live.simulateTransient(request),
                            result -> result != null && result.available());
                }
                facade.requireModelRead(PHYSICS_SIMULATE_TRANSIENT);
                if (!facade.source.isHostPresent()) return unavailable.simulateTransient(request);
                return live.simulateTransient(request);
            }

            @Override
            public java.util.concurrent.CompletionStage<TransientSimulationResult> simulateTransientAsync(
                    final TransientSimulationRequest request) {
                if (request != null && request.applyToLiveOutputs()) {
                    requirePhysicsWrite(PHYSICS_SIMULATE_TRANSIENT);
                    if (!facade.source.isHostPresent()) return unavailable.simulateTransientAsync(request);
                    return CubismFacadeAdapters.runVetoGuardedSemanticAsync(
                            facade,
                            live,
                            CubismOperation.UPDATE_PHYSICS_SETTINGS,
                            PHYSICS_SIMULATE_TRANSIENT,
                            () -> live.simulateTransientAsync(request),
                            result -> result != null && result.available());
                }
                facade.requireModelRead(PHYSICS_SIMULATE_TRANSIENT);
                if (!facade.source.isHostPresent()) return unavailable.simulateTransientAsync(request);
                return live.simulateTransientAsync(request);
            }

            @Override
            public OutputAdjustmentResult adjustOutputScale(final OutputAdjustmentRequest request) {
                requirePhysicsWrite(PHYSICS_OUTPUT_SCALE);
                if (!facade.source.isHostPresent()) return unavailable.adjustOutputScale(request);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        PHYSICS_OUTPUT_SCALE,
                        () -> live.adjustOutputScale(request),
                        result -> result != null && result.available());
            }

            @Override
            public PhysicsJsonImportResult importPhysicsJson(final byte[] jsonBytes) {
                requirePhysicsWrite(PHYSICS_JSON_IMPORT);
                if (!facade.source.isHostPresent()) return unavailable.importPhysicsJson(jsonBytes);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        PHYSICS_JSON_IMPORT,
                        () -> live.importPhysicsJson(jsonBytes),
                        result -> result != null && result.imported());
            }

            @Override
            public PhysicsJsonExportResult exportPhysicsJson(final boolean includeFps) {
                facade.requireModelRead(PHYSICS_JSON_EXPORT);
                if (!facade.source.isHostPresent()) return unavailable.exportPhysicsJson(includeFps);
                return facade.runProgrammaticExport(
                        ExportLifecycleEvent.Kind.PHYSICS_SETTINGS,
                        null,
                        Optional.empty(),
                        PHYSICS_JSON_EXPORT,
                        () -> live.exportPhysicsJson(includeFps),
                        result -> result != null && result.available());
            }

            @Override
            public int resetCalculationFps() {
                requirePhysicsWrite(PHYSICS_RESET_FPS);
                if (!facade.source.isHostPresent()) return unavailable.resetCalculationFps();
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        PHYSICS_RESET_FPS,
                        live::resetCalculationFps,
                        fps -> fps != null && fps > 0);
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
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        PHYSICS_CURSOR_WRITE,
                        () -> live.replaceCursorTrackingSettings(bindings),
                        Objects::nonNull);
            }

            @Override
            public void resetParametersToDefault() {
                requirePhysicsWrite(PHYSICS_RESET_PARAMETERS);
                if (!facade.source.isHostPresent()) {
                    unavailable.resetParametersToDefault();
                    return;
                }
                CubismFacadeAdapters.runSemanticConfirmed(
                        facade,
                        CubismOperation.RESET_PARAMETER_TO_DEFAULT,
                        PHYSICS_RESET_PARAMETERS,
                        live::resetParametersToDefault);
            }

            @Override
            public int cleanInvalidParameters() {
                requirePhysicsWrite(PHYSICS_CLEAN_PARAMETERS);
                if (!facade.source.isHostPresent()) return unavailable.cleanInvalidParameters();
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        PHYSICS_CLEAN_PARAMETERS,
                        live::cleanInvalidParameters,
                        removed -> removed != null && removed > 0);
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
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.UPDATE_EDITOR_UI_STATE,
                        PHYSICS_WINDOW_OPEN,
                        live::openWindow,
                        result -> result != null && result.open());
            }

            @Override
            public boolean closeWindow() {
                requirePhysicsWrite(PHYSICS_WINDOW_CLOSE);
                if (!facade.source.isHostPresent()) return unavailable.closeWindow();
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.UPDATE_EDITOR_UI_STATE,
                        PHYSICS_WINDOW_CLOSE,
                        live::closeWindow,
                        Boolean::booleanValue);
            }

            @Override
            public SimulatorWindowState configureWindow(final WindowControlRequest request) {
                requirePhysicsWrite(PHYSICS_WINDOW_CONFIGURE);
                if (!facade.source.isHostPresent()) return unavailable.configureWindow(request);
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.UPDATE_EDITOR_UI_STATE,
                        PHYSICS_WINDOW_CONFIGURE,
                        () -> live.configureWindow(request),
                        result -> result != null && result.available());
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
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.UPDATE_SCENE_BLENDING_SETTINGS,
                        PHYSICS_PLAYLIST_WRITE,
                        () -> live.managePlaylists(request),
                        result -> result != null && result.available());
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
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        PHYSICS_RANDOM_POSE_WRITE,
                        () -> live.updateRandomPoseConfig(request),
                        result -> result != null && result.available());
            }

            @Override
            public List<String> executeRandomPose(final Integer presetIndex) {
                requirePhysicsWrite(PHYSICS_RANDOM_POSE_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.executeRandomPose(presetIndex);
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        CubismOperation.SET_PARAMETER_VALUE,
                        PHYSICS_RANDOM_POSE_WRITE,
                        () -> live.executeRandomPose(presetIndex),
                        result -> result != null && !result.isEmpty());
            }

            /** Requires the facade.model read and write grants plus the authoring permission. */
            private void requirePhysicsWrite(final String operation) {
                facade.requireModelRead(operation);
                facade.requireModelWrite(operation);
            }
        };
    }

    dev.turboism.sdk.cubism.model.RotationChainPoseService rotationChainPose() {
        facade.requireActiveScope();
        final dev.turboism.sdk.cubism.model.RotationChainPoseService unavailable =
                dev.turboism.sdk.cubism.model.RotationChainPoseService.unavailable();
        return new dev.turboism.sdk.cubism.model.RotationChainPoseService() {
            @Override
            public ChainValidationResult validateChain(
                    final List<dev.turboism.sdk.cubism.id.DeformerId> chainDeformerIds) {
                facade.requireModelRead("cubism.rotationChainPose.validateChain");
                if (!facade.source.isHostPresent() || !facade.hasActiveModel()) {
                    return unavailable.validateChain(chainDeformerIds);
                }
                return dev.turboism.sdk.cubism.model.RotationChainPoseService.forModel(
                                facade.model().active(), facade.authoringTransactions())
                        .validateChain(chainDeformerIds);
            }

            @Override
            public PoseSolveResult solveFk(final FkPoseRequest request) {
                Objects.requireNonNull(request, "request");
                if (request.executionMode() == ExecutionMode.DRY_RUN) {
                    facade.requireModelRead("cubism.rotationChainPose.solveFk.dryRun");
                    if (!facade.source.isHostPresent() || !facade.hasActiveModel()) return unavailable.solveFk(request);
                    return dev.turboism.sdk.cubism.model.RotationChainPoseService.forModel(
                                    facade.model().active(), facade.authoringTransactions())
                            .solveFk(request);
                }
                facade.requireModelWrite("cubism.rotationChainPose.solveFk.commit");
                if (!facade.source.isHostPresent() || !facade.hasActiveModel()) return unavailable.solveFk(request);
                final CubismOperation operation = request.writeTargetKind() == WriteTargetKind.ORDINARY_KEYFORM
                        ? CubismOperation.SET_ROTATION_KEYFORM_FORMS_BATCH
                        : CubismOperation.REPLACE_ROTATION_DEFORMER_FORM;
                final String subject = request.chainDeformerIds().isEmpty()
                        ? "cubism.rotationChainPose.solveFk.commit"
                        : request.chainDeformerIds().get(0).value();
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        operation,
                        subject,
                        () -> dev.turboism.sdk.cubism.model.RotationChainPoseService.forModel(
                                        facade.model().active(), facade.authoringTransactions())
                                .solveFk(request),
                        result -> result != null && result.status() == Status.APPLIED);
            }

            @Override
            public PoseSolveResult solveIk(final IkPoseRequest request) {
                Objects.requireNonNull(request, "request");
                if (request.executionMode() == ExecutionMode.DRY_RUN) {
                    facade.requireModelRead("cubism.rotationChainPose.solveIk.dryRun");
                    if (!facade.source.isHostPresent() || !facade.hasActiveModel()) return unavailable.solveIk(request);
                    return dev.turboism.sdk.cubism.model.RotationChainPoseService.forModel(
                                    facade.model().active(), facade.authoringTransactions())
                            .solveIk(request);
                }
                facade.requireModelWrite("cubism.rotationChainPose.solveIk.commit");
                if (!facade.source.isHostPresent() || !facade.hasActiveModel()) return unavailable.solveIk(request);
                final CubismOperation operation = request.writeTargetKind() == WriteTargetKind.ORDINARY_KEYFORM
                        ? CubismOperation.SET_ROTATION_KEYFORM_FORMS_BATCH
                        : CubismOperation.REPLACE_ROTATION_DEFORMER_FORM;
                final String subject = request.chainDeformerIds().isEmpty()
                        ? "cubism.rotationChainPose.solveIk.commit"
                        : request.chainDeformerIds().get(0).value();
                return CubismFacadeAdapters.runSemanticWithOutcome(
                        facade,
                        operation,
                        subject,
                        () -> dev.turboism.sdk.cubism.model.RotationChainPoseService.forModel(
                                        facade.model().active(), facade.authoringTransactions())
                                .solveIk(request),
                        result -> result != null && result.status() == Status.APPLIED);
            }
        };
    }
}
