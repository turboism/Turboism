package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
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

    @Test
    void parsesEveryLineBreakStyleWithStableLineNumbers() {
        String expected = MtnMotionNormalizer.normalize(
                        "$fps=30\nPARAM_ANGLE_X=0,10,20\nVISIBLE:PARTS_01=1,1,1\n", 0.0d)
                .motion3Json();
        for (String separator : List.of("\r\n", "\r", "\n", "\u000B", "\f", "\u0085", "\u2028", "\u2029")) {
            assertTrue(
                    ("a" + separator + "b").split("\\R").length == 2,
                    "separator must be one \\R line break: " + separator);
            String separated =
                    "$fps=30" + separator + "PARAM_ANGLE_X=0,10,20" + separator + "VISIBLE:PARTS_01=1,1,1" + separator;
            assertEquals(
                    expected, MtnMotionNormalizer.normalize(separated, 0.0d).motion3Json(), separator);
            IllegalArgumentException failure = assertThrows(
                    IllegalArgumentException.class,
                    () -> MtnMotionNormalizer.normalize(
                            "$fps=30" + separator + "PARAM_ANGLE_X=0,1" + separator + "BAD_LINE", 0.0d),
                    separator);
            assertEquals("Malformed MTN line 3: missing '='", failure.getMessage(), separator);
        }
    }

    @Test
    void boundsThePayloadByUtf8BytesRatherThanCharacterCount() {
        String header = "$fps=30\nPARAM_ANGLE_X=0,1\n#";

        // ASCII padding exactly at the ceiling is accepted; one byte more is rejected.
        String atCeiling = header + "a".repeat(MtnMotionNormalizer.MAX_MTN_BYTES - header.length());
        assertEquals(MtnMotionNormalizer.MAX_MTN_BYTES, atCeiling.getBytes(StandardCharsets.UTF_8).length);
        assertEquals(1, MtnMotionNormalizer.normalize(atCeiling, 0.0d).curveCount());
        IllegalArgumentException overCeiling = assertThrows(
                IllegalArgumentException.class, () -> MtnMotionNormalizer.normalize(atCeiling + "a", 0.0d));
        assertTrue(overCeiling.getMessage().contains("exceeds maximum size"));

        // Multi-byte padding stays below the ceiling in characters while its UTF-8 length reaches it.
        int euroCount = (MtnMotionNormalizer.MAX_MTN_BYTES - header.length()) / 3;
        String euros = header + "\u20AC".repeat(euroCount);
        assertTrue(euros.length() < MtnMotionNormalizer.MAX_MTN_BYTES);
        assertTrue(euros.getBytes(StandardCharsets.UTF_8).length <= MtnMotionNormalizer.MAX_MTN_BYTES);
        assertEquals(1, MtnMotionNormalizer.normalize(euros, 0.0d).curveCount());
        assertThrows(IllegalArgumentException.class, () -> MtnMotionNormalizer.normalize(euros + "\u20AC", 0.0d));

        // An unpaired surrogate encodes as the UTF-8 encoder's one-byte '?' replacement, so a
        // character-count ceiling would reject a payload whose encoded length still fits.
        String surrogates = header + "\uD800".repeat(MtnMotionNormalizer.MAX_MTN_BYTES - header.length());
        assertEquals(MtnMotionNormalizer.MAX_MTN_BYTES, surrogates.getBytes(StandardCharsets.UTF_8).length);
        assertEquals(1, MtnMotionNormalizer.normalize(surrogates, 0.0d).curveCount());
    }

    @Test
    @SuppressWarnings("unchecked")
    void escapesQuotesBackslashesAndControlCharactersInCurveIdsViaSdkJson() {
        String specialId = "PARAM_\"A\"\\B\t\b\u0000\u001f_END";
        String mtn = "$fps=30\n" + specialId + "=0,1\n";

        MtnMotionNormalizer.NormalizedMotion result = MtnMotionNormalizer.normalize(mtn, 0.0d);
        String json = result.motion3Json();

        assertTrue(json.contains("\"Id\": \"PARAM_\\\"A\\\"\\\\B\\t\\b\\u0000\\u001f_END\""));
        Map<String, ?> parsed = Json.parseObject(json);
        List<Map<String, ?>> curves = (List<Map<String, ?>>) parsed.get("Curves");
        assertEquals(1, curves.size());
        assertEquals(specialId, curves.get(0).get("Id"));
    }
}
