package dev.turboism.adapter.cubism.optimization.modelupdate;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipTarget.Dep;
import dev.turboism.adapter.cubism.optimization.modelupdate.incremental.IncrementalUpdateTarget;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import org.junit.jupiter.api.Test;

public class ModelUpdateSkipTargetTest {

    @Test
    void everyReviewedArtifactHasExactlyOneTarget() {
        assertEquals(
                ReviewedHostArtifacts.all().size(), ModelUpdateSkipTarget.all().size());
        for (ModelUpdateSkipTarget target : ModelUpdateSkipTarget.all()) {
            assertSame(target, ModelUpdateSkipTarget.of(target.digest()).orElseThrow());
        }
    }

    @Test
    void unknownDigestIsRejected() {
        HostArtifactDigest alien = new HostArtifactDigest(1L, "9".repeat(64));
        assertTrue(ModelUpdateSkipTarget.of(alien).isEmpty());
    }

    @Test
    void reviewedEntryOwnersAndDescriptorsMatchTheVersionTable() {
        ModelUpdateSkipTarget v5203 =
                ModelUpdateSkipTarget.of(ReviewedHostArtifacts.CUBISM_5_2_03).orElseThrow();
        assertEquals("com/live2d/cubism/view/au", v5203.owner());
        assertEquals(
                "(Lcom/live2d/cubism/view/context/CEViewContext;"
                        + "Lcom/live2d/cubism/doc/model/CModel;ZLcom/live2d/cubism/doc/model/ay;Z"
                        + "Lcom/live2d/cubism/view/context/bL;)V",
                v5203.methodDescriptor());
        assertEquals("com.live2d.cubism.doc.model.ay", v5203.updateContext());
        assertFalse(v5203.conflictPolygonFlag());
        assertFalse(v5203.extendedUpdateContext());
        assertFalse(v5203.appearanceAuxSettings());

        ModelUpdateSkipTarget v5302 =
                ModelUpdateSkipTarget.of(ReviewedHostArtifacts.CUBISM_5_3_02).orElseThrow();
        assertEquals("com/live2d/cubism/view/ay", v5302.owner());
        assertEquals(
                "(Lcom/live2d/cubism/view/context/CEViewContext;"
                        + "Lcom/live2d/cubism/doc/model/CModel;ZLcom/live2d/cubism/doc/model/ax;Z"
                        + "Lcom/live2d/cubism/view/context/bK;Z)V",
                v5302.methodDescriptor());
        assertEquals("com.live2d.cubism.doc.model.ax", v5302.updateContext());
        assertTrue(v5302.conflictPolygonFlag());
        assertTrue(v5302.extendedUpdateContext());
        assertTrue(v5302.appearanceAuxSettings());
        assertEquals("com.live2d.cubism.view.context.bR$b", v5302.developSetting());
        assertEquals("com.live2d.cubism.view.context.bR$a", v5302.appearanceSetting());

        ModelUpdateSkipTarget v5303 =
                ModelUpdateSkipTarget.of(ReviewedHostArtifacts.CUBISM_5_3_03).orElseThrow();
        assertEquals("com/live2d/cubism/view/ay", v5303.owner());
        assertEquals(
                "(Lcom/live2d/cubism/view/context/CEViewContext;"
                        + "Lcom/live2d/cubism/doc/model/CModel;ZLcom/live2d/cubism/doc/model/ax;Z"
                        + "Lcom/live2d/cubism/view/context/bL;Z)V",
                v5303.methodDescriptor());
        assertEquals("com.live2d.cubism.view.context.bS$b", v5303.developSetting());
        assertEquals("com.live2d.cubism.view.context.bS$a", v5303.appearanceSetting());

        ModelUpdateSkipTarget v5200 =
                ModelUpdateSkipTarget.of(ReviewedHostArtifacts.CUBISM_5_2_00).orElseThrow();
        assertEquals("com/live2d/cubism/view/at", v5200.owner());
        assertEquals(
                "(Lcom/live2d/cubism/view/context/CEViewContext;"
                        + "Lcom/live2d/cubism/doc/model/CModel;ZLcom/live2d/cubism/doc/model/ay;Z"
                        + "Lcom/live2d/cubism/view/context/bI;)V",
                v5200.methodDescriptor());
        assertEquals("com.live2d.cubism.doc.model.ay", v5200.updateContext());
        assertEquals("com.live2d.cubism.view.context.bO$b", v5200.developSetting());
        assertEquals("com.live2d.cubism.view.context.bO$a", v5200.appearanceSetting());
        assertFalse(v5200.extendedUpdateContext());
        assertFalse(v5200.appearanceAuxSettings());
        for (String version : new String[] {"5.2.01", "5.2.02"}) {
            ModelUpdateSkipTarget v52x = ModelUpdateSkipTarget.all().stream()
                    .filter(t -> t.version().equals(version))
                    .findFirst()
                    .orElseThrow();
            assertEquals(v5200.owner(), v52x.owner(), version);
            assertEquals(v5200.methodDescriptor(), v52x.methodDescriptor(), version);
        }

        ModelUpdateSkipTarget v5300 =
                ModelUpdateSkipTarget.of(ReviewedHostArtifacts.CUBISM_5_3_00).orElseThrow();
        assertEquals("com/live2d/cubism/view/ay", v5300.owner());
        assertEquals(v5302.methodDescriptor(), v5300.methodDescriptor());
        assertEquals("com.live2d.cubism.doc.model.ax", v5300.updateContext());
        ModelUpdateSkipTarget v5304 =
                ModelUpdateSkipTarget.of(ReviewedHostArtifacts.CUBISM_5_3_04).orElseThrow();
        assertEquals("com/live2d/cubism/view/ay", v5304.owner());
        assertEquals(
                "(Lcom/live2d/cubism/view/context/CEViewContext;"
                        + "Lcom/live2d/cubism/doc/model/CModel;ZLcom/live2d/cubism/doc/model/az;Z"
                        + "Lcom/live2d/cubism/view/context/bM;Z)V",
                v5304.methodDescriptor());
        assertEquals("com.live2d.cubism.doc.model.az", v5304.updateContext());
        assertEquals("com.live2d.cubism.view.context.bT$b", v5304.developSetting());
        assertEquals("com.live2d.cubism.view.context.bT$a", v5304.appearanceSetting());
        assertTrue(v5304.extendedUpdateContext());
        assertTrue(v5304.appearanceAuxSettings());
    }

    @Test
    void dependencyTableIsVersionScopedAndWellFormed() {
        ModelUpdateSkipTarget v5203 =
                ModelUpdateSkipTarget.of(ReviewedHostArtifacts.CUBISM_5_2_03).orElseThrow();
        ModelUpdateSkipTarget v5303 =
                ModelUpdateSkipTarget.of(ReviewedHostArtifacts.CUBISM_5_3_03).orElseThrow();
        for (ModelUpdateSkipTarget target : List.of(v5203, v5303)) {
            for (Dep dep : target.dependencies()) {
                assertFalse(dep.owner().isBlank());
                assertFalse(dep.name().isBlank());
                assertTrue(dep.descriptor().startsWith("("));
                assertTrue(dep.descriptor().contains(")"));
            }
            // Every reviewed getter name is unique per owner+name pair used by the bridge.
            long distinct = target.dependencies().stream()
                    .map(dep -> dep.owner() + "." + dep.name())
                    .distinct()
                    .count();
            assertEquals(
                    distinct,
                    target.dependencies().size(),
                    "dependency lookup is keyed by owner+name; duplicates would alias");
        }
        // 5.2.03 has no extended update-context or auxiliary appearance settings.
        List<String> names5203 = v5203.dependencies().stream()
                .map(dep -> dep.owner() + "." + dep.name() + dep.descriptor())
                .toList();
        String uc5203 = v5203.updateContext();
        assertFalse(names5203.contains(uc5203 + ".l()Ljava/util/ArrayList;"));
        assertFalse(names5203.contains(uc5203 + ".m()Ljava/lang/Integer;"));
        assertFalse(names5203.contains(uc5203 + ".n()Ljava/util/ArrayList;"));
        assertTrue(v5203.dependencies().stream()
                .noneMatch(dep -> dep.owner().contains("GuiSetting")
                        || dep.owner().contains("CanvasSetting")
                        || dep.owner().contains("Warning")));
        assertTrue(v5203.dependencies().stream().anyMatch(dep -> dep.name().equals("getHighLightDeformerChild")));
        List<String> names5303 = v5303.dependencies().stream()
                .map(dep -> dep.owner() + "." + dep.name() + dep.descriptor())
                .toList();
        String uc5303 = v5303.updateContext();
        assertTrue(names5303.contains(uc5303 + ".l()Ljava/util/ArrayList;"));
        assertTrue(names5303.contains(uc5303 + ".m()Ljava/lang/Integer;"));
        assertTrue(names5303.contains(uc5303 + ".n()Ljava/util/ArrayList;"));
        assertTrue(v5303.dependencies().stream().anyMatch(dep -> dep.name().equals("getHighLightDeformerChild")));
        assertTrue(v5303.dependencies().stream().anyMatch(dep -> dep.name().equals("getHideSelectedState")));
        // Both versions carry the updater's own singleton flag getters.
        assertTrue(v5203.dependencies().stream()
                .anyMatch(dep -> dep.owner().equals("com.live2d.cubism.view.au")
                        && dep.name().equals("a")));
        assertTrue(v5303.dependencies().stream()
                .anyMatch(dep -> dep.owner().equals("com.live2d.cubism.view.ay")
                        && dep.name().equals("b")));
    }

    @Test
    void incrementalTargetsExposeWellFormedDescriptorsAndLineScopedSignatures() {
        assertEquals(
                ReviewedHostArtifacts.all().size(),
                IncrementalUpdateTarget.all().size());
        for (var target : IncrementalUpdateTarget.all()) {
            assertEquals(
                    target.version(),
                    ReviewedHostArtifacts.cubismVersionOf(target.digest()).orElseThrow(),
                    target.version());
            assertFalse(target.updater().isBlank());
            assertFalse(target.updateContext().isBlank());
            assertTrue(target.coreDescriptor().startsWith("("));
            assertTrue(target.coreDescriptor().endsWith(")V"));
            assertTrue(target.deformerInterpolateDescriptor().startsWith("("));
            assertTrue(target.meshInterpolateDescriptor().startsWith("("));
            assertEquals("com/live2d/cubism/doc/model/deformer/ACDeformer", target.deformerBinary());
            assertEquals("com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshForm", target.meshFormBinary());

            final boolean legacyLine =
                    target.version().startsWith("5.0.") || target.version().startsWith("5.1.");
            assertEquals(!legacyLine, target.deformerUpdateDescriptor().contains("Ljava/util/List;"), target.version());
            assertEquals(!legacyLine, target.artMeshUpdateDescriptor().contains("CParameterSet;"), target.version());

            long distinctDeps = target.dependencies().stream()
                    .map(dep -> dep.owner() + "." + dep.name() + dep.descriptor())
                    .distinct()
                    .count();
            assertEquals(distinctDeps, target.dependencies().size(), target.version());
        }
    }

    /**
     * The reviewed tables must reproduce the retired prefix rules on every reviewed version.
     *
     * <p>The external-app flag exists on the modeling view only from the second generation onward,
     * and the older updaters take the narrower per-object signature; both facts moved from a
     * prefix test into the target-class tables, so this oracle states them once.</p>
     */
    @Test
    void tableFlagsMatchTheRetiredPrefixRulesOnEveryReviewedVersion() {
        for (String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            ModelUpdateSkipTarget skip =
                    ModelUpdateSkipTarget.forReviewedVersion(version).orElseThrow();
            final boolean hasExternalApp = !version.startsWith("5.0.");
            assertEquals(hasExternalApp, skip.hasExternalApp(), version);
            assertEquals(
                    hasExternalApp,
                    skip.dependencies().stream().anyMatch(dep -> dep.name().equals("isExternalAppAnimation")),
                    "dependency table must follow the flag on " + version);

            IncrementalUpdateTarget incremental =
                    IncrementalUpdateTarget.forReviewedVersion(version).orElseThrow();
            final boolean legacyArity = version.startsWith("5.0.") || version.startsWith("5.1.");
            assertEquals(legacyArity, !incremental.deformerUpdateDescriptor().contains("Ljava/util/List;"), version);
            assertEquals(legacyArity, !incremental.artMeshUpdateDescriptor().contains("CParameterSet;"), version);
        }
    }

    @Test
    void generatedQueriesPreserveOrderIdentityAndUnknownVersionRejection() {
        assertEquals(
                ReviewedHostArtifacts.reviewedCubismVersions(),
                new java.util.LinkedHashSet<>(ModelUpdateSkipTarget.all().stream()
                        .map(ModelUpdateSkipTarget::version)
                        .toList()));
        assertEquals(
                ModelUpdateSkipTarget.all().stream()
                        .map(ModelUpdateSkipTarget::version)
                        .toList(),
                IncrementalUpdateTarget.all().stream()
                        .map(IncrementalUpdateTarget::version)
                        .toList());
        for (var target : ModelUpdateSkipTarget.all()) {
            assertSame(
                    target,
                    ModelUpdateSkipTarget.forReviewedVersion(target.version()).orElseThrow());
            var incremental =
                    IncrementalUpdateTarget.forReviewedVersion(target.version()).orElseThrow();
            assertSame(
                    incremental,
                    IncrementalUpdateTarget.of(incremental.digest()).orElseThrow());
            assertEquals(target.owner(), incremental.updater());
            assertEquals(target.updateContext().replace('.', '/'), incremental.updateContext());
        }
        assertTrue(ModelUpdateSkipTarget.forReviewedVersion("5.3.99").isEmpty());
        assertTrue(IncrementalUpdateTarget.forReviewedVersion("5.3.99").isEmpty());
        assertTrue(IncrementalUpdateTarget.of(new HostArtifactDigest(1L, "9".repeat(64)))
                .isEmpty());
        assertThrows(NullPointerException.class, () -> IncrementalUpdateTarget.of(null));
        assertThrows(NullPointerException.class, () -> ModelUpdateSkipTarget.forReviewedVersion(null));
    }
}
