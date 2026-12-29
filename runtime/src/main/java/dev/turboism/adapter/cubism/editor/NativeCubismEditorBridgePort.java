package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.CubismEditorBridgePort;
import dev.turboism.adapter.cubism.editor.ow.NativeExpressionPoseBridge;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncServiceBridge;
import dev.turboism.adapter.cubism.editor.ow.NativeOwDiagnosticsBridge;
import dev.turboism.adapter.cubism.editor.ow.NativeOwHitAreaBridge;
import dev.turboism.adapter.cubism.editor.ow.NativeOwModelSettingsBridge;
import dev.turboism.adapter.cubism.editor.ow.NativeOwMotionBridge;
import dev.turboism.adapter.cubism.editor.ow.NativeOwPreviewBridge;
import dev.turboism.adapter.cubism.editor.ow.NativeOwProjectBridge;
import dev.turboism.adapter.cubism.editor.ow.NativeOwUserDataBridge;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge;
import dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsWriteCoordinator;
import dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents;
import dev.turboism.adapter.cubism.editor.timeline.NativeAnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService;
import dev.turboism.sdk.cubism.owmotion.OwMotionService;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService;
import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.cubism.owuserdata.OwUserDataService;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Production {@link CubismEditorBridgePort} wiring {@link dev.turboism.adapter.cubism.CubismFacadeImpl} to the native
 * Cubism editor bridges in {@code dev.turboism.adapter.cubism.editor}.
 */
public final class NativeCubismEditorBridgePort implements CubismEditorBridgePort {

    private static final NativeCubismEditorBridgePort INSTANCE =
            new NativeCubismEditorBridgePort(new AnimationParameterBookmarkLifecycleEvents());
    private static final PhysicsSimulatorService PHYSICS_SIMULATOR = new NativePhysicsSimulatorDelegate();

    private final AnimationParameterBookmarkLifecycleEvents bookmarkLifecycleEvents;

    private NativeCubismEditorBridgePort(final AnimationParameterBookmarkLifecycleEvents bookmarkLifecycleEvents) {
        this.bookmarkLifecycleEvents = Objects.requireNonNull(bookmarkLifecycleEvents, "bookmarkLifecycleEvents");
    }

    /**
     * Returns the stateless singleton native editor bridge port backed by an isolated no-op bookmark
     * lifecycle publisher.
     *
     * @return singleton native editor bridge port
     */
    public static CubismEditorBridgePort instance() {
        return INSTANCE;
    }

    /**
     * Returns a session-scoped native editor bridge port bound to the given animation parameter
     * bookmark lifecycle event publisher.
     *
     * @param bookmarkLifecycleEvents session-owned bookmark lifecycle event publisher
     * @return session-scoped native editor bridge port
     */
    public static CubismEditorBridgePort forSession(
            final AnimationParameterBookmarkLifecycleEvents bookmarkLifecycleEvents) {
        return new NativeCubismEditorBridgePort(bookmarkLifecycleEvents);
    }

    @Override
    public PhysicsSimulatorService physicsSimulator() {
        return PHYSICS_SIMULATOR;
    }

    @Override
    public NativeExpressionPoseService expressionPose() {
        return NativeExpressionPoseBridge.createLiveService();
    }

    @Override
    public MotionSyncService motionSync(final Supplier<CubismModel> activeModelSupplier) {
        return NativeMotionSyncServiceBridge.createLiveService(activeModelSupplier);
    }

    @Override
    public OwHitAreaService owHitAreas() {
        return NativeOwHitAreaBridge.createLiveService();
    }

    @Override
    public OwMotionService owMotions() {
        return NativeOwMotionBridge.createLiveService();
    }

    @Override
    public OwUserDataService owUserData() {
        return NativeOwUserDataBridge.createLiveService();
    }

    @Override
    public OwModelSettingsService owModelSettings() {
        return NativeOwModelSettingsBridge.createLiveService();
    }

    @Override
    public OwPreviewService owPreview() {
        return NativeOwPreviewBridge.createLiveService();
    }

    @Override
    public OwProjectService owProject() {
        return NativeOwProjectBridge.createLiveService();
    }

    @Override
    public OwDiagnosticsService owDiagnostics() {
        return NativeOwDiagnosticsBridge.createLiveService();
    }

    @Override
    public AnimationParameterBookmarkService animationParameterBookmarks() {
        return NativeAnimationParameterBookmarkService.createLiveService(bookmarkLifecycleEvents);
    }

    @Override
    public OwModelSettingsService.TextureSettingsSnapshot updateTextureSettingsResolved(
            final OwModelSettingsService target,
            final Boolean mipmapEnabled,
            final Integer textureIndex,
            final Path replacementTexturePath) {
        return NativeOwModelSettingsBridge.updateTextureSettingsResolved(
                target, mipmapEnabled, textureIndex, replacementTexturePath);
    }

    private static final class NativePhysicsSimulatorDelegate
            implements PhysicsSimulatorService, PhysicsSettingsWriteCoordinator.VetoGuardedPhysicsSimulator {

        @Override
        public PresetCatalog listPresets() {
            return NativePhysicsSimulatorBridge.listPresets();
        }

        @Override
        public PresetEntry createPreset(final CreatePresetRequest request) {
            return NativePhysicsSimulatorBridge.createPreset(request);
        }

        @Override
        public PresetEntry updatePreset(final CreatePresetRequest request) {
            return NativePhysicsSimulatorBridge.updatePreset(request);
        }

        @Override
        public PresetEntry renamePreset(final PresetKind kind, final String currentName, final String newName) {
            return NativePhysicsSimulatorBridge.renamePreset(kind, currentName, newName);
        }

        @Override
        public boolean deletePreset(final PresetKind kind, final String name) {
            return NativePhysicsSimulatorBridge.deletePreset(kind, name);
        }

        @Override
        public PresetCatalog importPresetsXml(final byte[] xmlBytes) {
            return NativePhysicsSimulatorBridge.importPresetsXml(xmlBytes);
        }

        @Override
        public byte[] exportPresetsXml() {
            return NativePhysicsSimulatorBridge.exportPresetsXml();
        }

        @Override
        public PresetCatalog resetPresets(final PresetKind kind) {
            return NativePhysicsSimulatorBridge.resetPresets(kind);
        }

        @Override
        public PhysicsSettings applyPreset(final ApplyPresetRequest request) {
            return NativePhysicsSimulatorBridge.applyPreset(request);
        }

        @Override
        public SimulationResult simulate(final SimulationRequest request) {
            return NativePhysicsSimulatorBridge.simulate(request);
        }

        @Override
        public TransientSimulationResult simulateTransient(final TransientSimulationRequest request) {
            return NativePhysicsSimulatorBridge.simulateTransient(request);
        }

        @Override
        public java.util.concurrent.CompletionStage<TransientSimulationResult> simulateTransientAsync(
                final TransientSimulationRequest request) {
            return NativePhysicsSimulatorBridge.simulateTransientAsync(request);
        }

        @Override
        public OutputAdjustmentResult adjustOutputScale(final OutputAdjustmentRequest request) {
            return NativePhysicsSimulatorBridge.adjustOutputScale(request);
        }

        @Override
        public PhysicsJsonImportResult importPhysicsJson(final byte[] jsonBytes) {
            return NativePhysicsSimulatorBridge.importPhysicsJson(jsonBytes);
        }

        @Override
        public PhysicsJsonExportResult exportPhysicsJson(final boolean includeFps) {
            return NativePhysicsSimulatorBridge.exportPhysicsJson(includeFps);
        }

        @Override
        public int resetCalculationFps() {
            return NativePhysicsSimulatorBridge.resetCalculationFps();
        }

        @Override
        public List<CursorTrackingBinding> cursorTrackingSettings() {
            return NativePhysicsSimulatorBridge.cursorTrackingSettings();
        }

        @Override
        public List<CursorTrackingBinding> replaceCursorTrackingSettings(final List<CursorTrackingBinding> bindings) {
            return NativePhysicsSimulatorBridge.replaceCursorTrackingSettings(bindings);
        }

        @Override
        public void resetParametersToDefault() {
            NativePhysicsSimulatorBridge.resetParametersToDefault();
        }

        @Override
        public int cleanInvalidParameters() {
            return NativePhysicsSimulatorBridge.cleanInvalidParameters();
        }

        @Override
        public SimulatorWindowState windowState() {
            return NativePhysicsSimulatorBridge.windowState();
        }

        @Override
        public SimulatorWindowState openWindow() {
            return NativePhysicsSimulatorBridge.openWindow();
        }

        @Override
        public boolean closeWindow() {
            return NativePhysicsSimulatorBridge.closeWindow();
        }

        @Override
        public SimulatorWindowState configureWindow(final WindowControlRequest request) {
            return NativePhysicsSimulatorBridge.configureWindow(request);
        }

        @Override
        public PlaylistCatalog playlists() {
            return NativePhysicsSimulatorBridge.playlists();
        }

        @Override
        public PlaylistCatalog managePlaylists(final PlaylistMutationRequest request) {
            return NativePhysicsSimulatorBridge.managePlaylists(request);
        }

        @Override
        public RandomPoseCatalog randomPoseConfig() {
            return NativePhysicsSimulatorBridge.randomPoseConfig();
        }

        @Override
        public RandomPoseCatalog updateRandomPoseConfig(final RandomPoseUpdateRequest request) {
            return NativePhysicsSimulatorBridge.updateRandomPoseConfig(request);
        }

        @Override
        public List<String> executeRandomPose(final Integer presetIndex) {
            return NativePhysicsSimulatorBridge.executeRandomPose(presetIndex);
        }
    }
}
