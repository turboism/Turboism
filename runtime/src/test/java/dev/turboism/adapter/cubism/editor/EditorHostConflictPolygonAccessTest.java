package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.EditorHostConflictPolygonAccess;
import dev.turboism.mapping.verification.HostConflictPolygonsVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.DrawableConflictPolygonCount;
import dev.turboism.sdk.cubism.model.DrawableConflictPolygonDiagnostic;
import dev.turboism.sdk.cubism.model.HostConflictPolygonDiagnosticReport;
import dev.turboism.sdk.cubism.model.HostConflictPolygonHighlightState;
import dev.turboism.sdk.cubism.model.HostConflictPolygonQuery;
import dev.turboism.sdk.cubism.model.HostConflictPolygonReport;
import dev.turboism.sdk.cubism.model.Point2;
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
        final FakeModel model = new FakeModel(List.of());

        final UnsupportedOperationException reportFailure =
                assertThrows(UnsupportedOperationException.class, () -> access.report("model-1", model));
        assertTrue(reportFailure.getMessage().contains("5.3.00"));
        assertTrue(reportFailure.getMessage().contains("5.2.03"));

        assertThrows(
                UnsupportedOperationException.class,
                () -> access.diagnose("model-1", model, HostConflictPolygonQuery.withVertices()));
        assertThrows(UnsupportedOperationException.class, () -> access.update("model-1", model, List.of()));
        assertThrows(UnsupportedOperationException.class, () -> access.clear("model-1", model, List.of()));
        assertThrows(UnsupportedOperationException.class, access::readHighlight);
        assertThrows(
                UnsupportedOperationException.class,
                () -> access.setHighlight(true, new Color(1.0f, 0.0f, 1.0f, 0.8f)));
    }

    @Test
    void readsPerDrawableCountsThroughIndependentConflictPolygonSliceAndEnforcesCurrentGuard() {
        final VerifiedMemberResolver baseResolver = baseModelResolver("5.3.05");
        final VerifiedMemberResolver sliceResolver = conflictPolygonSliceResolver("5.3.05");
        final AtomicInteger guardChecks = new AtomicInteger();
        final EditorHostConflictPolygonAccess access = new EditorHostConflictPolygonAccess(
                baseResolver, sliceResolver, (id, model) -> guardChecks.incrementAndGet());

        final FakeModel model = new FakeModel(List.of(
                new FakeConflictArtMesh("ArtMesh_Face", 0, new float[0]),
                new FakeNonConflictMesh("ArtMesh_Legacy"),
                new FakeConflictArtMesh("ArtMesh_Hair", 4, new float[] {0f, 0f, 1f, 0f, 0f, 1f}),
                new FakeConflictArtMesh("ArtMesh_Sleeve", 1, new float[] {2f, 2f, 3f, 2f, 2f, 3f})));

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

    @Test
    void diagnosesBoundedVerticesWithDrawableFilteringAndTruncationFlags() {
        final VerifiedMemberResolver baseResolver = baseModelResolver("5.3.05");
        final VerifiedMemberResolver sliceResolver = conflictPolygonSliceResolver("5.3.05");
        final EditorHostConflictPolygonAccess access =
                new EditorHostConflictPolygonAccess(baseResolver, sliceResolver, (id, model) -> {});

        final FakeModel model = new FakeModel(List.of(
                new FakeConflictArtMesh("ArtMesh_Clean", 0, new float[0]),
                new FakeConflictArtMesh("ArtMesh_A", 2, new float[] {0f, 0f, 1f, 0f, 0f, 1f, 2f, 2f, 3f, 2f, 2f, 3f}),
                new FakeConflictArtMesh("ArtMesh_B", 1, new float[] {4f, 4f, 5f, 4f, 4f, 5f})));

        // Per-drawable cap=3, total cap=4 -> ArtMesh_A gets 3 of 6 (truncated), ArtMesh_B gets 1 of 3 (truncated)
        final HostConflictPolygonQuery query = new HostConflictPolygonQuery(true, false, List.of(), 3, 4);
        final HostConflictPolygonDiagnosticReport report = access.diagnose("model-1", model, query);

        assertTrue(report.hasConflictPolygons());
        assertEquals(3, report.totalConflictPolygonCount());
        assertTrue(report.verticesTruncated());
        assertEquals(2, report.drawables().size());

        final DrawableConflictPolygonDiagnostic a = report.drawables().get(0);
        assertEquals(new ArtMeshId("ArtMesh_A"), a.drawableId());
        assertEquals(2, a.conflictPolygonCount());
        assertEquals(6, a.totalVertexCount());
        assertTrue(a.verticesTruncated());
        assertEquals(List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(0f, 1f)), a.vertices());

        final DrawableConflictPolygonDiagnostic b = report.drawables().get(1);
        assertEquals(new ArtMeshId("ArtMesh_B"), b.drawableId());
        assertEquals(1, b.conflictPolygonCount());
        assertEquals(3, b.totalVertexCount());
        assertTrue(b.verticesTruncated());
        assertEquals(List.of(new Point2(4f, 4f)), b.vertices());

        // Filter to ArtMesh_B only with sufficient budget -> not truncated
        final HostConflictPolygonQuery filtered =
                HostConflictPolygonQuery.forDrawables(List.of(new ArtMeshId("ArtMesh_B")), true);
        final HostConflictPolygonDiagnosticReport filteredReport = access.diagnose("model-1", model, filtered);
        assertEquals(1, filteredReport.drawables().size());
        assertFalse(filteredReport.verticesTruncated());
        assertEquals(3, filteredReport.drawables().get(0).vertices().size());
    }

    @Test
    void updatesAndClearsConflictPolygonCacheSynchronouslyAndControlsHighlightSettings() {
        final VerifiedMemberResolver baseResolver = baseModelResolver("5.3.05");
        final VerifiedMemberResolver sliceResolver = conflictPolygonSliceResolver("5.3.05");
        final EditorHostConflictPolygonAccess access =
                new EditorHostConflictPolygonAccess(baseResolver, sliceResolver, (id, model) -> {});

        final FakeConflictArtMesh meshA = new FakeConflictArtMesh("ArtMesh_A", 1, new float[] {0f, 0f, 1f, 0f, 0f, 1f});
        final FakeConflictArtMesh meshB = new FakeConflictArtMesh("ArtMesh_B", 2, new float[] {0f, 0f, 1f, 0f, 0f, 1f});
        final FakeModel model = new FakeModel(List.of(meshA, meshB));

        assertEquals(1, access.update("model-1", model, List.of(new ArtMeshId("ArtMesh_A"))));
        assertEquals(1, meshA.updateCalls);
        assertEquals(0, meshB.updateCalls);

        assertEquals(2, access.update("model-1", model, List.of()));
        assertEquals(2, meshA.updateCalls);
        assertEquals(1, meshB.updateCalls);

        assertEquals(1, access.clear("model-1", model, List.of(new ArtMeshId("ArtMesh_B"))));
        assertEquals(0, meshA.clearCalls);
        assertEquals(1, meshB.clearCalls);

        FakeHighlightSettings.INSTANCE.reset();
        final HostConflictPolygonHighlightState initial = access.readHighlight();
        assertTrue(initial.enabled());
        assertEquals(new Color(1.0f, 0.0f, 1.0f, 0.8f), initial.color());

        final Color nextColor = new Color(0.25f, 0.5f, 0.75f, 0.9f);
        final HostConflictPolygonHighlightState updated = access.setHighlight(false, nextColor);
        assertFalse(updated.enabled());
        assertEquals(nextColor, updated.color());

        final HostConflictPolygonHighlightState reread = access.readHighlight();
        assertFalse(reread.enabled());
        assertEquals(nextColor, reread.color());

        assertThrows(
                IllegalArgumentException.class, () -> access.setHighlight(true, new Color(1.5f, 0.0f, 0.0f, 1.0f)));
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
        selectors.put(
                "cubism.editor-model.color.class", typeSelector("cubism.editor-model.color.class", FakeCColor.class));
        selectors.put(
                "cubism.editor-model.color.create",
                StaticSelector.constructor(
                        "cubism.editor-model.color.create",
                        internalName(FakeCColor.class),
                        "(FFFF)V",
                        StaticSelector.ACCESS_PUBLIC));
        selectors.put(
                "cubism.editor-model.color.red",
                methodSelector("cubism.editor-model.color.red", FakeCColor.class, "getRed", "()F"));
        selectors.put(
                "cubism.editor-model.color.green",
                methodSelector("cubism.editor-model.color.green", FakeCColor.class, "getGreen", "()F"));
        selectors.put(
                "cubism.editor-model.color.blue",
                methodSelector("cubism.editor-model.color.blue", FakeCColor.class, "getBlue", "()F"));
        selectors.put(
                "cubism.editor-model.color.alpha",
                methodSelector("cubism.editor-model.color.alpha", FakeCColor.class, "getAlpha", "()F"));
        return TestVerifiedResolvers.create(
                version,
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorObjectReadSelectorContract.CAPABILITY_ID),
                List.copyOf(selectors.values()),
                EditorHostConflictPolygonAccessTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver conflictPolygonSliceResolver(final String version) {
        final String highlightDescriptor = "L" + internalName(FakeHighlightSettings.class) + ";";
        final String colorDescriptor = "L" + internalName(FakeCColor.class) + ";";
        final List<StaticSelector> selectors = List.of(
                typeSelector("cubism.host-conflict-polygons.interface", FakeConflictPolygon.class),
                methodSelector(
                        "cubism.host-conflict-polygons.get-calc-count",
                        FakeConflictPolygon.class,
                        "getCalcConflictPolygonCount",
                        "()I"),
                methodSelector(
                        "cubism.host-conflict-polygons.get-vertices",
                        FakeConflictPolygon.class,
                        "getConflictPolygonVertices",
                        "()[F"),
                methodSelector(
                        "cubism.host-conflict-polygons.update",
                        FakeConflictPolygon.class,
                        "updateConflictPolygon",
                        "()V"),
                methodSelector(
                        "cubism.host-conflict-polygons.clear",
                        FakeConflictPolygon.class,
                        "clearConflictPolygon",
                        "()V"),
                typeSelector("cubism.host-conflict-polygons.highlight-settings.class", FakeHighlightSettings.class),
                StaticSelector.field(
                        "cubism.host-conflict-polygons.highlight-settings.instance",
                        internalName(FakeHighlightSettings.class),
                        "INSTANCE",
                        highlightDescriptor,
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                methodSelector(
                        "cubism.host-conflict-polygons.highlight-settings.is-enabled",
                        FakeHighlightSettings.class,
                        "isEnabled",
                        "()Z"),
                methodSelector(
                        "cubism.host-conflict-polygons.highlight-settings.set-enabled",
                        FakeHighlightSettings.class,
                        "setEnabled",
                        "(Z)V"),
                methodSelector(
                        "cubism.host-conflict-polygons.highlight-settings.get-color",
                        FakeHighlightSettings.class,
                        "getColor",
                        "()" + colorDescriptor),
                methodSelector(
                        "cubism.host-conflict-polygons.highlight-settings.set-color",
                        FakeHighlightSettings.class,
                        "setColor",
                        "(" + colorDescriptor + ")V"));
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

        float[] getConflictPolygonVertices();

        void updateConflictPolygon();

        void clearConflictPolygon();
    }

    public static final class FakeCColor {
        private final float r;
        private final float g;
        private final float b;
        private final float a;

        public FakeCColor(final float r, final float g, final float b, final float a) {
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
        }

        public float getRed() {
            return r;
        }

        public float getGreen() {
            return g;
        }

        public float getBlue() {
            return b;
        }

        public float getAlpha() {
            return a;
        }
    }

    public static final class FakeHighlightSettings {
        public static final FakeHighlightSettings INSTANCE = new FakeHighlightSettings();
        private boolean enabled = true;
        private FakeCColor color = new FakeCColor(1.0f, 0.0f, 1.0f, 0.8f);

        void reset() {
            enabled = true;
            color = new FakeCColor(1.0f, 0.0f, 1.0f, 0.8f);
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(final boolean enabled) {
            this.enabled = enabled;
        }

        public FakeCColor getColor() {
            return color;
        }

        public void setColor(final FakeCColor color) {
            this.color = color;
        }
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
        private final float[] vertices;
        int updateCalls;
        int clearCalls;

        FakeConflictArtMesh(final String id, final int count, final float[] vertices) {
            this.source = new FakeSource(id);
            this.count = count;
            this.vertices = vertices;
        }

        public Object source() {
            return source;
        }

        @Override
        public int getCalcConflictPolygonCount() {
            return count;
        }

        @Override
        public float[] getConflictPolygonVertices() {
            return vertices;
        }

        @Override
        public void updateConflictPolygon() {
            updateCalls++;
        }

        @Override
        public void clearConflictPolygon() {
            clearCalls++;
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
