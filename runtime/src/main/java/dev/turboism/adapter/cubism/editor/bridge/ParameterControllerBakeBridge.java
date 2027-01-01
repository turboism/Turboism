package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.Collection;

/** Static scene-scoped bake and {@code PreviewSceneCache} entry points backed by {@link NativeParameterControllerBridge}. */
public final class ParameterControllerBakeBridge {

    private ParameterControllerBakeBridge() {}

    /**
     * Runs Parameter Controllers headless permanent bake for a specific animation scene, optionally
     * filtered to {@code headControllerGuids}.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @param headControllerGuids optional collection of head controller GUIDs ({@code null} bakes all)
     * @param afterBakeSucceeded optional callback invoked on the EDT after a successful bake
     * @return bake result
     */
    public static ParameterControllers.PreviewBakeResult bakeForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final Collection<String> headControllerGuids,
            final Runnable afterBakeSucceeded) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.bakeForScene(
                    modelGuard,
                    authoringCoordinator,
                    authoringRuntime,
                    identity,
                    scene,
                    model,
                    headControllerGuids,
                    afterBakeSucceeded);
        }
    }

    /**
     * Checks whether the host {@code PreviewSceneCache} has a valid preview cache for {@code frame}
     * on a specific animation scene.
     *
     * @param resolver verified member resolver
     * @param scene native scene object
     * @param frame zero-based frame index
     * @return {@code true} if cached
     */
    public static boolean hasPreviewCacheForFrameForScene(
            final VerifiedMemberResolver resolver, final Object scene, final int frame) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.hasPreviewCacheForFrameForScene(scene, frame);
        }
    }

    /**
     * Counts frames in {@code [startFrame, endFrame]} with a valid host {@code PreviewSceneCache}
     * entry for a specific animation scene.
     *
     * @param resolver verified member resolver
     * @param scene native scene object
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @return cached frame count
     */
    public static int countPreviewCachedFramesForScene(
            final VerifiedMemberResolver resolver, final Object scene, final int startFrame, final int endFrame) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.countPreviewCachedFramesForScene(scene, startFrame, endFrame);
        }
    }

    /**
     * Refreshes the non-destructive host {@code PreviewSceneCache} for a specific animation scene.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @return {@code true} if refresh succeeded
     */
    public static boolean refreshPreviewCacheForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object scene,
            final Object model) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.refreshPreviewCacheForScene(modelGuard, identity, scene, model);
        }
    }

    /**
     * Clears the non-destructive host {@code PreviewSceneCache} for a specific animation scene.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     */
    public static void clearPreviewCacheForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object scene,
            final Object model) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.clearPreviewCacheForScene(modelGuard, identity, scene, model);
        }
    }
}
