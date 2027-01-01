package dev.turboism.plugin.mcp.domain.session.draft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain;
import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpAutoYureDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpMirrorDomain;
import dev.turboism.plugin.mcp.domain.mesh.texture.McpTextureDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpEffectParameterGroupsDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterDomain;
import dev.turboism.plugin.mcp.domain.visual.McpCaptureCompareDomain;
import dev.turboism.plugin.mcp.domain.visual.McpCaptureStore;
import dev.turboism.plugin.mcp.domain.visual.McpVisualInspectDomain;
import dev.turboism.plugin.mcp.geometry.pose.McpPreCommitGeometryGate;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.transport.McpProtocol;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.plugin.mcp.transport.McpSessionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ParameterSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

final class McpDraftDomainTest {

    @Test
    @SuppressWarnings("unchecked")
    void previewAndPublishSchemasExposeSharedReceiptAndExecutedStepContracts() {
        final FakeCubismFacade cubism = new FakeCubismFacade("doc-1", "model-1", 1, 4);
        final FakeToolSource tools = new FakeToolSource();
        final FakeTransactionService transactions = new FakeTransactionService(cubism);
        final McpDraftDomain domain =
                new McpDraftDomain(tools, transactions, cubism, new McpDraftStore(), new McpAuthoringSnapshotStore());
        final McpToolCatalog catalog = domain.tools(new dev.turboism.plugin.mcp.transport.McpExecutionBridge(
                dev.turboism.test.ui.FakeDirectUiScheduler.immediateWithUnsupportedLater()));

        final Map<String, Map<String, Object>> byName = catalog.definitions().stream()
                .collect(java.util.stream.Collectors.toMap(def -> (String) def.get("name"), def -> def));

        final Map<String, Object> previewOut =
                (Map<String, Object>) byName.get(McpDraftDomain.DRAFT_PREVIEW).get("outputSchema");
        assertEquals(List.of("ok"), previewOut.get("required"));
        assertEquals(Boolean.FALSE, previewOut.get("additionalProperties"));
        final Map<String, Object> previewProps = (Map<String, Object>) previewOut.get("properties");
        assertEquals(McpTransactionDomain.receiptOutputSchema(), previewProps.get("receipt"));
        assertEquals(
                McpTransactionDomain.executedStepOutputSchema(),
                ((Map<String, Object>) previewProps.get("stagedSteps")).get("items"));
        assertEquals(
                McpTransactionDomain.executedStepOutputSchema(),
                ((Map<String, Object>) previewProps.get("readSteps")).get("items"));

        final Map<String, Object> publishOut =
                (Map<String, Object>) byName.get(McpDraftDomain.DRAFT_PUBLISH).get("outputSchema");
        assertEquals(List.of("ok", "outcome", "steps"), publishOut.get("required"));
        assertEquals(Boolean.FALSE, publishOut.get("additionalProperties"));
        final Map<String, Object> publishProps = (Map<String, Object>) publishOut.get("properties");
        assertEquals(McpTransactionDomain.receiptOutputSchema(), publishProps.get("receipt"));
        assertEquals(
                McpTransactionDomain.executedStepOutputSchema(),
                ((Map<String, Object>) publishProps.get("steps")).get("items"));
    }

    @Test
    void multiTurnStagePreviewAndCancelRecordsZeroUndoEntries() {
        final FakeCubismFacade cubism = new FakeCubismFacade("doc-1", "model-1", 1, 4);
        final FakeToolSource tools = new FakeToolSource();
        registerStandardTools(tools);
        final FakeTransactionService transactions = new FakeTransactionService(cubism);
        final McpDraftStore store = new McpDraftStore();
        final McpDraftDomain domain =
                new McpDraftDomain(tools, transactions, cubism, store, new McpAuthoringSnapshotStore());

        final Map<String, Object> created = McpRequestRegistry.inSession(
                "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_CREATE, Map.of("label", "Trial Rig"))));
        assertEquals(true, created.get("ok"), created.toString());
        final String draftId = (String) created.get("draftId");
        assertEquals(1L, created.get("draftSequence"));

        // Turn 1: stage a read + parameter write
        final Map<String, Object> stage1 = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_STAGE,
                        Map.of(
                                "draftId",
                                draftId,
                                "steps",
                                List.of(
                                        Map.of(
                                                "id", "read_param",
                                                "tool", "turboism.fixture.read",
                                                "arguments", Map.of()),
                                        Map.of(
                                                "id",
                                                "set_angle",
                                                "tool",
                                                McpParameterDomain.PARAMETERS_WRITE,
                                                "arguments",
                                                Map.of(
                                                        "operations",
                                                        List.of(Map.of(
                                                                "operation", "set_value",
                                                                "parameterId", "ParamAngleX",
                                                                "value", 15.0)))))))));
        assertEquals(true, stage1.get("ok"), stage1.toString());
        assertEquals(2, stage1.get("totalSteps"));

        // Turn 2: stage a second parameter write chained on the same parameter + cross-turn $ref
        final Map<String, Object> stage2 = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_STAGE,
                        Map.of(
                                "draftId",
                                draftId,
                                "steps",
                                List.of(Map.of(
                                        "id",
                                        "set_angle_2",
                                        "tool",
                                        McpParameterDomain.PARAMETERS_WRITE,
                                        "arguments",
                                        Map.of(
                                                "operations",
                                                List.of(Map.of(
                                                        "operation",
                                                        "set_value",
                                                        "parameterId",
                                                        Map.of(
                                                                "$ref",
                                                                Map.of(
                                                                        "step", "read_param",
                                                                        "pointer", "/parameterId")),
                                                        "value",
                                                        25.0)))))))));
        assertEquals(true, stage2.get("ok"), stage2.toString());
        assertEquals(3, stage2.get("totalSteps"));

        // Preview computes non-mutating diffs with zero tool executions and zero Undo entries
        final Map<String, Object> preview = McpRequestRegistry.inSession(
                "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_PREVIEW, Map.of("draftId", draftId))));
        assertEquals(true, preview.get("ok"), preview.toString());
        assertEquals(false, preview.get("stale"));
        final Map<String, Object> summary = object(preview.get("summary"));
        assertEquals(3, summary.get("totalSteps"));
        assertEquals(1, summary.get("readSteps"));
        assertEquals(2, summary.get("writeSteps"));
        assertEquals(1, summary.get("estimatedUndoEntries"));
        assertEquals("STRUCTURAL_NON_MUTATING", summary.get("previewMode"));

        final List<Object> previewSteps = array(preview.get("steps"));
        final Map<String, Object> firstWritePreview = object(previewSteps.get(1));
        final Map<String, Object> firstChange =
                object(array(firstWritePreview.get("changes")).get(0));
        assertEquals(0.0, object(firstChange.get("before")).get("value"));
        assertEquals(15.0, object(firstChange.get("expectedAfter")).get("value"));

        assertEquals(0, transactions.executions.get());
        assertEquals(0, tools.calls.size());
        assertEquals(4L, cubism.revision.get());

        // Cancel discards draft with zero Undo entries
        final Map<String, Object> cancelled = McpRequestRegistry.inSession(
                "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_CANCEL, Map.of("draftId", draftId))));
        assertEquals(true, cancelled.get("ok"), cancelled.toString());
        assertEquals(true, cancelled.get("cancelled"));
        assertEquals(3, cancelled.get("discardedSteps"));
        assertEquals(0, transactions.executions.get());
        assertEquals(4L, cubism.revision.get());
        assertEquals(0, store.size());
    }

    @Test
    void publishCommitsMixedDomainDraftInOneNamedUndoEntryAndReturnsPostState() {
        final FakeCubismFacade cubism = new FakeCubismFacade("doc-1", "model-1", 2, 10);
        final FakeToolSource tools = new FakeToolSource();
        registerStandardTools(tools);
        final FakeTransactionService transactions = new FakeTransactionService(cubism);
        final McpDraftStore store = new McpDraftStore();
        final McpDraftDomain domain =
                new McpDraftDomain(tools, transactions, cubism, store, new McpAuthoringSnapshotStore());

        final Map<String, Object> created = McpRequestRegistry.inSession(
                "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_CREATE, Map.of("label", "Mixed Rig Edit"))));
        final String draftId = (String) created.get("draftId");

        // Stage operations spanning previously standalone endpoints (update_definition, textures.write,
        // mirror.apply, auto_yure.apply, effect_parameter_groups.apply, motion_sync.apply replace)
        final Map<String, Object> staged = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_STAGE,
                        Map.of(
                                "draftId",
                                draftId,
                                "steps",
                                List.of(
                                        Map.of(
                                                "id",
                                                "update_def",
                                                "tool",
                                                McpParameterDomain.PARAMETERS_UPDATE_DEFINITION,
                                                "arguments",
                                                Map.of("parameterId", "ParamAngleX", "name", "Head X")),
                                        Map.of(
                                                "id",
                                                "texture_write",
                                                "tool",
                                                McpTextureDomain.TEXTURES_WRITE,
                                                "arguments",
                                                Map.of("operation", "add_texture_atlas")),
                                        Map.of(
                                                "id",
                                                "mirror_apply",
                                                "tool",
                                                McpMirrorDomain.APPLY,
                                                "arguments",
                                                Map.of("operation", McpMirrorDomain.OP_SYNC_NOW)),
                                        Map.of(
                                                "id",
                                                "auto_yure",
                                                "tool",
                                                McpAutoYureDomain.APPLY,
                                                "arguments",
                                                Map.of("operation", McpAutoYureDomain.OP_APPLY_BINDING)),
                                        Map.of(
                                                "id",
                                                "effect_groups",
                                                "tool",
                                                McpEffectParameterGroupsDomain.APPLY,
                                                "arguments",
                                                Map.of("operation", "replace")),
                                        Map.of(
                                                "id",
                                                "motion_sync",
                                                "tool",
                                                McpMotionSyncDomain.APPLY,
                                                "arguments",
                                                Map.of("operation", "replace")))))));
        assertEquals(true, staged.get("ok"), staged.toString());
        assertEquals(6, staged.get("totalSteps"));

        final Map<String, Object> published = McpRequestRegistry.inSession(
                "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_PUBLISH, Map.of("draftId", draftId))));
        assertEquals(true, published.get("ok"), published.toString());
        assertEquals("COMMITTED", published.get("outcome"));
        assertEquals(1, transactions.executions.get());
        assertEquals("Mixed Rig Edit", transactions.lastLabel.get());
        assertEquals(6, array(published.get("steps")).size());
        assertEquals(11L, object(published.get("postState")).get("historyRevision"));
        assertEquals(
                11L,
                object(object(published.get("receipt")).get("historyAfter")).get("revision"));
        assertNotNull(object(published.get("receipt")).get("historyEntryId"));
        assertEquals(0, store.size());
    }

    @Test
    void publishRollsBackAtomicallyWhenLaterStepFails() {
        final FakeCubismFacade cubism = new FakeCubismFacade("doc-1", "model-1", 1, 7);
        final FakeToolSource tools = new FakeToolSource();
        registerStandardTools(tools);
        tools.register(
                McpTextureDomain.TEXTURES_WRITE,
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                McpVersionSupport.unscoped(),
                args -> envelope(Map.of("ok", false, "code", "SIMULATED_FAILURE")));
        final FakeTransactionService transactions = new FakeTransactionService(cubism);
        final McpDraftStore store = new McpDraftStore();
        final McpDraftDomain domain =
                new McpDraftDomain(tools, transactions, cubism, store, new McpAuthoringSnapshotStore());

        final String draftId = (String) McpRequestRegistry.inSession(
                        "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_CREATE, Map.of())))
                .get("draftId");
        McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_STAGE,
                        Map.of(
                                "draftId",
                                draftId,
                                "steps",
                                List.of(
                                        Map.of(
                                                "id",
                                                "step1",
                                                "tool",
                                                McpParameterDomain.PARAMETERS_UPDATE_DEFINITION,
                                                "arguments",
                                                Map.of("parameterId", "ParamAngleX")),
                                        Map.of(
                                                "id",
                                                "step2",
                                                "tool",
                                                McpTextureDomain.TEXTURES_WRITE,
                                                "arguments",
                                                Map.of("operation", "resize_texture_atlas")))))));

        final Map<String, Object> published = McpRequestRegistry.inSession(
                "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_PUBLISH, Map.of("draftId", draftId))));
        assertEquals(false, published.get("ok"), published.toString());
        assertEquals("ROLLED_BACK", published.get("outcome"));
        assertEquals("ROLLED_BACK", published.get("code"));
        assertEquals(1, transactions.rollbacks.get());
        // History revision remains unchanged after rollback.
        assertEquals(7L, cubism.revision.get());
    }

    @Test
    void rejectsIneligibleOperationsAtStageFailClosed() {
        final FakeCubismFacade cubism = new FakeCubismFacade("doc-1", "model-1", 1, 1);
        final FakeToolSource tools = new FakeToolSource();
        registerStandardTools(tools);
        final FakeTransactionService transactions = new FakeTransactionService(cubism);
        final McpDraftStore store = new McpDraftStore();
        final McpDraftDomain domain =
                new McpDraftDomain(tools, transactions, cubism, store, new McpAuthoringSnapshotStore());

        final String draftId = (String) McpRequestRegistry.inSession(
                        "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_CREATE, Map.of())))
                .get("draftId");

        // Animation-boundary bake operation on motion_sync.apply is ineligible
        final Map<String, Object> bakeRejected = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_STAGE,
                        Map.of(
                                "draftId",
                                draftId,
                                "steps",
                                List.of(Map.of(
                                        "id",
                                        "bake_step",
                                        "tool",
                                        McpMotionSyncDomain.APPLY,
                                        "arguments",
                                        Map.of("operation", "bake")))))));
        assertEquals(false, bakeRejected.get("ok"));
        assertEquals("TOOL_NOT_ELIGIBLE", bakeRejected.get("code"));

        // History control tool is ineligible
        final Map<String, Object> undoRejected = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_STAGE,
                        Map.of(
                                "draftId",
                                draftId,
                                "steps",
                                List.of(Map.of("id", "undo_step", "tool", "turboism.history.undo"))))));
        assertEquals(false, undoRejected.get("ok"));
        assertEquals("TOOL_NOT_ELIGIBLE", undoRejected.get("code"));
    }

    @Test
    void concurrentHistoryAndDocumentEventsRejectPublishWithStaleState() {
        final FakeCubismFacade cubism = new FakeCubismFacade("doc-1", "model-1", 1, 3);
        final FakeToolSource tools = new FakeToolSource();
        registerStandardTools(tools);
        final FakeTransactionService transactions = new FakeTransactionService(cubism);
        final McpDraftStore store = new McpDraftStore();
        final McpDraftDomain domain =
                new McpDraftDomain(tools, transactions, cubism, store, new McpAuthoringSnapshotStore());

        final String draft1 = (String) McpRequestRegistry.inSession(
                        "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_CREATE, Map.of())))
                .get("draftId");
        McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_STAGE,
                        Map.of(
                                "draftId",
                                draft1,
                                "steps",
                                List.of(Map.of(
                                        "id",
                                        "s1",
                                        "tool",
                                        McpParameterDomain.PARAMETERS_UPDATE_DEFINITION,
                                        "arguments",
                                        Map.of("parameterId", "ParamAngleX")))))));

        // Simulate human artist making a manual edit (HistoryLifecycleEvent.After RECORD)
        store.onHistoryLifecycle(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.RECORD, true, 4, 4));

        final Map<String, Object> preview = McpRequestRegistry.inSession(
                "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_PREVIEW, Map.of("draftId", draft1))));
        assertEquals(true, preview.get("stale"));

        final Map<String, Object> rejected = McpRequestRegistry.inSession(
                "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_PUBLISH, Map.of("draftId", draft1))));
        assertEquals(false, rejected.get("ok"));
        assertEquals("REJECTED_STALE", rejected.get("outcome"));
        assertEquals("STALE_STATE", rejected.get("code"));
        assertEquals(0, transactions.executions.get());

        // Second draft invalidated by active document switch
        final String draft2 = (String) McpRequestRegistry.inSession(
                        "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_CREATE, Map.of())))
                .get("draftId");
        McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_STAGE,
                        Map.of(
                                "draftId",
                                draft2,
                                "steps",
                                List.of(Map.of(
                                        "id",
                                        "s1",
                                        "tool",
                                        McpParameterDomain.PARAMETERS_UPDATE_DEFINITION,
                                        "arguments",
                                        Map.of("parameterId", "ParamAngleX")))))));
        store.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.On(
                ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                Optional.of("doc-2"),
                Optional.of(DocumentKind.MODEL)));

        final Map<String, Object> docRejected = McpRequestRegistry.inSession(
                "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_PUBLISH, Map.of("draftId", draft2))));
        assertEquals(false, docRejected.get("ok"));
        assertEquals("REJECTED_STALE", docRejected.get("outcome"));
        assertEquals("STALE_STATE", docRejected.get("code"));
        assertEquals(0, transactions.executions.get());
    }

    @Test
    void sessionExpirationAndCrossSessionLookupsFailClosedWithoutTimers() {
        final FakeCubismFacade cubism = new FakeCubismFacade("doc-1", "model-1", 1, 2);
        final FakeToolSource tools = new FakeToolSource();
        registerStandardTools(tools);
        final FakeTransactionService transactions = new FakeTransactionService(cubism);
        final McpDraftStore store = new McpDraftStore();
        final McpDraftDomain domain =
                new McpDraftDomain(tools, transactions, cubism, store, new McpAuthoringSnapshotStore());

        final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-24T00:00:00Z"));
        final Clock fakeClock = new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(final java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };
        final McpSessionRegistry sessions =
                new McpSessionRegistry(Duration.ofMinutes(5), fakeClock, store::dropSession);
        final String sessionA = sessions.create(McpProtocol.VERSION).id();
        final String sessionB = sessions.create(McpProtocol.VERSION).id();

        final String draftId = (String) McpRequestRegistry.inSession(
                        sessionA, () -> output(domain.call(McpDraftDomain.DRAFT_CREATE, Map.of())))
                .get("draftId");

        // Cross-session lookup fails closed as UNKNOWN_DRAFT
        final Map<String, Object> crossSession = McpRequestRegistry.inSession(
                sessionB, () -> output(domain.call(McpDraftDomain.DRAFT_PREVIEW, Map.of("draftId", draftId))));
        assertEquals(false, crossSession.get("ok"));
        assertEquals("UNKNOWN_DRAFT", crossSession.get("code"));

        // Advance clock past idle timeout and access registry to trigger lazy expiration callback
        now.set(now.get().plus(Duration.ofMinutes(6)));
        assertTrue(sessions.find(sessionA).isEmpty());
        assertEquals(0, store.size());

        final Map<String, Object> afterExpiry = McpRequestRegistry.inSession(
                sessionA, () -> output(domain.call(McpDraftDomain.DRAFT_PREVIEW, Map.of("draftId", draftId))));
        assertEquals(false, afterExpiry.get("ok"));
        assertEquals("UNKNOWN_DRAFT", afterExpiry.get("code"));
    }

    @Test
    void draftAndTransactionClassesContainZeroTimerOrPollingConstructs() throws Exception {
        final Path base = Path.of("src/main/java/dev/turboism/plugin/mcp/domain");
        final List<String> forbidden = List.of(
                "javax.swing.Timer",
                "java.util.Timer",
                "ScheduledExecutorService",
                "Executors.newScheduledThreadPool",
                "Executors.newSingleThreadScheduledExecutor",
                "Thread.sleep");
        for (String file : List.of(
                "session/draft/McpDraftStore.java",
                "session/draft/McpDraftDomain.java",
                "common/McpTransactionDomain.java")) {
            final String source = Files.readString(base.resolve(file), StandardCharsets.UTF_8);
            for (String token : forbidden) {
                assertFalse(source.contains(token), file + " must not contain timer/polling construct: " + token);
            }
        }
    }

    // ---- helpers ------------------------------------------------------------

    private static void registerStandardTools(final FakeToolSource tools) {
        tools.register(
                "turboism.fixture.read",
                McpOperationEffect.READ,
                true,
                McpVersionSupport.unscoped(),
                args -> envelope(Map.of("ok", true, "parameterId", "ParamAngleX")));
        tools.register(
                McpParameterDomain.PARAMETERS_WRITE,
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                McpVersionSupport.unscoped(),
                args -> envelope(Map.of("ok", true)));
        tools.register(
                McpParameterDomain.PARAMETERS_UPDATE_DEFINITION,
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                McpVersionSupport.unscoped(),
                args -> envelope(Map.of("ok", true)));
        tools.register(
                McpTextureDomain.TEXTURES_WRITE,
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                McpVersionSupport.unscoped(),
                args -> envelope(Map.of("ok", true)));
        tools.register(
                McpMirrorDomain.APPLY,
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                McpVersionSupport.unscoped(),
                args -> envelope(Map.of("ok", true)));
        tools.register(
                McpAutoYureDomain.APPLY,
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                McpVersionSupport.unscoped(),
                args -> envelope(Map.of("ok", true)));
        tools.register(
                McpEffectParameterGroupsDomain.APPLY,
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                McpVersionSupport.unscoped(),
                args -> envelope(Map.of("ok", true)));
        final List<String> versions = List.of("5.1.00", "5.2.00", "5.3.05");
        tools.register(
                McpMotionSyncDomain.APPLY,
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                McpVersionSupport.exact(
                        "cubism.editor-model.motion-sync.write",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "replace",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        true,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        versions,
                                        "Transaction-eligible replace"),
                                McpVersionSupport.OperationSupport.available(
                                        "bake",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        false,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        versions,
                                        "Standalone animation Undo bake"))),
                args -> envelope(Map.of("ok", true)));
        tools.register(
                "turboism.history.undo",
                McpOperationEffect.HISTORY_CONTROL,
                false,
                McpVersionSupport.unscoped(),
                args -> envelope(Map.of("ok", true)));
    }

    private static Map<String, Object> envelope(final Map<String, Object> structured) {
        return McpDomainSupport.envelope(structured);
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

    @Test
    void resetFromBaselineAndExpectedDraftSequenceCasAcrossAllDraftOperations() {
        final FakeCubismFacade cubism = new FakeCubismFacade("doc-1", "model-1", 1, 4);
        final FakeToolSource tools = new FakeToolSource();
        registerStandardTools(tools);
        final FakeTransactionService transactions = new FakeTransactionService(cubism);
        final McpDraftStore store = new McpDraftStore();
        final McpDraftDomain domain =
                new McpDraftDomain(tools, transactions, cubism, store, new McpAuthoringSnapshotStore());

        final Map<String, Object> created = McpRequestRegistry.inSession(
                "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_CREATE, Map.of("label", "CAS Rig"))));
        final String draftId = (String) created.get("draftId");
        final long seq0 = ((Number) created.get("draftSequence")).longValue();

        // Stage with matching expectedDraftSequence -> increments draftSequence by 1
        final Map<String, Object> staged1 = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_STAGE,
                        Map.of(
                                "draftId",
                                draftId,
                                "expectedDraftSequence",
                                seq0,
                                "steps",
                                List.of(Map.of(
                                        "id",
                                        "s1",
                                        "tool",
                                        McpParameterDomain.PARAMETERS_WRITE,
                                        "arguments",
                                        Map.of(
                                                "operations",
                                                List.of(Map.of(
                                                        "operation",
                                                        "set_value",
                                                        "parameterId",
                                                        "ParamAngleX",
                                                        "value",
                                                        10.0)))))))));
        assertEquals(true, staged1.get("ok"), staged1.toString());
        assertEquals(seq0 + 1, ((Number) staged1.get("draftSequence")).longValue());

        // Stage with stale expectedDraftSequence -> STALE_DRAFT_SEQUENCE with latest draftSequence
        final Map<String, Object> staleStage = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_STAGE,
                        Map.of(
                                "draftId",
                                draftId,
                                "expectedDraftSequence",
                                seq0,
                                "steps",
                                List.of(Map.of("id", "s2", "tool", "turboism.fixture.read", "arguments", Map.of()))))));
        assertEquals(false, staleStage.get("ok"));
        assertEquals("STALE_DRAFT_SEQUENCE", staleStage.get("code"));
        assertEquals(seq0 + 1, ((Number) staleStage.get("draftSequence")).longValue());

        // Reset with stale expectedDraftSequence -> STALE_DRAFT_SEQUENCE
        final Map<String, Object> staleReset = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_RESET_FROM_BASELINE,
                        Map.of("draftId", draftId, "expectedDraftSequence", seq0))));
        assertEquals(false, staleReset.get("ok"));
        assertEquals("STALE_DRAFT_SEQUENCE", staleReset.get("code"));
        assertEquals(seq0 + 1, ((Number) staleReset.get("draftSequence")).longValue());

        // Reset with matching expectedDraftSequence and replacement steps -> replaces atomically and increments seq
        final Map<String, Object> resetReplaced = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_RESET_FROM_BASELINE,
                        Map.of(
                                "draftId",
                                draftId,
                                "expectedDraftSequence",
                                seq0 + 1,
                                "steps",
                                List.of(Map.of(
                                        "id",
                                        "r1",
                                        "tool",
                                        McpParameterDomain.PARAMETERS_WRITE,
                                        "arguments",
                                        Map.of(
                                                "operations",
                                                List.of(Map.of(
                                                        "operation",
                                                        "set_value",
                                                        "parameterId",
                                                        "ParamAngleX",
                                                        "value",
                                                        20.0)))))))));
        assertEquals(true, resetReplaced.get("ok"), resetReplaced.toString());
        assertEquals(seq0 + 2, ((Number) resetReplaced.get("draftSequence")).longValue());
        assertEquals(true, resetReplaced.get("reset"));
        assertEquals(List.of("r1"), resetReplaced.get("stepIds"));
        assertEquals(1, resetReplaced.get("totalSteps"));

        // Preview with stale expectedDraftSequence -> STALE_DRAFT_SEQUENCE
        final Map<String, Object> stalePreview = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_PREVIEW, Map.of("draftId", draftId, "expectedDraftSequence", seq0 + 1))));
        assertEquals(false, stalePreview.get("ok"));
        assertEquals("STALE_DRAFT_SEQUENCE", stalePreview.get("code"));
        assertEquals(seq0 + 2, ((Number) stalePreview.get("draftSequence")).longValue());

        // Publish with stale expectedDraftSequence -> STALE_DRAFT_SEQUENCE
        final Map<String, Object> stalePublish = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_PUBLISH, Map.of("draftId", draftId, "expectedDraftSequence", seq0 + 1))));
        assertEquals(false, stalePublish.get("ok"));
        assertEquals("STALE_DRAFT_SEQUENCE", stalePublish.get("code"));
        assertEquals(seq0 + 2, ((Number) stalePublish.get("draftSequence")).longValue());

        // Publish with matching expectedDraftSequence -> COMMITTED
        final Map<String, Object> published = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_PUBLISH, Map.of("draftId", draftId, "expectedDraftSequence", seq0 + 2))));
        assertEquals(true, published.get("ok"), published.toString());
        assertEquals("COMMITTED", published.get("outcome"));
    }

    @Test
    void evaluatedDryRunPreviewEvaluatesReadValidationAndRenderStepsAndRollsBackCleanly() {
        final FakeCubismFacade cubism = new FakeCubismFacade("doc-1", "model-1", 1, 4);
        final FakeToolSource tools = new FakeToolSource();
        registerStandardTools(tools);
        final AtomicReference<Double> modelAngle = new AtomicReference<>(0.0);
        tools.register(
                McpParameterDomain.PARAMETERS_WRITE,
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                McpVersionSupport.unscoped(),
                args -> {
                    modelAngle.set(18.5);
                    return McpWriteResults.envelope(Map.of("ok", true, "value", 18.5));
                });
        tools.register(
                "turboism.validation.check",
                McpOperationEffect.READ,
                true,
                McpVersionSupport.unscoped(),
                args -> McpWriteResults.envelope(
                        Map.of("ok", true, "observedAngle", modelAngle.get(), "warnings", List.of())));
        tools.register(
                "turboism.render.capture",
                McpOperationEffect.READ,
                true,
                McpVersionSupport.unscoped(),
                args -> Map.of(
                        "content",
                        List.of(
                                Map.of("type", "text", "text", "{\"ok\":true}"),
                                Map.of("type", "image", "data", "iVBORw0KGgo=", "mimeType", "image/png")),
                        "structuredContent",
                        Map.of("ok", true, "width", 64, "height", 64, "observedAngle", modelAngle.get()),
                        "isError",
                        false));

        final McpDraftStore store = new McpDraftStore();
        final FakeTransactionService transactions = new FakeTransactionService(cubism);
        transactions.onDryRunRollback = () -> {
            modelAngle.set(0.0);
            // Emit transient rollback history events to verify preview isolation does not falsely mark stale.
            store.onHistoryLifecycle(new HistoryLifecycleEvent.On(HistoryLifecycleEvent.Kind.TRANSACTION, 5, 5));
            store.onHistoryLifecycle(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 5, 4));
        };
        final McpDraftDomain domain =
                new McpDraftDomain(tools, transactions, cubism, store, new McpAuthoringSnapshotStore());

        final Map<String, Object> created = McpRequestRegistry.inSession(
                "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_CREATE, Map.of("label", "DryRun Rig"))));
        final String draftId = (String) created.get("draftId");
        final long seq0 = ((Number) created.get("draftSequence")).longValue();

        McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_STAGE,
                        Map.of(
                                "draftId",
                                draftId,
                                "steps",
                                List.of(Map.of(
                                        "id",
                                        "set_angle",
                                        "tool",
                                        McpParameterDomain.PARAMETERS_WRITE,
                                        "arguments",
                                        Map.of(
                                                "operations",
                                                List.of(Map.of(
                                                        "operation",
                                                        "set_value",
                                                        "parameterId",
                                                        "ParamAngleX",
                                                        "value",
                                                        18.5)))))))));

        final Map<String, Object> rawPreview = McpRequestRegistry.inSession(
                "session-a",
                () -> domain.call(
                        McpDraftDomain.DRAFT_PREVIEW,
                        Map.of(
                                "draftId",
                                draftId,
                                "expectedDraftSequence",
                                seq0 + 1,
                                "mode",
                                "EVALUATED_DRY_RUN",
                                "readSteps",
                                List.of(
                                        Map.of(
                                                "id",
                                                "validate",
                                                "tool",
                                                "turboism.validation.check",
                                                "arguments",
                                                Map.of()),
                                        Map.of(
                                                "id",
                                                "render",
                                                "tool",
                                                "turboism.render.capture",
                                                "arguments",
                                                Map.of())))));

        final Map<String, Object> preview = output(rawPreview);
        assertEquals(true, preview.get("ok"), preview.toString());
        assertEquals(false, preview.get("stale"));
        assertEquals(true, preview.get("rolledBack"));
        assertEquals(seq0 + 1, ((Number) preview.get("draftSequence")).longValue());
        assertEquals("EVALUATED_DRY_RUN", object(preview.get("summary")).get("previewMode"));
        assertEquals(1, transactions.dryRuns.get());
        assertEquals(0, transactions.executions.get());
        assertEquals(0.0, modelAngle.get(), "dry-run preview must roll back model state");
        assertEquals(4L, cubism.revision.get(), "dry-run preview must leave history revision unchanged");

        final List<Object> readResults = array(preview.get("readSteps"));
        assertEquals(2, readResults.size());
        assertEquals(18.5, object(object(readResults.get(0)).get("output")).get("observedAngle"));
        assertEquals(18.5, object(object(readResults.get(1)).get("output")).get("observedAngle"));

        // Image content blocks from render.capture must be forwarded in the outer MCP content list.
        final List<Object> contentBlocks = array(rawPreview.get("content"));
        assertTrue(
                contentBlocks.stream().anyMatch(b -> "image".equals(object(b).get("type"))),
                "render.capture image block must be forwarded in preview response content");

        // Draft must remain fresh (not falsely marked stale by transient rollback events) and publishable.
        assertFalse(store.get(draftId, "session-a").stale());
        final Map<String, Object> published = McpRequestRegistry.inSession(
                "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_PUBLISH, Map.of("draftId", draftId))));
        assertEquals(true, published.get("ok"), published.toString());
        assertEquals("COMMITTED", published.get("outcome"));
    }

    @Test
    void evaluatedDryRunPreviewRetainsInspectCaptureAcrossRollbackForCompare() {
        final FakeCubismFacade cubism = new FakeCubismFacade("doc-1", "model-1", 1, 4);
        final FakeToolSource tools = new FakeToolSource();
        registerStandardTools(tools);
        final AtomicReference<Double> modelAngle = new AtomicReference<>(0.0);
        final McpCaptureStore captureStore = new McpCaptureStore();
        final dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer.ViewTransform sharedTransform =
                new dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer.ViewTransform(
                        0.08,
                        0.0,
                        0.0,
                        0.0,
                        100.0,
                        0.0,
                        100.0,
                        new dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer.ModelRoi(0.0, 0.0, 100.0, 100.0),
                        8,
                        8);
        final Map<String, Object> stateBinding = Map.of(
                "documentId", "doc-1",
                "modelId", "model-1",
                "historyGeneration", 1,
                "historyRevision", 4,
                "poseHash", "pose-hash-dry-run");
        // Seed a pre-draft baseline capture in the same session.
        final int[] baselinePixels = new int[64];
        java.util.Arrays.fill(baselinePixels, 0xFF202020);
        captureStore.put(
                "session-a",
                McpCaptureStore.ofCleanArgb(
                        "baseline-inspect",
                        "2026-01-01T00:00:00Z",
                        McpVisualInspectDomain.INSPECT,
                        stateBinding,
                        8,
                        8,
                        "origin-top-left,x-right,y-down",
                        McpCaptureStore.ALPHA_MODE_STRAIGHT_ARGB,
                        sharedTransform,
                        false,
                        baselinePixels));

        tools.register(
                McpParameterDomain.PARAMETERS_WRITE,
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                McpVersionSupport.unscoped(),
                args -> {
                    modelAngle.set(22.0);
                    return McpWriteResults.envelope(Map.of("ok", true, "value", 22.0));
                });
        tools.register(
                McpVisualInspectDomain.INSPECT, McpOperationEffect.READ, true, McpVersionSupport.unscoped(), args -> {
                    final int[] dryRunPixels = baselinePixels.clone();
                    if (modelAngle.get() > 10.0) {
                        dryRunPixels[3 * 8 + 3] = 0xFFFF3030;
                        dryRunPixels[3 * 8 + 4] = 0xFFFF3030;
                    }
                    final String captureId = "dryrun-inspect-1";
                    captureStore.put(
                            McpRequestRegistry.currentSessionId(),
                            McpCaptureStore.ofCleanArgb(
                                    captureId,
                                    "2026-01-01T00:00:01Z",
                                    McpVisualInspectDomain.INSPECT,
                                    stateBinding,
                                    8,
                                    8,
                                    "origin-top-left,x-right,y-down",
                                    McpCaptureStore.ALPHA_MODE_STRAIGHT_ARGB,
                                    sharedTransform,
                                    true,
                                    dryRunPixels));
                    return Map.of(
                            "content",
                            List.of(Map.of("type", "text", "text", "{\"ok\":true}")),
                            "structuredContent",
                            Map.of(
                                    "ok",
                                    true,
                                    "captureId",
                                    captureId,
                                    "captureRetained",
                                    true,
                                    "observedAngle",
                                    modelAngle.get()),
                            "isError",
                            false);
                });

        final McpDraftStore store = new McpDraftStore();
        final FakeTransactionService transactions = new FakeTransactionService(cubism);
        transactions.onDryRunRollback = () -> modelAngle.set(0.0);
        final McpDraftDomain domain =
                new McpDraftDomain(tools, transactions, cubism, store, new McpAuthoringSnapshotStore());
        final McpToolCatalog compareCatalog = new McpCaptureCompareDomain(
                        new dev.turboism.plugin.mcp.transport.McpExecutionBridge(
                                dev.turboism.test.ui.FakeDirectUiScheduler.immediateWithUnsupportedLater()),
                        captureStore)
                .tools();

        final Map<String, Object> created = McpRequestRegistry.inSession(
                "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_CREATE, Map.of("label", "DryRun Compare"))));
        final String draftId = (String) created.get("draftId");
        final long seq0 = ((Number) created.get("draftSequence")).longValue();

        McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_STAGE,
                        Map.of(
                                "draftId",
                                draftId,
                                "steps",
                                List.of(Map.of(
                                        "id",
                                        "set_angle",
                                        "tool",
                                        McpParameterDomain.PARAMETERS_WRITE,
                                        "arguments",
                                        Map.of(
                                                "operations",
                                                List.of(Map.of(
                                                        "operation",
                                                        "set_value",
                                                        "parameterId",
                                                        "ParamAngleX",
                                                        "value",
                                                        22.0)))))))));

        final Map<String, Object> preview = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_PREVIEW,
                        Map.of(
                                "draftId",
                                draftId,
                                "expectedDraftSequence",
                                seq0 + 1,
                                "mode",
                                "EVALUATED_DRY_RUN",
                                "readSteps",
                                List.of(Map.of(
                                        "id",
                                        "inspect_preview",
                                        "tool",
                                        McpVisualInspectDomain.INSPECT,
                                        "arguments",
                                        Map.of("retainCapture", true)))))));
        assertEquals(true, preview.get("ok"), preview.toString());
        assertEquals(true, preview.get("rolledBack"));
        assertEquals(0.0, modelAngle.get(), "dry-run preview must roll back model state");
        final List<Object> readResults = array(preview.get("readSteps"));
        final String candidateCaptureId =
                (String) object(object(readResults.get(0)).get("output")).get("captureId");
        assertEquals("dryrun-inspect-1", candidateCaptureId);

        // Compare pre-draft baseline against post-rollback dry-run candidate in the same session.
        final Map<String, Object> cmpResponse = McpRequestRegistry.inSession(
                "session-a",
                () -> compareCatalog.call(
                        McpCaptureCompareDomain.COMPARE,
                        Map.of("baselineCaptureId", "baseline-inspect", "candidateCaptureId", candidateCaptureId)));
        assertEquals(Boolean.FALSE, cmpResponse.get("isError"), cmpResponse.toString());
        final Map<String, Object> cmp = output(cmpResponse);
        assertEquals(Boolean.TRUE, cmp.get("ok"));
        assertEquals(2, cmp.get("changedPixels"));
        assertEquals(2, cmp.get("colorChangedPixels"));
        assertEquals(0, cmp.get("alphaChangedPixels"));
        assertEquals(List.of(3, 3, 5, 4), cmp.get("changeBounds"));
    }

    @Test
    void evaluatedDryRunRejectsNonReadToolsAndMarksDraftUnusableOnRecoveryFailure() {
        final FakeCubismFacade cubism = new FakeCubismFacade("doc-1", "model-1", 1, 4);
        final FakeToolSource tools = new FakeToolSource();
        registerStandardTools(tools);
        final McpDraftStore store = new McpDraftStore();
        final FakeTransactionService transactions = new FakeTransactionService(cubism);
        final McpDraftDomain domain =
                new McpDraftDomain(tools, transactions, cubism, store, new McpAuthoringSnapshotStore());

        final Map<String, Object> created = McpRequestRegistry.inSession(
                "session-a", () -> output(domain.call(McpDraftDomain.DRAFT_CREATE, Map.of("label", "Guard Rig"))));
        final String draftId = (String) created.get("draftId");

        // Reject non-READ tool in readSteps
        final Map<String, Object> badReadStep = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_PREVIEW,
                        Map.of(
                                "draftId",
                                draftId,
                                "mode",
                                "EVALUATED_DRY_RUN",
                                "readSteps",
                                List.of(Map.of(
                                        "id",
                                        "mut",
                                        "tool",
                                        McpParameterDomain.PARAMETERS_WRITE,
                                        "arguments",
                                        Map.of()))))));
        assertEquals(false, badReadStep.get("ok"));
        assertEquals("TOOL_NOT_ELIGIBLE", badReadStep.get("code"));
        assertFalse(store.get(draftId, "session-a").stale());

        // Simulate RECOVERY_FAILED -> fatal error and draft marked stale/unusable
        transactions.failRecoveryOnDryRun = true;
        final Map<String, Object> failedRecovery = McpRequestRegistry.inSession(
                "session-a",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_PREVIEW, Map.of("draftId", draftId, "mode", "EVALUATED_DRY_RUN"))));
        assertEquals(false, failedRecovery.get("ok"));
        assertEquals("RECOVERY_FAILED", failedRecovery.get("code"));
        assertTrue(store.get(draftId, "session-a").stale());
    }

    @Test
    void draftStageAndPublishRejectOutOfScopeChildWritesUnderStrictScopeWithZeroWrites() {
        final FakeCubismFacade cubism = new FakeCubismFacade("doc-1", "model-1", 1, 4);
        final FakeToolSource tools = new FakeToolSource();
        registerStandardTools(tools);
        final AtomicInteger animWrites = new AtomicInteger();
        tools.register(
                "turboism.animation.keyframe.write",
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                McpVersionSupport.unscoped(),
                args -> {
                    animWrites.incrementAndGet();
                    return McpDomainSupport.envelope(Map.of("ok", true));
                });
        final McpDraftStore store = new McpDraftStore();
        final FakeTransactionService transactions = new FakeTransactionService(cubism);
        final McpDraftDomain domain =
                new McpDraftDomain(tools, transactions, cubism, store, new McpAuthoringSnapshotStore());

        final dev.turboism.plugin.mcp.transport.McpSessionToolPolicy modelingStrict =
                new dev.turboism.plugin.mcp.transport.McpSessionToolPolicy(
                        dev.turboism.plugin.mcp.transport.McpToolShape.GROUPED,
                        dev.turboism.plugin.mcp.transport.McpCapabilityScope.MODELING,
                        true);

        final Map<String, Object> created = McpRequestRegistry.inSession(
                "session-strict",
                () -> McpRequestRegistry.withToolPolicy(
                        modelingStrict,
                        false,
                        () -> output(domain.call(McpDraftDomain.DRAFT_CREATE, Map.of("label", "Strict Draft")))));
        assertEquals(true, created.get("ok"), created.toString());
        final String draftId = (String) created.get("draftId");

        // Staging an out-of-scope animation write under MODELING + strictScope=true must fail with SCOPE_DENIED.
        final Map<String, Object> deniedStage = McpRequestRegistry.inSession(
                "session-strict",
                () -> McpRequestRegistry.withToolPolicy(
                        modelingStrict,
                        false,
                        () -> output(domain.call(
                                McpDraftDomain.DRAFT_STAGE,
                                Map.of(
                                        "draftId",
                                        draftId,
                                        "steps",
                                        List.of(Map.of(
                                                "id",
                                                "s1",
                                                "tool",
                                                "turboism.animation.keyframe.write",
                                                "arguments",
                                                Map.of())))))));
        assertEquals(false, deniedStage.get("ok"), deniedStage.toString());
        assertEquals("SCOPE_DENIED", deniedStage.get("code"));
        assertTrue(store.get(draftId, "session-strict").steps().isEmpty());
        assertEquals(0, animWrites.get());

        // Even if an out-of-scope step was previously staged under non-strict policy, publishing under
        // strictScope=true must reject BEFORE starting any transaction, with zero writes.
        final Map<String, Object> stagedNonStrict = McpRequestRegistry.inSession(
                "session-strict",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_STAGE,
                        Map.of(
                                "draftId",
                                draftId,
                                "steps",
                                List.of(Map.of(
                                        "id",
                                        "s1",
                                        "tool",
                                        "turboism.animation.keyframe.write",
                                        "arguments",
                                        Map.of()))))));
        assertEquals(true, stagedNonStrict.get("ok"), stagedNonStrict.toString());

        final Map<String, Object> deniedPublish = McpRequestRegistry.inSession(
                "session-strict",
                () -> McpRequestRegistry.withToolPolicy(
                        modelingStrict,
                        false,
                        () -> output(domain.call(McpDraftDomain.DRAFT_PUBLISH, Map.of("draftId", draftId)))));
        assertEquals(false, deniedPublish.get("ok"), deniedPublish.toString());
        assertEquals("SCOPE_DENIED", deniedPublish.get("code"));
        assertEquals("REJECTED_REQUEST", deniedPublish.get("outcome"));
        assertEquals(0, transactions.executions.get());
        assertEquals(0, animWrites.get());
    }

    @Test
    void evaluatedDryRunPreviewReportsGeometrySafetyAndPublishBlocksAndRollsBackUnsafeDraft() {
        final List<Point2> cleanTri = List.of(new Point2(0f, 0f), new Point2(10f, 0f), new Point2(0f, 10f));
        final List<Point2> flippedTri = List.of(new Point2(0f, 0f), new Point2(0f, 10f), new Point2(10f, 0f));
        final AtomicReference<List<Point2>> m1Positions = new AtomicReference<>(cleanTri);

        final FakeCubismFacade cubism = new FakeCubismFacade("doc-1", "model-1", 1, 4);
        cubism.liveModel = geometryModel(m1Positions);

        final FakeToolSource tools = new FakeToolSource();
        registerStandardTools(tools);
        tools.register(
                "turboism.test.flip_mesh",
                McpOperationEffect.UNDOABLE_WRITE,
                true,
                McpVersionSupport.unscoped(),
                args -> {
                    m1Positions.set(Boolean.TRUE.equals(args.get("flip")) ? flippedTri : cleanTri);
                    return envelope(Map.of("ok", true));
                });

        final FakeTransactionService transactions = new FakeTransactionService(cubism);
        transactions.onDryRunRollback = () -> m1Positions.set(cleanTri);
        transactions.onExecuteRollback = () -> m1Positions.set(cleanTri);

        final McpDraftStore store = new McpDraftStore();
        final McpDraftDomain domain =
                new McpDraftDomain(tools, transactions, cubism, store, new McpAuthoringSnapshotStore());

        final Map<String, Object> created = McpRequestRegistry.inSession(
                "session-geom", () -> output(domain.call(McpDraftDomain.DRAFT_CREATE, Map.of("label", "Geom Draft"))));
        final String draftId = (String) created.get("draftId");

        final Map<String, Object> staged = McpRequestRegistry.inSession(
                "session-geom",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_STAGE,
                        Map.of(
                                "draftId",
                                draftId,
                                "steps",
                                List.of(Map.of(
                                        "id",
                                        "s1",
                                        "tool",
                                        "turboism.test.flip_mesh",
                                        "arguments",
                                        Map.of("artMeshId", "mesh-1", "flip", true)))))));
        assertEquals(true, staged.get("ok"), staged.toString());

        // 1. EVALUATED_DRY_RUN preview returns full safetyReport with safe=false and zero Undo pollution
        final Map<String, Object> preview = McpRequestRegistry.inSession(
                "session-geom",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_PREVIEW,
                        Map.of("draftId", draftId, "mode", McpDraftDomain.PREVIEW_MODE_EVALUATED_DRY_RUN))));
        assertEquals(true, preview.get("ok"), preview.toString());
        assertEquals(true, preview.get("rolledBack"));
        assertEquals(4L, cubism.revision.get(), "Dry-run preview must not advance Undo history");
        assertEquals(cleanTri, m1Positions.get(), "Dry-run preview must roll back live mesh");
        final Map<String, Object> previewSafety = object(preview.get("safetyReport"));
        assertNotNull(previewSafety);
        assertEquals(false, previewSafety.get("safe"));
        assertEquals(1, ((Number) previewSafety.get("newFlipCount")).intValue());

        // 2. Publish with default ENFORCE blocks, rolls back, keeps draft unpublished, zero Undo pollution
        final Map<String, Object> rejectedPublish = McpRequestRegistry.inSession(
                "session-geom", () -> output(domain.call(McpDraftDomain.DRAFT_PUBLISH, Map.of("draftId", draftId))));
        assertEquals(false, rejectedPublish.get("ok"), rejectedPublish.toString());
        assertEquals(McpPreCommitGeometryGate.ERROR_CODE, rejectedPublish.get("code"));
        assertEquals("ROLLED_BACK", rejectedPublish.get("outcome"));
        assertEquals(4L, cubism.revision.get(), "Rejected publish must not advance Undo history");
        assertEquals(cleanTri, m1Positions.get(), "Rejected publish must roll back live mesh");
        final Map<String, Object> publishSafety = object(rejectedPublish.get("safetyReport"));
        assertNotNull(publishSafety);
        assertEquals(false, publishSafety.get("safe"));
        assertEquals(1, ((Number) publishSafety.get("newFlipCount")).intValue());

        // 3. Publish with explicit warn_only succeeds and retains full safetyReport
        final Map<String, Object> warnPublish = McpRequestRegistry.inSession(
                "session-geom",
                () -> output(domain.call(
                        McpDraftDomain.DRAFT_PUBLISH, Map.of("draftId", draftId, "geometrySafety", "warn_only"))));
        assertEquals(true, warnPublish.get("ok"), warnPublish.toString());
        assertEquals("COMMITTED", warnPublish.get("outcome"));
        assertEquals(5L, cubism.revision.get());
        final Map<String, Object> warnSafety = object(warnPublish.get("safetyReport"));
        assertEquals(false, warnSafety.get("safe"));
        assertEquals("warn_only", warnSafety.get("policy"));
        assertEquals(1, ((Number) warnSafety.get("newFlipCount")).intValue());
    }

    private static CubismModel geometryModel(final AtomicReference<List<Point2>> m1Positions) {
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
        return proxy(CubismModel.class, (m, a) -> switch (m) {
            case "parameters" -> proxy(Parameters.class, (n, b) -> List.of(paramX));
            case "drawables" -> proxy(Drawables.class, (n, b) -> List.of(mesh));
            case "deformers" -> proxy(Deformers.class, (n, b) -> List.of());
            case "parts" -> proxy(Parts.class, (n, b) -> List.of());
            case "glues" -> proxy(Glues.class, (n, b) -> List.of());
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
        private final Map<String, Function<Map<String, Object>, Map<String, Object>>> handlers = new LinkedHashMap<>();
        private final List<String> calls = new ArrayList<>();

        void register(
                final String name,
                final McpOperationEffect effect,
                final boolean eligible,
                final McpVersionSupport versionSupport,
                final Function<Map<String, Object>, Map<String, Object>> handler) {
            descriptors.put(
                    name,
                    new McpTransactionDomain.ToolDescriptor(effect, eligible, versionSupport, Map.of(), Map.of()));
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

    private static final class FakeTransactionService implements AuthoringTransactionService {
        private final FakeCubismFacade cubism;
        private final AtomicInteger executions = new AtomicInteger();
        private final AtomicInteger dryRuns = new AtomicInteger();
        private final AtomicInteger rollbacks = new AtomicInteger();
        private final AtomicReference<String> lastLabel = new AtomicReference<>();
        private Runnable onDryRunRollback;
        private Runnable onExecuteRollback;
        private boolean failRecoveryOnDryRun;

        private FakeTransactionService(final FakeCubismFacade cubism) {
            this.cubism = cubism;
        }

        @Override
        public <T> AuthoringTransactionResult<T> executeDryRun(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            dryRuns.incrementAndGet();
            lastLabel.set(options.label());
            final HistorySnapshot before = cubism.history().snapshot();
            try {
                final T value = work.run();
                if (onDryRunRollback != null) {
                    onDryRunRollback.run();
                }
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "dry-run-" + dryRuns.get(), options.label(), before, before, Optional.empty());
                if (failRecoveryOnDryRun) {
                    return AuthoringTransactionResult.recoveryFailed(receipt, "dry_run.recovery_failed");
                }
                return AuthoringTransactionResult.noChange(value, receipt);
            } catch (Exception failure) {
                rollbacks.incrementAndGet();
                if (onDryRunRollback != null) {
                    onDryRunRollback.run();
                }
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "dry-run-" + dryRuns.get(), options.label(), before, before, Optional.empty());
                if (failRecoveryOnDryRun) {
                    return AuthoringTransactionResult.recoveryFailed(receipt, "dry_run.recovery_failed");
                }
                return AuthoringTransactionResult.rolledBack(receipt, "mcp.transaction.step_failed");
            }
        }

        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            executions.incrementAndGet();
            lastLabel.set(options.label());
            final HistorySnapshot before = cubism.history().snapshot();
            try {
                final T value = work.run();
                final long nextRevision = cubism.revision.incrementAndGet();
                final HistorySnapshot after = new HistorySnapshot(
                        HistorySnapshot.Availability.AVAILABLE,
                        cubism.generation.get(),
                        nextRevision,
                        1,
                        List.of(new HistoryEntry(0, options.label(), true)),
                        true,
                        false,
                        cubism.documentId.get(),
                        "mgr-1");
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-" + executions.get(), options.label(), before, after, Optional.of("entry-" + nextRevision));
                return AuthoringTransactionResult.committed(value, receipt);
            } catch (Exception failure) {
                rollbacks.incrementAndGet();
                if (onExecuteRollback != null) {
                    onExecuteRollback.run();
                }
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-" + executions.get(), options.label(), before, before, Optional.empty());
                return AuthoringTransactionResult.rolledBack(receipt, "mcp.transaction.step_failed");
            }
        }
    }

    private static final class FakeCubismFacade implements CubismFacade {
        private final AtomicReference<String> documentId;
        private final AtomicReference<String> modelId;
        private final AtomicLong generation;
        private final AtomicLong revision;
        private CubismModel liveModel;

        private FakeCubismFacade(
                final String documentId, final String modelId, final long generation, final long revision) {
            this.documentId = new AtomicReference<>(documentId);
            this.modelId = new AtomicReference<>(modelId);
            this.generation = new AtomicLong(generation);
            this.revision = new AtomicLong(revision);
        }

        @Override
        public CubismRuntimeSnapshot runtime() {
            return null;
        }

        @Override
        public Optional<ProjectSnapshot> activeProject() {
            return Optional.empty();
        }

        @Override
        public Optional<DocumentSnapshot> activeDocument() {
            final ParameterSnapshot angleX =
                    new ParameterSnapshot("ParamAngleX", "Angle X", 0.0, 0.0, -30.0, 30.0, true, true);
            final ModelSnapshot model = new ModelSnapshot(
                    modelId.get(), "TestModel", List.of(angleX), List.of(angleX), List.of(), List.of());
            return Optional.of(new DocumentSnapshot(
                    documentId.get(),
                    "TestModel.cmo3",
                    "TestModel.cmo3",
                    Optional.empty(),
                    Optional.of(model),
                    DocumentKind.MODEL,
                    Optional.empty(),
                    Optional.empty()));
        }

        @Override
        public Optional<ModelSnapshot> activeModel() {
            return activeDocument().flatMap(DocumentSnapshot::model);
        }

        @Override
        public CubismModelAccess model() {
            return liveModel == null ? CubismModelAccess.unavailable() : () -> liveModel;
        }

        @Override
        public CubismHistory history() {
            return new CubismHistory() {
                @Override
                public HistorySnapshot snapshot() {
                    return new HistorySnapshot(
                            HistorySnapshot.Availability.AVAILABLE,
                            generation.get(),
                            revision.get(),
                            0,
                            List.of(),
                            false,
                            false,
                            documentId.get(),
                            "mgr-1");
                }

                @Override
                public HistoryMoveResult moveTo(
                        final long expectedGeneration, final long expectedRevision, final int position) {
                    throw new UnsupportedOperationException("moveTo not used in test");
                }
            };
        }

        @Override
        public boolean isHostPresent() {
            return true;
        }
    }
}
