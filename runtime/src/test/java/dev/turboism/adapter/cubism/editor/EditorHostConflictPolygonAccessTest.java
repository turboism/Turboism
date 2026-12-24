package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.HostConflictPolygonsVerificationManifest;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.DrawableConflictPolygonCount;
import dev.turboism.sdk.cubism.model.HostConflictPolygonReport;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class EditorHostConflictPolygonAccessTest {

    @Test
    void versionSupportMatchesCubism53BoundaryExactly() {
        for (String unsupported : List.of(
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03")) {
            assertFalse(
                    EditorHostConflictPolygonAccess.supportsConflictPolygons(unsupported),
                    "Expected unsupported on " + unsupported);
        }
        for (String supported : List.of("5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05")) {
            assertTrue(
                    EditorHostConflictPolygonAccess.supportsConflictPolygons(supported),
                    "Expected supported on " + supported);
        }
        assertFalse(EditorHostConflictPolygonAccess.supportsConflictPolygons(null));
        assertFalse(EditorHostConflictPolygonAccess.supportsConflictPolygons(""));
        assertFalse(EditorHostConflictPolygonAccess.supportsConflictPolygons("4.2.00"));
    }

    @Test
    void failsClosedWithUnsupportedOperationExceptionOnCubism50To52() {
        final VerifiedMemberResolver baseResolver = baseModelResolver("5.2.03");
        final EditorHostConflictPolygonAccess access =
                new EditorHostConflictPolygonAccess(baseResolver, (id, model) -> {});

        final UnsupportedOperationException failure = assertThrows(
                UnsupportedOperationException.class, () -> access.report("model-1", new FakeModel(List.of())));
        assertTrue(failure.getMessage().contains("5.3.00"));
        assertTrue(failure.getMessage().contains("5.2.03"));
    }

    @Test
    void readsPerDrawableCountsThroughIndependentConflictPolygonSliceAndEnforcesCurrentGuard() {
        final VerifiedMemberResolver baseResolver = baseModelResolver("5.3.05");
        final VerifiedMemberResolver sliceResolver = conflictPolygonSliceResolver("5.3.05");
        final AtomicInteger guardChecks = new AtomicInteger();
        final EditorHostConflictPolygonAccess access = new EditorHostConflictPolygonAccess(
                baseResolver, sliceResolver, (id, model) -> guardChecks.incrementAndGet());

        final FakeModel model = new FakeModel(List.of(
                new FakeConflictArtMesh("ArtMesh_Face", 0),
                new FakeNonConflictMesh("ArtMesh_Legacy"),
                new FakeConflictArtMesh("ArtMesh_Hair", 4),
                new FakeConflictArtMesh("ArtMesh_Sleeve", 1)));

        final HostConflictPolygonReport report = access.report("model-1", model);

        assertEquals(2, guardChecks.get(), "CurrentGuard must be checked before and after reading host state");
        assertTrue(report.hasConflictPolygons());
        assertEquals(5, report.totalConflictPolygonCount());
        assertEquals(
                List.of(
                        new DrawableConflictPolygonCount(new ArtMeshId("ArtMesh_Face"), 0),
                        new DrawableConflictPolygonCount(new ArtMeshId("ArtMesh_Hair"), 4),
                        new DrawableConflictPolygonCount(new ArtMeshId("ArtMesh_Sleeve"), 1)),
                report.drawables());
    }

    private static VerifiedMemberResolver baseModelResolver(final String version) {
        final Map<String, StaticSelector> selectors = new LinkedHashMap<>();
        for (String alias : EditorObjectReadSelectorContract.REQUIRED_ALIASES) {
            selectors.put(alias, methodSelector(alias, FakeModel.class, "noop", "()V"));
        }
        selectors.put(
                "cubism.editor-model.model.all-art-meshes",
                methodSelector(
                        "cubism.editor-model.model.all-art-meshes",
                        FakeModel.class,
                        "allArtMeshes",
                        "()Ljava/util/List;"));
        selectors.put(
                "cubism.editor-model.art-mesh.source",
                methodSelector(
                        "cubism.editor-model.art-mesh.source",
                        FakeConflictArtMesh.class,
                        "source",
                        "()Ljava/lang/Object;"));
        selectors.put(
                "cubism.editor-model.parameter-controllable-source.id",
                methodSelector(
                        "cubism.editor-model.parameter-controllable-source.id",
                        FakeSource.class,
                        "id",
                        "()Ljava/lang/Object;"));
        selectors.put(
                "cubism.editor-model.id.value",
                methodSelector("cubism.editor-model.id.value", FakeId.class, "value", "()Ljava/lang/String;"));
        return TestVerifiedResolvers.create(
                version,
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorObjectReadSelectorContract.CAPABILITY_ID),
                List.copyOf(selectors.values()),
                EditorHostConflictPolygonAccessTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver conflictPolygonSliceResolver(final String version) {
        final List<StaticSelector> selectors = List.of(
                typeSelector("cubism.host-conflict-polygons.interface", FakeConflictPolygon.class),
                methodSelector(
                        "cubism.host-conflict-polygons.get-calc-count",
                        FakeConflictPolygon.class,
                        "getCalcConflictPolygonCount",
                        "()I"));
        return TestVerifiedResolvers.create(
                version,
                HostConflictPolygonsVerificationManifest.ADAPTER_SLICE_ID,
                HostConflictPolygonsVerificationManifest.CAPABILITY_IDS,
                selectors,
                EditorHostConflictPolygonAccessTest.class.getClassLoader());
    }

    private static StaticSelector typeSelector(final String alias, final Class<?> owner) {
        return StaticSelector.classSelector(alias, internalName(owner));
    }

    private static StaticSelector methodSelector(
            final String alias, final Class<?> owner, final String name, final String descriptor) {
        return StaticSelector.method(alias, internalName(owner), name, descriptor);
    }

    private static String internalName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    public interface FakeConflictPolygon {
        int getCalcConflictPolygonCount();
    }

    public static final class FakeModel {
        private final List<Object> meshes;

        FakeModel(final List<Object> meshes) {
            this.meshes = meshes;
        }

        public List<Object> allArtMeshes() {
            return meshes;
        }

        public void noop() {}
    }

    public static final class FakeConflictArtMesh implements FakeConflictPolygon {
        private final FakeSource source;
        private final int count;

        FakeConflictArtMesh(final String id, final int count) {
            this.source = new FakeSource(id);
            this.count = count;
        }

        public Object source() {
            return source;
        }

        @Override
        public int getCalcConflictPolygonCount() {
            return count;
        }
    }

    public static final class FakeNonConflictMesh {
        private final String id;

        FakeNonConflictMesh(final String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }
    }

    public static final class FakeSource {
        private final FakeId id;

        FakeSource(final String id) {
            this.id = new FakeId(id);
        }

        public Object id() {
            return id;
        }
    }

    public static final class FakeId {
        private final String value;

        FakeId(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }
}
