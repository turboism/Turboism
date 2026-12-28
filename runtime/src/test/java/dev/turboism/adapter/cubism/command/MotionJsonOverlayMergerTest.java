package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

final class MotionJsonOverlayMergerTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void hasExistingContentReturnsFalseWhenTrackHasNoCurvesOrUserData() {
        assertFalse(MotionJsonOverlayMerger.hasExistingContent(null));
        assertFalse(MotionJsonOverlayMerger.hasExistingContent(""));
        assertFalse(MotionJsonOverlayMerger.hasExistingContent(
                "{\"Version\":3,\"Meta\":{\"Duration\":0.0},\"Curves\":[]}"));
        assertFalse(MotionJsonOverlayMerger.hasExistingContent("{\"Version\":3,\"Meta\":{\"Source\":\"v53-motion\"}}"));
        assertTrue(
                MotionJsonOverlayMerger.hasExistingContent(
                        "{\"Version\":3,\"Curves\":[{\"Target\":\"Parameter\",\"Id\":\"ParamAngleX\",\"Segments\":[0.0,0.0]}]}"));
        assertTrue(MotionJsonOverlayMerger.hasExistingContent(
                "{\"Version\":3,\"Curves\":[],\"UserData\":[{\"Time\":0.5,\"Value\":\"blink\"}]}"));
    }

    @Test
    void mergePreservesUninvolvedCurvesAndMergesAllFourSegmentTypes() throws Exception {
        String existingJson = """
                {
                  "Version": 3,
                  "Meta": {
                    "Duration": 2.0,
                    "Fps": 30.0,
                    "Loop": true,
                    "AreBeziersRestricted": true
                  },
                  "Curves": [
                    {
                      "Target": "Parameter",
                      "Id": "ParamAngleX",
                      "FadeInTime": 0.25,
                      "FadeOutTime": 0.5,
                      "Segments": [
                        0.0, 0.0,
                        1, 0.2, 0.0, 0.4, 15.0, 0.5, 15.0,
                        2, 1.0, 5.0
                      ]
                    },
                    {
                      "Target": "Parameter",
                      "Id": "ParamMouthOpenY",
                      "Segments": [
                        0.0, 0.0,
                        0, 0.5, 1.0,
                        1, 0.6, 1.0, 0.8, 0.2, 1.0, 0.2
                      ]
                    },
                    {
                      "Target": "PartOpacity",
                      "Id": "ParamMouthOpenY",
                      "Segments": [
                        0.0, 1.0,
                        2, 1.0, 0.5
                      ]
                    }
                  ],
                  "UserData": [
                    { "Time": 0.2, "Value": "existing_event" },
                    { "Time": 1.0, "Value": "old_event" }
                  ]
                }
                """;

        String incomingJson = """
                {
                  "Version": 3,
                  "Meta": {
                    "Duration": 2.5,
                    "Fps": 60.0,
                    "Loop": false,
                    "AreBeziersRestricted": false
                  },
                  "Curves": [
                    {
                      "Target": "Parameter",
                      "Id": "ParamMouthOpenY",
                      "FadeInTime": 0.1,
                      "Segments": [
                        1.5, 0.8,
                        3, 2.0, 0.0,
                        1, 2.1, 0.0, 2.3, 0.5, 2.5, 0.5
                      ]
                    },
                    {
                      "Target": "Parameter",
                      "Id": "ParamEyeLOpen",
                      "Segments": [
                        0.0, 1.0,
                        0, 0.5, 0.0
                      ]
                    }
                  ],
                  "UserData": [
                    { "Time": 1.0, "Value": "new_event" },
                    { "Time": 2.0, "Value": "incoming_event" }
                  ]
                }
                """;

        String merged = MotionJsonOverlayMerger.merge(existingJson, incomingJson);
        JsonNode root = MAPPER.readTree(merged);

        assertEquals(3, root.get("Version").asInt());
        JsonNode meta = root.get("Meta");
        assertEquals(2.5d, meta.get("Duration").asDouble(), 1e-9);
        assertEquals(60.0d, meta.get("Fps").asDouble(), 1e-9);
        assertFalse(meta.get("Loop").asBoolean());
        assertFalse(meta.get("AreBeziersRestricted").asBoolean());
        assertEquals(4, meta.get("CurveCount").asInt());
        assertEquals(3, meta.get("UserDataCount").asInt());

        JsonNode curves = root.get("Curves");
        assertEquals(4, curves.size());

        // 1. Uninvolved existing curve ParamAngleX preserved verbatim (Bezier + Stepped + Fade times)
        JsonNode angleX = curves.get(0);
        assertEquals("Parameter", angleX.get("Target").asText());
        assertEquals("ParamAngleX", angleX.get("Id").asText());
        assertEquals(0.25d, angleX.get("FadeInTime").asDouble(), 1e-9);
        assertEquals(0.5d, angleX.get("FadeOutTime").asDouble(), 1e-9);
        assertEquals(12, angleX.get("Segments").size());
        assertEquals(
                MotionJsonOverlayMerger.SEGMENT_BEZIER,
                angleX.get("Segments").get(2).asInt());
        assertEquals(
                MotionJsonOverlayMerger.SEGMENT_STEPPED,
                angleX.get("Segments").get(9).asInt());

        // 2. Shared Parameter/ParamMouthOpenY preserves existing [0.0..1.0] (Linear + Bezier),
        // bridges 1.0->1.5 with Linear, and preserves incoming [1.5..2.5] (InverseStepped + Bezier)
        JsonNode mouth = curves.get(1);
        assertEquals("Parameter", mouth.get("Target").asText());
        assertEquals("ParamMouthOpenY", mouth.get("Id").asText());
        assertEquals(0.1d, mouth.get("FadeInTime").asDouble(), 1e-9);
        JsonNode mouthSegs = mouth.get("Segments");
        // [0.0,0.0, 0,0.5,1.0, 1,0.6,1.0,0.8,0.2,1.0,0.2, 0,1.5,0.8, 3,2.0,0.0, 1,2.1,0.0,2.3,0.5,2.5,0.5]
        assertEquals(25, mouthSegs.size());
        assertEquals(MotionJsonOverlayMerger.SEGMENT_LINEAR, mouthSegs.get(2).asInt());
        assertEquals(MotionJsonOverlayMerger.SEGMENT_BEZIER, mouthSegs.get(5).asInt());
        assertEquals(MotionJsonOverlayMerger.SEGMENT_LINEAR, mouthSegs.get(12).asInt());
        assertEquals(1.5d, mouthSegs.get(13).asDouble(), 1e-9);
        assertEquals(
                MotionJsonOverlayMerger.SEGMENT_INVERSE_STEPPED,
                mouthSegs.get(15).asInt());
        assertEquals(MotionJsonOverlayMerger.SEGMENT_BEZIER, mouthSegs.get(18).asInt());
        assertEquals(2.5d, mouthSegs.get(23).asDouble(), 1e-9);

        // 3. Same Id with different Target (PartOpacity) kept separate and untouched
        JsonNode partOpacity = curves.get(2);
        assertEquals("PartOpacity", partOpacity.get("Target").asText());
        assertEquals("ParamMouthOpenY", partOpacity.get("Id").asText());
        assertEquals(5, partOpacity.get("Segments").size());

        // 4. New incoming curve ParamEyeLOpen appended
        JsonNode eye = curves.get(3);
        assertEquals("Parameter", eye.get("Target").asText());
        assertEquals("ParamEyeLOpen", eye.get("Id").asText());

        // UserData merged with incoming precedence on t=1.0
        JsonNode userData = root.get("UserData");
        assertEquals(3, userData.size());
        assertEquals("existing_event", userData.get(0).get("Value").asText());
        assertEquals("new_event", userData.get(1).get("Value").asText());
        assertEquals("incoming_event", userData.get(2).get("Value").asText());

        // TotalSegmentCount = 2 (AngleX) + 5 (Mouth) + 1 (PartOpacity) + 1 (Eye) = 9
        assertEquals(9, meta.get("TotalSegmentCount").asInt());
        // TotalPointCount = (1+3+1) + (1+1+3+1+1+3) + (1+1) + (1+1) = 5 + 10 + 2 + 2 = 19
        assertEquals(19, meta.get("TotalPointCount").asInt());
    }

    @Test
    void mergeGivesIncomingPrecedenceOnConflictingTimestampsWhileKeepingNonOverlappingKeyframes() throws Exception {
        String existingJson = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 2.0, "Fps": 30.0, "AreBeziersRestricted": true },
                  "Curves": [
                    {
                      "Target": "Parameter",
                      "Id": "ParamAngleY",
                      "Segments": [
                        0.0, -10.0,
                        0, 0.5, 5.0,
                        2, 1.0, 15.0,
                        3, 2.0, 20.0
                      ]
                    }
                  ]
                }
                """;
        String incomingJson = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0, "AreBeziersRestricted": true },
                  "Curves": [
                    {
                      "Target": "Parameter",
                      "Id": "ParamAngleY",
                      "Segments": [
                        0.5, 99.0,
                        0, 1.0, -42.0
                      ]
                    }
                  ]
                }
                """;

        JsonNode root = MAPPER.readTree(MotionJsonOverlayMerger.merge(existingJson, incomingJson));
        JsonNode segs = root.get("Curves").get(0).get("Segments");
        // Keyframes: 0.0 (-10.0), 0.5 (99.0 incoming), 1.0 (-42.0 incoming), 2.0 (20.0 existing InverseStepped)
        assertEquals(11, segs.size());
        assertEquals(0.0d, segs.get(0).asDouble(), 1e-9);
        assertEquals(-10.0d, segs.get(1).asDouble(), 1e-9);
        assertEquals(MotionJsonOverlayMerger.SEGMENT_LINEAR, segs.get(2).asInt());
        assertEquals(0.5d, segs.get(3).asDouble(), 1e-9);
        assertEquals(99.0d, segs.get(4).asDouble(), 1e-9);
        assertEquals(MotionJsonOverlayMerger.SEGMENT_LINEAR, segs.get(5).asInt());
        assertEquals(1.0d, segs.get(6).asDouble(), 1e-9);
        assertEquals(-42.0d, segs.get(7).asDouble(), 1e-9);
        assertEquals(
                MotionJsonOverlayMerger.SEGMENT_INVERSE_STEPPED, segs.get(8).asInt());
        assertEquals(2.0d, segs.get(9).asDouble(), 1e-9);
        assertEquals(20.0d, segs.get(10).asDouble(), 1e-9);
    }

    @Test
    void mergePreservesIncomingVersionForCallbackMismatchHandling() throws Exception {
        String existingJson = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0 },
                  "Curves": [
                    { "Target": "Parameter", "Id": "ParamAngleX", "Segments": [0.0, 0.0, 0, 1.0, 10.0] }
                  ]
                }
                """;
        String incomingJson = """
                {
                  "Version": 99,
                  "Meta": { "Duration": 1.0, "Fps": 30.0 },
                  "Curves": []
                }
                """;
        JsonNode root = MAPPER.readTree(MotionJsonOverlayMerger.merge(existingJson, incomingJson));
        assertEquals(99, root.get("Version").asInt());
    }
}
