package dev.turboism.adapter.cubism.command.multikey;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import dev.turboism.adapter.cubism.command.multikey.MultiKeyArtPathProjectionSupport.ParameterCoordinate;
import dev.turboism.adapter.cubism.command.multikey.MultiKeyArtPathProjectionSupport.ParameterCoordinateKey;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class MultiKeyArtPathProjectionSupportTest {

    @Test
    void parameterCoordinateKeyNormalizesSignedZeroAndCanonicalizesOrder() {
        final Map<Object, Float> mapA = new LinkedHashMap<>();
        mapA.put("ParamB", -0.0f);
        mapA.put("ParamA", 12.5f);

        final Map<Object, Float> mapB = new LinkedHashMap<>();
        mapB.put("ParamA", 12.5f);
        mapB.put("ParamB", +0.0f);

        final ParameterCoordinateKey keyA = ParameterCoordinateKey.from(mapA);
        final ParameterCoordinateKey keyB = ParameterCoordinateKey.from(mapB);

        assertEquals(keyA, keyB, "Keys with -0.0f/+0.0f and reversed insertion order must be equal");
        assertEquals(keyA.hashCode(), keyB.hashCode(), "Equal keys must have identical hashCode");
        assertEquals(
                List.of(new ParameterCoordinate("ParamA", 12.5f), new ParameterCoordinate("ParamB", 0.0f)),
                keyA.orderedCoordinates());
        assertEquals(
                Float.floatToRawIntBits(0.0f),
                Float.floatToRawIntBits(keyA.orderedCoordinates().get(1).value()),
                "-0.0f must be normalized to +0.0f");

        final Map<Object, Float> mapDiffValue = new LinkedHashMap<>();
        mapDiffValue.put("ParamA", 12.5f);
        mapDiffValue.put("ParamB", 1.0f);
        assertNotEquals(keyA, ParameterCoordinateKey.from(mapDiffValue));

        // Distinct non-Comparable GUIDs that share the same toString() must remain distinct keys.
        final OpaqueGuid guid1 = new OpaqueGuid(1);
        final OpaqueGuid guid2 = new OpaqueGuid(2);
        final ParameterCoordinateKey k1 = ParameterCoordinateKey.from(Map.of(guid1, 5.0f));
        final ParameterCoordinateKey k2 = ParameterCoordinateKey.from(Map.of(guid2, 5.0f));
        assertNotEquals(k1, k2);
    }

    @Test
    void buildCombinedMeshIndicesAndCollectReferenceMeshVerticesUsePrimitiveBuffers() {
        final VerifiedMemberResolver resolver = buildMeshResolver();
        final StubMeshSource mesh1 = new StubMeshSource("m1", new int[] {0, 1, 2});
        final StubMeshSource emptyMesh = new StubMeshSource("m-empty", new int[0]);
        final StubMeshSource mesh2 = new StubMeshSource("m2", new int[] {0, 2, 1, 2, 3, 1});
        final StubModel model = new StubModel(Map.of(
                "m1",
                new StubArtMesh(List.of(
                        new StubPointRef(new StubVec2(1.0f, 2.0f)),
                        new StubPointRef(new StubVec2(3.0f, 4.0f)),
                        new StubPointRef(new StubVec2(5.0f, 6.0f)))),
                "m2",
                new StubArtMesh(new ArrayList<>(java.util.Arrays.asList(
                        new StubPointRef(new StubVec2(10.0f, 20.0f)),
                        null,
                        new StubPointRef(null),
                        new StubPointRef(new StubVec2(30.0f, 40.0f)))))));

        try (VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle(resolver)) {
            final int[] indices =
                    MultiKeyArtPathProjectionSupport.buildCombinedMeshIndices(bundle, List.of(mesh1, emptyMesh, mesh2));
            assertArrayEquals(new int[] {0, 1, 2, 3, 5, 4, 5, 6, 4}, indices);
            assertArrayEquals(
                    new int[0], MultiKeyArtPathProjectionSupport.buildCombinedMeshIndices(bundle, List.of(emptyMesh)));

            final float[] verts = MultiKeyArtPathProjectionSupport.collectReferenceMeshVertices(
                    bundle, model, List.of(mesh1, emptyMesh, mesh2));
            assertArrayEquals(new float[] {1.0f, 2.0f, 3.0f, 4.0f, 5.0f, 6.0f, 10.0f, 20.0f, 30.0f, 40.0f}, verts);

            // Exact-size reusable destination buffer.
            final float[] exactBuf = new float[verts.length];
            final int exactCount = MultiKeyArtPathProjectionSupport.collectReferenceMeshVerticesInto(
                    bundle, model, List.of(mesh1, emptyMesh, mesh2), exactBuf);
            assertEquals(verts.length, exactCount);
            assertArrayEquals(verts, exactBuf);

            // Undersized buffer must not throw and must still report actual vertex float count for mismatch checks.
            final float[] smallBuf = new float[4];
            final int overflowCount = MultiKeyArtPathProjectionSupport.collectReferenceMeshVerticesInto(
                    bundle, model, List.of(mesh1, emptyMesh, mesh2), smallBuf);
            assertEquals(verts.length, overflowCount);
            assertArrayEquals(new float[] {1.0f, 2.0f, 3.0f, 4.0f}, smallBuf);

            // Oversized buffer reports actual smaller count.
            final float[] largeBuf = new float[verts.length + 4];
            final int underflowCount = MultiKeyArtPathProjectionSupport.collectReferenceMeshVerticesInto(
                    bundle, model, List.of(mesh1, emptyMesh, mesh2), largeBuf);
            assertEquals(verts.length, underflowCount);
        }
    }

    private static VerifiedMemberResolver buildMeshResolver() {
        final String meshSrc = StubMeshSource.class.getName().replace('.', '/');
        final String model = StubModel.class.getName().replace('.', '/');
        final String artMesh = StubArtMesh.class.getName().replace('.', '/');
        final String pointRef = StubPointRef.class.getName().replace('.', '/');
        final String vec2 = StubVec2.class.getName().replace('.', '/');
        final int pub = StaticSelector.ACCESS_PUBLIC;
        return TestVerifiedResolvers.create(
                "test.multikey.artpath",
                Set.of("test.multikey.artpath"),
                List.of(
                        StaticSelector.method(
                                MultiKeyCommandAliases.MODELING_ART_MESH_SOURCE_INDICES,
                                meshSrc,
                                "getIndices",
                                "()[I",
                                pub),
                        StaticSelector.method(
                                MultiKeyCommandAliases.MODELING_CONTROLLABLE_GUID,
                                meshSrc,
                                "getGuid",
                                "()Ljava/lang/String;",
                                pub),
                        StaticSelector.method(
                                MultiKeyCommandAliases.MODELING_MODEL_GET_ART_MESH,
                                model,
                                "getArtMesh",
                                "(Ljava/lang/String;)L" + artMesh + ";",
                                pub),
                        StaticSelector.method(
                                MultiKeyCommandAliases.MODELING_ART_MESH_ALL_POINT_REF_EX,
                                artMesh,
                                "getAllPointRefEx",
                                "()Ljava/util/List;",
                                pub),
                        StaticSelector.method(
                                MultiKeyCommandAliases.MODELING_MESH_POINT_REF_EX_POS,
                                pointRef,
                                "getPos",
                                "()L" + vec2 + ";",
                                pub),
                        StaticSelector.method(MultiKeyCommandAliases.MODELING_GVECTOR2_GET_X, vec2, "getX", "()F", pub),
                        StaticSelector.method(
                                MultiKeyCommandAliases.MODELING_GVECTOR2_GET_Y, vec2, "getY", "()F", pub)),
                MultiKeyArtPathProjectionSupportTest.class.getClassLoader());
    }

    private static final class OpaqueGuid {
        private final int id;

        private OpaqueGuid(final int id) {
            this.id = id;
        }

        @Override
        public String toString() {
            return "same-string";
        }

        @Override
        public boolean equals(final Object obj) {
            return obj instanceof OpaqueGuid other && id == other.id;
        }

        @Override
        public int hashCode() {
            return Integer.hashCode(id);
        }
    }

    public static final class StubMeshSource {
        private final String guid;
        private final int[] indices;

        StubMeshSource(final String guid, final int[] indices) {
            this.guid = guid;
            this.indices = indices;
        }

        public String getGuid() {
            return guid;
        }

        public int[] getIndices() {
            return indices;
        }
    }

    public static final class StubModel {
        private final Map<String, StubArtMesh> meshes;

        StubModel(final Map<String, StubArtMesh> meshes) {
            this.meshes = meshes;
        }

        public StubArtMesh getArtMesh(final String guid) {
            return meshes.get(guid);
        }
    }

    public static final class StubArtMesh {
        private final List<StubPointRef> points;

        StubArtMesh(final List<StubPointRef> points) {
            this.points = points;
        }

        public List<StubPointRef> getAllPointRefEx() {
            return points;
        }
    }

    public static final class StubPointRef {
        private final StubVec2 pos;

        StubPointRef(final StubVec2 pos) {
            this.pos = pos;
        }

        public StubVec2 getPos() {
            return pos;
        }
    }

    public static final class StubVec2 {
        private final float x;
        private final float y;

        StubVec2(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }
    }
}
