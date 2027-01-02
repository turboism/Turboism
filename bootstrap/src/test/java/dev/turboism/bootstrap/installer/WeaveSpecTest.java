package dev.turboism.bootstrap.installer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.bootstrap.installer.archive.VerifiedFloatArrayParseCacheInstaller;
import dev.turboism.bootstrap.installer.archive.VerifiedImageArchiveReuseInstaller;
import dev.turboism.bootstrap.installer.archive.VerifiedPsdPassThroughBlendInstaller;
import dev.turboism.bootstrap.installer.atlas.VerifiedAtlasInteractiveRenderInstaller;
import dev.turboism.bootstrap.installer.lifecycle.VerifiedAnimationAccelerationInstaller;
import dev.turboism.bootstrap.installer.lifecycle.VerifiedAnimationBakingInstaller;
import dev.turboism.bootstrap.installer.lifecycle.VerifiedMemoryLeakMitigationInstaller;
import dev.turboism.bootstrap.installer.mesh.VerifiedMeshHitTestInstaller;
import dev.turboism.bootstrap.installer.mesh.VerifiedSkippedFrameMeshSetupElisionInstaller;
import dev.turboism.bootstrap.installer.modeling.VerifiedEditDragResponsivenessInstaller;
import dev.turboism.bootstrap.installer.modelupdate.VerifiedExtendedInterpolationSetupInstaller;
import dev.turboism.bootstrap.installer.modelupdate.VerifiedExtendedInterpolationSiblingInstaller;
import dev.turboism.bootstrap.installer.modelupdate.VerifiedIncrementalUpdateInstaller;
import dev.turboism.bootstrap.installer.modelupdate.VerifiedModelUpdateSkipInstaller;
import dev.turboism.bootstrap.installer.modelupdate.VerifiedReinitPairElisionInstaller;
import dev.turboism.bootstrap.installer.modelupdate.VerifiedSortingInfoCacheInstaller;
import dev.turboism.bootstrap.installer.physics.VerifiedPhysicsAccelerationInstaller;
import dev.turboism.bootstrap.installer.physics.VerifiedPhysicsViewerInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedAsyncReadbackInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedCameraMatrixCacheInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedCanvasCompositeElisionInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedClipMaskDeduplicationInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedDeferredGlErrorCheckInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedGlGetErrorElisionInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedLineRendererUploadSplitInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedMatrixScratchInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedRedundantStateElisionInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedRenderPassTraversalInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedSkippedFrameUploadElisionInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedTextureUploadPreparationInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedUniformLocationInstaller;
import dev.turboism.bootstrap.installer.ui.VerifiedClipMaskPickerInstaller;
import dev.turboism.bootstrap.installer.ui.VerifiedCursorValidationElisionInstaller;
import dev.turboism.bootstrap.installer.ui.VerifiedInputPathElisionInstaller;
import dev.turboism.bootstrap.installer.ui.VerifiedInspectorPropertyBypassInstaller;
import dev.turboism.bootstrap.installer.ui.VerifiedParameterRowRepaintInstaller;
import dev.turboism.bootstrap.installer.ui.VerifiedSceneHandlerCacheInstaller;
import dev.turboism.bootstrap.installer.warp.VerifiedWarpDeformEditAccelerationInstaller;
import dev.turboism.bootstrap.installer.warp.VerifiedWarpGridInterpolationInstaller;
import dev.turboism.bootstrap.installer.warp.VerifiedWarpNormalPointElisionInstaller;
import dev.turboism.bootstrap.installer.warp.VerifiedWarpPositionProjectionInstaller;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins the weave every migrated hook declares, one row per hook: the matched-site count the routine
 * must prove, the number of classes its close proof restores, and the admission row the hook froze
 * before the migration.
 *
 * <p>The counts are copied from the hand-rolled protocols these hooks used to carry
 * ({@code matches() != n}, {@code guarded() != n}, {@code touchedClasses().size() != n}), so a refactor
 * that silently widens or narrows a proof fails here. The constants are load-bearing: each installer
 * passes {@code EXPECTED_MATCHES} to its {@link WeaveTarget} and derives its touched owners from the
 * transformer or reviewed target, so the row is the declaration, not a copy of it.</p>
 */
class WeaveSpecTest {

    @Test
    void everyMigratedHookKeepsItsExpectedMatchCount() {
        // Batch A — model-update skip rewrites entry + color chooser; remaining hooks stay single-owner.
        assertEquals(2, VerifiedModelUpdateSkipInstaller.EXPECTED_MATCHES, VerifiedModelUpdateSkipInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedWarpPositionProjectionInstaller.EXPECTED_MATCHES,
                VerifiedWarpPositionProjectionInstaller.HOOK_ID);
        assertEquals(
                1, VerifiedImageArchiveReuseInstaller.EXPECTED_MATCHES, VerifiedImageArchiveReuseInstaller.HOOK_ID);
        assertEquals(1, VerifiedAsyncReadbackInstaller.EXPECTED_MATCHES, VerifiedAsyncReadbackInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedFloatArrayParseCacheInstaller.EXPECTED_MATCHES,
                VerifiedFloatArrayParseCacheInstaller.HOOK_ID);
        // Batch B — multi-target and multi-transformer hooks.
        assertEquals(1, VerifiedSortingInfoCacheInstaller.EXPECTED_MATCHES, VerifiedSortingInfoCacheInstaller.HOOK_ID);
        assertEquals(
                2,
                VerifiedDeferredGlErrorCheckInstaller.EXPECTED_MATCHES,
                VerifiedDeferredGlErrorCheckInstaller.HOOK_ID);
        assertEquals(2, VerifiedCanvasCompositeElisionInstaller.EXPECTED_MATCHES, "TURBOISM_CANVAS_COMPOSITE");
        assertEquals(
                1,
                VerifiedSkippedFrameUploadElisionInstaller.EXPECTED_MATCHES,
                VerifiedSkippedFrameUploadElisionInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedSkippedFrameMeshSetupElisionInstaller.EXPECTED_MATCHES,
                VerifiedSkippedFrameMeshSetupElisionInstaller.HOOK_ID);
        assertEquals(1, VerifiedInputPathElisionInstaller.EXPECTED_MATCHES, VerifiedInputPathElisionInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedLineRendererUploadSplitInstaller.EXPECTED_MATCHES,
                VerifiedLineRendererUploadSplitInstaller.HOOK_ID);
        assertEquals(
                7, VerifiedIncrementalUpdateInstaller.EXPECTED_MATCHES, VerifiedIncrementalUpdateInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedTextureUploadPreparationInstaller.EXPECTED_MATCHES,
                VerifiedTextureUploadPreparationInstaller.HOOK_ID);
        // The three D1 hooks gain a match count and a restoration proof in this slice.
        assertEquals(
                3,
                VerifiedClipMaskDeduplicationInstaller.EXPECTED_MATCHES,
                VerifiedClipMaskDeduplicationInstaller.HOOK_ID);
        assertEquals(
                2,
                VerifiedExtendedInterpolationSetupInstaller.EXPECTED_MATCHES,
                VerifiedExtendedInterpolationSetupInstaller.HOOK_ID);
        assertEquals(
                6,
                VerifiedInspectorPropertyBypassInstaller.EXPECTED_MATCHES,
                VerifiedInspectorPropertyBypassInstaller.HOOK_ID);
        // The two hooks that invented their own target list keep one rewritten site per transformer.
        assertEquals(1, VerifiedUniformLocationInstaller.EXPECTED_MATCHES, VerifiedUniformLocationInstaller.HOOK_ID);
        assertEquals(1, VerifiedMatrixScratchInstaller.EXPECTED_MATCHES, VerifiedMatrixScratchInstaller.HOOK_ID);
        assertEquals(
                2,
                VerifiedCursorValidationElisionInstaller.EXPECTED_MATCHES,
                VerifiedCursorValidationElisionInstaller.HOOK_ID);
        assertEquals(
                3, VerifiedSceneHandlerCacheInstaller.EXPECTED_MATCHES, VerifiedSceneHandlerCacheInstaller.HOOK_ID);
        assertEquals(
                1, VerifiedCameraMatrixCacheInstaller.EXPECTED_MATCHES, VerifiedCameraMatrixCacheInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedWarpNormalPointElisionInstaller.EXPECTED_MATCHES,
                VerifiedWarpNormalPointElisionInstaller.HOOK_ID);
        assertEquals(
                3,
                VerifiedWarpGridInterpolationInstaller.EXPECTED_MATCHES,
                VerifiedWarpGridInterpolationInstaller.HOOK_ID);
        assertEquals(
                7, VerifiedParameterRowRepaintInstaller.EXPECTED_MATCHES, VerifiedParameterRowRepaintInstaller.HOOK_ID);
        assertEquals(1, VerifiedMeshHitTestInstaller.EXPECTED_MATCHES, VerifiedMeshHitTestInstaller.HOOK_ID);
        assertEquals(
                1, VerifiedRenderPassTraversalInstaller.EXPECTED_MATCHES, VerifiedRenderPassTraversalInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedExtendedInterpolationSiblingInstaller.EXPECTED_MATCHES,
                VerifiedExtendedInterpolationSiblingInstaller.HOOK_ID);
        assertEquals(1, VerifiedRedundantStateElisionInstaller.EXPECTED_MATCHES, "TURBOISM_STATE_ELISION");
        assertEquals(
                6,
                VerifiedAtlasInteractiveRenderInstaller.EXPECTED_MATCHES,
                VerifiedAtlasInteractiveRenderInstaller.HOOK_ID);
        assertEquals(
                7,
                VerifiedEditDragResponsivenessInstaller.EXPECTED_MATCHES,
                VerifiedEditDragResponsivenessInstaller.HOOK_ID);
        assertEquals(
                1, VerifiedPhysicsAccelerationInstaller.EXPECTED_MATCHES, VerifiedPhysicsAccelerationInstaller.HOOK_ID);
    }

    @Test
    void everyMigratedHookKeepsItsTouchedOwners() {
        assertEquals(2, VerifiedModelUpdateSkipInstaller.EXPECTED_OWNERS, VerifiedModelUpdateSkipInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedWarpPositionProjectionInstaller.EXPECTED_OWNERS,
                VerifiedWarpPositionProjectionInstaller.HOOK_ID);
        assertEquals(1, VerifiedImageArchiveReuseInstaller.EXPECTED_OWNERS, VerifiedImageArchiveReuseInstaller.HOOK_ID);
        assertEquals(1, VerifiedAsyncReadbackInstaller.EXPECTED_OWNERS, VerifiedAsyncReadbackInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedFloatArrayParseCacheInstaller.EXPECTED_OWNERS,
                VerifiedFloatArrayParseCacheInstaller.HOOK_ID);
        // Two rewritten classes each: the sorting pair, the deferred pair and the composite pair.
        assertEquals(2, VerifiedSortingInfoCacheInstaller.EXPECTED_OWNERS, VerifiedSortingInfoCacheInstaller.HOOK_ID);
        assertEquals(
                2,
                VerifiedDeferredGlErrorCheckInstaller.EXPECTED_OWNERS,
                VerifiedDeferredGlErrorCheckInstaller.HOOK_ID);
        assertEquals(2, VerifiedCanvasCompositeElisionInstaller.EXPECTED_OWNERS, "TURBOISM_CANVAS_COMPOSITE");
        assertEquals(
                2,
                VerifiedSkippedFrameUploadElisionInstaller.EXPECTED_OWNERS,
                VerifiedSkippedFrameUploadElisionInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedSkippedFrameMeshSetupElisionInstaller.EXPECTED_OWNERS,
                VerifiedSkippedFrameMeshSetupElisionInstaller.HOOK_ID);
        assertEquals(1, VerifiedInputPathElisionInstaller.EXPECTED_OWNERS, VerifiedInputPathElisionInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedLineRendererUploadSplitInstaller.EXPECTED_OWNERS,
                VerifiedLineRendererUploadSplitInstaller.HOOK_ID);
        assertEquals(5, VerifiedIncrementalUpdateInstaller.EXPECTED_OWNERS, VerifiedIncrementalUpdateInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedTextureUploadPreparationInstaller.EXPECTED_OWNERS,
                VerifiedTextureUploadPreparationInstaller.HOOK_ID);
        // One rewritten render-system class, one setup owner and six inspector setters.
        assertEquals(
                1,
                VerifiedClipMaskDeduplicationInstaller.EXPECTED_OWNERS,
                VerifiedClipMaskDeduplicationInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedExtendedInterpolationSetupInstaller.EXPECTED_OWNERS,
                VerifiedExtendedInterpolationSetupInstaller.HOOK_ID);
        assertEquals(
                6,
                VerifiedInspectorPropertyBypassInstaller.EXPECTED_OWNERS,
                VerifiedInspectorPropertyBypassInstaller.HOOK_ID);
        // The shader query plus the four lifecycle roles, and the one rewritten traversal.
        assertEquals(5, VerifiedUniformLocationInstaller.EXPECTED_OWNERS, VerifiedUniformLocationInstaller.HOOK_ID);
        assertEquals(3, VerifiedMatrixScratchInstaller.EXPECTED_OWNERS, VerifiedMatrixScratchInstaller.HOOK_ID);
        assertEquals(
                2,
                VerifiedCursorValidationElisionInstaller.EXPECTED_OWNERS,
                VerifiedCursorValidationElisionInstaller.HOOK_ID);
        assertEquals(3, VerifiedSceneHandlerCacheInstaller.EXPECTED_OWNERS, VerifiedSceneHandlerCacheInstaller.HOOK_ID);
        assertEquals(1, VerifiedCameraMatrixCacheInstaller.EXPECTED_OWNERS, VerifiedCameraMatrixCacheInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedWarpNormalPointElisionInstaller.EXPECTED_OWNERS,
                VerifiedWarpNormalPointElisionInstaller.HOOK_ID);
        assertEquals(
                3,
                VerifiedWarpGridInterpolationInstaller.EXPECTED_OWNERS,
                VerifiedWarpGridInterpolationInstaller.HOOK_ID);
        assertEquals(
                7, VerifiedParameterRowRepaintInstaller.EXPECTED_OWNERS, VerifiedParameterRowRepaintInstaller.HOOK_ID);
        assertEquals(1, VerifiedMeshHitTestInstaller.EXPECTED_OWNERS, VerifiedMeshHitTestInstaller.HOOK_ID);
        assertEquals(
                13, VerifiedRenderPassTraversalInstaller.EXPECTED_OWNERS, VerifiedRenderPassTraversalInstaller.HOOK_ID);
        assertEquals(
                1,
                VerifiedExtendedInterpolationSiblingInstaller.EXPECTED_OWNERS,
                VerifiedExtendedInterpolationSiblingInstaller.HOOK_ID);
        assertEquals(1, VerifiedRedundantStateElisionInstaller.EXPECTED_OWNERS, "TURBOISM_STATE_ELISION");
        assertEquals(
                6,
                VerifiedAtlasInteractiveRenderInstaller.EXPECTED_OWNERS,
                VerifiedAtlasInteractiveRenderInstaller.HOOK_ID);
        assertEquals(
                7,
                VerifiedEditDragResponsivenessInstaller.EXPECTED_OWNERS,
                VerifiedEditDragResponsivenessInstaller.HOOK_ID);
        assertEquals(
                1, VerifiedPhysicsAccelerationInstaller.EXPECTED_OWNERS, VerifiedPhysicsAccelerationInstaller.HOOK_ID);
        assertEquals(8, VerifiedAnimationBakingInstaller.EXPECTED_OWNERS, VerifiedAnimationBakingInstaller.HOOK_ID);
    }

    @Test
    void everyMigratedHookKeepsItsAdmissionRow() {
        // Policy id, kill-switch semantics and JVM predicate: the three facts the migration must not move.
        assertRow(VerifiedModelUpdateSkipInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedWarpPositionProjectionInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedImageArchiveReuseInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.ANY);
        // The pipelined readback never consulted the startup policy: its only switch is the preference.
        assertRow(VerifiedAsyncReadbackInstaller.ADMISSION, PolicyCheck.SKIP, JvmCheck.ANY);
        assertRow(VerifiedFloatArrayParseCacheInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.ANY);
        assertRow(VerifiedSortingInfoCacheInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.ANY);
        assertRow(VerifiedDeferredGlErrorCheckInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        // The test-only experiments are switched by their own system property, never by the policy.
        assertRow(VerifiedCanvasCompositeElisionInstaller.ADMISSION, PolicyCheck.SKIP, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedSkippedFrameUploadElisionInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedSkippedFrameMeshSetupElisionInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedInputPathElisionInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedLineRendererUploadSplitInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.ANY);
        assertRow(VerifiedIncrementalUpdateInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedTextureUploadPreparationInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.EXACTLY_17);
        // The two hooks whose only switch is their own preference never consult the startup policy.
        assertRow(VerifiedClipMaskDeduplicationInstaller.ADMISSION, PolicyCheck.SKIP, JvmCheck.ANY);
        assertRow(VerifiedExtendedInterpolationSetupInstaller.ADMISSION, PolicyCheck.SKIP, JvmCheck.ANY);
        assertRow(VerifiedInspectorPropertyBypassInstaller.ADMISSION, PolicyCheck.SKIP, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedUniformLocationInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedMatrixScratchInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedCursorValidationElisionInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedSceneHandlerCacheInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedCameraMatrixCacheInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedWarpNormalPointElisionInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.ANY);
        assertRow(VerifiedWarpGridInterpolationInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.ANY);
        assertRow(VerifiedParameterRowRepaintInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedMeshHitTestInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.ANY);
        assertRow(VerifiedRenderPassTraversalInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedExtendedInterpolationSiblingInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.ANY);
        assertRow(VerifiedRedundantStateElisionInstaller.ADMISSION, PolicyCheck.SKIP, JvmCheck.ANY);
        assertRow(VerifiedAtlasInteractiveRenderInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedEditDragResponsivenessInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedAnimationAccelerationInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedAnimationBakingInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
        assertRow(VerifiedPhysicsAccelerationInstaller.ADMISSION, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
    }

    @Test
    void onlyAuditedReadOnlySpecsOptIntoParallelPrepare() {
        // Default 2-arg WeavePlan stays serial so un-audited hooks never silently race.
        final WeavePlan<Object> defaultPlan =
                new WeavePlan<>((contract, source) -> List.of(), WeavePlan.PostCheck.NONE);
        assertFalse(defaultPlan.parallelPrepare(), "default WeavePlan must stay on the serial prepare path");

        // Audited static-SPEC installers proven to have read-only target factories explicitly opt in.
        final List<WeaveSpec<?>> auditedParallelSpecs = List.of(
                VerifiedDeferredGlErrorCheckInstaller.SPEC,
                VerifiedDeferredGlErrorCheckInstaller.STANDALONE_SPEC,
                VerifiedAsyncReadbackInstaller.SPEC,
                VerifiedTextureUploadPreparationInstaller.SPEC,
                VerifiedFloatArrayParseCacheInstaller.SPEC,
                VerifiedSortingInfoCacheInstaller.SPEC,
                VerifiedParameterRowRepaintInstaller.SPEC,
                VerifiedGlGetErrorElisionInstaller.SPEC,
                VerifiedRenderPassTraversalInstaller.SPEC,
                VerifiedWarpGridInterpolationInstaller.SPEC,
                VerifiedExtendedInterpolationSiblingInstaller.SPEC,
                VerifiedMeshHitTestInstaller.SPEC,
                VerifiedPsdPassThroughBlendInstaller.SPEC,
                VerifiedClipMaskPickerInstaller.SPEC,
                VerifiedWarpNormalPointElisionInstaller.SPEC,
                VerifiedWarpPositionProjectionInstaller.SPEC,
                VerifiedAtlasInteractiveRenderInstaller.SPEC,
                VerifiedReinitPairElisionInstaller.SPEC,
                VerifiedImageArchiveReuseInstaller.SPEC);
        for (final WeaveSpec<?> spec : auditedParallelSpecs) {
            assertTrue(
                    spec.plan().parallelPrepare(),
                    "audited read-only spec must explicitly opt into parallelPrepare: "
                            + spec.admission().hookId());
        }

        // Audited instance-spec installers whose target factories are read-only also opt in.
        final List<WeavePlan<?>> auditedParallelPlans = List.of(
                VerifiedPhysicsAccelerationInstaller.PLAN,
                VerifiedAnimationAccelerationInstaller.PLAN,
                VerifiedEditDragResponsivenessInstaller.PLAN,
                VerifiedPhysicsViewerInstaller.PLAN,
                VerifiedAnimationBakingInstaller.PLAN,
                VerifiedCameraMatrixCacheInstaller.PLAN,
                VerifiedClipMaskDeduplicationInstaller.PLAN,
                VerifiedCursorValidationElisionInstaller.PLAN,
                VerifiedExtendedInterpolationSetupInstaller.PLAN,
                VerifiedLineRendererUploadSplitInstaller.PLAN,
                VerifiedMemoryLeakMitigationInstaller.PLAN,
                VerifiedRedundantStateElisionInstaller.PLAN,
                VerifiedSceneHandlerCacheInstaller.PLAN,
                VerifiedCanvasCompositeElisionInstaller.PLAN,
                VerifiedIncrementalUpdateInstaller.PLAN,
                VerifiedInputPathElisionInstaller.PLAN,
                VerifiedInspectorPropertyBypassInstaller.PLAN,
                VerifiedModelUpdateSkipInstaller.PLAN,
                VerifiedSkippedFrameMeshSetupElisionInstaller.PLAN,
                VerifiedSkippedFrameUploadElisionInstaller.PLAN,
                new VerifiedWarpDeformEditAccelerationInstaller(null).plan());
        assertEquals(21, auditedParallelPlans.size());
        for (int index = 0; index < auditedParallelPlans.size(); index++) {
            assertTrue(
                    auditedParallelPlans.get(index).parallelPrepare(),
                    "audited read-only plan must explicitly opt into parallelPrepare at index " + index);
        }
    }

    private static void assertRow(final Admission admission, final PolicyCheck policyCheck, final JvmCheck jvmCheck) {
        assertEquals(policyCheck, admission.policyCheck(), admission.hookId());
        assertEquals(jvmCheck, admission.jvmCheck(), admission.hookId());
    }
}
