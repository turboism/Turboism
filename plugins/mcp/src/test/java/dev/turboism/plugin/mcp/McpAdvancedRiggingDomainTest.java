package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class McpAdvancedRiggingDomainTest {
    @Test
    void catalogPublishesExactSchemasAndValidatesCapabilityOutput() {
        var domain = domain("5.3.03", "5.0", true);
        var catalog = domain.tools();
        assertEquals(4, catalog.registrations().size());
        for (var registration : catalog.registrations()) {
            assertTrue(registration.exactOutputSchema());
            assertEquals(
                    "object",
                    map(registration.publicDefinition().get("inputSchema")).get("type"));
            assertEquals(
                    "object",
                    map(registration.publicDefinition().get("outputSchema")).get("type"));
        }
        var output = output(catalog.call(McpAdvancedRiggingDomain.CAPABILITIES, Map.of()));
        assertEquals(true, output.get("ok"));
        assertEquals("5.3.03", output.get("cubismVersion"));
        assertEquals("5.0", output.get("targetSdkVersion"));
        var features = map(output.get("features"));
        assertEquals(7, features.size());
        for (var feature : features.values()) {
            assertEquals("AVAILABLE", map(feature).get("nativeAvailability"));
            assertEquals("UNAVAILABLE", map(feature).get("availability"));
        }
    }

    @Test
    void reviewedVersionGatesSeparateNativePresenceFromInvocationReadiness() {
        for (String version : List.of("5.0.00", "5.1.00", "5.2.00", "5.3.00", "5.3.03", "5.3.05", "5.9.00")) {
            var features = map(
                    output(domain(version, null, true).tools().call(McpAdvancedRiggingDomain.CAPABILITIES, Map.of()))
                            .get("features"));
            assertEquals(
                    version.equals("5.9.00") ? "UNAVAILABLE" : "AVAILABLE",
                    map(features.get("auto_facial")).get("nativeAvailability"));
            for (String id : List.of("auto_sway", "apply_3d_rotation")) {
                var feature = map(features.get(id));
                assertEquals("5.1.00", feature.get("minimumCubismVersion"));
                assertEquals(
                        version.equals("5.0.00") || version.equals("5.9.00") ? "UNAVAILABLE" : "AVAILABLE",
                        feature.get("nativeAvailability"));
                assertEquals("UNAVAILABLE", feature.get("availability"));
            }
        }
        var missing = output(domain(null, null, false).tools().call(McpAdvancedRiggingDomain.CAPABILITIES, Map.of()));
        assertNull(missing.get("cubismVersion"));
        assertNull(missing.get("targetSdkVersion"));
    }

    @Test
    void absentHostAndInvalidRequestsNeverReachNativeGeneration() {
        var observations = new AtomicInteger();
        var bridge = new NativeCubism5MotionBridge(() -> "5.3.03", () -> null, name -> {
            observations.incrementAndGet();
            return false;
        });
        var domain = new McpAdvancedRiggingDomain(new McpExecutionBridge(new FakeDirectUiScheduler()), bridge);
        var catalog = domain.tools();
        for (String tool : List.of(
                McpAdvancedRiggingDomain.AUTO_FACIAL,
                McpAdvancedRiggingDomain.AUTO_SWAY,
                McpAdvancedRiggingDomain.APPLY_3D_ROTATION)) {
            var arguments = Map.<String, Object>of("targetIds", List.of("Warp"), "parameterIds", List.of("X", "Y"));
            var envelope = catalog.call(tool, arguments);
            assertEquals(true, envelope.get("isError"));
            assertEquals("UNAVAILABLE", output(envelope).get("code"));
            assertTrue(output(envelope).get("reason").toString().contains("class loader"));
            int before = observations.get();
            assertEquals(
                    "INVALID_ARGUMENTS",
                    output(catalog.call(tool, Map.of("targetIds", List.of("Warp"), "parameterIds", List.of("X", "X"))))
                            .get("code"));
            assertEquals(
                    "INVALID_ARGUMENTS", output(domain.call(tool, Map.of())).get("code"));
            assertEquals(before, observations.get());
        }
        assertThrows(
                IllegalArgumentException.class,
                () -> catalog.call(
                        McpAdvancedRiggingDomain.APPLY_3D_ROTATION,
                        Map.of("targetIds", List.of("Warp"), "parameterIds", List.of("X"))));
        var absent = new McpAdvancedRiggingDomain(
                new McpExecutionBridge(new FakeDirectUiScheduler()), () -> "5.3.03", () -> null);
        assertEquals(
                "UNAVAILABLE",
                output(absent.tools()
                                .call(
                                        McpAdvancedRiggingDomain.AUTO_SWAY,
                                        Map.of("targetIds", List.of("Warp"), "parameterIds", List.of("X"))))
                        .get("code"));
    }

    private static McpAdvancedRiggingDomain domain(String version, String targetSdk, boolean present) {
        return new McpAdvancedRiggingDomain(
                new McpExecutionBridge(new FakeDirectUiScheduler()),
                new NativeCubism5MotionBridge(() -> version, () -> targetSdk, name -> present));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    private static Map<String, Object> output(Map<String, Object> envelope) {
        return map(envelope.get("structuredContent"));
    }
}
