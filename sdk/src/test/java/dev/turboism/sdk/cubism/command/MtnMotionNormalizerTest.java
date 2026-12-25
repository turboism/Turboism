package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MtnMotionNormalizerTest {

    @Test
    void normalizesLegacyMtnWithDirectivesParametersAndParts() {
        String mtn = """
                # Live2D Animator Motion Data
                $fps=30
                $fadein=500
                $fadeout=250
                $fadein:PARAM_ANGLE_X=200
                $fadeout:PARAM_ANGLE_X=150
                PARAM_ANGLE_X=0,10,20,30,20,10,0
                VISIBLE:PARTS_01_ARM_L=1,1,1,0,0,0,0
                PARTS_01_EYE=1
                """;

        MtnMotionNormalizer.NormalizedMotion result = MtnMotionNormalizer.normalize(mtn, 0.0d);

        assertEquals(30.0d, result.fps(), 1e-6);
        assertEquals(6.0d / 30.0d, result.duration(), 1e-6);
        assertEquals(3, result.curveCount());
        assertTrue(result.motion3Json().contains("\"Version\": 3"));
        assertTrue(result.motion3Json().contains("\"Fps\": 30.0"));
        assertTrue(result.motion3Json().contains("\"FadeInTime\": 0.5"));
        assertTrue(result.motion3Json().contains("\"FadeOutTime\": 0.25"));
        assertTrue(result.motion3Json().contains("\"Target\": \"Parameter\""));
        assertTrue(result.motion3Json().contains("\"Id\": \"PARAM_ANGLE_X\""));
        assertTrue(result.motion3Json().contains("\"FadeInTime\": 0.2"));
        assertTrue(result.motion3Json().contains("\"FadeOutTime\": 0.15"));
        assertTrue(result.motion3Json().contains("\"Target\": \"PartOpacity\""));
        assertTrue(result.motion3Json().contains("\"Id\": \"PARTS_01_ARM_L\""));
        assertTrue(result.motion3Json().contains("\"Id\": \"PARTS_01_EYE\""));
        // Lossless threshold 0.0 retains all 7 + 7 + 2 = 16 points
        assertEquals(16, result.totalPointCount());
    }

    @Test
    void simplifiesCollinearAndNearCollinearSamplesWithThreshold() {
        // Linear ramp from 0 to 10 over 11 samples, plus a tiny 0.0005 jitter on sample 5
        String mtn = """
                $fps=10
                PARAM_ANGLE_X=0,1,2,3,4,5.0005,6,7,8,9,10
                """;

        MtnMotionNormalizer.NormalizedMotion lossless = MtnMotionNormalizer.normalize(mtn, 0.0d);
        assertEquals(11, lossless.totalPointCount());

        MtnMotionNormalizer.NormalizedMotion simplified = MtnMotionNormalizer.normalize(mtn, 0.01d);
        assertEquals(2, simplified.totalPointCount());
        assertTrue(simplified.motion3Json().contains("\"Segments\": [0.0, 0.0, 0, 1.0, 10.0]"));

        // With a sharp peak in the middle, endpoints and peak are preserved
        String peaked = """
                $fps=10
                PARAM_ANGLE_Y=0,2,4,10,4,2,0
                """;
        MtnMotionNormalizer.NormalizedMotion peakedResult = MtnMotionNormalizer.normalize(peaked, 0.01d);
        assertTrue(peakedResult.totalPointCount() >= 3 && peakedResult.totalPointCount() < 7);
        assertTrue(peakedResult.motion3Json().contains("10.0"));
    }

    @Test
    void rejectsMalformedOrInvalidInputs() {
        assertThrows(NullPointerException.class, () -> MtnMotionNormalizer.normalize(null, 0.001d));
        assertThrows(IllegalArgumentException.class, () -> MtnMotionNormalizer.normalize("   ", 0.001d));
        assertThrows(
                IllegalArgumentException.class, () -> MtnMotionNormalizer.normalize("# comment only\n$fps=30", 0.001d));
        assertThrows(IllegalArgumentException.class, () -> MtnMotionNormalizer.normalize("PARAM_X=0,1", -0.1d));
        assertThrows(IllegalArgumentException.class, () -> MtnMotionNormalizer.normalize("PARAM_X=0,1", Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> MtnMotionNormalizer.normalize("$fps=0\nPARAM_X=0,1", 0.0d));
        assertThrows(IllegalArgumentException.class, () -> MtnMotionNormalizer.normalize("BAD_LINE_NO_EQ", 0.0d));
        assertThrows(IllegalArgumentException.class, () -> MtnMotionNormalizer.normalize("PARAM_X=0,NaN,1", 0.0d));
        assertThrows(IllegalArgumentException.class, () -> MtnMotionNormalizer.normalize("PARAM_X=0,abc,1", 0.0d));
        assertFalse(
                MtnMotionNormalizer.normalize("PARAM_X=1.0", 0.0d).motion3Json().isBlank());
    }
}
