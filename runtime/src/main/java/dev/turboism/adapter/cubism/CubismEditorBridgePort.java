package dev.turboism.adapter.cubism;

import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import dev.turboism.sdk.cubism.model.CubismModel;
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
import java.util.function.Supplier;

/**
 * Port supplying editor-backed native Cubism services to {@link CubismFacadeImpl} without creating
 * a reverse dependency from {@code dev.turboism.adapter.cubism} into
 * {@code dev.turboism.adapter.cubism.editor}.
 */
public interface CubismEditorBridgePort {

    /**
     * Returns the live physics simulator service delegate.
     *
     * @return live physics simulator service
     */
    PhysicsSimulatorService physicsSimulator();

    /**
     * Returns the live expression/pose viewer service delegate.
     *
     * @return live expression/pose viewer service
     */
    NativeExpressionPoseService expressionPose();

    /**
     * Returns the live motion sync service delegate bound to the active model supplier.
     *
     * @param activeModelSupplier supplier of the active Cubism model
     * @return live motion sync service
     */
    MotionSyncService motionSync(Supplier<CubismModel> activeModelSupplier);

    /**
     * Returns the live OW Hit Area service delegate.
     *
     * @return live OW Hit Area service
     */
    OwHitAreaService owHitAreas();

    /**
     * Returns the live OW Motion service delegate.
     *
     * @return live OW Motion service
     */
    OwMotionService owMotions();

    /**
     * Returns the live OW User Data service delegate.
     *
     * @return live OW User Data service
     */
    OwUserDataService owUserData();

    /**
     * Returns the live OW Model Settings service delegate.
     *
     * @return live OW Model Settings service
     */
    OwModelSettingsService owModelSettings();

    /**
     * Returns the live OW Preview service delegate.
     *
     * @return live OW Preview service
     */
    OwPreviewService owPreview();

    /**
     * Returns the live OW Project service delegate.
     *
     * @return live OW Project service
     */
    OwProjectService owProject();

    /**
     * Returns the live OW Diagnostics service delegate.
     *
     * @return live OW Diagnostics service
     */
    OwDiagnosticsService owDiagnostics();

    /**
     * Returns the live animation parameter bookmark service delegate.
     *
     * @return live animation parameter bookmark service
     */
    AnimationParameterBookmarkService animationParameterBookmarks();

    /**
     * Updates OW texture settings using an already-resolved local file path when supported by the
     * target service implementation.
     *
     * @param target OW model settings service to update
     * @param mipmapEnabled optional mipmap toggle
     * @param textureIndex optional target texture index
     * @param replacementTexturePath resolved replacement texture path
     * @return updated texture settings snapshot
     */
    OwModelSettingsService.TextureSettingsSnapshot updateTextureSettingsResolved(
            OwModelSettingsService target, Boolean mipmapEnabled, Integer textureIndex, Path replacementTexturePath);

    /**
     * Returns a fail-closed port whose services all report unavailable.
     *
     * @return unavailable editor bridge port
     */
    static CubismEditorBridgePort unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Fail-closed {@link CubismEditorBridgePort} whose services all report unavailable. */
    enum Unavailable implements CubismEditorBridgePort {
        /** Singleton unavailable port instance. */
        INSTANCE;

        @Override
        public PhysicsSimulatorService physicsSimulator() {
            return PhysicsSimulatorService.unavailable();
        }

        @Override
        public NativeExpressionPoseService expressionPose() {
            return NativeExpressionPoseService.unavailable();
        }

        @Override
        public MotionSyncService motionSync(final Supplier<CubismModel> activeModelSupplier) {
            return MotionSyncService.unavailable();
        }

        @Override
        public OwHitAreaService owHitAreas() {
            return OwHitAreaService.unavailable();
        }

        @Override
        public OwMotionService owMotions() {
            return OwMotionService.unavailable();
        }

        @Override
        public OwUserDataService owUserData() {
            return OwUserDataService.unavailable();
        }

        @Override
        public OwModelSettingsService owModelSettings() {
            return OwModelSettingsService.unavailable();
        }

        @Override
        public OwPreviewService owPreview() {
            return OwPreviewService.unavailable();
        }

        @Override
        public OwProjectService owProject() {
            return OwProjectService.unavailable();
        }

        @Override
        public OwDiagnosticsService owDiagnostics() {
            return OwDiagnosticsService.unavailable();
        }

        @Override
        public AnimationParameterBookmarkService animationParameterBookmarks() {
            return AnimationParameterBookmarkService.unavailable();
        }

        @Override
        public OwModelSettingsService.TextureSettingsSnapshot updateTextureSettingsResolved(
                final OwModelSettingsService target,
                final Boolean mipmapEnabled,
                final Integer textureIndex,
                final Path replacementTexturePath) {
            return target.updateTextureSettings(
                    new OwModelSettingsService.TextureSettingsUpdateRequest(mipmapEnabled, textureIndex, null));
        }
    }
}
