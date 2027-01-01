package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.McpServerLauncher;
import dev.turboism.plugin.mcp.domain.animation.McpAnimationDomain;
import dev.turboism.plugin.mcp.domain.animation.McpAnimationExportDomain;
import dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain;
import dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain;
import dev.turboism.plugin.mcp.domain.mesh.artmesh.McpArtMeshGeometryDomain;
import dev.turboism.plugin.mcp.domain.mesh.artpath.McpGlueDomain;
import dev.turboism.plugin.mcp.domain.mesh.atlas.McpAtlasDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpAutoFaceDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpAutoYureDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpDrawableDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpMaskDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpMirrorDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpRotate3DDomain;
import dev.turboism.plugin.mcp.domain.mesh.skinning.McpSkinningDomain;
import dev.turboism.plugin.mcp.domain.mesh.texture.McpTextureDomain;
import dev.turboism.plugin.mcp.domain.session.McpProductionDomainCatalog;
import dev.turboism.plugin.mcp.domain.session.command.McpHistoryCommandDomain;
import dev.turboism.plugin.mcp.domain.session.document.McpPsdRoundTripDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpEffectParameterGroupsDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterControllerDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterInterpolationDomain;
import dev.turboism.plugin.mcp.domain.session.reference.McpModelTemplateDomain;
import dev.turboism.plugin.mcp.domain.validation.McpValidationDomain;
import dev.turboism.plugin.mcp.domain.visual.McpPoseGridDomain;
import dev.turboism.plugin.mcp.domain.visual.McpRenderDomain;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.transport.McpAccessToken;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpHttpServer;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.json.Json;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies broad MCP transaction eligibility invariants and multi-domain transaction commit/rollback. */
final class McpMultiDomainTransactionTest {

    private static final Set<String> ELIGIBLE_EFFECTS = Set.of("READ", "UNDOABLE_WRITE");
    private static final Set<String> ELIGIBLE_AFFINITIES = Set.of("UI_THREAD", "DIRECT");
    private static final Set<String> INELIGIBLE_EFFECTS =
            Set.of("EXTERNAL_SIDE_EFFECT", "HISTORY_CONTROL", "TRANSACTION_CONTROL");
    private static final Set<String> NON_JOINING_OR_INEXACT_TOOLS = Set.of(
            McpArtMeshGeometryDomain.APPLY_DECLARATIVE,
            McpMaskDomain.IMPORT_PSD,
            McpModelTemplateDomain.APPLY,
            McpPoseGridDomain.SCAN,
            McpSkinningDomain.APPLY,
            McpSkinningDomain.APPLY_FROM_DEFORM_PATH,
            McpSkinningDomain.APPLY_MULTI,
            McpAnimationDomain.READ,
            McpAnimationDomain.SCENE_WRITE,
            McpAnimationDomain.KEYFRAME_WRITE,
            McpAnimationDomain.KEYFRAME_BATCH_WRITE,
            McpAnimationDomain.SELECTION_RETIME,
            McpAnimationDomain.KEYFRAME_PASTE,
            McpAnimationDomain.LOOP_PHASE_OFFSET,
            McpAnimationDomain.BAKE,
            McpAnimationDomain.FORM_READ,
            McpAnimationDomain.FORM_WRITE,
            McpAnimationExportDomain.PLAN,
            McpAnimationExportDomain.MEDIA_PLAN,
            McpAnimationExportDomain.COLLECTED_PLAN,
            McpPsdRoundTripDomain.REPLACE,
            McpMirrorDomain.INSPECT,
            McpMirrorDomain.ART_MESH_READ,
            McpAuthoringIntentDomain.COMPILE,
            McpTransactionDomain.TRANSACTION_READ_BATCH);

    @TempDir
    Path temporaryDirectory;

    @Test
    void everySynchronousReadAndUndoableWriteToolIsTransactionEligibleWithExactOutputSchema() throws Exception {
        final FakeReadServices reads = new FakeReadServices();
        final McpServerLauncher.Dependencies deps = new McpServerLauncher.Dependencies(
                new CapturingLogger(),
                new MutableObjects(),
                reads.hierarchy,
                reads.selection,
                reads.read,
                reads.clipMasks,
                FakeDirectUiScheduler.immediateWithUnsupportedLater(),
                temporaryDirectory,
                0,
                1000);

        try (McpHttpServer server = McpServerLauncher.start(deps)) {
            final String token = Files.readString(
                            temporaryDirectory.resolve(McpAccessToken.FILE_NAME), StandardCharsets.UTF_8)
                    .strip();
            final String session = initializeSession(server.endpoint(), token);
            final Map<String, Object> capabilities =
                    callTool(server.endpoint(), token, session, McpCapabilitiesDomain.CAPABILITIES_READ, Map.of());
            assertEquals(true, capabilities.get("ok"), capabilities.toString());

            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> operations = (List<Map<String, Object>>) capabilities.get("operations");
            assertFalse(operations.isEmpty(), "expected registered MCP tools");

            int eligibleCount = 0;
            int ineligibleCount = 0;
            final Map<String, Map<String, Object>> byName = new LinkedHashMap<>();
            for (Map<String, Object> operation : operations) {
                final String name = (String) operation.get("name");
                final String effect = (String) operation.get("effect");
                final String affinity = (String) operation.get("affinity");
                final boolean eligible = Boolean.TRUE.equals(operation.get("transactionEligible"));
                byName.put(name, operation);

                if (operation.get("operations") instanceof List<?> nestedOps && !nestedOps.isEmpty()) {
                    boolean anyAvailableEligible = false;
                    for (Object rawNested : nestedOps) {
                        @SuppressWarnings("unchecked")
                        final Map<String, Object> nested = (Map<String, Object>) rawNested;
                        if ("AVAILABLE".equals(nested.get("availability"))) {
                            final boolean nestedEligible = Boolean.TRUE.equals(nested.get("transactionEligible"));
                            if (!eligible) {
                                assertFalse(
                                        nestedEligible,
                                        "Non-eligible tool must not declare transaction-eligible operation: "
                                                + name
                                                + "/"
                                                + nested.get("operation"));
                            } else if (nestedEligible) {
                                anyAvailableEligible = true;
                            }
                        }
                    }
                    if (eligible) {
                        assertTrue(
                                anyAvailableEligible,
                                "Transaction-eligible tool must declare at least one eligible available operation: "
                                        + name);
                    }
                }

                if (INELIGIBLE_EFFECTS.contains(effect)
                        || "COMPLETION_STAGE".equals(affinity)
                        || NON_JOINING_OR_INEXACT_TOOLS.contains(name)) {
                    assertFalse(
                            eligible,
                            "Non-transactional or non-joining tool must remain transactionEligible=false: "
                                    + name
                                    + " ("
                                    + effect
                                    + "/"
                                    + affinity
                                    + ")");
                    ineligibleCount++;
                } else if (ELIGIBLE_EFFECTS.contains(effect) && "UI_THREAD".equals(affinity)) {
                    assertTrue(eligible, "UI_THREAD " + effect + " tool must be transaction-eligible: " + name);
                    eligibleCount++;
                } else if (eligible) {
                    assertTrue(
                            ELIGIBLE_EFFECTS.contains(effect) && ELIGIBLE_AFFINITIES.contains(affinity),
                            "Only synchronous READ/UNDOABLE_WRITE tools may be transaction-eligible: " + name);
                    eligibleCount++;
                }
            }
            for (String expectedEligible : List.of(
                    McpProductionDomainCatalog.READ,
                    McpProductionDomainCatalog.WRITE,
                    McpParameterDomain.PARAMETERS_WRITE,
                    McpParameterDomain.BINDINGS_WRITE,
                    McpDrawableDomain.READ,
                    McpDrawableDomain.WRITE,
                    McpPsdRoundTripDomain.STATUS,
                    McpGlueDomain.GLUES_READ,
                    McpGlueDomain.GLUES_WRITE,
                    McpTextureDomain.TEXTURES_READ,
                    McpTextureDomain.TEXTURES_WRITE,
                    McpAtlasDomain.APPLY,
                    McpPhysicsDomain.READ,
                    McpPhysicsDomain.APPLY,
                    McpValidationDomain.CHECK,
                    McpHistoryCommandDomain.HISTORY_READ,
                    McpFileGrantDomain.STATUS,
                    McpRenderDomain.CAPTURE,
                    McpAutoYureDomain.APPLY,
                    McpEffectParameterGroupsDomain.APPLY,
                    McpMotionSyncDomain.APPLY,
                    McpRotate3DDomain.APPLY,
                    McpParameterControllerDomain.APPLY,
                    McpAutoFaceDomain.APPLY,
                    McpParameterDomain.PARAMETERS_UPDATE_DEFINITION,
                    McpMirrorDomain.WARP,
                    McpMirrorDomain.APPLY)) {
                final Map<String, Object> op = byName.get(expectedEligible);
                assertTrue(
                        op != null && Boolean.TRUE.equals(op.get("transactionEligible")),
                        "Expected opted-in tool to be transactionEligible=true: " + expectedEligible);
            }
            for (String expectedIneligible : List.of(
                    McpPsdRoundTripDomain.EXPORT,
                    McpPsdRoundTripDomain.REPLACE,
                    McpPsdRoundTripDomain.RELEASE,
                    McpDrawableDomain.SELECT,
                    McpHistoryCommandDomain.HISTORY_UNDO,
                    McpHistoryCommandDomain.HISTORY_REDO,
                    McpTransactionDomain.TRANSACTION_EXECUTE)) {
                final Map<String, Object> op = byName.get(expectedIneligible);
                assertTrue(
                        op != null && Boolean.FALSE.equals(op.get("transactionEligible")),
                        "Expected control tool to remain transactionEligible=false: " + expectedIneligible);
            }
            assertEquals(
                    "cubism.editor-model.physics.write",
                    byName.get(McpPhysicsDomain.APPLY).get("providerCapabilityId"));
            assertEquals(
                    "cubism.editor-model.art-mesh.parameter-interpolation.read",
                    byName.get(McpParameterInterpolationDomain.READ).get("providerCapabilityId"));
            assertTrue(eligibleCount >= 40, "Expected broad opt-in across MCP domains, got " + eligibleCount);

            // Verify per-operation transaction eligibility on mixed-operation apply tools:
            // motion_sync.apply bake and parameter_controller.apply preview_bake remain non-transactional.
            assertNestedOperationEligibility(byName.get(McpMotionSyncDomain.APPLY), "replace", true);
            assertNestedOperationEligibility(byName.get(McpMotionSyncDomain.APPLY), "bake", false);
            assertNestedOperationEligibility(
                    byName.get(McpParameterControllerDomain.APPLY),
                    McpParameterControllerDomain.OP_UPSERT_CONTROLLER,
                    true);
            assertNestedOperationEligibility(
                    byName.get(McpParameterControllerDomain.APPLY),
                    McpParameterControllerDomain.OP_CONVERT_TO_LINE,
                    true);
            assertNestedOperationEligibility(
                    byName.get(McpParameterControllerDomain.APPLY), McpParameterControllerDomain.OP_SPLIT_LINE, true);
            assertNestedOperationEligibility(
                    byName.get(McpParameterControllerDomain.APPLY),
                    McpParameterControllerDomain.OP_REVERSE_LINE_DIRECTION,
                    true);
            assertNestedOperationEligibility(
                    byName.get(McpParameterControllerDomain.APPLY),
                    McpParameterControllerDomain.OP_SET_CALCULATION_ORDER,
                    true);
            assertNestedOperationEligibility(
                    byName.get(McpParameterControllerDomain.APPLY),
                    McpParameterControllerDomain.OP_PREVIEW_BAKE,
                    false);
            assertNestedOperationEligibility(
                    byName.get(McpRotate3DDomain.APPLY), McpRotate3DDomain.OP_APPLY_BINDING, true);
            assertNestedOperationEligibility(
                    byName.get(McpRotate3DDomain.APPLY), McpRotate3DDomain.OP_REMOVE_BINDING, true);
            assertNestedOperationEligibility(
                    byName.get(McpAutoFaceDomain.APPLY), McpAutoFaceDomain.OP_GENERATE_DEFORMERS, true);
            assertNestedOperationEligibility(
                    byName.get(McpAutoFaceDomain.APPLY), McpAutoFaceDomain.OP_GENERATE_MOTION, true);
            assertTrue(ineligibleCount >= 5, "Expected control/external tools to remain ineligible");
        }
    }

    @Test
    void transactionExecuteRejectsAtlasApplyAndLeavesUndoHistoryUntouched() throws Exception {
        final FakeReadServices reads = new FakeReadServices();
        final McpServerLauncher.Dependencies deps = new McpServerLauncher.Dependencies(
                new CapturingLogger(),
                new MutableObjects(),
                reads.hierarchy,
                reads.selection,
                reads.read,
                reads.clipMasks,
                FakeDirectUiScheduler.immediateWithUnsupportedLater(),
                temporaryDirectory,
                0,
                1000);

        try (McpHttpServer server = McpServerLauncher.start(deps)) {
            final String token = Files.readString(
                            temporaryDirectory.resolve(McpAccessToken.FILE_NAME), StandardCharsets.UTF_8)
                    .strip();
            final String session = initializeSession(server.endpoint(), token);
            final Map<String, Object> historyBefore =
                    callTool(server.endpoint(), token, session, McpHistoryCommandDomain.HISTORY_READ, Map.of());
            final Map<String, Object> result = callTool(
                    server.endpoint(),
                    token,
                    session,
                    McpTransactionDomain.TRANSACTION_EXECUTE,
                    Map.of(
                            "label",
                            "atlas-in-tx",
                            "steps",
                            List.of(Map.of("id", "step1", "tool", McpAtlasDomain.APPLY, "arguments", Map.of()))));
            assertEquals(Boolean.FALSE, result.get("ok"), result.toString());
            assertEquals("REJECTED_REQUEST", result.get("outcome"), result.toString());
            assertEquals("mcp.transaction.input_schema_mismatch", result.get("diagnosticId"), result.toString());
            final Map<String, Object> historyAfter =
                    callTool(server.endpoint(), token, session, McpHistoryCommandDomain.HISTORY_READ, Map.of());
            assertEquals(
                    historyBefore, historyAfter, "Rejected atlas.apply transaction must leave Undo history untouched");
        }
    }

    @Test
    void registeredToolRejectsParityAndCapabilitySuffixMismatches() {
        final McpExecutionBridge bridge = new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
        final List<String> versions = List.of("5.3.05");

        // Top-level true vs OperationSupport false
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> McpRegisteredTool.typed(
                        minimalDef("turboism.test.mismatch_true_false"),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.physics.write",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "op",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        false,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        versions,
                                        "Mismatch test."))),
                        bridge,
                        args -> Map.of("ok", true)));

        // Top-level false vs OperationSupport true
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> McpRegisteredTool.typed(
                        minimalDef("turboism.test.mismatch_false_true"),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.physics.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "op",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Mismatch test."))),
                        bridge,
                        args -> Map.of("ok", true)));

        // READ effect with .write provider capability suffix
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> McpRegisteredTool.typed(
                        minimalDef("turboism.test.read_with_write_cap"),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.art-mesh.parameter-interpolation.write",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "op",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Suffix mismatch test."))),
                        bridge,
                        args -> Map.of("ok", true)));

        // UNDOABLE_WRITE effect with .read provider capability suffix
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> McpRegisteredTool.typed(
                        minimalDef("turboism.test.write_with_read_cap"),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.physics.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "op",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        true,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        versions,
                                        "Suffix mismatch test."))),
                        bridge,
                        args -> Map.of("ok", true)));
    }

    @Test
    void transactionDomainRejectsStepWhenOperationSupportIsNotTransactionEligible() {
        final List<String> versions = List.of("5.3.05");
        final Map<String, Object> def = minimalDef("turboism.test.synthetic_mismatch");
        @SuppressWarnings("unchecked")
        final McpTransactionDomain.ToolDescriptor mismatchedDescriptor = new McpTransactionDomain.ToolDescriptor(
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                McpVersionSupport.exact(
                        "cubism.editor-model.physics.write",
                        versions,
                        List.of(McpVersionSupport.OperationSupport.available(
                                "op",
                                McpOperationEffect.UNDOABLE_WRITE,
                                false,
                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                versions,
                                "Non-joining operation."))),
                (Map<String, Object>) def.get("inputSchema"),
                (Map<String, Object>) def.get("outputSchema"));
        final McpTransactionDomain.ToolSource source = new McpTransactionDomain.ToolSource() {
            @Override
            public java.util.Optional<McpTransactionDomain.ToolDescriptor> descriptor(final String name) {
                return "turboism.test.synthetic_mismatch".equals(name)
                        ? java.util.Optional.of(mismatchedDescriptor)
                        : java.util.Optional.empty();
            }

            @Override
            public Map<String, Object> callRaw(final String name, final Map<String, Object> arguments) {
                throw new AssertionError("Ineligible step must not execute");
            }
        };
        final AtomicInteger executeCalls = new AtomicInteger();
        final AuthoringTransactionService txService = new AuthoringTransactionService() {
            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> action) {
                executeCalls.incrementAndGet();
                throw new AssertionError("Transaction must not begin when step parsing rejects");
            }
        };
        final McpTransactionDomain domain = new McpTransactionDomain(source, txService);
        final Map<String, Object> envelope = domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "reject-mismatch",
                        "steps",
                        List.of(Map.of(
                                "id", "s1", "tool", "turboism.test.synthetic_mismatch", "arguments", Map.of()))));
        @SuppressWarnings("unchecked")
        final Map<String, Object> structured = (Map<String, Object>) envelope.get("structuredContent");
        assertEquals(Boolean.FALSE, structured.get("ok"));
        assertEquals("REJECTED_REQUEST", structured.get("outcome"));
        assertEquals("mcp.transaction.tool_not_eligible", structured.get("diagnosticId"));
        assertEquals(0, executeCalls.get());
    }

    @Test
    void multiDomainTransactionCommitsAsSingleUndoEntryAndRollsBackOnStepFailure() {
        final AtomicInteger textureCounter = new AtomicInteger(0);
        final AtomicInteger glueCounter = new AtomicInteger(0);
        final AtomicInteger committedEntries = new AtomicInteger(0);
        final AtomicInteger rolledBackTransactions = new AtomicInteger(0);

        final McpExecutionBridge bridge = new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
        final List<McpRegisteredTool> registered = List.of(
                McpRegisteredTool.typed(
                        minimalDef("turboism.glues.write"),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.unscoped(),
                        bridge,
                        args -> {
                            final int delta = ((Number) args.get("delta")).intValue();
                            final int next = glueCounter.addAndGet(delta);
                            return McpWriteResults.envelope(Map.of("ok", true, "value", next));
                        }),
                McpRegisteredTool.typed(
                        minimalDef("turboism.textures.write"),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.unscoped(),
                        bridge,
                        args -> {
                            if (Boolean.TRUE.equals(args.get("fail"))) {
                                return McpWriteResults.envelope(
                                        Map.of("ok", false, "error", "TEXTURE_FAILED", "message", "simulated failure"));
                            }
                            final int delta = ((Number) args.get("delta")).intValue();
                            final int next = textureCounter.addAndGet(delta);
                            return McpWriteResults.envelope(Map.of("ok", true, "value", next));
                        }),
                McpRegisteredTool.typed(
                        minimalDef("turboism.physics.read"),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.unscoped(),
                        bridge,
                        args -> McpWriteResults.envelope(
                                Map.of("ok", true, "value", glueCounter.get() + textureCounter.get()))));

        final McpToolCatalog catalog = McpToolCatalog.of(registered);
        final AuthoringTransactionService txService = new AuthoringTransactionService() {
            private final List<HistoryEntry> undoEntries = new ArrayList<>();

            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                final int savedGlue = glueCounter.get();
                final int savedTexture = textureCounter.get();
                final HistorySnapshot before = snapshot(undoEntries);
                try {
                    final T value = work.run();
                    undoEntries.add(new HistoryEntry(undoEntries.size(), options.label(), true));
                    committedEntries.incrementAndGet();
                    final HistorySnapshot after = snapshot(undoEntries);
                    final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                            "tx-" + committedEntries.get(),
                            options.label(),
                            before,
                            after,
                            Optional.of("entry-" + committedEntries.get()));
                    return AuthoringTransactionResult.committed(value, receipt);
                } catch (Exception failure) {
                    glueCounter.set(savedGlue);
                    textureCounter.set(savedTexture);
                    rolledBackTransactions.incrementAndGet();
                    final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                            "tx-rollback-" + rolledBackTransactions.get(),
                            options.label(),
                            before,
                            before,
                            Optional.empty());
                    return AuthoringTransactionResult.rolledBack(receipt, "runtime.transaction.rolled_back");
                }
            }
        };

        final McpTransactionDomain domain = new McpTransactionDomain(catalog, txService);

        // 1. Multi-domain commit across glues + textures + physics read produces 1 Undo entry.
        final Map<String, Object> committed = structured(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Multi-domain rig update",
                        "steps",
                        List.of(
                                Map.of("id", "s1", "tool", "turboism.glues.write", "arguments", Map.of("delta", 3)),
                                Map.of("id", "s2", "tool", "turboism.textures.write", "arguments", Map.of("delta", 5)),
                                Map.of("id", "s3", "tool", "turboism.physics.read", "arguments", Map.of())))));
        assertEquals(true, committed.get("ok"), committed.toString());
        assertEquals(3, glueCounter.get());
        assertEquals(5, textureCounter.get());
        assertEquals(1, committedEntries.get());
        assertEquals(0, rolledBackTransactions.get());

        // 2. Step failure on second domain rolls back first domain's write cleanly.
        final Map<String, Object> rolledBack = structured(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Failing multi-domain update",
                        "steps",
                        List.of(
                                Map.of("id", "s1", "tool", "turboism.glues.write", "arguments", Map.of("delta", 10)),
                                Map.of(
                                        "id",
                                        "s2",
                                        "tool",
                                        "turboism.textures.write",
                                        "arguments",
                                        Map.of("delta", 20, "fail", true))))));
        assertEquals(false, rolledBack.get("ok"), rolledBack.toString());
        assertEquals(3, glueCounter.get(), "Earlier glue mutation must roll back on later texture step failure");
        assertEquals(5, textureCounter.get());
        assertEquals(1, committedEntries.get(), "Failed multi-domain transaction must not add an Undo entry");
        assertEquals(1, rolledBackTransactions.get());
    }

    @Test
    void migratedModelObjectParameterAndBindingWritesJoinTransactionWhileUpdateDefinitionIsRejected() {
        final AtomicInteger modelObjectWrites = new AtomicInteger(0);
        final AtomicInteger parameterWrites = new AtomicInteger(0);
        final AtomicInteger bindingWrites = new AtomicInteger(0);
        final AtomicInteger committedEntries = new AtomicInteger(0);
        final AtomicInteger rolledBackTransactions = new AtomicInteger(0);

        final McpExecutionBridge bridge = new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
        final List<McpRegisteredTool> registered = List.of(
                McpRegisteredTool.typed(
                        minimalDef(McpProductionDomainCatalog.WRITE),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.unscoped(),
                        bridge,
                        args -> McpWriteResults.envelope(
                                Map.of("ok", true, "value", modelObjectWrites.incrementAndGet()))),
                McpRegisteredTool.typed(
                        minimalDef(McpParameterDomain.PARAMETERS_WRITE),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.unscoped(),
                        bridge,
                        args -> McpWriteResults.envelope(
                                Map.of("ok", true, "value", parameterWrites.incrementAndGet()))),
                McpRegisteredTool.typed(
                        minimalDef(McpParameterDomain.BINDINGS_WRITE),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.unscoped(),
                        bridge,
                        args -> {
                            if (Boolean.TRUE.equals(args.get("fail"))) {
                                return McpWriteResults.envelope(
                                        Map.of("ok", false, "error", "BINDING_FAILED", "message", "simulated failure"));
                            }
                            return McpWriteResults.envelope(
                                    Map.of("ok", true, "value", bindingWrites.incrementAndGet()));
                        }),
                McpRegisteredTool.typed(
                        minimalDef(McpParameterDomain.PARAMETERS_UPDATE_DEFINITION),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.unscoped(),
                        bridge,
                        args -> McpWriteResults.envelope(Map.of("ok", true, "value", 1))));

        final McpToolCatalog catalog = McpToolCatalog.of(registered);
        final AuthoringTransactionService txService = new AuthoringTransactionService() {
            private final List<HistoryEntry> undoEntries = new ArrayList<>();

            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                final int savedModel = modelObjectWrites.get();
                final int savedParam = parameterWrites.get();
                final int savedBinding = bindingWrites.get();
                final HistorySnapshot before = snapshot(undoEntries);
                try {
                    final T value = work.run();
                    undoEntries.add(new HistoryEntry(undoEntries.size(), options.label(), true));
                    committedEntries.incrementAndGet();
                    final HistorySnapshot after = snapshot(undoEntries);
                    final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                            "tx-" + committedEntries.get(),
                            options.label(),
                            before,
                            after,
                            Optional.of("entry-" + committedEntries.get()));
                    return AuthoringTransactionResult.committed(value, receipt);
                } catch (Exception failure) {
                    modelObjectWrites.set(savedModel);
                    parameterWrites.set(savedParam);
                    bindingWrites.set(savedBinding);
                    rolledBackTransactions.incrementAndGet();
                    final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                            "tx-rollback-" + rolledBackTransactions.get(),
                            options.label(),
                            before,
                            before,
                            Optional.empty());
                    return AuthoringTransactionResult.rolledBack(receipt, "runtime.transaction.rolled_back");
                }
            }
        };

        final McpTransactionDomain domain = new McpTransactionDomain(catalog, txService);

        // 1. model_objects.write + parameters.write + parameter_bindings.write commit as a single Undo entry.
        final Map<String, Object> committed = structured(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Create object, parameter, and binding",
                        "steps",
                        List.of(
                                Map.of("id", "s1", "tool", McpProductionDomainCatalog.WRITE, "arguments", Map.of()),
                                Map.of("id", "s2", "tool", McpParameterDomain.PARAMETERS_WRITE, "arguments", Map.of()),
                                Map.of(
                                        "id",
                                        "s3",
                                        "tool",
                                        McpParameterDomain.BINDINGS_WRITE,
                                        "arguments",
                                        Map.of())))));
        assertEquals(true, committed.get("ok"), committed.toString());
        assertEquals(1, modelObjectWrites.get());
        assertEquals(1, parameterWrites.get());
        assertEquals(1, bindingWrites.get());
        assertEquals(1, committedEntries.get());

        // 2. Failure on final binding step rolls back earlier model_objects and parameters writes.
        final Map<String, Object> rolledBack = structured(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Failing cross-domain rig write",
                        "steps",
                        List.of(
                                Map.of("id", "s1", "tool", McpProductionDomainCatalog.WRITE, "arguments", Map.of()),
                                Map.of("id", "s2", "tool", McpParameterDomain.PARAMETERS_WRITE, "arguments", Map.of()),
                                Map.of(
                                        "id",
                                        "s3",
                                        "tool",
                                        McpParameterDomain.BINDINGS_WRITE,
                                        "arguments",
                                        Map.of("fail", true))))));
        assertEquals(false, rolledBack.get("ok"), rolledBack.toString());
        assertEquals(1, modelObjectWrites.get());
        assertEquals(1, parameterWrites.get());
        assertEquals(1, bindingWrites.get());
        assertEquals(1, committedEntries.get());
        assertEquals(1, rolledBackTransactions.get());

        // 3. Standalone non-joining parameters.update_definition is rejected before execution.
        final Map<String, Object> rejected = structured(domain.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Attempt non-joining update_definition",
                        "steps",
                        List.of(Map.of(
                                "id",
                                "s1",
                                "tool",
                                McpParameterDomain.PARAMETERS_UPDATE_DEFINITION,
                                "arguments",
                                Map.of())))));
        assertEquals(false, rejected.get("ok"), rejected.toString());
        assertEquals("mcp.transaction.tool_not_eligible", rejected.get("diagnosticId"));
        assertEquals(1, committedEntries.get());
    }

    private static Map<String, Object> minimalDef(final String name) {
        return Map.of(
                "name", name,
                "title", name,
                "description", name,
                "inputSchema", Map.of("type", "object", "properties", Map.of(), "additionalProperties", true),
                "outputSchema",
                        Map.of(
                                "oneOf",
                                List.of(
                                        Map.of(
                                                "type",
                                                "object",
                                                "properties",
                                                Map.of(
                                                        "ok", Map.of("const", true),
                                                        "value", Map.of("type", "integer")),
                                                "required",
                                                List.of("ok", "value"),
                                                "additionalProperties",
                                                false),
                                        Map.of(
                                                "type",
                                                "object",
                                                "properties",
                                                Map.of(
                                                        "ok", Map.of("const", false),
                                                        "error", Map.of("type", "string"),
                                                        "message", Map.of("type", "string")),
                                                "required",
                                                List.of("ok", "error", "message"),
                                                "additionalProperties",
                                                false))));
    }

    private static HistorySnapshot snapshot(final List<HistoryEntry> entries) {
        final int pos = entries.size();
        return new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE, 1L, pos, pos, List.copyOf(entries), pos > 0, false);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> structured(final Map<String, Object> envelope) {
        return (Map<String, Object>) envelope.get("structuredContent");
    }

    private static String initializeSession(final URI endpoint, final String token)
            throws IOException, InterruptedException {
        final Map<String, Object> request = new LinkedHashMap<>();
        request.put("jsonrpc", "2.0");
        request.put("id", 1);
        request.put("method", "initialize");
        request.put(
                "params",
                Map.of(
                        "protocolVersion", "2025-11-25",
                        "capabilities", Map.of(),
                        "clientInfo", Map.of("name", "test", "version", "1.0")));
        final HttpResponse<String> response = post(endpoint, token, null, request);
        assertEquals(200, response.statusCode(), response.body());
        final String session = response.headers().firstValue("MCP-Session-Id").orElseThrow();
        final HttpResponse<String> initialized = post(
                endpoint,
                token,
                session,
                Map.of("jsonrpc", "2.0", "method", "notifications/initialized", "params", Map.of()));
        assertEquals(202, initialized.statusCode(), initialized.body());
        return session;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> callTool(
            final URI endpoint,
            final String token,
            final String session,
            final String tool,
            final Map<String, Object> arguments)
            throws IOException, InterruptedException {
        final Map<String, Object> request = new LinkedHashMap<>();
        request.put("jsonrpc", "2.0");
        request.put("id", 2);
        request.put("method", "tools/call");
        request.put("params", Map.of("name", tool, "arguments", arguments));
        final HttpResponse<String> response = post(endpoint, token, session, request);
        assertEquals(200, response.statusCode(), response.body());
        final Map<String, ?> parsed = Json.parseObject(response.body());
        final Map<String, Object> result = (Map<String, Object>) parsed.get("result");
        return (Map<String, Object>) result.get("structuredContent");
    }

    private static HttpResponse<String> post(
            final URI endpoint, final String token, final String session, final Map<String, Object> body)
            throws IOException, InterruptedException {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("Authorization", "Bearer " + token)
                .header("MCP-Protocol-Version", "2025-11-25")
                .POST(HttpRequest.BodyPublishers.ofString(Json.stringify(body), StandardCharsets.UTF_8));
        if (session != null) {
            builder.header("MCP-Session-Id", session);
        }
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @SuppressWarnings("unchecked")
    private static void assertNestedOperationEligibility(
            final Map<String, Object> tool, final String operationName, final boolean expectedEligible) {
        assertTrue(tool != null, "Missing tool descriptor for operation " + operationName);
        final List<Map<String, Object>> nested = (List<Map<String, Object>>) tool.get("operations");
        assertTrue(nested != null && !nested.isEmpty(), "Missing nested operations on " + tool.get("name"));
        final Map<String, Object> match = nested.stream()
                .filter(op -> operationName.equals(op.get("operation")))
                .findFirst()
                .orElseThrow(() ->
                        new AssertionError("Missing nested operation " + operationName + " on " + tool.get("name")));
        assertEquals(
                expectedEligible,
                Boolean.TRUE.equals(match.get("transactionEligible")),
                "Unexpected transactionEligible for " + tool.get("name") + "/" + operationName);
    }
}
