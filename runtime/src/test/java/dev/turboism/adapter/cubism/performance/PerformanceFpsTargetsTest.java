package dev.turboism.adapter.cubism.performance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Target-family pins for every reviewed generation.
 *
 * <p>The reviewed {@code performance-probe} table states the admission flag and the kernel of each
 * generation, so these cases assert the resolved family against the flag the table declares rather
 * than against an inlined version range.</p>
 */
class PerformanceFpsTargetsTest {

    private static final String TABLE = "performance-probe";
    private static final String PROBE_SUPPORTED = "probeSupported";

    @Test
    void fpsFloorCarriesOnlyTheVerifiedRenderSceneTarget() {
        final List<PerformanceProbeMethodTransformer.Target> targets = PerformanceProbeTargets.renderSceneFloor();

        assertEquals(1, targets.size());
        final PerformanceProbeMethodTransformer.Target target = targets.get(0);
        assertEquals("com/live2d/cubism/view/context/CEViewContext", target.ownerInternalName());
        assertEquals("renderScene_exe", target.methodName());
        assertEquals("(Lcom/live2d/graphics3d/a;Lcom/live2d/type/CRect;Lcom/live2d/type/CRect;)V", target.descriptor());
        assertEquals(PerformanceProbeMetric.RENDER_SCENE, target.metric());
    }

    @Test
    void everyGenerationResolvesTheFamilyItsAdmissionFlagDeclares() {
        int admitted = 0;
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final List<PerformanceProbeMethodTransformer.Target> targets =
                    PerformanceProbeTargets.targetsFor(version, false);
            assertEquals(
                    PerformanceProbeTargets.renderSceneFloor().get(0), targets.get(0), version + " render-scene floor");
            assertEquals(targets.subList(0, 1), PerformanceProbeTargets.renderSceneTargets(version), version);
            if (!TargetClassTable.flag(TABLE, version, PROBE_SUPPORTED)) {
                assertEquals(1, targets.size(), version);
                assertThrows(
                        IllegalStateException.class, () -> PerformanceProbeTargets.targetsFor(version, true), version);
                continue;
            }
            admitted++;
            assertEquals(7, targets.size(), version);
            assertEquals(
                    7,
                    targets.stream()
                            .map(PerformanceProbeMethodTransformer.Target::metric)
                            .distinct()
                            .count());
            assertEquals(12, PerformanceProbeTargets.targetsFor(version, true).size(), version);
            for (final PerformanceProbeMethodTransformer.Target target : targets) {
                assertTrue(
                        TargetClassTable.classes(TABLE, version).contains(target.ownerInternalName()),
                        version + " scopes " + target.ownerInternalName());
            }
        }
        assertTrue(admitted > 0, "no reviewed generation admits the timing probe");
    }
}
