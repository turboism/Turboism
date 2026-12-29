package dev.turboism.plugin.modelimport3d;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.modelimport3d.generator.SurfaceImport;
import dev.turboism.plugin.modelimport3d.model.SurfaceImportRequest;
import dev.turboism.plugin.modelimport3d.model.SurfaceProjection;
import dev.turboism.sdk.cubism.id.ParameterId;
import org.junit.jupiter.api.Test;

class SurfaceExpandedAllocationTest {
    @Test
    void expandedRequestCapHasAFiniteBoundary() {
        var camera = new SurfaceProjection.Camera(512, 512, 200, new SurfaceProjection.Vertex(0, 0, 0));
        assertEquals(
                20000000,
                new SurfaceImportRequest(
                                "3D", new ParameterId("Yaw"), new ParameterId("Pitch"), camera, 30, 30, 20000000)
                        .maxProjectedVertices());
        assertThrows(
                IllegalArgumentException.class,
                () -> new SurfaceImportRequest(
                        "3D", new ParameterId("Yaw"), new ParameterId("Pitch"), camera, 30, 30, 20000001));
    }

    @Test
    void actualCubePreparationRejectsAllocationBeforeHostWrites() throws Exception {
        var input = ModelImportTestFixtures.readBytes("artifacts/cube-textured/cube-textured.glb");
        var camera = new SurfaceProjection.Camera(512, 512, 200, new SurfaceProjection.Vertex(0, 0, 0));
        var error = assertThrows(
                IllegalArgumentException.class,
                () -> SurfaceImport.prepare(
                        input,
                        new SurfaceImportRequest(
                                "3D", new ParameterId("Yaw"), new ParameterId("Pitch"), camera, 30, 30, 1)));
        assertTrue(error.getMessage().contains("minimum packed coordinate bytes="));
        var prepared = SurfaceImport.prepare(
                input,
                new SurfaceImportRequest(
                        "3D", new ParameterId("Yaw"), new ParameterId("Pitch"), camera, 30, 30, 4000000));
        assertTrue(prepared.geometry.allocation().packedCoordinateBytes() > 0);
        assertTrue(prepared.geometry.allocation().keyforms() > 0);
    }
}
