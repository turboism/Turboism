package dev.turboism.plugin.mcp.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.session.McpRuntimeDiagnostics;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class McpToolRegistryTest {

    @Test
    void uiThreadToolDispatchesStandaloneExactlyOnceAndRawInvocationDoesNotRedispatch() {
        final AtomicInteger dispatches = new AtomicInteger();
        final AtomicInteger invocations = new AtomicInteger();
        final UiScheduler scheduler = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                dispatches.incrementAndGet();
                work.run();
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                throw new UnsupportedOperationException();
            }
        };
        final McpExecutionBridge execution = new McpExecutionBridge(scheduler);
        final McpRegisteredTool tool = McpRegisteredTool.typed(
                Map.of(
                        "name", "turboism.test.write",
                        "title", "Test write",
                        "description", "Writes a test value.",
                        "inputSchema", closedObjectSchema(),
                        "outputSchema", closedOutputSchema()),
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.UI_THREAD,
                true,
                McpVersionSupport.unscoped(),
                execution,
                arguments -> {
                    invocations.incrementAndGet();
                    return envelope(Map.of("ok", true));
                });
        final McpToolCatalog catalog = McpToolCatalog.of(List.of(tool));

        catalog.call("turboism.test.write", Map.of());
        assertEquals(1, dispatches.get());
        assertEquals(1, invocations.get());

        catalog.callRaw("turboism.test.write", Map.of());
        assertEquals(1, dispatches.get());
        assertEquals(2, invocations.get());
    }

    @Test
    void nullableEnumOutputAcceptsNullAndRejectsUnknownWithoutThrowing() {
        var execution = new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
        var schema = Map.<String, Object>of(
                "type",
                "object",
                "properties",
                Map.of(
                        "status",
                        Map.of(
                                "oneOf",
                                List.of(Map.of("enum", List.of("APPLIED", "NO_CHANGE")), Map.of("type", "null")))),
                "required",
                List.of("status"),
                "additionalProperties",
                false);
        var status = new java.util.concurrent.atomic.AtomicReference<Object>();
        var tool = McpRegisteredTool.typed(
                Map.of(
                        "name",
                        "turboism.test.nullable",
                        "title",
                        "Nullable",
                        "description",
                        "Nullable enum regression",
                        "inputSchema",
                        closedObjectSchema(),
                        "outputSchema",
                        schema),
                McpOperationEffect.READ,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.unscoped(),
                execution,
                args -> {
                    var value = new LinkedHashMap<String, Object>();
                    value.put("status", status.get());
                    return envelope(value);
                });
        var catalog = McpToolCatalog.of(List.of(tool));
        assertEquals(
                null,
                ((Map<?, ?>) catalog.call("turboism.test.nullable", Map.of()).get("structuredContent")).get("status"));
        status.set("APPLIED");
        assertEquals(
                "APPLIED",
                ((Map<?, ?>) catalog.call("turboism.test.nullable", Map.of()).get("structuredContent")).get("status"));
        status.set("INVALID");
        assertEquals(
                false,
                ((Map<?, ?>) catalog.call("turboism.test.nullable", Map.of()).get("structuredContent")).get("ok"));
    }

    @Test
    void duplicatePublicNamesAreRejected() {
        final McpRegisteredTool first = directRead("turboism.test.duplicate");
        final McpRegisteredTool second = directRead("turboism.test.duplicate");

        assertThrows(IllegalArgumentException.class, () -> new McpToolRegistry(List.of(first, second)));
    }

    @Test
    void typedRegistrationRequiresBothSchemas() {
        final LinkedHashMap<String, Object> missingInput = baseDefinition("turboism.test.input");
        missingInput.remove("inputSchema");
        final LinkedHashMap<String, Object> missingOutput = baseDefinition("turboism.test.output");
        missingOutput.remove("outputSchema");

        assertThrows(
                IllegalArgumentException.class,
                () -> McpRegisteredTool.typed(
                        missingInput,
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.unscoped(),
                        new McpExecutionBridge(immediateScheduler()),
                        arguments -> envelope(Map.of("ok", true))));
        assertThrows(
                IllegalArgumentException.class,
                () -> McpRegisteredTool.typed(
                        missingOutput,
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.unscoped(),
                        new McpExecutionBridge(immediateScheduler()),
                        arguments -> envelope(Map.of("ok", true))));
    }

    @Test
    void nonAuthoringEffectsCannotBeTransactionEligible() {
        for (McpOperationEffect effect : List.of(
                McpOperationEffect.HISTORY_CONTROL,
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                McpOperationEffect.TRANSACTION_CONTROL)) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> McpRegisteredTool.typed(
                            baseDefinition("turboism.test." + effect.name().toLowerCase()),
                            effect,
                            McpExecutionAffinity.DIRECT,
                            true,
                            McpVersionSupport.unscoped(),
                            new McpExecutionBridge(immediateScheduler()),
                            arguments -> envelope(Map.of("ok", true))));
        }
    }

    @Test
    void typedRegistryProjectsOnlyThePublicDefinition() {
        final LinkedHashMap<String, Object> definition = baseDefinition("turboism.test.projected");
        definition.put("annotations", Map.of("readOnlyHint", true));
        final McpToolCatalog catalog = McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                definition,
                McpOperationEffect.READ,
                McpExecutionAffinity.DIRECT,
                true,
                McpVersionSupport.unscoped(),
                new McpExecutionBridge(immediateScheduler()),
                arguments -> envelope(Map.of("ok", true)))));

        assertEquals(definition, catalog.definitions().get(0));
        assertEquals(false, catalog.definitions().get(0).containsKey("effect"));
        assertEquals(false, catalog.definitions().get(0).containsKey("transactionEligible"));
    }

    @Test
    void transactionEligibleToolRejectsOpenOutputSchema() {
        final McpExecutionBridge execution = new McpExecutionBridge(immediateScheduler());
        final Map<String, Object> openOutput = Map.of(
                "type",
                "object",
                "properties",
                Map.of("ok", Map.of("type", "boolean")),
                "required",
                List.of("ok"),
                "additionalProperties",
                true);

        assertThrows(
                IllegalArgumentException.class,
                () -> McpRegisteredTool.typed(
                        Map.of(
                                "name", "turboism.test.open-output",
                                "title", "Open output",
                                "description", "Must not be transaction eligible.",
                                "inputSchema", closedObjectSchema(),
                                "outputSchema", openOutput),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        true,
                        McpVersionSupport.unscoped(),
                        execution,
                        arguments -> envelope(Map.of("ok", true))));
    }

    @Test
    void diagnosticsDecorationPreservesTypedMetadataAndRawInvocation() {
        final AtomicInteger dispatches = new AtomicInteger();
        final McpExecutionBridge execution = new McpExecutionBridge(new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                dispatches.incrementAndGet();
                work.run();
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                throw new UnsupportedOperationException();
            }
        });
        final McpToolCatalog original = McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                Map.of(
                        "name", "turboism.test.observed",
                        "title", "Observed write",
                        "description", "Exercises the diagnostics decorator.",
                        "inputSchema", closedObjectSchema(),
                        "outputSchema", closedOutputSchema()),
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.UI_THREAD,
                true,
                McpVersionSupport.unscoped(),
                execution,
                arguments -> envelope(Map.of("ok", true)))));

        final McpToolCatalog observed = new McpRuntimeDiagnostics().observe(original);

        assertEquals(
                McpOperationEffect.UNDOABLE_WRITE,
                observed.registration("turboism.test.observed").effect());
        assertEquals(
                McpExecutionAffinity.UI_THREAD,
                observed.registration("turboism.test.observed").affinity());
        assertEquals(true, observed.registration("turboism.test.observed").transactionEligible());
        observed.callRaw("turboism.test.observed", Map.of());
        assertEquals(0, dispatches.get());
    }

    @Test
    void diagnosticsDecorationObservesRawInvocationFailures() {
        final McpRuntimeDiagnostics diagnostics = new McpRuntimeDiagnostics();
        final McpToolCatalog original = McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                Map.of(
                        "name", "turboism.test.raw-failure",
                        "title", "Raw failure",
                        "description", "Fails inside a transaction child invocation.",
                        "inputSchema", closedObjectSchema(),
                        "outputSchema", closedOutputSchema()),
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.DIRECT,
                true,
                McpVersionSupport.unscoped(),
                new McpExecutionBridge(immediateScheduler()),
                arguments -> {
                    throw new IllegalStateException("raw failure");
                })));
        final McpToolCatalog observed = diagnostics.observe(original);

        assertThrows(IllegalStateException.class, () -> observed.callRaw("turboism.test.raw-failure", Map.of()));
        assertEquals(1, diagnostics.snapshot().events().size());
        assertEquals(
                "turboism.test.raw-failure",
                diagnostics.snapshot().events().get(0).provider());
    }

    private static McpRegisteredTool directRead(final String name) {
        return McpRegisteredTool.typed(
                baseDefinition(name),
                McpOperationEffect.READ,
                McpExecutionAffinity.DIRECT,
                true,
                McpVersionSupport.unscoped(),
                new McpExecutionBridge(immediateScheduler()),
                arguments -> envelope(Map.of("ok", true)));
    }

    @Test
    void permitsNineBoundedPoseImagesButRejectsTenAttachments() {
        var definition = baseDefinition("turboism.test.images");
        var count = new AtomicInteger(9);
        var tool = McpRegisteredTool.typed(
                definition,
                McpOperationEffect.READ,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.unscoped(),
                new McpExecutionBridge(immediateScheduler()),
                args -> {
                    var body = new LinkedHashMap<String, Object>(envelope(Map.of("ok", true)));
                    var blocks = new java.util.ArrayList<Map<String, Object>>();
                    blocks.add(Map.of("type", "text", "text", Json.stringify(Map.of("ok", true))));
                    for (int i = 0; i < count.get(); i++)
                        blocks.add(Map.of("type", "image", "mimeType", "image/png", "data", "iVBORw0KGgo="));
                    body.put("content", blocks);
                    return body;
                });
        var catalog = McpToolCatalog.of(List.of(tool));
        assertEquals(false, catalog.call("turboism.test.images", Map.of()).get("isError"));
        count.set(10);
        assertEquals(true, catalog.call("turboism.test.images", Map.of()).get("isError"));
    }

    private static LinkedHashMap<String, Object> baseDefinition(final String name) {
        final LinkedHashMap<String, Object> definition = new LinkedHashMap<>();
        definition.put("name", name);
        definition.put("title", "Test tool");
        definition.put("description", "Test tool definition.");
        definition.put("inputSchema", closedObjectSchema());
        definition.put("outputSchema", closedOutputSchema());
        return definition;
    }

    private static UiScheduler immediateScheduler() {
        return FakeDirectUiScheduler.immediateWithUnsupportedLater();
    }

    private static Map<String, Object> closedObjectSchema() {
        return Map.of("type", "object", "properties", Map.of(), "additionalProperties", false);
    }

    private static Map<String, Object> closedOutputSchema() {
        return Map.of(
                "type",
                "object",
                "properties",
                Map.of("ok", Map.of("type", "boolean")),
                "required",
                List.of("ok"),
                "additionalProperties",
                false);
    }

    private static Map<String, Object> envelope(final Map<String, Object> output) {
        return Map.of(
                "content",
                List.of(Map.of("type", "text", "text", Json.stringify(output))),
                "structuredContent",
                output,
                "isError",
                false);
    }
}
