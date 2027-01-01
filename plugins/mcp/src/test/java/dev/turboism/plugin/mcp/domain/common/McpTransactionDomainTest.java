package dev.turboism.plugin.mcp.domain.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain;
import dev.turboism.plugin.mcp.geometry.pose.McpPreCommitGeometryGate;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class McpTransactionDomainTest {

    @Test
    void transactionToolDefinitionExposesExpectedInputAndSharedOutputSchemas() {
        final McpToolCatalog attached = McpTransactionDomain.attach(
                new McpToolCatalog(List.of(), (name, arguments) -> envelope(Map.of("ok", true))),
                AuthoringTransactionService.unavailable(),
                new McpExecutionBridge(immediateScheduler()),
                catalog -> catalog);
        final Map<String, Object> definition = attached.definitions().stream()
                .filter(def -> McpTransactionDomain.TRANSACTION_EXECUTE.equals(def.get("name")))
                .findFirst()
                .orElseThrow();

        final Map<String, Object> input = object(definition.get("inputSchema"));
        assertEquals(List.of("label", "steps"), input.get("required"));
        assertEquals(Boolean.FALSE, input.get("additionalProperties"));

        final Map<String, Object> output = object(definition.get("outputSchema"));
        assertEquals(List.of("ok", "outcome", "steps"), output.get("required"));
        assertEquals(Boolean.FALSE, output.get("additionalProperties"));
        final Map<String, Object> properties = object(output.get("properties"));
        assertEquals(
                List.of("ok", "outcome", "steps", "receipt", "diagnosticId", "code", "safetyReport"),
                List.copyOf(properties.keySet()));
        assertEquals(
                List.of(
                        "COMMITTED",
                        "NO_CHANGE",
                        "ROLLED_BACK",
                        "REJECTED_STALE",
                        "REJECTED_SCOPE",
                        "UNAVAILABLE",
                        "RECOVERY_FAILED",
                        "REJECTED_REQUEST"),
                object(properties.get("outcome")).get("enum"));
        assertEquals(
                McpTransactionDomain.executedStepOutputSchema(),
                object(properties.get("steps")).get("items"));
        assertEquals(McpTransactionDomain.receiptOutputSchema(), properties.get("receipt"));
    }

    @Test
    void attachDecoratesTheCombinedCatalogOnceAndPublishesTheTransactionTool() {
        final AtomicInteger decorations = new AtomicInteger();
        final McpToolCatalog base = new McpToolCatalog(
                List.of(Map.of(
                        "name", "turboism.fixture.read",
                        "inputSchema", Map.of("type", "object"),
                        "outputSchema",
                                Map.of(
                                        "type",
                                        "object",
                                        "properties",
                                        Map.of("ok", Map.of("type", "boolean")),
                                        "required",
                                        List.of("ok"),
                                        "additionalProperties",
                                        false))),
                (name, arguments) -> envelope(Map.of("ok", true)));

        final McpToolCatalog attached = McpTransactionDomain.attach(
                base,
                AuthoringTransactionService.unavailable(),
                new McpExecutionBridge(immediateScheduler()),
                catalog -> {
                    decorations.incrementAndGet();
                    return catalog;
                });

        assertEquals(1, decorations.get());
        assertEquals(
                Set.of(
                        "turboism.fixture.read",
                        McpTransactionDomain.TRANSACTION_EXECUTE,
                        McpTransactionDomain.TRANSACTION_READ_BATCH,
                        McpCapabilitiesDomain.CAPABILITIES_READ),
                attached.definitions().stream()
                        .map(definition -> (String) definition.get("name"))
                        .collect(java.util.stream.Collectors.toSet()));

        final Map<String, Object> capabilityOutput =
                output(attached.call(McpCapabilitiesDomain.CAPABILITIES_READ, Map.of()));
        assertTrue((Boolean) capabilityOutput.get("ok"));
        final Map<String, Map<String, Object>> operations = array(capabilityOutput.get("operations")).stream()
                .map(McpTransactionDomainTest::object)
                .collect(java.util.stream.Collectors.toMap(
                        operation -> (String) operation.get("name"), operation -> operation));
        assertEquals(
                "TRANSACTION_CONTROL",
                operations.get(McpTransactionDomain.TRANSACTION_EXECUTE).get("effect"));
        assertEquals(
                false, operations.get(McpTransactionDomain.TRANSACTION_EXECUTE).get("transactionEligible"));
        assertEquals(
                "READ",
                operations.get(McpTransactionDomain.TRANSACTION_READ_BATCH).get("effect"));
        assertEquals(
                false,
                operations.get(McpTransactionDomain.TRANSACTION_READ_BATCH).get("transactionEligible"));
        assertFalse(operations.values().stream()
                .anyMatch(operation -> operation.containsKey("handler") || operation.containsKey("rawHandler")));
    }

    @Test
    void executesEligibleStepsInOrderAndResolvesBackwardJsonPointerReferences() {
        final AtomicReference<Map<String, Object>> writeArguments = new AtomicReference<>();
        final FakeToolSource tools = new FakeToolSource();
        tools.register(
                "turboism.glues.read",
                McpOperationEffect.READ,
                true,
                arguments -> envelope(Map.of("ok", true, "glue", Map.of("id", "GlueA", "intensity", 0.4))));
        tools.register("turboism.glues.write", McpOperationEffect.UNDOABLE_WRITE, true, arguments -> {
            writeArguments.set(arguments);
            return envelope(Map.of("ok", true, "changed", true));
        });
        final RecordingAuthoringService transactions = new RecordingAuthoringService();
        final McpTransactionDomain domain = new McpTransactionDomain(tools, transactions);

        final Map<String, Object> result = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Adjust GlueA",
                        "steps",
                        List.of(
                                Map.of(
                                        "id", "read",
                                        "tool", "turboism.glues.read",
                                        "arguments", Map.of()),
                                Map.of(
                                        "id", "write",
                                        "tool", "turboism.glues.write",
                                        "arguments",
                                                Map.of(
                                                        "glueId",
                                                        Map.of(
                                                                "$ref",
                                                                Map.of(
                                                                        "step", "read",
                                                                        "pointer", "/glue/id")),
                                                        "intensity",
                                                        0.75))))));

        assertTrue((Boolean) result.get("ok"));
        assertEquals("COMMITTED", result.get("outcome"));
        assertEquals("Adjust GlueA", transactions.label.get());
        assertEquals("GlueA", writeArguments.get().get("glueId"));
        assertEquals(0.75, writeArguments.get().get("intensity"));
        assertEquals(List.of("turboism.glues.read", "turboism.glues.write"), tools.calls);
        assertEquals(2, array(result.get("steps")).size());
        assertTrue(object(result.get("receipt")).containsKey("historyEntryId"));
    }

    @Test
    void rejectsIneligibleOrNonAuthoringToolsBeforeOpeningTransaction() {
        final FakeToolSource tools = new FakeToolSource();
        tools.register(
                "turboism.history.undo",
                McpOperationEffect.HISTORY_CONTROL,
                false,
                arguments -> envelope(Map.of("ok", true)));
        final RecordingAuthoringService transactions = new RecordingAuthoringService();
        final McpTransactionDomain domain = new McpTransactionDomain(tools, transactions);

        final Map<String, Object> result = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Invalid",
                        "steps",
                        List.of(Map.of(
                                "id", "undo",
                                "tool", "turboism.history.undo",
                                "arguments",
                                        Map.of(
                                                "expectedGeneration", 1,
                                                "expectedRevision", 2,
                                                "steps", 1))))));

        assertFalse((Boolean) result.get("ok"));
        assertEquals("REJECTED_REQUEST", result.get("outcome"));
        assertEquals("mcp.transaction.tool_not_eligible", result.get("diagnosticId"));
        assertEquals(0, transactions.invocations.get());
        assertEquals(List.of(), tools.calls);
    }

    @Test
    void rejectsForwardAndMissingReferencesBeforeOpeningTransaction() {
        final FakeToolSource tools = new FakeToolSource();
        tools.register(
                "turboism.glues.write",
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                arguments -> envelope(Map.of("ok", true)));
        final RecordingAuthoringService transactions = new RecordingAuthoringService();
        final McpTransactionDomain domain = new McpTransactionDomain(tools, transactions);

        final Map<String, Object> result = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Forward reference",
                        "steps",
                        List.of(Map.of(
                                "id", "first",
                                "tool", "turboism.glues.write",
                                "arguments",
                                        Map.of(
                                                "glueId",
                                                Map.of("$ref", Map.of("step", "later", "pointer", "/id"))))))));

        assertFalse((Boolean) result.get("ok"));
        assertEquals("REJECTED_REQUEST", result.get("outcome"));
        assertEquals("mcp.transaction.invalid_reference", result.get("diagnosticId"));
        assertEquals(0, transactions.invocations.get());
        assertEquals(List.of(), tools.calls);
    }

    @Test
    void failedChildStepIsReportedAndCausesTypedRollbackOutcome() {
        final FakeToolSource tools = new FakeToolSource();
        tools.register(
                "turboism.glues.write",
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                arguments -> envelope(Map.of(
                        "ok", false,
                        "code", "GLUE_STALE",
                        "message", "Glue changed")));
        final RecordingAuthoringService transactions = new RecordingAuthoringService();
        final McpTransactionDomain domain = new McpTransactionDomain(tools, transactions);

        final Map<String, Object> result = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Rollback",
                        "steps",
                        List.of(Map.of(
                                "id", "write",
                                "tool", "turboism.glues.write",
                                "arguments", Map.of("glueId", "GlueA", "intensity", 0.9))))));

        assertFalse((Boolean) result.get("ok"));
        assertEquals("ROLLED_BACK", result.get("outcome"));
        assertEquals(1, array(result.get("steps")).size());
        final Map<String, Object> failedStep = object(array(result.get("steps")).get(0));
        assertEquals(false, object(failedStep.get("output")).get("ok"));
        assertEquals("mcp.transaction.step_failed", failedStep.get("diagnosticId"));
    }

    @Test
    void rejectsConcreteInputSchemaViolationsBeforeOpeningTransaction() {
        final FakeToolSource tools = new FakeToolSource();
        tools.register(
                "turboism.fixture.write",
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                objectSchema(Map.of("id", Map.of("type", "string")), List.of("id")),
                objectSchema(Map.of("ok", Map.of("type", "boolean")), List.of("ok")),
                arguments -> envelope(Map.of("ok", true)));
        final RecordingAuthoringService transactions = new RecordingAuthoringService();
        final McpTransactionDomain domain = new McpTransactionDomain(tools, transactions);

        final Map<String, Object> result = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Invalid input",
                        "steps",
                        List.of(Map.of(
                                "id", "write",
                                "tool", "turboism.fixture.write",
                                "arguments", Map.of("id", 42))))));

        assertFalse((Boolean) result.get("ok"));
        assertEquals("mcp.transaction.input_schema_mismatch", result.get("diagnosticId"));
        assertEquals(0, transactions.invocations.get());
        assertEquals(List.of(), tools.calls);
    }

    @Test
    void rejectsReferenceSchemaMismatchBeforeOpeningTransaction() {
        final FakeToolSource tools = new FakeToolSource();
        tools.register(
                "turboism.fixture.read",
                McpOperationEffect.READ,
                true,
                objectSchema(Map.of(), List.of()),
                objectSchema(
                        Map.of(
                                "ok", Map.of("type", "boolean"),
                                "value", Map.of("type", "integer")),
                        List.of("ok", "value")),
                arguments -> envelope(Map.of("ok", true, "value", 7)));
        tools.register(
                "turboism.fixture.write",
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                objectSchema(Map.of("id", Map.of("type", "string")), List.of("id")),
                objectSchema(Map.of("ok", Map.of("type", "boolean")), List.of("ok")),
                arguments -> envelope(Map.of("ok", true)));
        final RecordingAuthoringService transactions = new RecordingAuthoringService();
        final McpTransactionDomain domain = new McpTransactionDomain(tools, transactions);

        final Map<String, Object> result = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Incompatible reference",
                        "steps",
                        List.of(
                                Map.of(
                                        "id", "read",
                                        "tool", "turboism.fixture.read",
                                        "arguments", Map.of()),
                                Map.of(
                                        "id", "write",
                                        "tool", "turboism.fixture.write",
                                        "arguments",
                                                Map.of(
                                                        "id",
                                                        Map.of(
                                                                "$ref",
                                                                Map.of(
                                                                        "step", "read",
                                                                        "pointer", "/value"))))))));

        assertFalse((Boolean) result.get("ok"));
        assertEquals("mcp.transaction.reference_schema_incompatible", result.get("diagnosticId"));
        assertEquals(0, transactions.invocations.get());
        assertEquals(List.of(), tools.calls);
    }

    @Test
    void childOutputSchemaMismatchStopsExecutionAndRollsBack() {
        final FakeToolSource tools = new FakeToolSource();
        tools.register(
                "turboism.fixture.write",
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                objectSchema(Map.of(), List.of()),
                objectSchema(
                        Map.of(
                                "ok", Map.of("type", "boolean"),
                                "value", Map.of("type", "string")),
                        List.of("ok", "value")),
                arguments -> envelope(Map.of("ok", true, "value", 7)));
        final RecordingAuthoringService transactions = new RecordingAuthoringService();
        final McpTransactionDomain domain = new McpTransactionDomain(tools, transactions);

        final Map<String, Object> result = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Invalid child output",
                        "steps",
                        List.of(Map.of(
                                "id", "write",
                                "tool", "turboism.fixture.write",
                                "arguments", Map.of())))));

        assertFalse((Boolean) result.get("ok"));
        assertEquals("ROLLED_BACK", result.get("outcome"));
        assertEquals(1, transactions.invocations.get());
        assertEquals(List.of("turboism.fixture.write"), tools.calls);
        assertEquals(
                "mcp.transaction.step_output_schema_mismatch",
                object(array(result.get("steps")).get(0)).get("diagnosticId"));
    }

    @Test
    void rejectsArgumentTreesDeeperThanTheTransactionLimit() {
        final FakeToolSource tools = new FakeToolSource();
        tools.register(
                "turboism.fixture.read", McpOperationEffect.READ, true, arguments -> envelope(Map.of("ok", true)));
        final RecordingAuthoringService transactions = new RecordingAuthoringService();
        final McpTransactionDomain domain = new McpTransactionDomain(tools, transactions);
        Object nested = "leaf";
        for (int depth = 0; depth < 40; depth++) nested = Map.of("next", nested);

        final Map<String, Object> result = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Too deep",
                        "steps",
                        List.of(Map.of(
                                "id", "read",
                                "tool", "turboism.fixture.read",
                                "arguments", Map.of("nested", nested))))));

        assertFalse((Boolean) result.get("ok"));
        assertEquals("mcp.transaction.payload_too_deep", result.get("diagnosticId"));
        assertEquals(0, transactions.invocations.get());
        assertEquals(List.of(), tools.calls);
    }

    @Test
    void unavailableAuthoringServiceNeverInvokesChildTools() {
        final FakeToolSource tools = new FakeToolSource();
        tools.register("turboism.glues.read", McpOperationEffect.READ, true, arguments -> envelope(Map.of("ok", true)));
        final McpTransactionDomain domain = new McpTransactionDomain(tools, AuthoringTransactionService.unavailable());

        final Map<String, Object> result = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Unavailable",
                        "steps",
                        List.of(Map.of(
                                "id", "read",
                                "tool", "turboism.glues.read",
                                "arguments", Map.of())))));

        assertFalse((Boolean) result.get("ok"));
        assertEquals("UNAVAILABLE", result.get("outcome"));
        assertEquals(List.of(), tools.calls);
        assertEquals(List.of(), array(result.get("steps")));
    }

    @Test
    void mixedEligibilityToolAllowsEligibleOperationAndRejectsStandaloneOperation() {
        final FakeToolSource tools = new FakeToolSource();
        final McpVersionSupport mixedSupport = McpVersionSupport.exact(
                "cubism.editor-model.motion-sync.write",
                List.of("5.3.05"),
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "replace",
                                McpOperationEffect.UNDOABLE_WRITE,
                                true,
                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                List.of("5.3.05"),
                                "Joins active authoring transaction."),
                        McpVersionSupport.OperationSupport.available(
                                "bake",
                                McpOperationEffect.UNDOABLE_WRITE,
                                false,
                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                List.of("5.3.05"),
                                "Standalone only.")));
        tools.register(
                McpMotionSyncDomain.APPLY,
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                mixedSupport,
                Map.of(),
                Map.of(),
                arguments -> envelope(Map.of("ok", true, "operation", arguments.get("operation"))));
        final RecordingAuthoringService transactions = new RecordingAuthoringService();
        final McpTransactionDomain domain = new McpTransactionDomain(tools, transactions);

        final Map<String, Object> allowed = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Replace MotionSync",
                        "steps",
                        List.of(Map.of(
                                "id",
                                "s1",
                                "tool",
                                McpMotionSyncDomain.APPLY,
                                "arguments",
                                Map.of("operation", "replace"))))));
        assertEquals(Boolean.TRUE, allowed.get("ok"), allowed.toString());
        assertEquals(1, transactions.invocations.get());
        assertEquals(List.of(McpMotionSyncDomain.APPLY), tools.calls);

        final Map<String, Object> rejectedBake = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Reject bake",
                        "steps",
                        List.of(Map.of(
                                "id",
                                "s1",
                                "tool",
                                McpMotionSyncDomain.APPLY,
                                "arguments",
                                Map.of("operation", "bake"))))));
        assertEquals(Boolean.FALSE, rejectedBake.get("ok"), rejectedBake.toString());
        assertEquals("mcp.transaction.tool_not_eligible", rejectedBake.get("diagnosticId"));
        assertEquals(1, transactions.invocations.get());

        final Map<String, Object> rejectedMissing = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Reject missing operation",
                        "steps",
                        List.of(Map.of("id", "s1", "tool", McpMotionSyncDomain.APPLY, "arguments", Map.of())))));
        assertEquals(Boolean.FALSE, rejectedMissing.get("ok"), rejectedMissing.toString());
        assertEquals("mcp.transaction.tool_not_eligible", rejectedMissing.get("diagnosticId"));
        assertEquals(1, transactions.invocations.get());
    }

    @Test
    void preCommitGeometryGateRejectsUnsafeTransactionAndSupportsWarnOnlyAndMultiStepRepair() {
        final List<Point2> cleanTri = List.of(new Point2(0f, 0f), new Point2(10f, 0f), new Point2(0f, 10f));
        final List<Point2> flippedTri = List.of(new Point2(0f, 0f), new Point2(0f, 10f), new Point2(10f, 0f));
        final AtomicReference<List<Point2>> m1Positions = new AtomicReference<>(cleanTri);
        final AtomicBoolean sawOuterGate = new AtomicBoolean(false);

        final CubismFacade cubism = geometryFacade(m1Positions);
        final AuthoringTransactionService rollbackAwareTx = new AuthoringTransactionService() {
            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                final HistorySnapshot before = history(1, 5, 0, List.of());
                final List<Point2> saved = m1Positions.get();
                try {
                    final T value = work.run();
                    final HistorySnapshot after = history(1, 6, 1, List.of(new HistoryEntry(0, options.label(), true)));
                    return AuthoringTransactionResult.committed(
                            value,
                            new AuthoringTransactionReceipt(
                                    "tx-geom", options.label(), before, after, Optional.of("h-1")));
                } catch (Exception failure) {
                    m1Positions.set(saved);
                    return AuthoringTransactionResult.rolledBack(
                            new AuthoringTransactionReceipt(
                                    "tx-geom", options.label(), before, before, Optional.empty()),
                            "runtime.transaction.rolled_back");
                }
            }
        };

        final FakeToolSource tools = new FakeToolSource();
        tools.register(
                "turboism.test.flip_mesh",
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                objectSchema(
                        Map.of("artMeshId", Map.of("type", "string"), "flip", Map.of("type", "boolean")),
                        List.of("artMeshId", "flip")),
                objectSchema(Map.of("ok", Map.of("type", "boolean")), List.of("ok")),
                args -> {
                    sawOuterGate.set(McpTransactionDomain.isOuterGeometryGateActive());
                    m1Positions.set(Boolean.TRUE.equals(args.get("flip")) ? flippedTri : cleanTri);
                    return envelope(Map.of("ok", true));
                });

        final McpTransactionDomain domain = new McpTransactionDomain(tools, rollbackAwareTx, cubism);

        // 1. Default ENFORCE rejects and rolls back flipped mesh
        final Map<String, Object> rejected = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Flip mesh",
                        "steps",
                        List.of(Map.of(
                                "id",
                                "s1",
                                "tool",
                                "turboism.test.flip_mesh",
                                "arguments",
                                Map.of("artMeshId", "mesh-1", "flip", true))))));
        assertEquals(false, rejected.get("ok"), rejected.toString());
        assertEquals("ROLLED_BACK", rejected.get("outcome"));
        assertEquals(McpPreCommitGeometryGate.ERROR_CODE, rejected.get("code"));
        assertTrue(sawOuterGate.get(), "Outer geometry gate flag must be active during transaction steps");
        assertEquals(cleanTri, m1Positions.get(), "Mesh must be rolled back on geometry rejection");
        final Map<String, Object> rejectReport = object(rejected.get("safetyReport"));
        assertNotNull(rejectReport);
        assertEquals(false, rejectReport.get("safe"));
        assertEquals(1, ((Number) rejectReport.get("newFlipCount")).intValue());

        // 2. Multi-step atomic repair: step 1 flips, step 2 restores -> gate evaluates final state and commits
        final Map<String, Object> repaired = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Flip then fix",
                        "steps",
                        List.of(
                                Map.of(
                                        "id",
                                        "s1",
                                        "tool",
                                        "turboism.test.flip_mesh",
                                        "arguments",
                                        Map.of("artMeshId", "mesh-1", "flip", true)),
                                Map.of(
                                        "id",
                                        "s2",
                                        "tool",
                                        "turboism.test.flip_mesh",
                                        "arguments",
                                        Map.of("artMeshId", "mesh-1", "flip", false))))));
        assertEquals(true, repaired.get("ok"), repaired.toString());
        assertEquals("COMMITTED", repaired.get("outcome"));
        assertEquals(true, object(repaired.get("safetyReport")).get("safe"));

        // 3. Explicit warn_only commits while returning full safetyReport
        final Map<String, Object> warned = output(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Warn only flip",
                        "geometrySafety",
                        "warn_only",
                        "steps",
                        List.of(Map.of(
                                "id",
                                "s1",
                                "tool",
                                "turboism.test.flip_mesh",
                                "arguments",
                                Map.of("artMeshId", "mesh-1", "flip", true))))));
        assertEquals(true, warned.get("ok"), warned.toString());
        assertEquals("COMMITTED", warned.get("outcome"));
        final Map<String, Object> warnReport = object(warned.get("safetyReport"));
        assertEquals(false, warnReport.get("safe"));
        assertEquals("warn_only", warnReport.get("policy"));
        assertEquals(1, ((Number) warnReport.get("newFlipCount")).intValue());
    }

    private static CubismFacade geometryFacade(final AtomicReference<List<Point2>> m1Positions) {
        final List<Point2> restTri = List.of(new Point2(0f, 0f), new Point2(10f, 0f), new Point2(0f, 10f));
        final var axis = new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), 0f, 0f, 1f, List.of(0f, 1f));
        final var cells = List.of(
                new ArtMeshAuthoringSnapshot.Cell("m0", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 0f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "m1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 1f))));
        final Parameter paramX = proxy(Parameter.class, (m, a) -> switch (m) {
            case "id" -> new ParameterId("X");
            case "name" -> "X";
            case "getMinimumValue" -> 0f;
            case "getMaximumValue" -> 1f;
            case "getDefaultValue", "getValue" -> 0f;
            default -> throw new UnsupportedOperationException(m);
        });
        final Drawable mesh = proxy(Drawable.class, (m, a) -> switch (m) {
            case "id" -> new ArtMeshId("mesh-1");
            case "name" -> "mesh-1";
            case "parentDeformerId", "parentPartId" -> Optional.empty();
            case "isVisible" -> true;
            case "getOpacity" -> 1.0f;
            case "getDrawOrder" -> 500;
            case "getVertexPositions" -> floats(0f, 0f, 10f, 0f, 0f, 10f);
            case "getTriangleIndices" -> ints(0, 1, 2);
            case "authoringSnapshot" ->
                new ArtMeshAuthoringSnapshot(
                        new ArtMeshId("mesh-1"),
                        "mesh-1-guid",
                        new ArtMeshGeometry(restTri, restTri, List.of(0, 1, 2)),
                        List.of(axis),
                        cells,
                        List.of(
                                new ArtMeshAuthoringSnapshot.Form("m0", restTri, 500, Optional.of(1f)),
                                new ArtMeshAuthoringSnapshot.Form("m1", m1Positions.get(), 500, Optional.of(1f))),
                        List.of());
            default -> throw new UnsupportedOperationException(m);
        });
        final CubismModel model = proxy(CubismModel.class, (m, a) -> switch (m) {
            case "parameters" -> proxy(Parameters.class, (n, b) -> List.of(paramX));
            case "drawables" -> proxy(Drawables.class, (n, b) -> List.of(mesh));
            case "deformers" -> proxy(Deformers.class, (n, b) -> List.of());
            case "parts" -> proxy(Parts.class, (n, b) -> List.of());
            case "glues" -> proxy(Glues.class, (n, b) -> List.of());
            default -> throw new UnsupportedOperationException(m);
        });
        return proxy(CubismFacade.class, (m, a) -> switch (m) {
            case "model" -> (CubismModelAccess) () -> model;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    @Test
    void readBatchExecutesEligibleReadsAtomicallyInSingleUiDispatchWithBackwardRefsAndReadOnlyScope() {
        final AtomicInteger uiDispatches = new AtomicInteger();
        final McpExecutionBridge execution = new McpExecutionBridge(countingScheduler(uiDispatches));
        final AtomicReference<Map<String, Object>> secondStepArgs = new AtomicReference<>();
        final McpToolCatalog base = McpToolCatalog.of(List.of(
                fixtureTool(
                        "turboism.fixture.list",
                        McpOperationEffect.READ,
                        true,
                        execution,
                        objectSchema(Map.of(), List.of()),
                        objectSchema(
                                Map.of("ok", Map.of("type", "boolean"), "firstId", Map.of("type", "string")),
                                List.of("ok", "firstId")),
                        arguments -> jsonEnvelope(Map.of("ok", true, "firstId", "Mesh_01"))),
                fixtureTool(
                        "turboism.fixture.detail",
                        McpOperationEffect.READ,
                        true,
                        execution,
                        objectSchema(Map.of("id", Map.of("type", "string")), List.of("id")),
                        objectSchema(
                                Map.of("ok", Map.of("type", "boolean"), "resolvedId", Map.of("type", "string")),
                                List.of("ok", "resolvedId")),
                        arguments -> {
                            secondStepArgs.set(arguments);
                            return jsonEnvelope(Map.of("ok", true, "resolvedId", arguments.get("id")));
                        })));

        final AtomicInteger historyRevision = new AtomicInteger(10);
        final CubismFacade cubism = stateFacade(historyRevision);
        final McpToolCatalog attached = McpTransactionDomain.attach(
                base, AuthoringTransactionService.unavailable(), execution, catalog -> catalog, null, cubism);

        assertEquals(
                McpOperationEffect.READ,
                attached.registration(McpTransactionDomain.TRANSACTION_READ_BATCH)
                        .effect());
        assertFalse(attached.registration(McpTransactionDomain.TRANSACTION_READ_BATCH)
                .transactionEligible());
        assertTrue(dev.turboism.plugin.mcp.transport.McpCapabilityScope.READ_ONLY.matches(
                "transaction", McpOperationEffect.READ));

        final Map<String, Object> result = output(attached.call(
                McpTransactionDomain.TRANSACTION_READ_BATCH,
                Map.of(
                        "steps",
                        List.of(
                                Map.of("id", "list", "tool", "turboism.fixture.list", "arguments", Map.of()),
                                Map.of(
                                        "id",
                                        "detail",
                                        "tool",
                                        "turboism.fixture.detail",
                                        "arguments",
                                        Map.of(
                                                "id",
                                                Map.of("$ref", Map.of("step", "list", "pointer", "/firstId"))))))));

        assertTrue((Boolean) result.get("ok"));
        assertEquals("COMPLETED", result.get("outcome"));
        assertEquals(1, uiDispatches.get(), "All read_batch steps must share a single UI-thread dispatch");
        assertEquals("Mesh_01", secondStepArgs.get().get("id"));
        final Map<String, Object> state = object(result.get("state"));
        assertEquals("doc-1", state.get("documentId"));
        assertEquals("model-1", state.get("modelId"));
        assertEquals(10L, ((Number) state.get("historyRevision")).longValue());
        assertEquals(2, array(result.get("steps")).size());
    }

    @Test
    void readBatchRejectsWritesNestedReadBatchAndDeniedStepsBeforeUiThread() {
        final AtomicInteger uiDispatches = new AtomicInteger();
        final McpExecutionBridge execution = new McpExecutionBridge(countingScheduler(uiDispatches));
        final McpToolCatalog base = McpToolCatalog.of(List.of(
                fixtureTool(
                        "turboism.fixture.write",
                        McpOperationEffect.UNDOABLE_WRITE,
                        true,
                        execution,
                        objectSchema(Map.of(), List.of()),
                        objectSchema(Map.of("ok", Map.of("type", "boolean")), List.of("ok")),
                        arguments -> envelope(Map.of("ok", true))),
                fixtureTool(
                        "turboism.fixture.ineligible_read",
                        McpOperationEffect.READ,
                        false,
                        execution,
                        objectSchema(Map.of(), List.of()),
                        objectSchema(Map.of("ok", Map.of("type", "boolean")), List.of("ok")),
                        arguments -> envelope(Map.of("ok", true)))));
        final McpToolCatalog attached = McpTransactionDomain.attach(
                base,
                AuthoringTransactionService.unavailable(),
                execution,
                catalog -> catalog,
                null,
                stateFacade(new AtomicInteger(1)));

        final Map<String, Object> writeAttempt = output(attached.call(
                McpTransactionDomain.TRANSACTION_READ_BATCH,
                Map.of("steps", List.of(Map.of("id", "w1", "tool", "turboism.fixture.write", "arguments", Map.of())))));
        assertFalse((Boolean) writeAttempt.get("ok"));
        assertEquals("REJECTED_REQUEST", writeAttempt.get("outcome"));
        assertEquals("TOOL_NOT_ELIGIBLE", writeAttempt.get("code"));
        assertEquals(0, uiDispatches.get());

        final Map<String, Object> nestedAttempt = output(attached.call(
                McpTransactionDomain.TRANSACTION_READ_BATCH,
                Map.of(
                        "steps",
                        List.of(Map.of(
                                "id",
                                "nested",
                                "tool",
                                McpTransactionDomain.TRANSACTION_READ_BATCH,
                                "arguments",
                                Map.of("steps", List.of()))))));
        assertFalse((Boolean) nestedAttempt.get("ok"));
        assertEquals("REJECTED_REQUEST", nestedAttempt.get("outcome"));
        assertEquals("TOOL_NOT_ELIGIBLE", nestedAttempt.get("code"));
        assertEquals(0, uiDispatches.get());

        final Map<String, Object> ineligibleAttempt = output(attached.call(
                McpTransactionDomain.TRANSACTION_READ_BATCH,
                Map.of(
                        "steps",
                        List.of(Map.of(
                                "id", "r1", "tool", "turboism.fixture.ineligible_read", "arguments", Map.of())))));
        assertFalse((Boolean) ineligibleAttempt.get("ok"));
        assertEquals("REJECTED_REQUEST", ineligibleAttempt.get("outcome"));
        assertEquals("TOOL_NOT_ELIGIBLE", ineligibleAttempt.get("code"));
        assertEquals(0, uiDispatches.get());
    }

    @Test
    void readBatchReturnsStaleStateWithEmptyStepsWhenRevisionChangesMidBatch() {
        final AtomicInteger historyRevision = new AtomicInteger(5);
        final McpExecutionBridge execution = new McpExecutionBridge(immediateScheduler());
        final McpToolCatalog base = McpToolCatalog.of(List.of(fixtureTool(
                "turboism.fixture.mutating_observer",
                McpOperationEffect.READ,
                true,
                execution,
                objectSchema(Map.of(), List.of()),
                objectSchema(Map.of("ok", Map.of("type", "boolean")), List.of("ok")),
                arguments -> {
                    historyRevision.incrementAndGet();
                    return jsonEnvelope(Map.of("ok", true));
                })));
        final McpToolCatalog attached = McpTransactionDomain.attach(
                base,
                AuthoringTransactionService.unavailable(),
                execution,
                catalog -> catalog,
                null,
                stateFacade(historyRevision));

        final Map<String, Object> result = output(attached.call(
                McpTransactionDomain.TRANSACTION_READ_BATCH,
                Map.of(
                        "steps",
                        List.of(Map.of(
                                "id", "s1", "tool", "turboism.fixture.mutating_observer", "arguments", Map.of())))));

        assertFalse((Boolean) result.get("ok"));
        assertEquals("REJECTED_STALE", result.get("outcome"));
        assertEquals("STALE_STATE", result.get("code"));
        assertEquals(List.of(), array(result.get("steps")));
    }

    @Test
    void readBatchEnforcesStepLimitAndPerStepOutputByteLimit() {
        final McpExecutionBridge execution = new McpExecutionBridge(immediateScheduler());
        final McpToolCatalog base = McpToolCatalog.of(List.of(fixtureTool(
                "turboism.fixture.huge",
                McpOperationEffect.READ,
                true,
                execution,
                objectSchema(Map.of(), List.of()),
                objectSchema(
                        Map.of("ok", Map.of("type", "boolean"), "blob", Map.of("type", "string")),
                        List.of("ok", "blob")),
                arguments -> jsonEnvelope(Map.of("ok", true, "blob", "x".repeat(270_000))))));
        final McpToolCatalog attached = McpTransactionDomain.attach(
                base,
                AuthoringTransactionService.unavailable(),
                execution,
                catalog -> catalog,
                null,
                stateFacade(new AtomicInteger(1)));

        final List<Map<String, Object>> tooManySteps = new ArrayList<>();
        for (int i = 0; i < McpTransactionDomain.MAX_READ_BATCH_STEPS + 1; i++) {
            tooManySteps.add(Map.of("id", "s" + i, "tool", "turboism.fixture.huge", "arguments", Map.of()));
        }
        org.junit.jupiter.api.Assertions.assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> attached.call(McpTransactionDomain.TRANSACTION_READ_BATCH, Map.of("steps", tooManySteps)));

        final Map<String, Object> tooLarge = output(attached.call(
                McpTransactionDomain.TRANSACTION_READ_BATCH,
                Map.of(
                        "steps",
                        List.of(Map.of("id", "huge", "tool", "turboism.fixture.huge", "arguments", Map.of())))));
        assertFalse((Boolean) tooLarge.get("ok"));
        assertEquals("STEP_FAILED", tooLarge.get("outcome"));
        assertEquals("OUTPUT_TOO_LARGE", tooLarge.get("code"));
    }

    private static Map<String, Object> jsonEnvelope(final Map<String, Object> output) {
        return Map.of(
                "content",
                List.of(Map.of(
                        "type", "text", "text", dev.turboism.plugin.mcp.support.McpJsonSupport.stringify(output))),
                "structuredContent",
                output,
                "isError",
                Boolean.FALSE);
    }

    private static dev.turboism.plugin.mcp.transport.McpRegisteredTool fixtureTool(
            final String name,
            final McpOperationEffect effect,
            final boolean eligible,
            final McpExecutionBridge execution,
            final Map<String, Object> inputSchema,
            final Map<String, Object> outputSchema,
            final dev.turboism.plugin.mcp.transport.McpRegisteredTool.Handler handler) {
        return dev.turboism.plugin.mcp.transport.McpRegisteredTool.typed(
                Map.of(
                        "name", name,
                        "title", name,
                        "description", name,
                        "inputSchema", inputSchema,
                        "outputSchema", outputSchema),
                effect,
                dev.turboism.plugin.mcp.transport.McpExecutionAffinity.DIRECT,
                eligible,
                McpVersionSupport.unscoped(),
                execution,
                handler);
    }

    private static UiScheduler countingScheduler(final AtomicInteger dispatches) {
        return new UiScheduler() {
            @Override
            public dev.turboism.sdk.plugin.Registration runOnUiThread(final Runnable work) {
                dispatches.incrementAndGet();
                work.run();
                return () -> {};
            }

            @Override
            public dev.turboism.sdk.plugin.Registration runOnUiThreadLater(
                    final Runnable work, final java.time.Duration delay) {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static CubismFacade stateFacade(final AtomicInteger historyRevision) {
        final dev.turboism.sdk.cubism.ModelSnapshot modelSnap = new dev.turboism.sdk.cubism.ModelSnapshot(
                "model-1", "Model", List.of(), List.of(), List.of(), List.of());
        final dev.turboism.sdk.cubism.DocumentSnapshot docSnap = new dev.turboism.sdk.cubism.DocumentSnapshot(
                "doc-1", "Model", "Model.cmo3", Optional.empty(), Optional.of(modelSnap));
        return proxy(CubismFacade.class, (m, a) -> switch (m) {
            case "activeDocument", "activeModelDocument" -> Optional.of(docSnap);
            case "activeModel" -> Optional.of(modelSnap);
            case "history" ->
                proxy(
                        dev.turboism.sdk.cubism.history.CubismHistory.class,
                        (hm, ha) -> history(1, historyRevision.get(), 0, List.of()));
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static FloatSequence floats(final float... values) {
        return new FloatSequence() {
            @Override
            public int size() {
                return values.length;
            }

            @Override
            public float get(final int index) {
                return values[index];
            }
        };
    }

    private static IntSequence ints(final int... values) {
        return new IntSequence() {
            @Override
            public int size() {
                return values.length;
            }

            @Override
            public int get(final int index) {
                return values[index];
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(
            final Class<T> type, final java.util.function.BiFunction<String, Object[], Object> handler) {
        return (T) java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> {
            if (m.getDeclaringClass() == Object.class) {
                return switch (m.getName()) {
                    case "equals" -> p == a[0];
                    case "hashCode" -> System.identityHashCode(p);
                    case "toString" -> type.getSimpleName();
                    default -> throw new UnsupportedOperationException(m.getName());
                };
            }
            return handler.apply(m.getName(), a);
        });
    }

    private static final class FakeToolSource implements McpTransactionDomain.ToolSource {
        private final Map<String, McpTransactionDomain.ToolDescriptor> descriptors = new LinkedHashMap<>();
        private final Map<String, java.util.function.Function<Map<String, Object>, Map<String, Object>>> handlers =
                new LinkedHashMap<>();
        private final List<String> calls = new ArrayList<>();

        private void register(
                final String name,
                final McpOperationEffect effect,
                final boolean eligible,
                final java.util.function.Function<Map<String, Object>, Map<String, Object>> handler) {
            register(name, effect, eligible, Map.of(), Map.of(), handler);
        }

        private void register(
                final String name,
                final McpOperationEffect effect,
                final boolean eligible,
                final Map<String, Object> inputSchema,
                final Map<String, Object> outputSchema,
                final java.util.function.Function<Map<String, Object>, Map<String, Object>> handler) {
            register(name, effect, eligible, McpVersionSupport.unscoped(), inputSchema, outputSchema, handler);
        }

        private void register(
                final String name,
                final McpOperationEffect effect,
                final boolean eligible,
                final McpVersionSupport versionSupport,
                final Map<String, Object> inputSchema,
                final Map<String, Object> outputSchema,
                final java.util.function.Function<Map<String, Object>, Map<String, Object>> handler) {
            descriptors.put(
                    name,
                    new McpTransactionDomain.ToolDescriptor(
                            effect, eligible, versionSupport, inputSchema, outputSchema));
            handlers.put(name, handler);
        }

        @Override
        public Optional<McpTransactionDomain.ToolDescriptor> descriptor(final String name) {
            return Optional.ofNullable(descriptors.get(name));
        }

        @Override
        public Map<String, Object> callRaw(final String name, final Map<String, Object> arguments) {
            calls.add(name);
            return handlers.get(name).apply(arguments);
        }
    }

    private static final class RecordingAuthoringService implements AuthoringTransactionService {
        private final AtomicInteger invocations = new AtomicInteger();
        private final AtomicReference<String> label = new AtomicReference<>();

        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            invocations.incrementAndGet();
            label.set(options.label());
            final HistorySnapshot before = history(4, 8, 0, List.of());
            try {
                final T value = work.run();
                final HistorySnapshot after = history(4, 9, 1, List.of(new HistoryEntry(0, options.label(), true)));
                return AuthoringTransactionResult.committed(
                        value,
                        new AuthoringTransactionReceipt(
                                "transaction-1", options.label(), before, after, Optional.of("history-entry-1")));
            } catch (Exception failure) {
                return AuthoringTransactionResult.rolledBack(
                        new AuthoringTransactionReceipt(
                                "transaction-1", options.label(), before, before, Optional.empty()),
                        "runtime.transaction.rolled_back");
            }
        }
    }

    private static HistorySnapshot history(
            final long generation, final long revision, final int position, final List<HistoryEntry> entries) {
        return new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                generation,
                revision,
                position,
                entries,
                position > 0,
                position < entries.size());
    }

    private static Map<String, Object> objectSchema(final Map<String, Object> properties, final List<String> required) {
        return Map.of("type", "object", "properties", properties, "required", required, "additionalProperties", false);
    }

    private static UiScheduler immediateScheduler() {
        return FakeDirectUiScheduler.immediateWithUnsupportedLater();
    }

    private static Map<String, Object> envelope(final Map<String, Object> output) {
        return Map.of(
                "content",
                List.of(Map.of("type", "text", "text", "fixture")),
                "structuredContent",
                output,
                "isError",
                Boolean.FALSE);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> output(final Map<String, Object> envelope) {
        return (Map<String, Object>) envelope.get("structuredContent");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> array(final Object value) {
        return (List<Object>) value;
    }
}
