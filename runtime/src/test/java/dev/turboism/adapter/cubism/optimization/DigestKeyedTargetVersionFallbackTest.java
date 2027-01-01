package dev.turboism.adapter.cubism.optimization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationTarget;
import dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveRenderTarget;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingTarget;
import dev.turboism.adapter.cubism.optimization.camera.CameraMatrixCacheTarget;
import dev.turboism.adapter.cubism.optimization.composite.CanvasCompositeElisionTarget;
import dev.turboism.adapter.cubism.optimization.cursor.CursorValidationElisionTarget;
import dev.turboism.adapter.cubism.optimization.deferred.DeferredGlErrorCheckTarget;
import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessTarget;
import dev.turboism.adapter.cubism.optimization.extinterpsibling.ExtendedInterpolationSiblingTarget;
import dev.turboism.adapter.cubism.optimization.hittest.MeshHitTestTarget;
import dev.turboism.adapter.cubism.optimization.inputpath.InputPathElisionTarget;
import dev.turboism.adapter.cubism.optimization.lineupload.LineRendererUploadSplitTarget;
import dev.turboism.adapter.cubism.optimization.memory.MemoryLeakMitigationTarget;
import dev.turboism.adapter.cubism.optimization.meshsetup.SkippedFrameMeshSetupElisionTarget;
import dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowRepaintTarget;
import dev.turboism.adapter.cubism.optimization.physics.PhysicsAccelerationTarget;
import dev.turboism.adapter.cubism.optimization.renderpass.RenderPassTraversalTarget;
import dev.turboism.adapter.cubism.optimization.scenehandler.SceneHandlerCacheTarget;
import dev.turboism.adapter.cubism.optimization.sorting.SortingInfoCacheTarget;
import dev.turboism.adapter.cubism.optimization.warpdeform.WarpDeformEditTarget;
import dev.turboism.adapter.cubism.optimization.warpdraw.WarpNormalPointElisionTarget;
import dev.turboism.adapter.cubism.optimization.warpgrid.WarpGridInterpolationTarget;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * Pins the version-keyed fallback of every digest-keyed hook family.
 *
 * <p>A compatibility-bound host declares a reviewed generation but carries a digest no review
 * covers, so the family must answer the declared generation with the same contract the reviewed
 * artifact answers. This table is the whole set of families that gained that path; a family that
 * drifts, loses the path or starts answering an unreviewed version fails here.</p>
 */
final class DigestKeyedTargetVersionFallbackTest {

    private static final String UNREVIEWED_VERSION = "5.9.99";

    @Test
    void everyFamilyAnswersEachReviewedVersionExactlyAsItsDigestPathDoes() {
        for (final Family family : Family.ALL) {
            for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
                final HostArtifactDigest artifact =
                        ReviewedHostArtifacts.artifactOf(version).orElseThrow();
                assertEquals(
                        family.exact().apply(artifact),
                        family.generation().apply(version),
                        family.id() + " must answer " + version + " as its reviewed artifact does");
            }
        }
    }

    @Test
    void everyFamilyKeepsItsReviewedCoverage() {
        for (final Family family : Family.ALL) {
            assertTrue(
                    ReviewedHostArtifacts.reviewedCubismVersions().stream()
                            .anyMatch(version ->
                                    family.generation().apply(version).isPresent()),
                    family.id() + " must keep at least one reviewed generation");
        }
    }

    @Test
    void anUnreviewedVersionSelectsNothing() {
        for (final Family family : Family.ALL) {
            assertTrue(family.generation().apply(UNREVIEWED_VERSION).isEmpty(), family.id());
            assertThrows(
                    NullPointerException.class,
                    () -> family.generation().apply(null),
                    family.id() + " must refuse a missing version instead of guessing");
        }
    }

    /**
     * The families whose reviewed window starts after the oldest reviewed release must refuse the
     * releases outside that window on the generation path too.
     */
    @Test
    void aReviewedVersionOutsideTheFamilyWindowSelectsNothing() {
        assertTrue(WarpNormalPointElisionTarget.forReviewedVersion("5.0.05").isEmpty());
        assertTrue(WarpNormalPointElisionTarget.forReviewedVersion("5.0.06").isPresent());
        assertFalse(
                ExtendedInterpolationSiblingTarget.forReviewedVersion("5.3.05").isEmpty());
    }

    /** One digest-keyed hook family: the reviewed artifact path and the declared-generation path. */
    private record Family(
            String id, Function<HostArtifactDigest, Optional<?>> exact, Function<String, Optional<?>> generation) {

        private static final List<Family> ALL = List.of(
                new Family(
                        "animation-acceleration",
                        AnimationAccelerationTarget::of,
                        AnimationAccelerationTarget::forReviewedVersion),
                new Family("animation-baking", AnimationBakingTarget::of, AnimationBakingTarget::forReviewedVersion),
                new Family(
                        "atlas-interactive-render",
                        AtlasInteractiveRenderTarget::of,
                        AtlasInteractiveRenderTarget::forReviewedVersion),
                new Family(
                        "camera-matrix-cache",
                        CameraMatrixCacheTarget::of,
                        CameraMatrixCacheTarget::forReviewedVersion),
                new Family(
                        "canvas-composite-elision",
                        CanvasCompositeElisionTarget::of,
                        CanvasCompositeElisionTarget::forReviewedVersion),
                new Family(
                        "cursor-validation-elision",
                        CursorValidationElisionTarget::of,
                        CursorValidationElisionTarget::forReviewedVersion),
                new Family(
                        "deferred-gl-error-check",
                        DeferredGlErrorCheckTarget::of,
                        DeferredGlErrorCheckTarget::forReviewedVersion),
                new Family(
                        "edit-drag-responsiveness",
                        EditDragResponsivenessTarget::of,
                        EditDragResponsivenessTarget::forReviewedVersion),
                new Family(
                        "extended-interpolation-sibling",
                        ExtendedInterpolationSiblingTarget::of,
                        ExtendedInterpolationSiblingTarget::forReviewedVersion),
                new Family(
                        "input-path-elision", InputPathElisionTarget::of, InputPathElisionTarget::forReviewedVersion),
                new Family(
                        "line-renderer-upload-split",
                        LineRendererUploadSplitTarget::of,
                        LineRendererUploadSplitTarget::forReviewedVersion),
                new Family(
                        "memory-leak-mitigation",
                        MemoryLeakMitigationTarget::of,
                        MemoryLeakMitigationTarget::forReviewedVersion),
                new Family("mesh-hit-test", MeshHitTestTarget::of, MeshHitTestTarget::forReviewedVersion),
                new Family(
                        "skipped-frame-mesh-setup-elision",
                        SkippedFrameMeshSetupElisionTarget::of,
                        SkippedFrameMeshSetupElisionTarget::forReviewedVersion),
                new Family(
                        "parameter-row-repaint",
                        ParameterRowRepaintTarget::of,
                        ParameterRowRepaintTarget::forReviewedVersion),
                new Family(
                        "physics-acceleration",
                        PhysicsAccelerationTarget::of,
                        PhysicsAccelerationTarget::forReviewedVersion),
                new Family(
                        "render-pass-traversal",
                        RenderPassTraversalTarget::of,
                        RenderPassTraversalTarget::forReviewedVersion),
                new Family(
                        "scene-handler-cache",
                        SceneHandlerCacheTarget::of,
                        SceneHandlerCacheTarget::forReviewedVersion),
                new Family(
                        "sorting-info-cache", SortingInfoCacheTarget::of, SortingInfoCacheTarget::forReviewedVersion),
                new Family("warp-deform-edit", WarpDeformEditTarget::of, WarpDeformEditTarget::forReviewedVersion),
                new Family(
                        "warp-grid-interpolation",
                        WarpGridInterpolationTarget::of,
                        WarpGridInterpolationTarget::forReviewedVersion),
                new Family(
                        "warp-normal-point-elision",
                        WarpNormalPointElisionTarget::of,
                        WarpNormalPointElisionTarget::forReviewedVersion));
    }
}
