package dev.turboism.adapter.cubism.optimization.warpdeform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Offline coverage contract for the edit-acceleration value block.
 *
 * <p>The block carries every version-varying fact of the hook family, so the shape checks
 * below keep a table edit from silently changing which host generation a hook rewrites.</p>
 */
final class WarpDeformEditTargetClassTableTest {

    private static final String TABLE = WarpDeformEditTarget.TARGET_TABLE;

    /** Generations that host the legacy overlay loop on {@code view.context.J}. */
    private static final Set<String> LEGACY_OVERLAY_GENERATIONS = Set.of("5.0");

    /** Generations from which the updater exposes the subset affecter path. */
    private static final Set<String> SUBSET_AFFECTER_GENERATIONS = Set.of("5.2", "5.3");

    private static final List<String> SHARED_OWNER_IDS = List.of(
            "actionPackOwner",
            "actionPackBaseOwner",
            "deformerGuidCompanionOwner",
            "coordTypeCompanionOwner",
            "keyformMorphCompanionOwner",
            "copyInfoOwner",
            "copyModeOwner",
            "utilBOwner",
            "transformInterfaceOwner",
            "warpOOwner",
            "formAnimTOwner",
            "morphCOwner",
            "morphYOwner",
            "morphXOwner",
            "rotHelperOwner",
            "sortingLayerOwner",
            "sortingLayerValueOwner",
            "meshBaseOwner",
            "floatBufferOwner",
            "intBufferOwner",
            "ccolorCompanionOwner",
            "debugFlagOwner");

    @Test
    void everyReviewedGenerationDeclaresTheCompleteValueBlock() {
        final Set<String> reviewed = ReviewedHostArtifacts.all().stream()
                .map(artifact -> ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow())
                .collect(Collectors.toUnmodifiableSet());
        assertEquals(reviewed, TargetClassTable.load(TABLE).keySet());

        for (final String version : reviewed) {
            final Map<String, String> values = TargetClassTable.values(TABLE, version);
            assertTrue(values.keySet().containsAll(SHARED_OWNER_IDS), version + " lacks a shared owner value");
            for (final String id : SHARED_OWNER_IDS) {
                assertFalse(values.get(id).isBlank(), version + " declares a blank " + id);
            }
            if (version.startsWith("5.3.")) {
                assertFalse(
                        values.getOrDefault(WarpDeformEditTarget.CONFLICT_POLY_OWNER_VALUE, "")
                                .isBlank(),
                        version + " lacks conflictPolyOwner");
            } else {
                assertFalse(
                        values.containsKey(WarpDeformEditTarget.CONFLICT_POLY_OWNER_VALUE),
                        version + " should omit conflictPolyOwner");
            }
            assertEquals(
                    TargetClassTable.value(TABLE, version, WarpDeformEditTarget.OVERLAY_OWNER_VALUE),
                    WarpDeformEditTarget.forReviewedVersion(version)
                            .orElseThrow()
                            .overlayOwner());
            assertEquals(
                    TargetClassTable.value(TABLE, version, WarpDeformEditTarget.OVERLAY_METHOD_DESCRIPTOR_VALUE),
                    WarpDeformEditTarget.forReviewedVersion(version)
                            .orElseThrow()
                            .overlayMethodDescriptor());
        }
    }

    @Test
    void overlayShapeAndSubsetAffectersTrackTheReviewedGenerations() {
        for (final WarpDeformEditTarget target : WarpDeformEditTarget.all()) {
            final String generation = target.version().substring(0, 3);
            final boolean legacy =
                    TargetClassTable.flag(TABLE, target.version(), WarpDeformEditTarget.LEGACY_OVERLAY_MODEL_FLAG);
            final boolean subsetAffecters =
                    TargetClassTable.flag(TABLE, target.version(), WarpDeformEditTarget.SUPPORTS_SUBSET_AFFECTERS_FLAG);
            assertEquals(LEGACY_OVERLAY_GENERATIONS.contains(generation), legacy, target.version());
            assertEquals(SUBSET_AFFECTER_GENERATIONS.contains(generation), subsetAffecters, target.version());
            assertEquals(
                    legacy ? WarpDeformEditTarget.LEGACY_OVERLAY_VIEW_OWNER : WarpDeformEditTarget.OVERLAY_HELPER_OWNER,
                    target.overlayOwner(),
                    target.version());
            assertEquals(
                    legacy
                            ? WarpDeformEditTarget.LEGACY_OVERLAY_DESCRIPTOR
                            : WarpDeformEditTarget.OVERLAY_HELPER_DESCRIPTOR,
                    target.overlayMethodDescriptor(),
                    target.version());
            assertEquals(
                    legacy ? WarpDeformEditTarget.LEGACY_OVERLAY_VIEW_OWNER : WarpDeformEditTarget.OVERLAY_VIEW_OWNER,
                    TargetClassTable.value(TABLE, target.version(), WarpDeformEditTarget.OVERLAY_VIEW_OWNER_VALUE),
                    target.version());
        }
    }
}
