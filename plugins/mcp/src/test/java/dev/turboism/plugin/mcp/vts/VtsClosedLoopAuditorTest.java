package dev.turboism.plugin.mcp.vts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Point2;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.Test;

final class VtsClosedLoopAuditorTest {

    @Test
    void oneEuroFilterIsDeterministicAndRespondsToSmoothing() {
        final OneEuroFilter zeroSmoothing = OneEuroFilter.fromVtsSmoothing(0.0);
        assertEquals(0.0, zeroSmoothing.filter(0.0), 1e-9);
        assertTrue(zeroSmoothing.filter(1.0) > 0.99, "zero smoothing passes step almost instantaneously");

        final OneEuroFilter fastA = OneEuroFilter.fromVtsSmoothing(10.0);
        final OneEuroFilter fastB = OneEuroFilter.fromVtsSmoothing(10.0);
        final OneEuroFilter slow = OneEuroFilter.fromVtsSmoothing(90.0);
        fastA.filter(0.0);
        fastB.filter(0.0);
        slow.filter(0.0);
        final double fastStepA = fastA.filter(1.0);
        final double fastStepB = fastB.filter(1.0);
        final double slowStep = slow.filter(1.0);
        assertEquals(fastStepA, fastStepB, 1e-12, "filter must be deterministic");
        assertTrue(fastStepA > slowStep, "lower VTS smoothing must respond faster than high smoothing");
    }

    @Test
    void vtubeJsonConfigRejectsMalformedAndOversizedPayloads() {
        assertThrows(
                IllegalArgumentException.class,
                () -> VtubeJsonConfig.parse("not-json".getBytes(StandardCharsets.UTF_8)));
        assertThrows(
                IllegalArgumentException.class,
                () -> VtubeJsonConfig.parse(new byte[VtubeJsonConfig.MAX_VTUBE_JSON_BYTES + 1]));
    }

    @Test
    void baselineVtubeJsonPassesAllFiveGates() {
        final VtubeJsonConfig config = VtubeJsonConfig.parse(baselineVtubeJson().getBytes(StandardCharsets.UTF_8));
        final VtsClosedLoopAuditor.AuditReport report =
                VtsClosedLoopAuditor.audit(config, null, VtsClosedLoopAuditor.AuditOptions.defaults());

        assertTrue(report.passed(), "baseline VTS config must pass all gates: " + report.gates());
        assertEquals(60, report.effectiveFps());
        assertEquals(5, report.gates().size());
        assertTrue(report.totalSteps() > 0);
        for (final VtsClosedLoopAuditor.GateResult gate : report.gates()) {
            assertTrue(gate.passed(), gate.gate() + " failed: " + gate.violations());
            assertTrue(gate.violations().isEmpty());
        }
    }

    @Test
    void detectsInjectedViolationsAcrossAllFiveGates() {
        // G-VTS1: FaceAngleY leaking into ParamMouthOpenY
        final String g1Json = baselineVtubeJson()
                .replace(
                        "\"OutputLive2D\": \"ParamAngleY\" },",
                        "\"OutputLive2D\": \"ParamAngleY\" }, "
                                + "{ \"Name\": \"Leak\", \"Input\": \"FaceAngleY\", \"InputRangeLower\": -30, "
                                + "\"InputRangeUpper\": 30, \"OutputRangeLower\": 0, \"OutputRangeUpper\": 0.5, "
                                + "\"ClampInput\": true, \"ClampOutput\": true, \"Smoothing\": 0, "
                                + "\"OutputLive2D\": \"ParamMouthOpenY\" },");
        final VtsClosedLoopAuditor.AuditReport g1Report = VtsClosedLoopAuditor.audit(
                VtubeJsonConfig.parse(g1Json.getBytes(StandardCharsets.UTF_8)),
                null,
                new VtsClosedLoopAuditor.AuditOptions(List.of("G-VTS1"), Map.of(), Map.of(), false, 6, 12000));
        assertFalse(g1Report.passed(), "G-VTS1 must catch nod-to-mouth leak");
        assertEquals(
                "NOD_MOUTH_OPEN_LEAK",
                g1Report.gates().get(0).violations().get(0).get("code"));

        // G-VTS2: EyeOpenLeft leaking into ParamEyeROpen + sclera mesh protrusion across 16 extreme poses
        final String g2Json = baselineVtubeJson().replace("\"Input\": \"EyeOpenRight\"", "\"Input\": \"EyeOpenLeft\"");
        final CubismModel scleraModel = modelWithScleraProtrusion();
        final VtsClosedLoopAuditor.AuditReport g2Report = VtsClosedLoopAuditor.audit(
                VtubeJsonConfig.parse(g2Json.getBytes(StandardCharsets.UTF_8)),
                scleraModel,
                new VtsClosedLoopAuditor.AuditOptions(
                        List.of("G-VTS2"),
                        Map.of(),
                        Map.of(
                                "scleraLeft", "ArtMesh_ScleraL",
                                "eyelidLeft", "ArtMesh_EyelidL"),
                        false,
                        6,
                        12000));
        assertFalse(g2Report.passed(), "G-VTS2 must catch contralateral blink crosstalk and sclera protrusion");
        assertTrue(g2Report.gates().get(0).violations().stream()
                .anyMatch(v -> "SINGLE_EYE_BLINK_CROSSTALK".equals(v.get("code"))));
        assertTrue(
                g2Report.gates().get(0).violations().stream().anyMatch(v -> "SCLERA_MESH_LEAK".equals(v.get("code"))));

        // G-VTS3: Inverted horizontal gaze polarity
        final String g3Json = baselineVtubeJson()
                .replace(
                        "\"OutputLive2D\": \"ParamEyeBallX\"",
                        "\"OutputLive2D\": \"ParamEyeBallX\", \"Inverted\": true");
        final VtsClosedLoopAuditor.AuditReport g3Report = VtsClosedLoopAuditor.audit(
                VtubeJsonConfig.parse(g3Json.getBytes(StandardCharsets.UTF_8)),
                null,
                new VtsClosedLoopAuditor.AuditOptions(List.of("G-VTS3"), Map.of(), Map.of(), false, 6, 12000));
        assertFalse(g3Report.passed(), "G-VTS3 must catch inverted horizontal gaze");
        assertEquals(
                "GAZE_HEAD_POLARITY_MISMATCH_X",
                g3Report.gates().get(0).violations().get(0).get("code"));

        // G-VTS4: Slow blink & speech smoothing
        final String g4Json = baselineVtubeJson()
                .replace(
                        "\"Input\": \"EyeOpenLeft\", \"InputRangeLower\": 0, \"InputRangeUpper\": 1, \"OutputRangeLower\": 0, \"OutputRangeUpper\": 1, \"ClampInput\": true, \"ClampOutput\": true, \"Smoothing\": 0",
                        "\"Input\": \"EyeOpenLeft\", \"InputRangeLower\": 0, \"InputRangeUpper\": 1, \"OutputRangeLower\": 0, \"OutputRangeUpper\": 1, \"ClampInput\": true, \"ClampOutput\": true, \"Smoothing\": 95");
        final VtsClosedLoopAuditor.AuditReport g4Report = VtsClosedLoopAuditor.audit(
                VtubeJsonConfig.parse(g4Json.getBytes(StandardCharsets.UTF_8)),
                null,
                new VtsClosedLoopAuditor.AuditOptions(List.of("G-VTS4"), Map.of(), Map.of(), false, 6, 12000));
        assertFalse(g4Report.passed(), "G-VTS4 must catch slow blink smoothing");
        assertTrue(g4Report.gates().get(0).violations().stream()
                .anyMatch(v -> "FAST_BLINK_TROUGH_TOO_HIGH".equals(v.get("code"))));

        // G-VTS5: Low pitch gain (< 1.35x) and coupled brows
        final String g5Json = baselineVtubeJson()
                .replace(
                        "\"Input\": \"FaceAngleY\", \"InputRangeLower\": -15, \"InputRangeUpper\": 15, \"OutputRangeLower\": -30, \"OutputRangeUpper\": 30",
                        "\"Input\": \"FaceAngleY\", \"InputRangeLower\": -30, \"InputRangeUpper\": 30, \"OutputRangeLower\": -30, \"OutputRangeUpper\": 30")
                .replace("\"Input\": \"BrowRightY\"", "\"Input\": \"BrowLeftY\"");
        final VtsClosedLoopAuditor.AuditReport g5Report = VtsClosedLoopAuditor.audit(
                VtubeJsonConfig.parse(g5Json.getBytes(StandardCharsets.UTF_8)),
                null,
                new VtsClosedLoopAuditor.AuditOptions(List.of("G-VTS5"), Map.of(), Map.of(), false, 6, 12000));
        assertFalse(g5Report.passed(), "G-VTS5 must catch low pitch gain and brow coupling");
        assertTrue(g5Report.gates().get(0).violations().stream()
                .anyMatch(v -> "PITCH_GAIN_BELOW_TARGET".equals(v.get("code"))));
        assertTrue(g5Report.gates().get(0).violations().stream()
                .anyMatch(v -> "BROW_INDEPENDENCE_CROSSTALK".equals(v.get("code"))));
    }

    @Test
    void parameterOverridesRemapCustomOutputIdsAndRespectCancellation() {
        final String customJson = baselineVtubeJson().replace("\"ParamMouthOpenY\"", "\"CustomMouthOpen\"");
        final VtubeJsonConfig config = VtubeJsonConfig.parse(customJson.getBytes(StandardCharsets.UTF_8));
        final VtsClosedLoopAuditor.AuditReport report = VtsClosedLoopAuditor.audit(
                config,
                null,
                new VtsClosedLoopAuditor.AuditOptions(
                        List.of("G-VTS1", "G-VTS4"),
                        Map.of("ParamMouthOpenY", "CustomMouthOpen"),
                        Map.of(),
                        false,
                        6,
                        12000));
        assertTrue(report.passed(), "parameterOverrides must remap custom mouth parameter cleanly");
        assertEquals("CustomMouthOpen", report.gates().get(0).metrics().get("mouthParameterId"));

        final McpRequestRegistry registry = new McpRequestRegistry();
        try (McpRequestRegistry.Scope scope = registry.enter("session-1", "req-cancel")) {
            registry.cancel("session-1", "req-cancel");
            assertThrows(
                    CancellationException.class,
                    () -> VtsClosedLoopAuditor.audit(config, null, VtsClosedLoopAuditor.AuditOptions.defaults()));
        }
    }

    private static CubismModel modelWithScleraProtrusion() {
        final ArtMeshEvaluationSnapshot.Form scleraForm = new ArtMeshEvaluationSnapshot.Form(
                List.of(new Point2(-1.0f, -1.0f), new Point2(2.0f, -1.0f), new Point2(2.0f, 1.0f)), 100, "WORLD", true);
        final ArtMeshEvaluationSnapshot.Form eyelidForm = new ArtMeshEvaluationSnapshot.Form(
                List.of(new Point2(-1.0f, -1.0f), new Point2(1.0f, -1.0f), new Point2(1.0f, 1.0f)), 200, "WORLD", true);
        final ArtMeshEvaluationSnapshot.ParameterState emptyState =
                new ArtMeshEvaluationSnapshot.ParameterState(1, List.of());
        final Map<String, ArtMeshEvaluationSnapshot> snaps = Map.of(
                "ArtMesh_ScleraL",
                new ArtMeshEvaluationSnapshot(
                        new ArtMeshId("ArtMesh_ScleraL"), "src-s", Optional.of(scleraForm), emptyState, emptyState, 0L),
                "ArtMesh_EyelidL",
                new ArtMeshEvaluationSnapshot(
                        new ArtMeshId("ArtMesh_EyelidL"),
                        "src-e",
                        Optional.of(eyelidForm),
                        emptyState,
                        emptyState,
                        0L));
        final Drawables drawables = (Drawables) Proxy.newProxyInstance(
                Drawables.class.getClassLoader(),
                new Class<?>[] {Drawables.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "find" -> {
                        final String id = ((ArtMeshId) args[0]).value();
                        final ArtMeshEvaluationSnapshot snap = snaps.get(id);
                        yield Proxy.newProxyInstance(
                                Drawable.class.getClassLoader(),
                                new Class<?>[] {Drawable.class},
                                (p, m, a) -> switch (m.getName()) {
                                    case "id" -> new ArtMeshId(id);
                                    case "evaluationSnapshot" -> snap;
                                    default -> throw new UnsupportedOperationException(m.getName());
                                });
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final Parameters parameters = (Parameters) Proxy.newProxyInstance(
                Parameters.class.getClassLoader(),
                new Class<?>[] {Parameters.class},
                (proxy, method, args) -> List.of());
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "parameters" -> parameters;
                    case "drawables" -> drawables;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    static String baselineVtubeJson() {
        return """
                {
                  "Name": "BaselineModel",
                  "ModelID": "model-vts-baseline",
                  "ParameterSettings": [
                    { "Name": "Pitch", "Input": "FaceAngleY", "InputRangeLower": -15, "InputRangeUpper": 15, "OutputRangeLower": -30, "OutputRangeUpper": 30, "ClampInput": true, "ClampOutput": true, "Smoothing": 5, "OutputLive2D": "ParamAngleY" },
                    { "Name": "Yaw", "Input": "FaceAngleX", "InputRangeLower": -30, "InputRangeUpper": 30, "OutputRangeLower": -30, "OutputRangeUpper": 30, "ClampInput": true, "ClampOutput": true, "Smoothing": 5, "OutputLive2D": "ParamAngleX" },
                    { "Name": "Roll", "Input": "FaceAngleZ", "InputRangeLower": -30, "InputRangeUpper": 30, "OutputRangeLower": -30, "OutputRangeUpper": 30, "ClampInput": true, "ClampOutput": true, "Smoothing": 5, "OutputLive2D": "ParamAngleZ" },
                    { "Name": "MouthOpen", "Input": "MouthOpen", "InputRangeLower": 0, "InputRangeUpper": 1, "OutputRangeLower": 0, "OutputRangeUpper": 1, "ClampInput": true, "ClampOutput": true, "Smoothing": 0, "OutputLive2D": "ParamMouthOpenY" },
                    { "Name": "EyeL", "Input": "EyeOpenLeft", "InputRangeLower": 0, "InputRangeUpper": 1, "OutputRangeLower": 0, "OutputRangeUpper": 1, "ClampInput": true, "ClampOutput": true, "Smoothing": 0, "OutputLive2D": "ParamEyeLOpen" },
                    { "Name": "EyeR", "Input": "EyeOpenRight", "InputRangeLower": 0, "InputRangeUpper": 1, "OutputRangeLower": 0, "OutputRangeUpper": 1, "ClampInput": true, "ClampOutput": true, "Smoothing": 0, "OutputLive2D": "ParamEyeROpen" },
                    { "Name": "GazeX", "Input": "EyeRightX", "InputRangeLower": -1, "InputRangeUpper": 1, "OutputRangeLower": -1, "OutputRangeUpper": 1, "ClampInput": true, "ClampOutput": true, "Smoothing": 5, "OutputLive2D": "ParamEyeBallX" },
                    { "Name": "GazeY", "Input": "EyeRightY", "InputRangeLower": -1, "InputRangeUpper": 1, "OutputRangeLower": -1, "OutputRangeUpper": 1, "ClampInput": true, "ClampOutput": true, "Smoothing": 5, "OutputLive2D": "ParamEyeBallY" },
                    { "Name": "BrowL", "Input": "BrowLeftY", "InputRangeLower": -1, "InputRangeUpper": 1, "OutputRangeLower": -1, "OutputRangeUpper": 1, "ClampInput": true, "ClampOutput": true, "Smoothing": 5, "OutputLive2D": "ParamBrowLY" },
                    { "Name": "BrowR", "Input": "BrowRightY", "InputRangeLower": -1, "InputRangeUpper": 1, "OutputRangeLower": -1, "OutputRangeUpper": 1, "ClampInput": true, "ClampOutput": true, "Smoothing": 5, "OutputLive2D": "ParamBrowRY" }
                  ]
                }
                """;
    }
}
