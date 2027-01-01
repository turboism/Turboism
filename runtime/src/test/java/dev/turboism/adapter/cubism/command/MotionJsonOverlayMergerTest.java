package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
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

    @Test
    void mergeIfExistingContentShortCircuitsOnEmptyOrMalformedExistingAndMergesWhenPresent() {
        String validIncoming = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0 },
                  "Curves": [
                    { "Target": "Parameter", "Id": "ParamAngleX", "Segments": [0.0, 1.0, 0, 1.0, 2.0] }
                  ]
                }
                """;

        // Null, blank, malformed, non-object, and empty-content existing snapshots all short-circuit
        // without parsing incomingJson.
        assertEquals(Optional.empty(), MotionJsonOverlayMerger.mergeIfExistingContent(null, "{not-json"));
        assertEquals(Optional.empty(), MotionJsonOverlayMerger.mergeIfExistingContent("   ", "{not-json"));
        assertEquals(Optional.empty(), MotionJsonOverlayMerger.mergeIfExistingContent("{broken", "{not-json"));
        assertEquals(Optional.empty(), MotionJsonOverlayMerger.mergeIfExistingContent("[]", "{not-json"));
        assertEquals(
                Optional.empty(),
                MotionJsonOverlayMerger.mergeIfExistingContent(
                        "{\"Version\":3,\"Meta\":{\"Duration\":0.0},\"Curves\":[]}", "{not-json"));
        assertEquals(
                Optional.empty(),
                MotionJsonOverlayMerger.mergeIfExistingContent(
                        "{\"Version\":3,\"Curves\":[{\"Target\":\"Parameter\",\"Id\":\"A\",\"Segments\":[0.0]}]}",
                        "{not-json"));

        // Existing curve triggers merge and produces output identical to merge()
        String existingWithCurve = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0 },
                  "Curves": [
                    { "Target": "Parameter", "Id": "ParamAngleY", "Segments": [0.0, 0.0, 0, 1.0, 5.0] }
                  ]
                }
                """;
        Optional<String> mergedCurve = MotionJsonOverlayMerger.mergeIfExistingContent(existingWithCurve, validIncoming);
        assertTrue(mergedCurve.isPresent());
        assertEquals(MotionJsonOverlayMerger.merge(existingWithCurve, validIncoming), mergedCurve.get());

        // Existing UserData alone also triggers merge
        String existingWithUserData = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0 },
                  "Curves": [],
                  "UserData": [ { "Time": 0.5, "Value": "cue" } ]
                }
                """;
        Optional<String> mergedUserData =
                MotionJsonOverlayMerger.mergeIfExistingContent(existingWithUserData, validIncoming);
        assertTrue(mergedUserData.isPresent());
        assertEquals(MotionJsonOverlayMerger.merge(existingWithUserData, validIncoming), mergedUserData.get());

        // When existing content is present, malformed incomingJson still fails with IllegalArgumentException
        assertThrows(
                IllegalArgumentException.class,
                () -> MotionJsonOverlayMerger.mergeIfExistingContent(existingWithCurve, "{not-json"));
    }

    @Test
    void mergeDetectsCollisionsWithUnsortedIncomingKeyframesAndUserData() throws Exception {
        String existingJson = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 4.0, "Fps": 30.0 },
                  "Curves": [
                    {
                      "Target": "Parameter",
                      "Id": "ParamAngleX",
                      "Segments": [
                        0.0, 1.0,
                        0, 1.0, 2.0,
                        0, 2.0, 3.0,
                        0, 3.0, 4.0,
                        0, 4.0, 5.0
                      ]
                    }
                  ],
                  "UserData": [
                    { "Time": 0.5, "Value": "keep_0_5" },
                    { "Time": 1.5, "Value": "old_1_5" },
                    { "Time": 2.5, "Value": "keep_2_5" },
                    { "Time": 3.5, "Value": "old_3_5" }
                  ]
                }
                """;
        // Deliberately unsorted incoming keyframes (3.0, 1.0, 2.0000005) and UserData (3.5, 1.5)
        String incomingJson = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 3.5, "Fps": 30.0 },
                  "Curves": [
                    {
                      "Target": "Parameter",
                      "Id": "ParamAngleX",
                      "Segments": [
                        3.0, 30.0,
                        0, 1.0, 10.0,
                        0, 2.0000005, 20.0
                      ]
                    }
                  ],
                  "UserData": [
                    { "Time": 3.5, "Value": "new_3_5" },
                    { "Time": 1.5, "Value": "new_1_5" }
                  ]
                }
                """;

        JsonNode root = MAPPER.readTree(MotionJsonOverlayMerger.merge(existingJson, incomingJson));
        JsonNode segs = root.get("Curves").get(0).get("Segments");
        // Expected sorted keyframes:
        // 0.0 -> 1.0 (existing), 1.0 -> 10.0 (incoming), 2.0000005 -> 20.0 (incoming, collides with 2.0),
        // 3.0 -> 30.0 (incoming), 4.0 -> 5.0 (existing)
        assertEquals(14, segs.size());
        assertEquals(0.0d, segs.get(0).asDouble(), 1e-12);
        assertEquals(1.0d, segs.get(1).asDouble(), 1e-12);
        assertEquals(1.0d, segs.get(3).asDouble(), 1e-12);
        assertEquals(10.0d, segs.get(4).asDouble(), 1e-12);
        assertEquals(2.0000005d, segs.get(6).asDouble(), 1e-12);
        assertEquals(20.0d, segs.get(7).asDouble(), 1e-12);
        assertEquals(3.0d, segs.get(9).asDouble(), 1e-12);
        assertEquals(30.0d, segs.get(10).asDouble(), 1e-12);
        assertEquals(4.0d, segs.get(12).asDouble(), 1e-12);
        assertEquals(5.0d, segs.get(13).asDouble(), 1e-12);

        JsonNode userData = root.get("UserData");
        assertEquals(4, userData.size());
        assertEquals("keep_0_5", userData.get(0).get("Value").asText());
        assertEquals("new_1_5", userData.get(1).get("Value").asText());
        assertEquals("keep_2_5", userData.get(2).get("Value").asText());
        assertEquals("new_3_5", userData.get(3).get("Value").asText());
    }

    @Test
    void mergeRespectsExactTimestampEpsilonBoundaryOnLeftAndRightNeighbors() throws Exception {
        // Incoming timestamps at 0.0, 1.0, and 2.0; probe exact TIMESTAMP_EPSILON (1e-6) around 0.0
        // (zero IEEE-754 subtraction rounding) and tight inside/outside neighbors around 1.0 and 2.0.
        double eps = MotionJsonOverlayMerger.TIMESTAMP_EPSILON;
        double exactZeroLeft = -eps;
        double exactZeroRight = eps;
        double outsideZeroRight = Math.nextUp(eps);
        double outsideLeft = 1.0d - eps * 2.0d;
        double insideLeft = Math.nextUp(1.0d - eps);
        double insideRight = 1.0d + eps * 0.5d;
        double outsideRight = 1.0d + eps * 2.0d;
        double afterLastInside = 2.0d + eps * 0.5d;
        double afterLastOutside = 2.0d + eps * 2.0d;

        String existingJson = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 3.0, "Fps": 30.0 },
                  "Curves": [
                    {
                      "Target": "Parameter",
                      "Id": "ParamAngleX",
                      "Segments": [
                        %s, 0.1,
                        0, %s, 0.2,
                        0, %s, 0.3,
                        0, %s, 1.0,
                        0, %s, 2.0,
                        0, %s, 4.0,
                        0, %s, 5.0,
                        0, %s, 6.0,
                        0, %s, 7.0
                      ]
                    }
                  ],
                  "UserData": [
                    { "Time": %s, "Value": "ud_exact_zero_left" },
                    { "Time": %s, "Value": "ud_exact_zero_right" },
                    { "Time": %s, "Value": "ud_outside_zero_right" },
                    { "Time": %s, "Value": "ud_outside_left" },
                    { "Time": %s, "Value": "ud_inside_left" },
                    { "Time": %s, "Value": "ud_inside_right" },
                    { "Time": %s, "Value": "ud_outside_right" },
                    { "Time": %s, "Value": "ud_after_last_inside" },
                    { "Time": %s, "Value": "ud_after_last_outside" }
                  ]
                }
                """.formatted(
                        exactZeroLeft,
                        exactZeroRight,
                        outsideZeroRight,
                        outsideLeft,
                        insideLeft,
                        insideRight,
                        outsideRight,
                        afterLastInside,
                        afterLastOutside,
                        exactZeroLeft,
                        exactZeroRight,
                        outsideZeroRight,
                        outsideLeft,
                        insideLeft,
                        insideRight,
                        outsideRight,
                        afterLastInside,
                        afterLastOutside);

        String incomingJson = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 2.0, "Fps": 30.0 },
                  "Curves": [
                    {
                      "Target": "Parameter",
                      "Id": "ParamAngleX",
                      "Segments": [
                        0.0, 50.0,
                        0, 1.0, 100.0,
                        0, 2.0, 200.0
                      ]
                    }
                  ],
                  "UserData": [
                    { "Time": 0.0, "Value": "ud_in_0" },
                    { "Time": 1.0, "Value": "ud_in_1" },
                    { "Time": 2.0, "Value": "ud_in_2" }
                  ]
                }
                """;

        JsonNode root = MAPPER.readTree(MotionJsonOverlayMerger.merge(existingJson, incomingJson));
        JsonNode segs = root.get("Curves").get(0).get("Segments");
        // Kept keyframes (7 total -> 2 + 6*3 = 20 segment elements):
        // 0.0 (50.0), outsideZeroRight (0.3), outsideLeft (1.0), 1.0 (100.0),
        // outsideRight (5.0), 2.0 (200.0), afterLastOutside (7.0)
        assertEquals(20, segs.size());
        assertEquals(0.0d, segs.get(0).asDouble(), 1e-12);
        assertEquals(50.0d, segs.get(1).asDouble(), 1e-12);
        assertEquals(outsideZeroRight, segs.get(3).asDouble(), 1e-12);
        assertEquals(0.3d, segs.get(4).asDouble(), 1e-12);
        assertEquals(outsideLeft, segs.get(6).asDouble(), 1e-12);
        assertEquals(1.0d, segs.get(7).asDouble(), 1e-12);
        assertEquals(1.0d, segs.get(9).asDouble(), 1e-12);
        assertEquals(100.0d, segs.get(10).asDouble(), 1e-12);
        assertEquals(outsideRight, segs.get(12).asDouble(), 1e-12);
        assertEquals(5.0d, segs.get(13).asDouble(), 1e-12);
        assertEquals(2.0d, segs.get(15).asDouble(), 1e-12);
        assertEquals(200.0d, segs.get(16).asDouble(), 1e-12);
        assertEquals(afterLastOutside, segs.get(18).asDouble(), 1e-12);
        assertEquals(7.0d, segs.get(19).asDouble(), 1e-12);

        JsonNode userData = root.get("UserData");
        assertEquals(7, userData.size());
        assertEquals("ud_in_0", userData.get(0).get("Value").asText());
        assertEquals("ud_outside_zero_right", userData.get(1).get("Value").asText());
        assertEquals("ud_outside_left", userData.get(2).get("Value").asText());
        assertEquals("ud_in_1", userData.get(3).get("Value").asText());
        assertEquals("ud_outside_right", userData.get(4).get("Value").asText());
        assertEquals("ud_in_2", userData.get(5).get("Value").asText());
        assertEquals("ud_after_last_outside", userData.get(6).get("Value").asText());
    }

    @Test
    void mergeLargeMultiCurveAndUserDataProducesExactMergedResult() throws Exception {
        final int curveCount = 20;
        final int existingFrames = 2000;
        final int incomingFrames = 2000;
        final int userDataCount = 1000;

        String existingJson = buildSyntheticMotionJson(curveCount, existingFrames, 0, 1, userDataCount, 0, "old");
        // Incoming overlaps every even frame (0, 2, 4, ...) and adds new frames beyond existing
        String incomingJson = buildSyntheticMotionJson(curveCount, incomingFrames, 0, 2, userDataCount, 0, "new");

        Optional<String> mergedOpt = MotionJsonOverlayMerger.mergeIfExistingContent(existingJson, incomingJson);
        assertTrue(mergedOpt.isPresent());
        JsonNode root = MAPPER.readTree(mergedOpt.get());

        JsonNode meta = root.get("Meta");
        assertEquals(curveCount, meta.get("CurveCount").asInt());

        // Existing frames: 0, 1, 2, ..., 1999 (1000 even + 1000 odd).
        // Incoming frames: 0, 2, 4, ..., 3998 (2000 even frames).
        // Collisions: all 1000 even frames in [0..1998] -> kept = 2000 incoming + 1000 odd existing = 3000
        // frames/curve.
        int expectedFramesPerCurve = incomingFrames + (existingFrames / 2);
        int expectedSegmentsPerCurve = expectedFramesPerCurve - 1;
        assertEquals(
                curveCount * expectedSegmentsPerCurve,
                meta.get("TotalSegmentCount").asInt());
        assertEquals(
                curveCount * expectedFramesPerCurve, meta.get("TotalPointCount").asInt());

        // Spot-check first and last curve values: even frames have incoming value (100.0), odd frames have existing
        // (1.0)
        JsonNode firstSegs = root.get("Curves").get(0).get("Segments");
        assertEquals(2 + expectedSegmentsPerCurve * 3, firstSegs.size());
        assertEquals(0.0d, firstSegs.get(0).asDouble(), 1e-9);
        assertEquals(100.0d, firstSegs.get(1).asDouble(), 1e-9);
        assertEquals(0.01d, firstSegs.get(3).asDouble(), 1e-9);
        assertEquals(1.0d, firstSegs.get(4).asDouble(), 1e-9);
        assertEquals(0.02d, firstSegs.get(6).asDouble(), 1e-9);
        assertEquals(100.0d, firstSegs.get(7).asDouble(), 1e-9);

        // UserData: existing at i*0.01 for i=0..999, incoming at i*0.02 for i=0..999
        // Even i in 0..998 collide (500) -> 1000 incoming + 500 odd existing = 1500 entries
        assertEquals(1500, meta.get("UserDataCount").asInt());
        JsonNode userData = root.get("UserData");
        assertEquals(1500, userData.size());
        assertEquals("new_0", userData.get(0).get("Value").asText());
        assertEquals("old_1", userData.get(1).get("Value").asText());
        assertEquals("new_1", userData.get(2).get("Value").asText());
    }

    @Test
    void hasExistingContentRecognizesNonNegativeMetaFadeTimesAndIgnoresInvalidValues() {
        assertTrue(MotionJsonOverlayMerger.hasExistingContent(
                "{\"Version\":3,\"Meta\":{\"Duration\":0.0,\"FadeInTime\":0.5},\"Curves\":[]}"));
        assertTrue(MotionJsonOverlayMerger.hasExistingContent(
                "{\"Version\":3,\"Meta\":{\"Duration\":0.0,\"FadeOutTime\":0.25},\"Curves\":[]}"));
        assertTrue(MotionJsonOverlayMerger.hasExistingContent(
                "{\"Version\":3,\"Meta\":{\"Duration\":0.0,\"FadeInTime\":0.0},\"Curves\":[]}"));
        assertTrue(MotionJsonOverlayMerger.hasExistingContent(
                "{\"Version\":3,\"Meta\":{\"Duration\":0.0,\"FadeOutTime\":-0.0},\"Curves\":[]}"));

        // Negative, non-finite, null, or non-numeric fade times on an empty track do not count as existing content
        assertFalse(
                MotionJsonOverlayMerger.hasExistingContent(
                        "{\"Version\":3,\"Meta\":{\"Duration\":0.0,\"FadeInTime\":-1.0,\"FadeOutTime\":-0.001},\"Curves\":[]}"));
        assertFalse(
                MotionJsonOverlayMerger.hasExistingContent(
                        "{\"Version\":3,\"Meta\":{\"Duration\":0.0,\"FadeInTime\":1e400,\"FadeOutTime\":-1e400},\"Curves\":[]}"));
        assertFalse(
                MotionJsonOverlayMerger.hasExistingContent(
                        "{\"Version\":3,\"Meta\":{\"Duration\":0.0,\"FadeInTime\":\"NaN\",\"FadeOutTime\":\"Infinity\"},\"Curves\":[]}"));
        assertFalse(
                MotionJsonOverlayMerger.hasExistingContent(
                        "{\"Version\":3,\"Meta\":{\"Duration\":0.0,\"FadeInTime\":null,\"FadeOutTime\":\"0.5\"},\"Curves\":[]}"));

        // mergeIfExistingContent still short-circuits when empty track only has invalid fade times
        assertEquals(
                Optional.empty(),
                MotionJsonOverlayMerger.mergeIfExistingContent(
                        "{\"Version\":3,\"Meta\":{\"Duration\":0.0,\"FadeInTime\":-1.0,\"FadeOutTime\":1e400},\"Curves\":[]}",
                        "{not-json"));
    }

    @Test
    void mergePreservesOverridesCrossCompletesAndFiltersMetaFadeTimes() throws Exception {
        // 1. Both sides present in incoming and existing -> incoming wins for both
        String bothExisting = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0, "FadeInTime": 0.2, "FadeOutTime": 0.4 },
                  "Curves": [
                    { "Target": "Parameter", "Id": "ParamAngleX", "Segments": [0.0, 0.0, 0, 1.0, 10.0] }
                  ]
                }
                """;
        String bothIncoming = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0, "FadeInTime": 0.75, "FadeOutTime": 0.35 },
                  "Curves": [
                    { "Target": "Parameter", "Id": "ParamAngleY", "Segments": [0.0, 0.0, 0, 1.0, 5.0] }
                  ]
                }
                """;
        JsonNode bothMeta = MAPPER.readTree(MotionJsonOverlayMerger.merge(bothExisting, bothIncoming))
                .get("Meta");
        assertEquals(0.75d, bothMeta.get("FadeInTime").asDouble(), 1e-9);
        assertEquals(0.35d, bothMeta.get("FadeOutTime").asDouble(), 1e-9);

        // 2. Incoming omits both -> falls back to existing for both
        String incomingNoFade = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0 },
                  "Curves": [
                    { "Target": "Parameter", "Id": "ParamAngleY", "Segments": [0.0, 0.0, 0, 1.0, 5.0] }
                  ]
                }
                """;
        JsonNode fallbackMeta = MAPPER.readTree(MotionJsonOverlayMerger.merge(bothExisting, incomingNoFade))
                .get("Meta");
        assertEquals(0.2d, fallbackMeta.get("FadeInTime").asDouble(), 1e-9);
        assertEquals(0.4d, fallbackMeta.get("FadeOutTime").asDouble(), 1e-9);

        // 3. Single-side override: incoming sets only FadeInTime -> preserves existing FadeOutTime
        String incomingOnlyFadeIn = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0, "FadeInTime": 0.0 },
                  "Curves": [
                    { "Target": "Parameter", "Id": "ParamAngleY", "Segments": [0.0, 0.0, 0, 1.0, 5.0] }
                  ]
                }
                """;
        JsonNode singleOverrideMeta = MAPPER.readTree(MotionJsonOverlayMerger.merge(bothExisting, incomingOnlyFadeIn))
                .get("Meta");
        assertTrue(singleOverrideMeta.has("FadeInTime"));
        assertEquals(0.0d, singleOverrideMeta.get("FadeInTime").asDouble(), 1e-9);
        assertEquals(0.4d, singleOverrideMeta.get("FadeOutTime").asDouble(), 1e-9);

        // 4. Cross-completion: existing has only FadeOutTime, incoming has only FadeInTime -> both emitted
        String existingOnlyFadeOut = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0, "FadeOutTime": 0.8 },
                  "Curves": [
                    { "Target": "Parameter", "Id": "ParamAngleX", "Segments": [0.0, 0.0, 0, 1.0, 10.0] }
                  ]
                }
                """;
        JsonNode crossMeta1 = MAPPER.readTree(MotionJsonOverlayMerger.merge(existingOnlyFadeOut, incomingOnlyFadeIn))
                .get("Meta");
        assertEquals(0.0d, crossMeta1.get("FadeInTime").asDouble(), 1e-9);
        assertEquals(0.8d, crossMeta1.get("FadeOutTime").asDouble(), 1e-9);

        // 5. Cross-completion (reverse): existing has only FadeInTime, incoming has only FadeOutTime -> both emitted
        String existingOnlyFadeIn = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0, "FadeInTime": 0.3 },
                  "Curves": [
                    { "Target": "Parameter", "Id": "ParamAngleX", "Segments": [0.0, 0.0, 0, 1.0, 10.0] }
                  ]
                }
                """;
        String incomingOnlyFadeOut = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0, "FadeOutTime": 0.9 },
                  "Curves": [
                    { "Target": "Parameter", "Id": "ParamAngleY", "Segments": [0.0, 0.0, 0, 1.0, 5.0] }
                  ]
                }
                """;
        JsonNode crossMeta2 = MAPPER.readTree(MotionJsonOverlayMerger.merge(existingOnlyFadeIn, incomingOnlyFadeOut))
                .get("Meta");
        assertEquals(0.3d, crossMeta2.get("FadeInTime").asDouble(), 1e-9);
        assertEquals(0.9d, crossMeta2.get("FadeOutTime").asDouble(), 1e-9);

        // 6. Negative, non-finite (1e400), and non-numeric incoming fade values fall back to existing
        String incomingInvalidFade = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0, "FadeInTime": -1.0, "FadeOutTime": 1e400 },
                  "Curves": [
                    { "Target": "Parameter", "Id": "ParamAngleY", "Segments": [0.0, 0.0, 0, 1.0, 5.0] }
                  ]
                }
                """;
        JsonNode filteredFallbackMeta = MAPPER.readTree(
                        MotionJsonOverlayMerger.merge(bothExisting, incomingInvalidFade))
                .get("Meta");
        assertEquals(0.2d, filteredFallbackMeta.get("FadeInTime").asDouble(), 1e-9);
        assertEquals(0.4d, filteredFallbackMeta.get("FadeOutTime").asDouble(), 1e-9);

        String incomingStringNaN = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0, "FadeInTime": "NaN", "FadeOutTime": "Infinity" },
                  "Curves": [
                    { "Target": "Parameter", "Id": "ParamAngleY", "Segments": [0.0, 0.0, 0, 1.0, 5.0] }
                  ]
                }
                """;
        JsonNode stringFallbackMeta = MAPPER.readTree(MotionJsonOverlayMerger.merge(bothExisting, incomingStringNaN))
                .get("Meta");
        assertEquals(0.2d, stringFallbackMeta.get("FadeInTime").asDouble(), 1e-9);
        assertEquals(0.4d, stringFallbackMeta.get("FadeOutTime").asDouble(), 1e-9);

        // 7. When neither side has a valid non-negative fade time, both fields are omitted from outMeta
        String existingInvalidFade = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0, "FadeInTime": -0.5, "FadeOutTime": -1e400 },
                  "Curves": [
                    { "Target": "Parameter", "Id": "ParamAngleX", "Segments": [0.0, 0.0, 0, 1.0, 10.0] }
                  ]
                }
                """;
        JsonNode omittedMeta = MAPPER.readTree(MotionJsonOverlayMerger.merge(existingInvalidFade, incomingInvalidFade))
                .get("Meta");
        assertFalse(omittedMeta.has("FadeInTime"));
        assertFalse(omittedMeta.has("FadeOutTime"));
    }

    @Test
    void mergeIfExistingContentProtectsEmptyTrackSceneFadeTimeAgainstSingleSidedIncoming() throws Exception {
        String emptyTrackWithFadeOut = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 0.0, "Fps": 30.0, "FadeOutTime": 0.65 },
                  "Curves": []
                }
                """;
        String incomingOnlyFadeIn = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.0, "Fps": 30.0, "FadeInTime": 0.25 },
                  "Curves": [
                    { "Target": "Parameter", "Id": "ParamAngleX", "Segments": [0.0, 0.0, 0, 1.0, 15.0] }
                  ]
                }
                """;

        Optional<String> mergedOpt =
                MotionJsonOverlayMerger.mergeIfExistingContent(emptyTrackWithFadeOut, incomingOnlyFadeIn);
        assertTrue(mergedOpt.isPresent(), "empty track with configured Meta.FadeOutTime must not short-circuit");
        JsonNode root = MAPPER.readTree(mergedOpt.get());
        JsonNode meta = root.get("Meta");
        assertEquals(0.25d, meta.get("FadeInTime").asDouble(), 1e-9);
        assertEquals(0.65d, meta.get("FadeOutTime").asDouble(), 1e-9);
        assertEquals(1, meta.get("CurveCount").asInt());
    }

    private static String buildSyntheticMotionJson(
            final int curveCount,
            final int frameCount,
            final int startStep,
            final int stepStride,
            final int userDataCount,
            final int userDataStart,
            final String tag) {
        double value = "new".equals(tag) ? 100.0d : 1.0d;
        StringBuilder sb = new StringBuilder(curveCount * frameCount * 16);
        sb.append("{\"Version\":3,\"Meta\":{\"Duration\":40.0,\"Fps\":30.0},\"Curves\":[");
        for (int c = 0; c < curveCount; c++) {
            if (c > 0) sb.append(',');
            sb.append("{\"Target\":\"Parameter\",\"Id\":\"Param").append(c).append("\",\"Segments\":[");
            for (int f = 0; f < frameCount; f++) {
                double t = (startStep + f * stepStride) * 0.01d;
                if (f == 0) {
                    sb.append(t).append(',').append(value);
                } else {
                    sb.append(",0,").append(t).append(',').append(value);
                }
            }
            sb.append("]}");
        }
        sb.append("],\"UserData\":[");
        for (int u = 0; u < userDataCount; u++) {
            if (u > 0) sb.append(',');
            double t = (userDataStart + u * stepStride) * 0.01d;
            sb.append("{\"Time\":")
                    .append(t)
                    .append(",\"Value\":\"")
                    .append(tag)
                    .append('_')
                    .append(u)
                    .append("\"}");
        }
        sb.append("]}");
        return sb.toString();
    }
}
