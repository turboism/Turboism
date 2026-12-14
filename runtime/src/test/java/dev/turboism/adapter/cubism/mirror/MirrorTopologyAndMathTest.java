package dev.turboism.adapter.cubism.mirror;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.mesh.MeshMirrorGeometry;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorBoundParameterInfo;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import java.util.List;
import org.junit.jupiter.api.Test;

final class MirrorTopologyAndMathTest {

    @Test
    void validatesIsomorphicMirroredArtMeshAndRejectsEdgeFlip() {
        // Quad on left [-2..-1, 0..1] triangulated along diagonal (0,2).
        final float[] leftPos = {-2.0f, 0.0f, -1.0f, 0.0f, -1.0f, 1.0f, -2.0f, 1.0f};
        final int[] leftIdx = {0, 1, 2, 0, 2, 3};

        final TopologyCheckResult copy = MirrorTopologyValidator.validateArtMesh(
                leftPos, leftIdx, leftPos.clone(), leftIdx.clone(), MirrorAxisSpec.midpointVertical());
        assertTrue(copy.compatible());
        assertEquals(List.of(0, 1, 2, 3), copy.vertexMapAtoB());

        // Mirrored quad on right with permuted vertex order: B0=A1, B1=A0, B2=A3, B3=A2.
        final float[] rightPos = {1.0f, 0.0f, 2.0f, 0.0f, 2.0f, 1.0f, 1.0f, 1.0f};
        final int[] rightIdxValid = {1, 0, 3, 1, 3, 2};

        final TopologyCheckResult ok = MirrorTopologyValidator.validateArtMesh(
                leftPos, leftIdx, rightPos, rightIdxValid, MirrorAxisSpec.canvasVertical());
        assertTrue(ok.compatible());
        assertEquals(4, ok.leftVertexCount());
        assertEquals(5, ok.leftEdgeCount());
        assertEquals(2, ok.leftTriangleCount());
        assertEquals(List.of(1, 0, 3, 2), ok.vertexMapAtoB());

        // Flip interior diagonal on right mesh -> same vertex positions, broken edge bijection!
        final int[] rightIdxFlippedDiagonal = {1, 0, 2, 0, 3, 2};
        final TopologyCheckResult badEdge = MirrorTopologyValidator.validateArtMesh(
                leftPos, leftIdx, rightPos, rightIdxFlippedDiagonal, MirrorAxisSpec.canvasVertical());
        assertFalse(badEdge.compatible());
        assertEquals(1, badEdge.unmatchedEdgeCount());
    }

    @Test
    void validatesWarpGridTopologyAndReflectsControlPoints() {
        final TopologyCheckResult ok = MirrorTopologyValidator.validateWarpDeformer(
                2, 3, false, 12, 2, 3, false, 12, MirrorAxisSpec.canvasVertical());
        assertTrue(ok.compatible());
        assertEquals(12, ok.leftVertexCount());
        assertEquals(17, ok.leftEdgeCount());

        final TopologyCheckResult mismatch = MirrorTopologyValidator.validateWarpDeformer(
                2, 3, false, 12, 2, 4, false, 15, MirrorAxisSpec.canvasVertical());
        assertFalse(mismatch.compatible());

        final MeshMirrorGeometry.Line axis =
                MirrorGeometryMath.resolveAxisLine(MirrorAxisSpec.canvasVertical(), null, null);
        // 1x1 warp grid (2x2 points): (-2,0), (-1,0), (-2,1), (-1,1)
        final float[] warpA = {-2.0f, 0.0f, -1.0f, 0.0f, -2.0f, 1.0f, -1.0f, 1.0f};
        final float[] warpB = MirrorGeometryMath.reflectWarpPositions(axis, warpA, 1, 1, true);
        // Reversed columns: (1,0), (2,0), (1,1), (2,1)
        assertArrayEquals(new float[] {1.0f, 0.0f, 2.0f, 0.0f, 1.0f, 1.0f, 2.0f, 1.0f}, warpB, 1.0E-4f);
    }

    @Test
    void reflectsRotationAndInfersCounterpartParameters() {
        final MeshMirrorGeometry.Line axis =
                MirrorGeometryMath.resolveAxisLine(MirrorAxisSpec.canvasVertical(), null, null);
        final MirrorGeometryMath.MirroredRotation rot =
                MirrorGeometryMath.reflectRotation(axis, -10.0f, 5.0f, 45.0f, 30.0f, -30.0f, 1.25f, false, false);
        assertEquals(10.0f, rot.originX(), 1.0E-4f);
        assertEquals(5.0f, rot.originY(), 1.0E-4f);
        assertEquals(-45.0f, rot.angle(), 1.0E-4f);
        assertEquals(1.25f, rot.scale(), 1.0E-4f);

        assertEquals(
                "ParamEyeROpen",
                MirrorParameterMapper.suggestCounterpart("ParamEyeLOpen").orElseThrow());
        assertEquals("右眼 开合", MirrorParameterMapper.suggestCounterpart("左眼 开合").orElseThrow());
        assertEquals(30.0f, MirrorParameterMapper.mapKeyValue(-30.0f, -30.0f, 30.0f, -30.0f, 30.0f, true), 1.0E-4f);
        assertEquals(0.0f, MirrorParameterMapper.mapKeyValue(0.0f, -30.0f, 30.0f, -30.0f, 30.0f, true), 1.0E-4f);

        final MirrorBoundParameterInfo eyeL =
                new MirrorBoundParameterInfo("ParamEyeLOpen", "g1", "EyeL Open", 0f, 1f, 1f, false, List.of(0f, 1f));
        final MirrorBoundParameterInfo eyeR =
                new MirrorBoundParameterInfo("ParamEyeROpen", "g2", "EyeR Open", 0f, 1f, 1f, false, List.of());
        final MirrorParameterRule rule = MirrorParameterMapper.buildDefaultRule(
                eyeL,
                List.of(eyeL, eyeR),
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                MirrorAxisSpec.canvasVertical(),
                false);
        assertEquals(MirrorParameterMode.EXISTING_COUNTERPART, rule.mode());
        assertEquals("ParamEyeROpen", rule.targetParameterId());
        assertFalse(rule.invertValues());
    }

    @Test
    void reflectsAcrossCanvasPixelCenterAndSolvesWarpSpatialSymmetry() {
        // Canvas [0..2000] x [0..2000] has vertical center X = 1000 and horizontal center Y = 1000.
        final MeshMirrorGeometry.Line verticalCenter =
                MirrorGeometryMath.resolveAxisLine(MirrorAxisSpec.canvasVertical(), 1000.0f, 1000.0f, null, null);
        final MeshMirrorGeometry.Line horizontalCenter =
                MirrorGeometryMath.resolveAxisLine(MirrorAxisSpec.canvasHorizontal(), 1000.0f, 1000.0f, null, null);

        final float[] rightArmMoved = {1350.0f, 700.0f};
        final float[] leftArmExpected = {650.0f, 700.0f};
        assertArrayEquals(leftArmExpected, MirrorGeometryMath.reflectPoints(verticalCenter, rightArmMoved), 1.0E-4f);

        // Cubism measures rotation baseAngle clockwise from vertical: H-flip -> -angle, V-flip -> 180 - angle.
        assertEquals(-25.0f, MirrorGeometryMath.reflectBaseAngle(verticalCenter, 25.0f), 1.0E-4f);
        assertEquals(155.0f, MirrorGeometryMath.reflectBaseAngle(horizontalCenter, 25.0f), 1.0E-4f);

        // 1x2 warp grid (2 rows x 3 cols = 6 points).
        final float[] warpA = {
            600f, 500f, 650f, 500f, 700f, 500f,
            600f, 600f, 650f, 600f, 700f, 600f
        };
        // Case 1: Native Cubism Reflect preserves (row, col) index order while mirroring X around 1000.
        final float[] warpBNativeReflected = {
            1400f, 500f, 1350f, 500f, 1300f, 500f,
            1400f, 600f, 1350f, 600f, 1300f, 600f
        };
        final TopologyCheckResult nativeOrder = MirrorTopologyValidator.validateWarpDeformer(
                1,
                2,
                false,
                6,
                warpA,
                1,
                2,
                false,
                6,
                warpBNativeReflected,
                MirrorAxisSpec.canvasVertical(),
                1000f,
                1000f);
        assertTrue(nativeOrder.compatible());
        assertEquals(List.of(0, 1, 2, 3, 4, 5), nativeOrder.vertexMapAtoB());

        // Case 2: Independently authored right warp stores columns left-to-right (1300 -> 1350 -> 1400).
        final float[] warpBIndependent = {
            1300f, 500f, 1350f, 500f, 1400f, 500f,
            1300f, 600f, 1350f, 600f, 1400f, 600f
        };
        final TopologyCheckResult reversedOrder = MirrorTopologyValidator.validateWarpDeformer(
                1, 2, false, 6, warpA, 1, 2, false, 6, warpBIndependent, MirrorAxisSpec.canvasVertical(), 1000f, 1000f);
        assertTrue(reversedOrder.compatible());
        assertEquals(List.of(2, 1, 0, 5, 4, 3), reversedOrder.vertexMapAtoB());

        // Non-inverted displacement mode keeps mirrored point correspondence and applies identical delta.
        final MirrorAxisSpec sameDeltaAxis = MirrorAxisSpec.midpointVertical().withMirrorPosition(false);
        final TopologyCheckResult sameDeltaIndependent = MirrorTopologyValidator.validateWarpDeformer(
                1, 2, false, 6, warpA, 1, 2, false, 6, warpBIndependent, sameDeltaAxis, 1000f, 1000f);
        assertEquals(List.of(2, 1, 0, 5, 4, 3), sameDeltaIndependent.vertexMapAtoB());
        final TopologyCheckResult sameDeltaReflected = MirrorTopologyValidator.validateWarpDeformer(
                1, 2, false, 6, warpA, 1, 2, false, 6, warpBNativeReflected, sameDeltaAxis, 1000f, 1000f);
        assertEquals(List.of(0, 1, 2, 3, 4, 5), sameDeltaReflected.vertexMapAtoB());

        final float[] editedA = warpA.clone();
        editedA[0] += 20.0f;
        editedA[1] -= 10.0f;
        final float[] syncedB = MirrorGeometryMath.translateMappedPositions(
                editedA,
                warpA,
                warpBNativeReflected,
                MirrorGeometryMath.toIntArray(sameDeltaReflected.vertexMapAtoB()));
        // Mirrored partner of warpA[0] (600, 500) is warpBNativeReflected[0] (1400, 500).
        assertEquals(1420.0f, syncedB[0], 1.0E-4f);
        assertEquals(490.0f, syncedB[1], 1.0E-4f);
        assertEquals(1300.0f, syncedB[4], 1.0E-4f);

        final MirrorGeometryMath.MirroredRotation sameRot = MirrorGeometryMath.translateRotation(
                620f, 510f, 600f, 500f, 1300f, 500f, 15f, 0f, 0f, 1.1f, false, false);
        assertEquals(1320f, sameRot.originX(), 1.0E-4f);
        assertEquals(510f, sameRot.originY(), 1.0E-4f);
        assertEquals(15f, sameRot.angle(), 1.0E-4f);
    }
}
