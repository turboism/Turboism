package dev.turboism.adapter.cubism;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutService;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.psd.RuntimePsdExportService;
import dev.turboism.psd.RuntimePsdReplaceService;
import dev.turboism.sdk.cubism.CubismActivitySnapshot;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The runtime's implementation of the plugin-facing Cubism facade.
 *
 * <p>Every accessor is permission-checked and scope-checked: reads require the corresponding
 * {@code turboism.cubism.*} permission of the owning plugin, and any call made after that plugin has
 * been disabled fails with {@link IllegalStateException} rather than touching the host, so a leaked
 * facade reference cannot outlive its plugin.
 *
 * <p>The snapshots handed out are immutable projections of host state taken at call time; they do not
 * track later host changes. Calls are expected to originate on the Cubism host thread. Where the host
 * offers no capability, the facade degrades to empty snapshots and no-op services instead of throwing.
 */
public final class CubismFacadeImpl implements CubismFacade {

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
    private static final String ONION_SKIN_READ = "onionSkin.read";
    private static final String ONION_SKIN_WRITE = "onionSkin.write";
    private static final String GUIDE_IMAGE_READ = "modelGuideImages.read";
    private static final String GUIDE_IMAGE_WRITE = "modelGuideImages.write";

    @Override
    public dev.turboism.sdk.cubism.onionskin.OnionSkinService onionSkin() {
        requireActiveScope();
        return new dev.turboism.sdk.cubism.onionskin.OnionSkinService() {
            @Override
            public boolean isAvailable() {
                requireModelRead(ONION_SKIN_READ);
                return source.isHostPresent() && onionSkinService.isAvailable();
            }

            @Override
            public dev.turboism.sdk.cubism.onionskin.OnionSkinSnapshot snapshot() {
                requireModelRead(ONION_SKIN_READ);
                if (!source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.onionskin.OnionSkinService.unavailable()
                            .snapshot();
                }
                return onionSkinService.snapshot();
            }

            @Override
            public dev.turboism.sdk.cubism.onionskin.OnionSkinViewSettings updateSettings(
                    final dev.turboism.sdk.cubism.onionskin.OnionSkinView view,
                    final dev.turboism.sdk.cubism.onionskin.OnionSkinSettingsPatch patch) {
                requireModelRead(ONION_SKIN_WRITE);
                requireModelWrite(ONION_SKIN_WRITE);
                if (!source.isHostPresent()) {
                    throw new UnsupportedOperationException(ONION_SKIN_WRITE);
                }
                return onionSkinService.updateSettings(view, patch);
            }

            @Override
            public boolean setEnabled(
                    final dev.turboism.sdk.cubism.onionskin.OnionSkinView view, final boolean enabled) {
                requireModelRead(ONION_SKIN_WRITE);
                requireModelWrite(ONION_SKIN_WRITE);
                if (!source.isHostPresent()) {
                    throw new UnsupportedOperationException(ONION_SKIN_WRITE);
                }
                return onionSkinService.setEnabled(view, enabled);
            }

            @Override
            public dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerState markers() {
                requireModelRead(ONION_SKIN_READ);
                if (!source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.onionskin.OnionSkinService.unavailable()
                            .markers();
                }
                return onionSkinService.markers();
            }

            @Override
            public dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerState addMarker(final int frame) {
                requireModelRead(ONION_SKIN_WRITE);
                requireModelWrite(ONION_SKIN_WRITE);
                if (!source.isHostPresent()) {
                    throw new UnsupportedOperationException(ONION_SKIN_WRITE);
                }
                return onionSkinService.addMarker(frame);
            }

            @Override
            public dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerState removeMarker(final int frame) {
                requireModelRead(ONION_SKIN_WRITE);
                requireModelWrite(ONION_SKIN_WRITE);
                if (!source.isHostPresent()) {
                    throw new UnsupportedOperationException(ONION_SKIN_WRITE);
                }
                return onionSkinService.removeMarker(frame);
            }

            @Override
            public dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerState setMarkersLocked(final boolean locked) {
                requireModelRead(ONION_SKIN_WRITE);
                requireModelWrite(ONION_SKIN_WRITE);
                if (!source.isHostPresent()) {
                    throw new UnsupportedOperationException(ONION_SKIN_WRITE);
                }
                return onionSkinService.setMarkersLocked(locked);
            }

            @Override
            public java.util.Optional<Integer> navigateMarker(
                    final dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerDirection direction) {
                requireModelRead(ONION_SKIN_WRITE);
                requireModelWrite(ONION_SKIN_WRITE);
                if (!source.isHostPresent()) {
                    throw new UnsupportedOperationException(ONION_SKIN_WRITE);
                }
                return onionSkinService.navigateMarker(direction);
            }

            @Override
            public dev.turboism.sdk.plugin.Registration observe(
                    final java.util.function.Consumer<dev.turboism.sdk.cubism.onionskin.OnionSkinSnapshot> listener) {
                requireModelRead(ONION_SKIN_READ);
                if (!source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.onionskin.OnionSkinService.unavailable()
                            .observe(listener);
                }
                return onionSkinService.observe(listener);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.guide.ModelGuideImageService modelGuideImages() {
        requireActiveScope();
        return new dev.turboism.sdk.cubism.guide.ModelGuideImageService() {
            @Override
            public boolean isAvailable() {
                requireModelRead(GUIDE_IMAGE_READ);
                return source.isHostPresent() && modelGuideImageService.isAvailable();
            }

            @Override
            public java.util.List<dev.turboism.sdk.cubism.guide.ModelGuideImage> list() {
                requireModelRead(GUIDE_IMAGE_READ);
                if (!source.isHostPresent()) {
                    return java.util.List.of();
                }
                return modelGuideImageService.list();
            }

            @Override
            public dev.turboism.sdk.cubism.guide.ModelGuideImage importImage(
                    final dev.turboism.sdk.cubism.guide.ModelGuideImageImportRequest request) {
                requireModelRead(GUIDE_IMAGE_WRITE);
                requireModelWrite(GUIDE_IMAGE_WRITE);
                permissionGate.require(EDIT_PERMISSION, GUIDE_IMAGE_WRITE);
                if (!source.isHostPresent()) {
                    throw new UnsupportedOperationException(GUIDE_IMAGE_WRITE);
                }
                return modelGuideImageService.importImage(request);
            }

            @Override
            public dev.turboism.sdk.cubism.guide.ModelGuideImage setVisible(
                    final dev.turboism.sdk.cubism.guide.GuideImageId id, final boolean visible) {
                requireModelRead(GUIDE_IMAGE_WRITE);
                requireModelWrite(GUIDE_IMAGE_WRITE);
                permissionGate.require(EDIT_PERMISSION, GUIDE_IMAGE_WRITE);
                if (!source.isHostPresent()) {
                    throw new UnsupportedOperationException(GUIDE_IMAGE_WRITE);
                }
                return modelGuideImageService.setVisible(id, visible);
            }

            @Override
            public dev.turboism.sdk.cubism.guide.ModelGuideImage update(
                    final dev.turboism.sdk.cubism.guide.GuideImageId id,
                    final dev.turboism.sdk.cubism.guide.ModelGuideImageUpdate update) {
                requireModelRead(GUIDE_IMAGE_WRITE);
                requireModelWrite(GUIDE_IMAGE_WRITE);
                permissionGate.require(EDIT_PERMISSION, GUIDE_IMAGE_WRITE);
                if (!source.isHostPresent()) {
                    throw new UnsupportedOperationException(GUIDE_IMAGE_WRITE);
                }
                return modelGuideImageService.update(id, update);
            }

            @Override
            public boolean remove(final dev.turboism.sdk.cubism.guide.GuideImageId id) {
                requireModelRead(GUIDE_IMAGE_WRITE);
                requireModelWrite(GUIDE_IMAGE_WRITE);
                permissionGate.require(EDIT_PERMISSION, GUIDE_IMAGE_WRITE);
                if (!source.isHostPresent()) {
                    throw new UnsupportedOperationException(GUIDE_IMAGE_WRITE);
                }
                return modelGuideImageService.remove(id);
            }

            @Override
            public dev.turboism.sdk.plugin.Registration observe(
                    final java.util.function.Consumer<java.util.List<dev.turboism.sdk.cubism.guide.ModelGuideImage>>
                            listener) {
                requireModelRead(GUIDE_IMAGE_READ);
                if (!source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.guide.ModelGuideImageService.unavailable()
                            .observe(listener);
                }
                return modelGuideImageService.observe(listener);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.skinning.SkinningService skinning() {
        requireActiveScope();
        return new dev.turboism.sdk.cubism.skinning.SkinningService() {
            @Override
            public Inspection inspect() {
                requireModelRead(SKINNING_INSPECT);
                if (!source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.skinning.SkinningService.unavailable()
                            .inspect();
                }
                return skinningService.inspect();
            }

            @Override
            public java.util.List<String> apply(final String artMeshId, final java.util.List<String> chain) {
                requireModelRead(SKINNING_APPLY);
                requireModelWrite(SKINNING_APPLY);
                permissionGate.require(EDIT_PERMISSION, SKINNING_APPLY);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(SKINNING_APPLY);
                return skinningService.apply(artMeshId, chain);
            }

            @Override
            public java.util.List<String> apply(final ApplyRequest request) {
                requireModelRead(SKINNING_APPLY);
                requireModelWrite(SKINNING_APPLY);
                permissionGate.require(EDIT_PERMISSION, SKINNING_APPLY);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(SKINNING_APPLY);
                return skinningService.apply(request);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.deformpath.DeformPathService deformPaths() {
        requireActiveScope();
        return new dev.turboism.sdk.cubism.deformpath.DeformPathService() {
            private static final String INSPECT_OP = "deformPaths.inspect";
            private static final String CREATE_OP = "deformPaths.create";
            private static final String UPDATE_OP = "deformPaths.updatePoints";
            private static final String REMOVE_OP = "deformPaths.remove";

            @Override
            public Inspection inspect(final java.util.Optional<String> artMeshId) {
                requireModelRead(INSPECT_OP);
                if (!source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.deformpath.DeformPathService.unavailable()
                            .inspect(artMeshId);
                }
                return deformPathService.inspect(artMeshId);
            }

            @Override
            public TargetInspection inspectTarget(final InspectRequest request) {
                requireModelRead(INSPECT_OP);
                if (!source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.deformpath.DeformPathService.unavailable()
                            .inspectTarget(request);
                }
                return deformPathService.inspectTarget(request);
            }

            @Override
            public CreatedCurve create(final CreateRequest request) {
                requireModelRead(CREATE_OP);
                requireModelWrite(CREATE_OP);
                permissionGate.require(EDIT_PERMISSION, CREATE_OP);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(CREATE_OP);
                return deformPathService.create(request);
            }

            @Override
            public TargetCreatedCurve createTarget(final TargetCreateRequest request) {
                requireModelRead(CREATE_OP);
                requireModelWrite(CREATE_OP);
                permissionGate.require(EDIT_PERMISSION, CREATE_OP);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(CREATE_OP);
                return deformPathService.createTarget(request);
            }

            @Override
            public UpdatedCurve updatePoints(final UpdatePointsRequest request) {
                requireModelRead(UPDATE_OP);
                requireModelWrite(UPDATE_OP);
                permissionGate.require(EDIT_PERMISSION, UPDATE_OP);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(UPDATE_OP);
                return deformPathService.updatePoints(request);
            }

            @Override
            public TargetUpdatedCurve updateTargetPoints(final TargetUpdatePointsRequest request) {
                requireModelRead(UPDATE_OP);
                requireModelWrite(UPDATE_OP);
                permissionGate.require(EDIT_PERMISSION, UPDATE_OP);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(UPDATE_OP);
                return deformPathService.updateTargetPoints(request);
            }

            @Override
            public RemoveResult remove(final String artMeshId, final java.util.Optional<String> curveId) {
                requireModelRead(REMOVE_OP);
                requireModelWrite(REMOVE_OP);
                permissionGate.require(EDIT_PERMISSION, REMOVE_OP);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(REMOVE_OP);
                return deformPathService.remove(artMeshId, curveId);
            }

            @Override
            public TargetRemoveResult removeTarget(final Target target, final java.util.Optional<String> curveId) {
                requireModelRead(REMOVE_OP);
                requireModelWrite(REMOVE_OP);
                permissionGate.require(EDIT_PERMISSION, REMOVE_OP);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(REMOVE_OP);
                return deformPathService.removeTarget(target, curveId);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.template.ModelTemplateService templates() {
        requireActiveScope();
        return new dev.turboism.sdk.cubism.template.ModelTemplateService() {
            @Override
            public TemplateCatalog list() {
                requireModelRead(TEMPLATE_LIST);
                if (!source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.template.ModelTemplateService.unavailable()
                            .list();
                }
                return modelTemplateService.list();
            }

            @Override
            public TemplateEntry create(final CreateRequest request) {
                requireModelRead(TEMPLATE_CREATE);
                requireModelWrite(TEMPLATE_CREATE);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(TEMPLATE_CREATE);
                return modelTemplateService.create(request);
            }

            @Override
            public TemplateEntry importTemplate(final ImportRequest request) {
                requireModelRead(TEMPLATE_IMPORT);
                requireModelWrite(TEMPLATE_IMPORT);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(TEMPLATE_IMPORT);
                return modelTemplateService.importTemplate(request);
            }

            @Override
            public boolean delete(final String templateId) {
                requireModelRead(TEMPLATE_DELETE);
                requireModelWrite(TEMPLATE_DELETE);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(TEMPLATE_DELETE);
                return modelTemplateService.delete(templateId);
            }

            @Override
            public TemplatePreview preview(final PreviewRequest request) {
                requireModelRead(TEMPLATE_PREVIEW);
                if (!source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.template.ModelTemplateService.unavailable()
                            .preview(request);
                }
                return modelTemplateService.preview(request);
            }

            @Override
            public ApplyResult apply(final ApplyRequest request) {
                requireModelRead(TEMPLATE_APPLY);
                requireModelWrite(TEMPLATE_APPLY);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(TEMPLATE_APPLY);
                return modelTemplateService.apply(request);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.physics.PhysicsSimulatorService physicsSimulator() {
        requireActiveScope();
        final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService unavailable =
                dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.unavailable();
        return new dev.turboism.sdk.cubism.physics.PhysicsSimulatorService() {
            @Override
            public PresetCatalog listPresets() {
                requireModelRead(PHYSICS_PRESET_LIST);
                if (!source.isHostPresent()) return unavailable.listPresets();
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.listPresets();
            }

            @Override
            public PresetEntry createPreset(final CreatePresetRequest request) {
                requirePhysicsWrite(PHYSICS_PRESET_CREATE);
                if (!source.isHostPresent()) return unavailable.createPreset(request);
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.createPreset(request);
            }

            @Override
            public PresetEntry updatePreset(final CreatePresetRequest request) {
                requirePhysicsWrite(PHYSICS_PRESET_UPDATE);
                if (!source.isHostPresent()) return unavailable.updatePreset(request);
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.updatePreset(request);
            }

            @Override
            public PresetEntry renamePreset(
                    final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind kind,
                    final String currentName,
                    final String newName) {
                requirePhysicsWrite(PHYSICS_PRESET_RENAME);
                if (!source.isHostPresent()) return unavailable.renamePreset(kind, currentName, newName);
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.renamePreset(
                        kind, currentName, newName);
            }

            @Override
            public boolean deletePreset(
                    final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind kind, final String name) {
                requirePhysicsWrite(PHYSICS_PRESET_DELETE);
                if (!source.isHostPresent()) return unavailable.deletePreset(kind, name);
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.deletePreset(kind, name);
            }

            @Override
            public PresetCatalog importPresetsXml(final byte[] xmlBytes) {
                requirePhysicsWrite(PHYSICS_PRESET_IMPORT);
                if (!source.isHostPresent()) return unavailable.importPresetsXml(xmlBytes);
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.importPresetsXml(xmlBytes);
            }

            @Override
            public byte[] exportPresetsXml() {
                requireModelRead(PHYSICS_PRESET_EXPORT);
                if (!source.isHostPresent()) return unavailable.exportPresetsXml();
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.exportPresetsXml();
            }

            @Override
            public PresetCatalog resetPresets(
                    final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind kind) {
                requirePhysicsWrite(PHYSICS_PRESET_RESET);
                if (!source.isHostPresent()) return unavailable.resetPresets(kind);
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.resetPresets(kind);
            }

            @Override
            public dev.turboism.sdk.cubism.model.PhysicsSettings applyPreset(final ApplyPresetRequest request) {
                requirePhysicsWrite(PHYSICS_PRESET_APPLY);
                if (!source.isHostPresent()) return unavailable.applyPreset(request);
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.applyPreset(request);
            }

            @Override
            public SimulationResult simulate(final SimulationRequest request) {
                requirePhysicsWrite(PHYSICS_SIMULATE);
                if (!source.isHostPresent()) return unavailable.simulate(request);
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.simulate(request);
            }

            @Override
            public OutputAdjustmentResult adjustOutputScale(final OutputAdjustmentRequest request) {
                requirePhysicsWrite(PHYSICS_OUTPUT_SCALE);
                if (!source.isHostPresent()) return unavailable.adjustOutputScale(request);
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.adjustOutputScale(request);
            }

            @Override
            public PhysicsJsonImportResult importPhysicsJson(final byte[] jsonBytes) {
                requirePhysicsWrite(PHYSICS_JSON_IMPORT);
                if (!source.isHostPresent()) return unavailable.importPhysicsJson(jsonBytes);
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.importPhysicsJson(jsonBytes);
            }

            @Override
            public PhysicsJsonExportResult exportPhysicsJson(final boolean includeFps) {
                requireModelRead(PHYSICS_JSON_EXPORT);
                if (!source.isHostPresent()) return unavailable.exportPhysicsJson(includeFps);
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.exportPhysicsJson(includeFps);
            }

            @Override
            public int resetCalculationFps() {
                requirePhysicsWrite(PHYSICS_RESET_FPS);
                if (!source.isHostPresent()) return unavailable.resetCalculationFps();
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.resetCalculationFps();
            }

            @Override
            public List<CursorTrackingBinding> cursorTrackingSettings() {
                requireModelRead(PHYSICS_CURSOR_READ);
                if (!source.isHostPresent()) return unavailable.cursorTrackingSettings();
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.cursorTrackingSettings();
            }

            @Override
            public List<CursorTrackingBinding> replaceCursorTrackingSettings(
                    final List<CursorTrackingBinding> bindings) {
                requirePhysicsWrite(PHYSICS_CURSOR_WRITE);
                if (!source.isHostPresent()) return unavailable.replaceCursorTrackingSettings(bindings);
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.replaceCursorTrackingSettings(
                        bindings);
            }

            @Override
            public void resetParametersToDefault() {
                requirePhysicsWrite(PHYSICS_RESET_PARAMETERS);
                if (!source.isHostPresent()) {
                    unavailable.resetParametersToDefault();
                    return;
                }
                dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.resetParametersToDefault();
            }

            @Override
            public int cleanInvalidParameters() {
                requirePhysicsWrite(PHYSICS_CLEAN_PARAMETERS);
                if (!source.isHostPresent()) return unavailable.cleanInvalidParameters();
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.cleanInvalidParameters();
            }

            @Override
            public SimulatorWindowState windowState() {
                requireModelRead(PHYSICS_WINDOW_STATE);
                if (!source.isHostPresent()) return unavailable.windowState();
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.windowState();
            }

            @Override
            public SimulatorWindowState openWindow() {
                requirePhysicsWrite(PHYSICS_WINDOW_OPEN);
                if (!source.isHostPresent()) return unavailable.openWindow();
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.openWindow();
            }

            @Override
            public boolean closeWindow() {
                requirePhysicsWrite(PHYSICS_WINDOW_CLOSE);
                if (!source.isHostPresent()) return unavailable.closeWindow();
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.closeWindow();
            }

            @Override
            public SimulatorWindowState configureWindow(final WindowControlRequest request) {
                requirePhysicsWrite(PHYSICS_WINDOW_CONFIGURE);
                if (!source.isHostPresent()) return unavailable.configureWindow(request);
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.configureWindow(request);
            }

            @Override
            public PlaylistCatalog playlists() {
                requireModelRead(PHYSICS_PLAYLIST_READ);
                if (!source.isHostPresent()) return unavailable.playlists();
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.playlists();
            }

            @Override
            public PlaylistCatalog managePlaylists(final PlaylistMutationRequest request) {
                requirePhysicsWrite(PHYSICS_PLAYLIST_WRITE);
                if (!source.isHostPresent()) return unavailable.managePlaylists(request);
                return dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.managePlaylists(request);
            }

            /** Requires the model read and write grants plus the authoring permission. */
            private void requirePhysicsWrite(final String operation) {
                requireModelRead(operation);
                requireModelWrite(operation);
            }
        };
    }

    public static final String PROJECT_READ_PERMISSION = PermissionIds.TURBOISM_CUBISM_PROJECT_READ;
    public static final String MODEL_READ_PERMISSION = PermissionIds.TURBOISM_CUBISM_MODEL_READ;
    public static final String MODEL_WRITE_PERMISSION = PermissionIds.TURBOISM_CUBISM_MODEL_WRITE;
    public static final String MESH_READ_PERMISSION = PermissionIds.TURBOISM_CUBISM_MESH_READ;
    public static final String EDIT_PERMISSION = PermissionIds.TURBOISM_CUBISM_EDIT;

    private static final HostSnapshotSource.HostSelection EMPTY_SELECTION =
            new HostSnapshotSource.HostSelection(List.of(), Optional.empty(), Optional.empty(), Optional.empty());

    private final HostSnapshotSource source;
    final CubismPermissionGate permissionGate;
    private final ImmutableSnapshotFactory snapshotFactory;
    private final CubismModelAccess modelAccess;
    private CubismHistory history = CubismHistory.unavailable();
    private AuthoringTransactionService authoringTransactions = AuthoringTransactionService.unavailable();
    private dev.turboism.sdk.cubism.edit.EditSessionService editSessions =
            dev.turboism.sdk.cubism.edit.EditSessionService.unavailable();
    private dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror =
            dev.turboism.sdk.cubism.mirror.WarpMirrorService.unavailable();
    private dev.turboism.sdk.cubism.skinning.SkinningService skinningService =
            dev.turboism.sdk.cubism.skinning.SkinningService.unavailable();
    private dev.turboism.sdk.cubism.template.ModelTemplateService modelTemplateService =
            dev.turboism.sdk.cubism.template.ModelTemplateService.unavailable();
    private dev.turboism.sdk.cubism.deformpath.DeformPathService deformPathService =
            dev.turboism.sdk.cubism.deformpath.DeformPathService.unavailable();
    private dev.turboism.sdk.cubism.onionskin.OnionSkinService onionSkinService =
            dev.turboism.sdk.cubism.onionskin.OnionSkinService.unavailable();
    private dev.turboism.sdk.cubism.guide.ModelGuideImageService modelGuideImageService =
            dev.turboism.sdk.cubism.guide.ModelGuideImageService.unavailable();
    private final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime;
    final ParameterLifecycleCoordinator parameterLifecycle;
    final PartLifecycleCoordinator partLifecycle;
    private final TextureAtlasLayoutService textureAtlasLayouts;
    final EditorObjectLifecycleCoordinator editorObjectLifecycle;
    private final BooleanSupplier activeScope;
    private final RuntimeTextureAtlasEditorUi textureAtlasEditorUi;
    private final RuntimeTextureAtlasEditorSession textureAtlasEditorSession;
    private final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms;
    private RuntimePsdExportService psdExportService;
    private RuntimePsdReplaceService psdReplaceService;
    /** Plugin scope auto-tied to atlas registrations; null outside the production composition. */
    private dev.turboism.sdk.plugin.DisposableScope pluginScope;

    private volatile BooleanSupplier pluginSealed = () -> false;

    private static final SelectionSnapshot EMPTY_RUNTIME_SELECTION =
            new SelectionSnapshot(List.of(), Optional.empty(), Optional.empty(), Optional.empty());

    final Object animationGraphOwner = new Object();

    public CubismFacadeImpl(final HostSnapshotSource source, final CubismPermissionGate permissionGate) {
        this(
                source,
                permissionGate,
                new ImmutableSnapshotFactory(),
                CubismFacadeAdapters.unavailableModelAccess(),
                new ParameterLifecycleCoordinator(),
                new PartLifecycleCoordinator(),
                new RuntimeTextureAtlasLayoutService(new TextureAtlasLayoutCoordinator(), permissionGate),
                new EditorObjectLifecycleCoordinator(),
                () -> true,
                new RuntimeTextureAtlasEditorUi(),
                RuntimeTextureAtlasEditorSession.unavailable(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess) {
        this(
                source,
                permissionGate,
                new ImmutableSnapshotFactory(),
                modelAccess,
                new ParameterLifecycleCoordinator(),
                new PartLifecycleCoordinator(),
                new RuntimeTextureAtlasLayoutService(new TextureAtlasLayoutCoordinator(), permissionGate),
                new EditorObjectLifecycleCoordinator(),
                () -> true,
                new RuntimeTextureAtlasEditorUi(),
                RuntimeTextureAtlasEditorSession.unavailable(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final ParameterLifecycleCoordinator parameterLifecycle) {
        this(
                source,
                permissionGate,
                new ImmutableSnapshotFactory(),
                modelAccess,
                parameterLifecycle,
                new PartLifecycleCoordinator(),
                new RuntimeTextureAtlasLayoutService(new TextureAtlasLayoutCoordinator(), permissionGate),
                new EditorObjectLifecycleCoordinator(),
                () -> true,
                new RuntimeTextureAtlasEditorUi(),
                RuntimeTextureAtlasEditorSession.unavailable(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle) {
        this(
                source,
                permissionGate,
                new ImmutableSnapshotFactory(),
                modelAccess,
                parameterLifecycle,
                partLifecycle,
                new RuntimeTextureAtlasLayoutService(new TextureAtlasLayoutCoordinator(), permissionGate),
                new EditorObjectLifecycleCoordinator(),
                () -> true,
                new RuntimeTextureAtlasEditorUi(),
                RuntimeTextureAtlasEditorSession.unavailable(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final BooleanSupplier activeScope) {
        this(
                source,
                permissionGate,
                modelAccess,
                parameterLifecycle,
                partLifecycle,
                new TextureAtlasLayoutCoordinator(),
                new EditorObjectLifecycleCoordinator(),
                activeScope);
    }

    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope) {
        this(
                source,
                permissionGate,
                modelAccess,
                CubismFacadeAdapters.unavailableCoreRuntime(),
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                new dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator(),
                editorObjectLifecycle,
                activeScope,
                new RuntimeTextureAtlasEditorUi(),
                RuntimeTextureAtlasEditorSession.unavailable(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms) {
        this(
                source,
                permissionGate,
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                nativeInvocations,
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms,
                (RuntimePsdExportService) null,
                (RuntimePsdReplaceService) null);
    }

    CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms,
            final RuntimePsdExportService psdExportService,
            final RuntimePsdReplaceService psdReplaceService) {
        this(
                source,
                permissionGate,
                new ImmutableSnapshotFactory(),
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                new RuntimeTextureAtlasLayoutService(textureAtlasLayouts, permissionGate, nativeInvocations),
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms,
                psdExportService,
                psdReplaceService);
    }

    /**
     * Full production construction seam including the native Undo history
     * access. Kept separate from the canonical constructor so existing
     * callers stay source-compatible; history is installed only by the
     * verified host-session wiring.
     */
    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms,
            final CubismHistory history) {
        this(
                source,
                permissionGate,
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                nativeInvocations,
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms,
                history,
                AuthoringTransactionService.unavailable());
    }

    /** Full production construction seam including history and authoring transactions. */
    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms,
            final CubismHistory history,
            final AuthoringTransactionService authoringTransactions) {
        this(
                source,
                permissionGate,
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                nativeInvocations,
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms,
                history,
                authoringTransactions,
                null,
                () -> false);
    }

    /**
     * Production seam that additionally binds texture-atlas algorithm registrations to the
     * plugin's {@link DisposableScope}, so a plugin that forgets to close a registration is
     * still detached — after waiting for its in-flight dispatches — when the scope closes.
     */
    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms,
            final CubismHistory history,
            final AuthoringTransactionService authoringTransactions,
            final dev.turboism.sdk.plugin.DisposableScope pluginScope,
            final BooleanSupplier pluginSealed) {
        this(
                source,
                permissionGate,
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                nativeInvocations,
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms);
        this.history = Objects.requireNonNull(history, "history");
        this.authoringTransactions = Objects.requireNonNull(authoringTransactions, "authoringTransactions");
        this.pluginScope = pluginScope;
        this.pluginSealed = Objects.requireNonNull(pluginSealed, "pluginSealed");
    }

    /**
     * Full production construction seam including history, authoring transactions, and the
     * external-application editing-session service.
     */
    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms,
            final CubismHistory history,
            final AuthoringTransactionService authoringTransactions,
            final dev.turboism.sdk.cubism.edit.EditSessionService editSessions) {
        this(
                source,
                permissionGate,
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                nativeInvocations,
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms,
                history,
                authoringTransactions);
        this.editSessions = Objects.requireNonNull(editSessions, "editSessions");
    }

    /**
     * Full production seam combining plugin-scope owner liveness with the
     * external-application editing-session service.
     */
    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms,
            final CubismHistory history,
            final AuthoringTransactionService authoringTransactions,
            final dev.turboism.sdk.plugin.DisposableScope pluginScope,
            final BooleanSupplier pluginSealed,
            final dev.turboism.sdk.cubism.edit.EditSessionService editSessions) {
        this(
                source,
                permissionGate,
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                nativeInvocations,
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms,
                history,
                authoringTransactions,
                pluginScope,
                pluginSealed);
        this.editSessions = Objects.requireNonNull(editSessions, "editSessions");
    }

    /** Full production construction seam including editing sessions and the Warp mirror operation service. */
    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms,
            final CubismHistory history,
            final AuthoringTransactionService authoringTransactions,
            final dev.turboism.sdk.plugin.DisposableScope pluginScope,
            final BooleanSupplier pluginSealed,
            final dev.turboism.sdk.cubism.edit.EditSessionService editSessions,
            final dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror) {
        this(
                source,
                permissionGate,
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                nativeInvocations,
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms,
                history,
                authoringTransactions,
                pluginScope,
                pluginSealed,
                editSessions);
        this.warpMirror = Objects.requireNonNull(warpMirror, "warpMirror");
    }
    /** Full production seam with the external-edit PSD services bound to the shared registry. */
    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms,
            final CubismHistory history,
            final AuthoringTransactionService authoringTransactions,
            final RuntimePsdExportService psdExportService,
            final RuntimePsdReplaceService psdReplaceService,
            final dev.turboism.sdk.plugin.DisposableScope pluginScope,
            final BooleanSupplier pluginSealed,
            final dev.turboism.sdk.cubism.edit.EditSessionService editSessions,
            final dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror) {
        this(
                source,
                permissionGate,
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                nativeInvocations,
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms,
                history,
                authoringTransactions,
                pluginScope,
                pluginSealed,
                editSessions,
                warpMirror);
        this.psdExportService = psdExportService;
        this.psdReplaceService = psdReplaceService;
    }

    /**
     * Full production seam including session-bound Glue Skinning and Model Template services.
     *
     * @param source host snapshot source
     * @param permissionGate Cubism permission gate
     * @param modelAccess Cubism model access
     * @param coreRuntime Cubism Core runtime info
     * @param parameterLifecycle parameter lifecycle coordinator
     * @param partLifecycle part lifecycle coordinator
     * @param textureAtlasLayouts texture atlas layout coordinator
     * @param nativeInvocations texture atlas native invocation coordinator
     * @param editorObjectLifecycle editor object lifecycle coordinator
     * @param activeScope active plugin scope supplier
     * @param textureAtlasEditorUi texture atlas editor UI service
     * @param textureAtlasEditorSession texture atlas editor session
     * @param textureAtlasAlgorithms texture atlas layout algorithm registry
     * @param history Cubism history service
     * @param authoringTransactions authoring transaction service
     * @param psdExportService PSD export service
     * @param psdReplaceService PSD replace service
     * @param pluginScope plugin disposable scope
     * @param pluginSealed plugin sealed state supplier
     * @param editSessions edit session service
     * @param warpMirror warp mirror service
     * @param skinningService session-bound Glue Skinning service
     * @param modelTemplateService session-bound Model Template service
     */
    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms,
            final CubismHistory history,
            final AuthoringTransactionService authoringTransactions,
            final RuntimePsdExportService psdExportService,
            final RuntimePsdReplaceService psdReplaceService,
            final dev.turboism.sdk.plugin.DisposableScope pluginScope,
            final BooleanSupplier pluginSealed,
            final dev.turboism.sdk.cubism.edit.EditSessionService editSessions,
            final dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror,
            final dev.turboism.sdk.cubism.skinning.SkinningService skinningService,
            final dev.turboism.sdk.cubism.template.ModelTemplateService modelTemplateService) {
        this(
                source,
                permissionGate,
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                nativeInvocations,
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms,
                history,
                authoringTransactions,
                psdExportService,
                psdReplaceService,
                pluginScope,
                pluginSealed,
                editSessions,
                warpMirror,
                skinningService,
                modelTemplateService,
                dev.turboism.sdk.cubism.deformpath.DeformPathService.unavailable());
    }

    /**
     * Full production seam including session-bound Glue Skinning, Model Template, and Deform Path services.
     *
     * @param source host snapshot source
     * @param permissionGate Cubism permission gate
     * @param modelAccess Cubism model access
     * @param coreRuntime Cubism Core runtime info
     * @param parameterLifecycle parameter lifecycle coordinator
     * @param partLifecycle part lifecycle coordinator
     * @param textureAtlasLayouts texture atlas layout coordinator
     * @param nativeInvocations texture atlas native invocation coordinator
     * @param editorObjectLifecycle editor object lifecycle coordinator
     * @param activeScope active plugin scope supplier
     * @param textureAtlasEditorUi texture atlas editor UI service
     * @param textureAtlasEditorSession texture atlas editor session
     * @param textureAtlasAlgorithms texture atlas layout algorithm registry
     * @param history Cubism history service
     * @param authoringTransactions authoring transaction service
     * @param psdExportService PSD export service
     * @param psdReplaceService PSD replace service
     * @param pluginScope plugin disposable scope
     * @param pluginSealed plugin sealed state supplier
     * @param editSessions edit session service
     * @param warpMirror warp mirror service
     * @param skinningService session-bound Glue Skinning service
     * @param modelTemplateService session-bound Model Template service
     * @param deformPathService session-bound Deform Path service
     */
    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms,
            final CubismHistory history,
            final AuthoringTransactionService authoringTransactions,
            final RuntimePsdExportService psdExportService,
            final RuntimePsdReplaceService psdReplaceService,
            final dev.turboism.sdk.plugin.DisposableScope pluginScope,
            final BooleanSupplier pluginSealed,
            final dev.turboism.sdk.cubism.edit.EditSessionService editSessions,
            final dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror,
            final dev.turboism.sdk.cubism.skinning.SkinningService skinningService,
            final dev.turboism.sdk.cubism.template.ModelTemplateService modelTemplateService,
            final dev.turboism.sdk.cubism.deformpath.DeformPathService deformPathService) {
        this(
                source,
                permissionGate,
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                nativeInvocations,
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms,
                history,
                authoringTransactions,
                psdExportService,
                psdReplaceService,
                pluginScope,
                pluginSealed,
                editSessions,
                warpMirror);
        this.skinningService = Objects.requireNonNull(skinningService, "skinningService");
        this.modelTemplateService = Objects.requireNonNull(modelTemplateService, "modelTemplateService");
        this.deformPathService = Objects.requireNonNull(deformPathService, "deformPathService");
    }

    /**
     * Full production construction seam including Onion Skin and Model Guide Image services.
     *
     * @param source host snapshot source
     * @param permissionGate Cubism permission gate
     * @param modelAccess model access bridge
     * @param coreRuntime Cubism Core runtime metadata
     * @param parameterLifecycle parameter lifecycle coordinator
     * @param partLifecycle part lifecycle coordinator
     * @param textureAtlasLayouts texture atlas layout coordinator
     * @param nativeInvocations texture atlas native invocation coordinator
     * @param editorObjectLifecycle editor object lifecycle coordinator
     * @param activeScope supplier reporting whether the plugin scope is active
     * @param textureAtlasEditorUi texture atlas editor UI adapter
     * @param textureAtlasEditorSession texture atlas editor session adapter
     * @param textureAtlasAlgorithms texture atlas layout algorithm registry
     * @param history Cubism history adapter
     * @param authoringTransactions authoring transaction service
     * @param psdExportService PSD export service
     * @param psdReplaceService PSD replace service
     * @param pluginScope plugin disposable scope
     * @param pluginSealed supplier reporting whether plugin registration is sealed
     * @param editSessions edit session service
     * @param warpMirror warp mirror service
     * @param skinningService native skinning service
     * @param modelTemplateService native model template service
     * @param deformPathService native deform path service
     * @param onionSkinService native Onion Skin service
     * @param modelGuideImageService native Model Guide Image service
     */
    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms,
            final CubismHistory history,
            final AuthoringTransactionService authoringTransactions,
            final RuntimePsdExportService psdExportService,
            final RuntimePsdReplaceService psdReplaceService,
            final dev.turboism.sdk.plugin.DisposableScope pluginScope,
            final BooleanSupplier pluginSealed,
            final dev.turboism.sdk.cubism.edit.EditSessionService editSessions,
            final dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror,
            final dev.turboism.sdk.cubism.skinning.SkinningService skinningService,
            final dev.turboism.sdk.cubism.template.ModelTemplateService modelTemplateService,
            final dev.turboism.sdk.cubism.deformpath.DeformPathService deformPathService,
            final dev.turboism.sdk.cubism.onionskin.OnionSkinService onionSkinService,
            final dev.turboism.sdk.cubism.guide.ModelGuideImageService modelGuideImageService) {
        this(
                source,
                permissionGate,
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                nativeInvocations,
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms,
                history,
                authoringTransactions,
                psdExportService,
                psdReplaceService,
                pluginScope,
                pluginSealed,
                editSessions,
                warpMirror,
                skinningService,
                modelTemplateService,
                deformPathService);
        this.onionSkinService = Objects.requireNonNull(onionSkinService, "onionSkinService");
        this.modelGuideImageService = Objects.requireNonNull(modelGuideImageService, "modelGuideImageService");
    }

    /** Full production construction seam with the optional runtime PSD observation service. */
    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutCoordinator textureAtlasLayouts,
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms,
            final CubismHistory history,
            final AuthoringTransactionService authoringTransactions,
            final RuntimePsdExportService psdExportService,
            final RuntimePsdReplaceService psdReplaceService) {
        this(
                source,
                permissionGate,
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                nativeInvocations,
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms,
                psdExportService,
                psdReplaceService);
        this.history = Objects.requireNonNull(history, "history");
        this.authoringTransactions = Objects.requireNonNull(authoringTransactions, "authoringTransactions");
    }

    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope) {
        this(
                source,
                permissionGate,
                new ImmutableSnapshotFactory(),
                modelAccess,
                parameterLifecycle,
                partLifecycle,
                new RuntimeTextureAtlasLayoutService(new TextureAtlasLayoutCoordinator(), permissionGate),
                editorObjectLifecycle,
                activeScope,
                new RuntimeTextureAtlasEditorUi(),
                RuntimeTextureAtlasEditorSession.unavailable(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final ImmutableSnapshotFactory snapshotFactory,
            final CubismModelAccess modelAccess,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope) {
        this(
                source,
                permissionGate,
                snapshotFactory,
                modelAccess,
                CubismFacadeAdapters.unavailableCoreRuntime(),
                parameterLifecycle,
                partLifecycle,
                new RuntimeTextureAtlasLayoutService(new TextureAtlasLayoutCoordinator(), permissionGate),
                editorObjectLifecycle,
                activeScope,
                new RuntimeTextureAtlasEditorUi(),
                RuntimeTextureAtlasEditorSession.unavailable(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope) {
        this(
                source,
                permissionGate,
                new ImmutableSnapshotFactory(),
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                new RuntimeTextureAtlasLayoutService(new TextureAtlasLayoutCoordinator(), permissionGate),
                editorObjectLifecycle,
                activeScope,
                new RuntimeTextureAtlasEditorUi(),
                RuntimeTextureAtlasEditorSession.unavailable(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final CubismHistory history) {
        this(
                source,
                permissionGate,
                modelAccess,
                parameterLifecycle,
                partLifecycle,
                editorObjectLifecycle,
                activeScope);
        this.history = Objects.requireNonNull(history, "history");
    }

    CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final CubismModelAccess modelAccess,
            final BooleanSupplier activeScope,
            final AuthoringTransactionService authoringTransactions) {
        this(
                source,
                permissionGate,
                modelAccess,
                new ParameterLifecycleCoordinator(),
                new PartLifecycleCoordinator(),
                new EditorObjectLifecycleCoordinator(),
                activeScope);
        this.authoringTransactions = Objects.requireNonNull(authoringTransactions, "authoringTransactions");
    }

    CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final ImmutableSnapshotFactory snapshotFactory,
            final CubismModelAccess modelAccess) {
        this(
                source,
                permissionGate,
                snapshotFactory,
                modelAccess,
                new ParameterLifecycleCoordinator(),
                new PartLifecycleCoordinator(),
                new RuntimeTextureAtlasLayoutService(new TextureAtlasLayoutCoordinator(), permissionGate),
                new EditorObjectLifecycleCoordinator(),
                () -> true,
                new RuntimeTextureAtlasEditorUi(),
                RuntimeTextureAtlasEditorSession.unavailable(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final ImmutableSnapshotFactory snapshotFactory,
            final CubismModelAccess modelAccess,
            final ParameterLifecycleCoordinator parameterLifecycle) {
        this(
                source,
                permissionGate,
                snapshotFactory,
                modelAccess,
                parameterLifecycle,
                new PartLifecycleCoordinator(),
                new RuntimeTextureAtlasLayoutService(new TextureAtlasLayoutCoordinator(), permissionGate),
                new EditorObjectLifecycleCoordinator(),
                () -> true,
                new RuntimeTextureAtlasEditorUi(),
                RuntimeTextureAtlasEditorSession.unavailable(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final ImmutableSnapshotFactory snapshotFactory,
            final CubismModelAccess modelAccess,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle) {
        this(
                source,
                permissionGate,
                snapshotFactory,
                modelAccess,
                parameterLifecycle,
                partLifecycle,
                new RuntimeTextureAtlasLayoutService(new TextureAtlasLayoutCoordinator(), permissionGate),
                new EditorObjectLifecycleCoordinator(),
                () -> true,
                new RuntimeTextureAtlasEditorUi(),
                RuntimeTextureAtlasEditorSession.unavailable(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    public CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final dev.turboism.adapter.cubism.core.RuntimeCoreModelBackend coreBackend) {
        this(
                source,
                permissionGate,
                new ImmutableSnapshotFactory(),
                coreBackend.modelAccess(),
                coreBackend.coreRuntimeInfo(),
                new ParameterLifecycleCoordinator(),
                new PartLifecycleCoordinator(),
                new RuntimeTextureAtlasLayoutService(new TextureAtlasLayoutCoordinator(), permissionGate),
                new EditorObjectLifecycleCoordinator(),
                () -> true,
                new RuntimeTextureAtlasEditorUi(),
                RuntimeTextureAtlasEditorSession.unavailable(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime) {
        this(
                source,
                permissionGate,
                new ImmutableSnapshotFactory(),
                CubismFacadeAdapters.unavailableModelAccess(),
                coreRuntime,
                new ParameterLifecycleCoordinator(),
                new PartLifecycleCoordinator(),
                new RuntimeTextureAtlasLayoutService(new TextureAtlasLayoutCoordinator(), permissionGate),
                new EditorObjectLifecycleCoordinator(),
                () -> true,
                new RuntimeTextureAtlasEditorUi(),
                RuntimeTextureAtlasEditorSession.unavailable(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final ImmutableSnapshotFactory snapshotFactory,
            final CubismModelAccess modelAccess,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutService textureAtlasLayouts,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms) {
        this(
                source,
                permissionGate,
                snapshotFactory,
                modelAccess,
                CubismFacadeAdapters.unavailableCoreRuntime(),
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms);
    }

    CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final ImmutableSnapshotFactory snapshotFactory,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope) {
        this(
                source,
                permissionGate,
                snapshotFactory,
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                new RuntimeTextureAtlasLayoutService(new TextureAtlasLayoutCoordinator(), permissionGate),
                editorObjectLifecycle,
                activeScope,
                new RuntimeTextureAtlasEditorUi(),
                RuntimeTextureAtlasEditorSession.unavailable(),
                new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final ImmutableSnapshotFactory snapshotFactory,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutService textureAtlasLayouts,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms) {
        this(
                source,
                permissionGate,
                snapshotFactory,
                modelAccess,
                coreRuntime,
                parameterLifecycle,
                partLifecycle,
                textureAtlasLayouts,
                editorObjectLifecycle,
                activeScope,
                textureAtlasEditorUi,
                textureAtlasEditorSession,
                textureAtlasAlgorithms,
                null,
                null);
    }

    CubismFacadeImpl(
            final HostSnapshotSource source,
            final CubismPermissionGate permissionGate,
            final ImmutableSnapshotFactory snapshotFactory,
            final CubismModelAccess modelAccess,
            final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final TextureAtlasLayoutService textureAtlasLayouts,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final BooleanSupplier activeScope,
            final RuntimeTextureAtlasEditorUi textureAtlasEditorUi,
            final RuntimeTextureAtlasEditorSession textureAtlasEditorSession,
            final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms,
            final RuntimePsdExportService psdExportService,
            final RuntimePsdReplaceService psdReplaceService) {
        this.source = Objects.requireNonNull(source, "source");
        this.permissionGate = Objects.requireNonNull(permissionGate, "permissionGate");
        this.snapshotFactory = Objects.requireNonNull(snapshotFactory, "snapshotFactory");
        this.parameterLifecycle = Objects.requireNonNull(parameterLifecycle, "parameterLifecycle");
        this.partLifecycle = Objects.requireNonNull(partLifecycle, "partLifecycle");
        this.textureAtlasLayouts = Objects.requireNonNull(textureAtlasLayouts, "textureAtlasLayouts");
        this.editorObjectLifecycle = Objects.requireNonNull(editorObjectLifecycle, "editorObjectLifecycle");
        this.activeScope = Objects.requireNonNull(activeScope, "activeScope");
        this.coreRuntime = Objects.requireNonNull(coreRuntime, "coreRuntime");
        this.textureAtlasEditorUi =
                textureAtlasEditorUi == null ? new RuntimeTextureAtlasEditorUi() : textureAtlasEditorUi;
        this.textureAtlasEditorSession = textureAtlasEditorSession == null
                ? RuntimeTextureAtlasEditorSession.unavailable()
                : textureAtlasEditorSession;
        this.textureAtlasAlgorithms = textureAtlasAlgorithms == null
                ? new RuntimeTextureAtlasLayoutAlgorithmRegistry()
                : textureAtlasAlgorithms;
        this.psdExportService = psdExportService;
        this.psdReplaceService = psdReplaceService;
        this.modelAccess = CubismFacadeAdapters.permissionCheckedModelAccess(
                this, Objects.requireNonNull(modelAccess, "modelAccess"));
    }

    @Override
    public CubismRuntimeSnapshot runtime() {
        requireActiveScope();
        return runtimeSnapshot();
    }

    /**
     * Reads the runtime snapshot together with the host invalidation token it was taken at.
     *
     * <p>Callers that cache a snapshot can compare the version to decide whether a re-read is needed;
     * an unchanged version means the host reported no invalidation between the two reads.
     *
     * @return the snapshot and the host version it was observed at
     * @throws IllegalStateException     if the owning plugin has been disabled, making this facade
     *                                   reference stale
     * @throws CubismPermissionException if the owning plugin lacks the required read permission
     */
    public SnapshotWithVersion runtimeWithVersion() {
        requireActiveScope();
        final RuntimeRead read = observeRuntimeRead();
        // The version is derived from the very observation the snapshot was built from, so the two
        // can never disagree and the host is not read again just to compute it.
        return new SnapshotWithVersion(runtimeSnapshot(read), source.versionOfSdkRuntime(read.observed()));
    }

    /** Returns the original audit-capable gate for capability-aware read services. */
    public CubismReadPermissionGate readPermissionGate() {
        return permissionGate::require;
    }

    /**
     * One normalized runtime read at SDK level.
     *
     * <p>The source owns the pairing, so the project, the document, the model and the selection come
     * from one traversal and the active model is never read through a second document read. Sources
     * that already hold SDK snapshots skip the intermediate {@code Host*} projection entirely;
     * host-shaped observations are projected here exactly as before. The permission gate still runs
     * before any invalidation version is computed.</p>
     */
    private RuntimeRead observeRuntimeRead() {
        final HostSnapshotSource.SdkRuntimeObservation observed = source.observeSdkRuntime();
        if (observed.host() == null) {
            final Optional<DocumentSnapshot> document = Optional.ofNullable(observed.document());
            if (document.isPresent()) {
                permissionGate.require(MODEL_READ_PERMISSION, "runtime");
            }
            final Optional<ProjectSnapshot> project = observed.project() != null && projectReadAllowed()
                    ? Optional.of(observed.project())
                    : Optional.empty();
            return new RuntimeRead(
                    project,
                    document,
                    document.flatMap(DocumentSnapshot::model),
                    observed.selection() != null ? observed.selection() : EMPTY_RUNTIME_SELECTION,
                    observed);
        }
        final HostSnapshotSource.Observation host = observed.host();
        // Project-read denial redacts only the project portion; the model portion stays readable.
        final Optional<HostSnapshotSource.HostProject> project = runtimeProjectSnapshot(host.project());
        if (host.document().isPresent() || host.model().isPresent() || hasSelection(host.selection())) {
            permissionGate.require(MODEL_READ_PERMISSION, "runtime");
        }
        return new RuntimeRead(
                project.map(snapshotFactory::project),
                host.document().map(snapshotFactory::document),
                host.model().map(snapshotFactory::model),
                snapshotFactory.selection(host.selection()),
                observed);
    }

    private CubismRuntimeSnapshot runtimeSnapshot() {
        return runtimeSnapshot(observeRuntimeRead());
    }

    private CubismRuntimeSnapshot runtimeSnapshot(final RuntimeRead read) {
        final Optional<ModelSnapshot> model = read.model();
        return new CubismRuntimeSnapshot(
                read.project(),
                read.document(),
                model,
                read.selection(),
                model.map(ModelSnapshot::objects).orElseGet(List::of),
                model.map(ModelSnapshot::parameters).orElseGet(List::of),
                model.map(ModelSnapshot::artMeshes).orElseGet(List::of),
                model.map(ModelSnapshot::deformers).orElseGet(List::of));
    }

    /**
     * The normalized result of one runtime read: SDK-level snapshots plus the observation whose
     * evidence {@link HostSnapshotSource#versionOfSdkRuntime} versions.
     */
    private record RuntimeRead(
            Optional<ProjectSnapshot> project,
            Optional<DocumentSnapshot> document,
            Optional<ModelSnapshot> model,
            SelectionSnapshot selection,
            HostSnapshotSource.SdkRuntimeObservation observed) {}

    @Override
    public boolean isEditorForeground() {
        requireActiveScope();
        return source.isForeground();
    }

    @Override
    public CubismActivitySnapshot activity() {
        requireActiveScope();
        permissionGate.require(PROJECT_READ_PERMISSION, "activity");
        final HostSnapshotSource.SdkRuntimeObservation observed = source.observeSdkRuntime();
        final Optional<ProjectSnapshot> project = observed.host() != null
                ? observed.host().project().map(snapshotFactory::project)
                : Optional.ofNullable(observed.project());
        return new CubismActivitySnapshot(source.isForeground(), project, java.time.Instant.now());
    }

    @Override
    public Optional<ProjectSnapshot> activeProject() {
        requireActiveScope();
        permissionGate.require(PROJECT_READ_PERMISSION, "activeProject");
        final HostSnapshotSource.SdkRuntimeObservation observed = source.observeSdkRuntime();
        return observed.host() != null
                ? observed.host().project().map(snapshotFactory::project)
                : Optional.ofNullable(observed.project());
    }

    @Override
    public Optional<DocumentSnapshot> activeDocument() {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, "activeDocument");
        final HostSnapshotSource.SdkRuntimeObservation observed = source.observeSdkRuntime();
        return observed.host() != null
                ? observed.host().document().map(snapshotFactory::document)
                : Optional.ofNullable(observed.document());
    }

    @Override
    public boolean controlModelTab(
            String expectedId, String targetId, dev.turboism.sdk.cubism.CubismFacade.ModelTabAction action) {
        requireActiveScope();
        final String operation = "controlModelTab";
        permissionGate.require(PROJECT_READ_PERMISSION, operation);
        permissionGate.require(MODEL_READ_PERMISSION, operation);
        permissionGate.require(MODEL_WRITE_PERMISSION, operation);
        return source.controlModelTab(expectedId, targetId, action);
    }

    @Override
    public List<dev.turboism.sdk.cubism.CanvasHintSnapshot> activeCanvasHints() {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, "activeCanvasHints");
        return source.activeCanvasHints();
    }

    @Override
    public Optional<ModelSnapshot> activeModel() {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, "activeModel");
        final HostSnapshotSource.SdkRuntimeObservation observed = source.observeSdkRuntime();
        if (observed.host() != null) {
            return observed.host().model().map(snapshotFactory::model);
        }
        final Optional<DocumentSnapshot> document = Optional.ofNullable(observed.document());
        return document.filter(active -> active.kind() == DocumentKind.MODEL).flatMap(DocumentSnapshot::model);
    }

    @Override
    public dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime() {
        requireModelRead("coreRuntime");
        return CubismFacadeAdapters.permissionCheckedCoreRuntime(this, coreRuntime);
    }

    @Override
    public boolean isHostPresent() {
        requireActiveScope();
        return source.isHostPresent();
    }

    @Override
    public CubismModelAccess model() {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, "model");
        return modelAccess;
    }

    /**
     * Runtime-internal availability probe for the bound model access: answers
     * {@code modelAccess.isAvailable()} without the permission or active-scope
     * checks {@link #model()} performs, so service-level probes stay free of
     * side effects and grants.
     *
     * @return {@code true} while the bound model access reports a live delegate
     */
    public boolean isModelAccessAvailable() {
        return modelAccess.isAvailable();
    }

    @Override
    public dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror() {
        requireActiveScope();
        final dev.turboism.sdk.cubism.mirror.WarpMirrorService delegate = warpMirror;
        return new dev.turboism.sdk.cubism.mirror.WarpMirrorService() {
            @Override
            public dev.turboism.sdk.cubism.mirror.WarpMirrorResult apply(
                    final dev.turboism.sdk.cubism.mirror.WarpMirrorRequest request) {
                requireActiveScope();
                permissionGate.require(MODEL_READ_PERMISSION, "warpMirror.apply");
                permissionGate.require(MODEL_WRITE_PERMISSION, "warpMirror.apply");
                return delegate.apply(request);
            }
        };
    }

    @Override
    public CubismHistory history() {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, "history");
        final CubismHistory delegate = history;
        return CubismFacadeAdapters.historyView(this, delegate);
    }

    @Override
    public AuthoringTransactionService authoringTransactions() {
        requireActiveScope();
        final AuthoringTransactionService delegate = authoringTransactions;
        return CubismFacadeAdapters.authoringTransactionsView(this, delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.edit.EditSessionService edit() {
        requireActiveScope();
        final dev.turboism.sdk.cubism.edit.EditSessionService delegate = editSessions;
        return CubismFacadeAdapters.editSessionServiceView(this, delegate);
    }

    @Override
    public TextureAtlasLayoutService textureAtlasLayouts() {
        requireActiveScope();
        final TextureAtlasLayoutService delegate = textureAtlasLayouts;
        return CubismFacadeAdapters.layoutServiceView(this, delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService textureAtlasPolygonLayouts() {
        requireActiveScope();
        if (!(textureAtlasLayouts
                instanceof dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService delegate)) {
            return dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService.unavailable();
        }
        return new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService() {
            @Override
            public boolean isAvailable() {
                return delegate.isAvailable();
            }

            @Override
            public Optional<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutSnapshot> currentPolygon() {
                requireActiveScope();
                return delegate.currentPolygon();
            }

            @Override
            public dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyResult apply(
                    final dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutTarget target,
                    final dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan plan) {
                requireActiveScope();
                return delegate.apply(target, plan);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession textureAtlasEditorSession() {
        requireActiveScope();
        final dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession delegate = textureAtlasEditorSession;
        return CubismFacadeAdapters.editorSessionView(this, delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms() {
        requireActiveScope();
        final RuntimeTextureAtlasLayoutAlgorithmRegistry delegate = textureAtlasAlgorithms;
        return CubismFacadeAdapters.algorithmRegistryView(this, delegate);
    }

    /**
     * Owner liveness for texture-atlas algorithm registrations: the facade scope must be
     * active AND the plugin scope must not be sealed for teardown. The seal observation
     * is wired by the services factory; once the lifecycle exposes {@code
     * DisposableScope.isSealed()} it is passed as the {@code pluginSealed} supplier so
     * dispatch cannot start or commit after the admission seal while disable/shutdown
     * is still running.
     */
    boolean textureAtlasOwnerLive() {
        return activeScope.getAsBoolean() && !pluginSealed.getAsBoolean();
    }

    /**
     * The plugin-owned disposal scope registrations are mirrored into, or {@code null}
     * when this facade was composed without one. Read at registration time so a scope
     * bound after the facade is created still captures later registrations.
     */
    dev.turboism.sdk.plugin.DisposableScope pluginScope() {
        return pluginScope;
    }

    private Optional<HostSnapshotSource.HostProject> runtimeProjectSnapshot(
            final Optional<HostSnapshotSource.HostProject> project) {
        if (project.isEmpty()) {
            return Optional.empty();
        }
        // runtime() redacts only the project portion on project-read denial so model-read plugins can
        // still inspect
        // model state.
        return projectReadAllowed() ? project : Optional.empty();
    }

    private boolean projectReadAllowed() {
        try {
            permissionGate.require(PROJECT_READ_PERMISSION, "runtime");
            return true;
        } catch (CubismPermissionException ignored) {
            return false;
        }
    }

    private boolean hasSelection(final HostSnapshotSource.HostSelection selection) {
        return !selection.selectedObjectIds().isEmpty()
                || selection.activeParameterId().isPresent()
                || selection.activeArtMeshId().isPresent()
                || selection.activeDeformerId().isPresent();
    }

    /**
     * The snapshot used when no host state is observable: no project, document or model, an empty
     * selection, and empty collections throughout.
     *
     * <p>Returned instead of null or an exception so callers can render a consistent empty state. It
     * requires neither permission nor an active scope, since it reads nothing from the host.
     *
     * @return a fully empty runtime snapshot
     */
    public static CubismRuntimeSnapshot emptyRuntimeSnapshot() {
        return new CubismRuntimeSnapshot(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new SelectionSnapshot(
                        EMPTY_SELECTION.selectedObjectIds(),
                        EMPTY_SELECTION.activeParameterId(),
                        EMPTY_SELECTION.activeArtMeshId(),
                        EMPTY_SELECTION.activeDeformerId()),
                List.of(),
                List.of(),
                List.of(),
                List.of());
    }

    RuntimePsdExportService psdExportService() {
        return psdExportService;
    }

    RuntimePsdReplaceService psdReplaceService() {
        return psdReplaceService;
    }

    dev.turboism.sdk.cubism.model.Part unwrapPart(
            final Object expectedOwner, final dev.turboism.sdk.cubism.model.Part value) {
        if (value == null) return null;
        if (!(value instanceof PermissionCheckedPart checked) || checked.owner != expectedOwner) {
            throw new IllegalArgumentException("Part belongs to another Cubism facade or model generation");
        }
        return checked.delegate;
    }

    dev.turboism.sdk.cubism.model.AnimationAttribute unwrapAnimationAttribute(
            final Object expectedOwner, final dev.turboism.sdk.cubism.model.AnimationAttribute value) {
        if (!(value instanceof PermissionCheckedAnimationAttribute checked) || checked.owner != expectedOwner) {
            throw new IllegalArgumentException("Animation attribute belongs to another Cubism facade");
        }
        return checked.delegate;
    }

    dev.turboism.sdk.cubism.model.Drawable unwrapDrawable(final dev.turboism.sdk.cubism.model.Drawable value) {
        if (!(value instanceof PermissionCheckedDrawable checked)) {
            throw new IllegalArgumentException("Drawable belongs to another Cubism facade or model generation");
        }
        return checked.delegate;
    }

    dev.turboism.sdk.cubism.model.Deformer unwrapDeformer(
            final Object expectedOwner, final dev.turboism.sdk.cubism.model.Deformer value) {
        if (value instanceof PermissionCheckedWarpDeformer checked && checked.ownedBy(expectedOwner)) {
            return checked.warp;
        }
        if (value instanceof PermissionCheckedRotationDeformer checked && checked.ownedBy(expectedOwner)) {
            return checked.rotation;
        }
        if (value instanceof PermissionCheckedDeformer checked && checked.ownedBy(expectedOwner)) {
            return checked.delegate;
        }
        throw new IllegalArgumentException("Deformer belongs to another Cubism facade or model generation");
    }

    <T> void runSemantic(
            final CubismOperation operation,
            final String subjectId,
            final Supplier<T> state,
            final Runnable invocation) {
        editorObjectLifecycle
                .semantic()
                .runComparing(operation, CubismOperationOrigin.TURBOISM_API, Optional.of(subjectId), state, invocation);
    }

    <T> void runSemanticComparingTo(
            final CubismOperation operation,
            final String subjectId,
            final Supplier<T> state,
            final T finalState,
            final Runnable invocation) {
        editorObjectLifecycle
                .semantic()
                .runComparingTo(
                        operation,
                        CubismOperationOrigin.TURBOISM_API,
                        Optional.of(subjectId),
                        state,
                        finalState,
                        invocation);
    }

    void runSemanticConfirmed(final CubismOperation operation, final String subjectId, final Runnable invocation) {
        runSemanticWithOutcome(
                operation,
                subjectId,
                () -> {
                    Objects.requireNonNull(invocation, "invocation").run();
                    return Boolean.TRUE;
                },
                Boolean::booleanValue);
    }

    <T> T runSemanticWithOutcome(
            final CubismOperation operation, final String subjectId, final Supplier<T> invocation) {
        return runSemanticWithOutcome(operation, subjectId, invocation, result -> true);
    }

    <T> T runSemanticWithOutcome(
            final CubismOperation operation,
            final String subjectId,
            final Supplier<T> invocation,
            final Predicate<T> confirmedPredicate) {
        return editorObjectLifecycle
                .semantic()
                .runWithOutcome(
                        operation,
                        CubismOperationOrigin.TURBOISM_API,
                        optionalSubjectId(subjectId),
                        invocation,
                        confirmedPredicate);
    }

    private static Optional<String> optionalSubjectId(final String subjectId) {
        return subjectId == null || subjectId.isBlank() ? Optional.empty() : Optional.of(subjectId);
    }

    void requireModelRead(final String operation) {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, operation);
    }

    void requireModelWrite(final String operation) {
        requireActiveScope();
        permissionGate.require(MODEL_WRITE_PERMISSION, operation);
    }

    void requireActiveScope() {
        if (!activeScope.getAsBoolean()) {
            throw new IllegalStateException("Cubism service reference is stale because the owning plugin is disabled.");
        }
    }
}
