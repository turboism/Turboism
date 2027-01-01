package dev.turboism.plugin.mcp.domain.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpCapabilitiesDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.domain.mesh.artpath.McpGlueDomain;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryId;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class McpGlueDomainTest {

    @Test
    void listReadReturnsCompleteGlueProjectionAndStateToken() {
        final FakeGlue glue = new FakeGlue(
                "GlueEyeL", "Left eye glue", 0, 0.45F, "ArtEyeL", "ArtFace", List.of("ParamEyeLOpen", "ParamAngleX"));
        final FakeFacade facade = new FakeFacade(List.of(glue));
        final McpGlueDomain domain = new McpGlueDomain(facade, new McpExecutionBridge(immediateScheduler()));

        final Map<String, Object> output =
                output(domain.tools().call(McpGlueDomain.GLUES_READ, Map.of("operation", "list")));

        assertTrue((Boolean) output.get("ok"));
        assertEquals("list", output.get("operation"));
        assertEquals("AVAILABLE", output.get("availability"));
        assertEquals(
                McpGlueDomain.SUPPORTED_VERSIONS, object(output.get("provider")).get("supportedVersions"));
        assertEquals("5.3.02", object(output.get("provider")).get("activeVersion"));
        final Map<String, Object> result = object(output.get("result"));
        assertEquals(1, result.get("total"));
        final Map<String, Object> projected = object(array(result.get("items")).get(0));
        assertEquals("GlueEyeL", projected.get("id"));
        assertEquals("Left eye glue", projected.get("name"));
        assertEquals(0, projected.get("index"));
        assertEquals(0.45F, ((Number) projected.get("intensity")).floatValue());
        assertEquals("ArtEyeL", projected.get("drawableAId"));
        assertEquals("ArtFace", projected.get("drawableBId"));
        assertEquals(List.of("ParamEyeLOpen", "ParamAngleX"), projected.get("parameterIds"));
        assertEquals("AVAILABLE", projected.get("availability"));

        final Map<String, Object> state = object(output.get("stateToken"));
        assertEquals("document-1", state.get("documentId"));
        assertEquals("model-1", state.get("modelId"));
        assertEquals(7L, ((Number) state.get("historyGeneration")).longValue());
        assertEquals(11L, ((Number) state.get("historyRevision")).longValue());
        assertEquals("5.3.02", state.get("providerVersion"));
    }

    @Test
    void getReadReturnsOneExactGlue() {
        final FakeFacade facade = new FakeFacade(List.of(
                new FakeGlue("GlueEyeL", "Left eye glue", 0, 0.45F, "ArtEyeL", "ArtFace", List.of("ParamEyeLOpen")),
                new FakeGlue("GlueEyeR", "Right eye glue", 1, 0.55F, "ArtEyeR", "ArtFace", List.of("ParamEyeROpen"))));
        final McpGlueDomain domain = new McpGlueDomain(facade, new McpExecutionBridge(immediateScheduler()));

        final Map<String, Object> output =
                output(domain.tools().call(McpGlueDomain.GLUES_READ, Map.of("operation", "get", "id", "GlueEyeR")));

        assertTrue((Boolean) output.get("ok"));
        assertEquals("get", output.get("operation"));
        final Map<String, Object> glue = object(output.get("result"));
        assertEquals("GlueEyeR", glue.get("id"));
        assertEquals("Right eye glue", glue.get("name"));
        assertEquals(1, glue.get("index"));
        assertEquals("ArtEyeR", glue.get("drawableAId"));
    }

    @Test
    void setIntensityReturnsReadbackHistoryReceiptAndTypedRegistration() {
        final FakeGlue glue =
                new FakeGlue("GlueEyeL", "Left eye glue", 0, 0.45F, "ArtEyeL", "ArtFace", List.of("ParamEyeLOpen"));
        final FakeFacade facade = new FakeFacade(List.of(glue));
        final McpGlueDomain domain = new McpGlueDomain(facade, new McpExecutionBridge(immediateScheduler()));
        final McpToolCatalog tools = domain.tools();
        final Map<String, Object> stateToken =
                object(output(tools.call(McpGlueDomain.GLUES_READ, Map.of("operation", "get", "id", "GlueEyeL")))
                        .get("stateToken"));

        final Map<String, Object> output = output(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of("operation", "set_intensity", "id", "GlueEyeL", "intensity", 0.8, "expectedState", stateToken)));

        assertTrue((Boolean) output.get("ok"));
        assertEquals("APPLIED", output.get("outcome"));
        assertEquals("GlueEyeL", object(output.get("target")).get("id"));
        final Map<String, Object> result = object(output.get("result"));
        assertEquals(0.45F, ((Number) object(result.get("before")).get("intensity")).floatValue());
        assertEquals(0.8F, ((Number) object(result.get("readback")).get("intensity")).floatValue());
        final Map<String, Object> history = object(output.get("history"));
        assertEquals(11L, ((Number) history.get("revisionBefore")).longValue());
        assertEquals(12L, ((Number) history.get("revisionAfter")).longValue());
        assertEquals(1, history.get("entriesAdded"));
        assertEquals(
                McpOperationEffect.UNDOABLE_WRITE,
                tools.registration(McpGlueDomain.GLUES_WRITE).effect());
        assertEquals(
                McpExecutionAffinity.UI_THREAD,
                tools.registration(McpGlueDomain.GLUES_WRITE).affinity());
        assertEquals(true, tools.registration(McpGlueDomain.GLUES_WRITE).transactionEligible());
    }

    @Test
    void writesAfterUndoIdentifyNewEntriesWhenRedoReplacementShrinksOrPreservesLength() {
        final List<HistoryEntry> prior =
                List.of(identifiedEntry(0, "A"), identifiedEntry(1, "B"), identifiedEntry(2, "C"));
        for (int position : List.of(0, 1, 2)) {
            final List<HistoryEntry> committed = new ArrayList<>(prior.subList(0, position));
            committed.add(identifiedEntry(position, "D"));
            final Map<String, Object> history = writeHistoryTransition(
                    historySnapshot(prior, position, 11, "document", "manager"),
                    historySnapshot(committed, position + 1, 12, "document", "manager"),
                    0.8F);
            assertEquals(1, history.get("entriesAdded"));
            assertEquals("entry-D", history.get("entryId"));
            assertEquals("transaction-D", history.get("transactionId"));
            assertEquals("D", history.get("label"));
            assertEquals(position, history.get("positionBefore"));
            assertEquals(position + 1, history.get("positionAfter"));
        }
    }

    @Test
    void attributesOnlyFreshEntriesAfterFifoRollover() {
        final var prior = List.of(identifiedEntry(0, "A"), identifiedEntry(1, "B"));
        final var before = historySnapshot(prior, prior.size(), 11, "document", "manager");
        final var shifted = identifiedEntry(0, "B");
        final var after =
                historySnapshot(List.of(shifted, identifiedEntry(1, "C")), prior.size(), 12, "document", "manager");
        assertEquals("entry-C", writeHistoryTransition(before, after, 0.8F).get("entryId"));
        final var reused =
                historySnapshot(List.of(shifted, identifiedEntry(1, "A")), prior.size(), 12, "document", "manager");
        assertNoAttributedEntry(writeHistoryTransition(before, reused, 0.8F));
    }

    @Test
    void doesNotAttributeHistoryFromAnotherDocumentOrManager() {
        final HistorySnapshot before = historySnapshot(List.of(), 0, 11, "document", "manager");
        for (HistorySnapshot after : List.of(
                historySnapshot(List.of(identifiedEntry(0, "D")), 1, 12, "other-document", "manager"),
                historySnapshot(List.of(identifiedEntry(0, "D")), 1, 12, "document", "other-manager"))) {
            assertNoAttributedEntry(writeHistoryTransition(before, after, 0.8F));
        }
    }

    @Test
    void doesNotAttributeHistoryWithAChangedRetainedPrefix() {
        assertNoAttributedEntry(writeHistoryTransition(
                historySnapshot(List.of(identifiedEntry(0, "A")), 1, 11, "document", "manager"),
                historySnapshot(
                        List.of(identifiedEntry(0, "X"), identifiedEntry(1, "D")), 2, 12, "document", "manager"),
                0.8F));
    }

    @Test
    void doesNotReportAnExistingRedoEntryAsANewWrite() {
        final List<HistoryEntry> entries = List.of(identifiedEntry(0, "A"), identifiedEntry(1, "B"));
        assertNoAttributedEntry(writeHistoryTransition(
                historySnapshot(entries, 1, 11, "document", "manager"),
                historySnapshot(entries, 2, 12, "document", "manager"),
                0.8F));
    }

    @Test
    void noChangeAfterUndoDoesNotInventAnEntry() {
        final HistorySnapshot unchanged = historySnapshot(
                List.of(identifiedEntry(0, "A"), identifiedEntry(1, "B")), 1, 11, "document", "manager");
        assertNoAttributedEntry(writeHistoryTransition(unchanged, unchanged, 0.5F));
    }

    private static HistoryEntry identifiedEntry(final int index, final String label) {
        return new HistoryEntry(
                index,
                label,
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("entry-" + label)),
                Optional.of("transaction-" + label));
    }

    private static HistorySnapshot historySnapshot(
            final List<HistoryEntry> entries,
            final int position,
            final long revision,
            final String document,
            final String manager) {
        return new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                7,
                revision,
                position,
                entries,
                position > 0,
                position < entries.size(),
                document,
                manager);
    }

    private static Map<String, Object> writeHistoryTransition(
            final HistorySnapshot before, final HistorySnapshot after, final float intensity) {
        final FakeGlue glue = new FakeGlue("GlueA", "Glue", 0, 0.5F, "ArtA", "ArtB", List.of("ParamA"));
        final FakeFacade facade = new FakeFacade(List.of(glue));
        facade.history = before;
        glue.onChanged = () -> facade.history = after;
        final McpToolCatalog tools = new McpGlueDomain(facade, new McpExecutionBridge(immediateScheduler())).tools();
        final Map<String, Object> result = output(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of("operation", "set_intensity", "id", "GlueA", "intensity", intensity)));
        assertEquals(true, result.get("ok"));
        assertEquals(intensity == 0.5F ? "NO_CHANGE" : "APPLIED", result.get("outcome"));
        return object(result.get("history"));
    }

    private static void assertNoAttributedEntry(final Map<String, Object> history) {
        assertEquals(0, history.get("entriesAdded"));
        assertNull(history.get("entryId"));
        assertNull(history.get("transactionId"));
        assertNull(history.get("label"));
    }

    @Test
    void exposesAllFiveVerifiedGlueSettersWithFreshReadback() {
        final FakeGlue glue =
                new FakeGlue("GlueEyeL", "Left eye glue", 0, 0.45F, "ArtEyeL", "ArtFace", List.of("ParamEyeLOpen"));
        final FakeFacade facade = new FakeFacade(List.of(glue));
        final McpToolCatalog tools = new McpGlueDomain(facade, new McpExecutionBridge(immediateScheduler())).tools();

        Map<String, Object> state = state(tools, "GlueEyeL");
        assertApplied(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of(
                        "operation", "set_name",
                        "id", "GlueEyeL",
                        "name", "Eye seam",
                        "expectedState", state)));

        state = state(tools, "GlueEyeL");
        final Map<String, Object> rename = output(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of(
                        "operation", "set_id",
                        "id", "GlueEyeL",
                        "newId", "GlueEyeLeft",
                        "expectedState", state)));
        assertEquals("APPLIED", rename.get("outcome"));
        assertEquals(
                "GlueEyeLeft",
                object(object(rename.get("result")).get("readback")).get("id"));

        state = state(tools, "GlueEyeLeft");
        assertApplied(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of(
                        "operation", "set_drawable_a",
                        "id", "GlueEyeLeft",
                        "drawableId", "ArtEyeHighlight",
                        "expectedState", state)));

        state = state(tools, "GlueEyeLeft");
        assertApplied(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of(
                        "operation", "set_drawable_b",
                        "id", "GlueEyeLeft",
                        "drawableId", "ArtHead",
                        "expectedState", state)));

        final Map<String, Object> readback =
                object(output(tools.call(McpGlueDomain.GLUES_READ, Map.of("operation", "get", "id", "GlueEyeLeft")))
                        .get("result"));
        assertEquals("Eye seam", readback.get("name"));
        assertEquals("ArtEyeHighlight", readback.get("drawableAId"));
        assertEquals("ArtHead", readback.get("drawableBId"));
    }

    @Test
    void exactActiveProviderVersionIsPublicAndInvalidatesOlderStateTokens() {
        for (String version : McpGlueDomain.SUPPORTED_VERSIONS) {
            final FakeFacade facade = new FakeFacade(
                    List.of(new FakeGlue("GlueA", "Glue", 0, 0.5F, "ArtA", "ArtB", List.of("ParamA"))), true, version);
            final McpToolCatalog tools =
                    new McpGlueDomain(facade, new McpExecutionBridge(immediateScheduler())).tools();

            final Map<String, Object> read =
                    output(tools.call(McpGlueDomain.GLUES_READ, Map.of("operation", "get", "id", "GlueA")));
            assertEquals(version, object(read.get("provider")).get("activeVersion"));
            assertEquals(version, object(read.get("stateToken")).get("providerVersion"));
        }

        final FakeGlue glue = new FakeGlue("GlueA", "Glue", 0, 0.5F, "ArtA", "ArtB", List.of("ParamA"));
        final FakeFacade facade = new FakeFacade(List.of(glue), true, "5.3.02");
        final McpToolCatalog tools = new McpGlueDomain(facade, new McpExecutionBridge(immediateScheduler())).tools();
        final Map<String, Object> oldState = state(tools, "GlueA");
        facade.providerVersion = "5.3.03";

        final Map<String, Object> stale = output(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of("operation", "set_intensity", "id", "GlueA", "intensity", 0.75, "expectedState", oldState)));
        assertFalse((Boolean) stale.get("ok"));
        assertEquals("REJECTED_STALE", stale.get("outcome"));
        assertEquals(0.5F, glue.intensity());
    }

    @Test
    void capabilityLedgerPublishesExactGlueProviderVersionsWithoutRangeInference() {
        final McpExecutionBridge execution = new McpExecutionBridge(immediateScheduler());
        final McpToolCatalog base = new McpGlueDomain(
                        new FakeFacade(
                                List.of(new FakeGlue("GlueA", "Glue", 0, 0.5F, "ArtA", "ArtB", List.of("ParamA")))),
                        execution)
                .tools();
        final McpToolCatalog attached = McpTransactionDomain.attach(
                base, AuthoringTransactionService.unavailable(), execution, catalog -> catalog);

        final Map<String, Object> output = output(attached.call(McpCapabilitiesDomain.CAPABILITIES_READ, Map.of()));
        final Map<String, Object> glueWrite = array(output.get("operations")).stream()
                .map(McpGlueDomainTest::object)
                .filter(operation -> McpGlueDomain.GLUES_WRITE.equals(operation.get("name")))
                .findFirst()
                .orElseThrow();

        assertEquals(McpGlueDomain.GLUE_CAPABILITY_ID, glueWrite.get("providerCapabilityId"));
        assertEquals(McpGlueDomain.SUPPORTED_VERSIONS, glueWrite.get("supportedVersions"));
        assertTrue(((List<?>) glueWrite.get("supportedVersions"))
                .stream().noneMatch(version -> ((String) version).contains("-") || ((String) version).contains("+")));
        final Map<String, Map<String, Object>> operationAvailability = array(glueWrite.get("operations")).stream()
                .map(McpGlueDomainTest::object)
                .collect(java.util.stream.Collectors.toMap(
                        operation -> (String) operation.get("operation"), operation -> operation));
        assertEquals("AVAILABLE", operationAvailability.get("set_intensity").get("availability"));
        assertEquals(
                "RUNTIME_VERIFIED", operationAvailability.get("set_intensity").get("undoVerification"));
        assertEquals(true, operationAvailability.get("set_intensity").get("transactionEligible"));
        assertEquals(
                McpGlueDomain.SUPPORTED_VERSIONS,
                operationAvailability.get("set_intensity").get("supportedVersions"));
        for (String operation : List.of("set_vertex_bindings", "create", "delete")) {
            assertEquals("AVAILABLE", operationAvailability.get(operation).get("availability"));
            assertEquals(
                    "RUNTIME_VERIFIED", operationAvailability.get(operation).get("undoVerification"));
            assertEquals(true, operationAvailability.get(operation).get("transactionEligible"));
            assertEquals(
                    McpGlueDomain.SUPPORTED_VERSIONS,
                    operationAvailability.get(operation).get("supportedVersions"));
        }
    }

    @Test
    void setVertexBindingsAndCreateWithVertexBindingsRoundTrip() {
        final FakeFacade facade = new FakeFacade(List.of());
        final McpToolCatalog tools = new McpGlueDomain(facade, new McpExecutionBridge(immediateScheduler())).tools();

        final List<Map<String, Object>> initialBindings = List.of(
                Map.of("vertexIndexA", 0, "vertexIndexB", 2, "weightA", 0.25, "weightB", 0.75),
                Map.of("vertexIndexA", 1, "vertexIndexB", 3, "weightA", 0.6, "weightB", 0.4));
        final Map<String, Object> created = output(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of(
                        "operation", "create",
                        "name", "Weighted Seam",
                        "drawableAId", "ArtArmL",
                        "drawableBId", "ArtTorso",
                        "vertexBindings", initialBindings)));
        assertTrue((Boolean) created.get("ok"), created.toString());
        final String createdId = (String) object(created.get("target")).get("id");
        final List<Object> createdBindings =
                array(object(object(created.get("result")).get("readback")).get("vertexBindings"));
        assertEquals(2, createdBindings.size());
        assertEquals(0, object(createdBindings.get(0)).get("vertexIndexA"));
        assertEquals(2, object(createdBindings.get(0)).get("vertexIndexB"));
        assertEquals(0.25F, ((Number) object(createdBindings.get(0)).get("weightA")).floatValue());
        assertEquals(0.75F, ((Number) object(createdBindings.get(0)).get("weightB")).floatValue());

        final Map<String, Object> state = state(tools, createdId);
        final Map<String, Object> updated = output(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of(
                        "operation",
                        "set_vertex_bindings",
                        "id",
                        createdId,
                        "vertexBindings",
                        List.of(Map.of("vertexIndexA", 4, "vertexIndexB", 5, "weightA", 0.5, "weightB", 0.5)),
                        "expectedState",
                        state)));
        assertTrue((Boolean) updated.get("ok"), updated.toString());
        assertEquals("APPLIED", updated.get("outcome"));
        final List<Object> updatedBindings =
                array(object(object(updated.get("result")).get("readback")).get("vertexBindings"));
        assertEquals(1, updatedBindings.size());
        assertEquals(4, object(updatedBindings.get(0)).get("vertexIndexA"));
        assertEquals(5, object(updatedBindings.get(0)).get("vertexIndexB"));
        assertEquals(0.5F, ((Number) object(updatedBindings.get(0)).get("weightA")).floatValue());
        assertEquals(0.5F, ((Number) object(updatedBindings.get(0)).get("weightB")).floatValue());

        org.junit.jupiter.api.Assertions.assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> tools.call(
                        McpGlueDomain.GLUES_WRITE,
                        Map.of(
                                "operation",
                                "set_vertex_bindings",
                                "id",
                                createdId,
                                "vertexBindings",
                                List.of(Map.of(
                                        "vertexIndexA", 0, "vertexIndexB", 1, "weightA", 1.5, "weightB", 0.5)))));
    }

    @Test
    void createAndDeleteGlueReturnReadbackAndHistoryReceipts() {
        final FakeFacade facade = new FakeFacade(List.of());
        final McpToolCatalog tools = new McpGlueDomain(facade, new McpExecutionBridge(immediateScheduler())).tools();

        final Map<String, Object> created = output(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of(
                        "operation", "create",
                        "name", "Arm Seam",
                        "drawableAId", "ArtArmL",
                        "drawableBId", "ArtTorso")));
        assertTrue((Boolean) created.get("ok"), created.toString());
        assertEquals("create", created.get("operation"));
        assertEquals("APPLIED", created.get("outcome"));
        final String createdId = (String) object(created.get("target")).get("id");
        assertTrue(createdId.startsWith("Glue"));
        final Map<String, Object> createResult = object(created.get("result"));
        assertNull(createResult.get("before"));
        assertEquals("Arm Seam", object(createResult.get("after")).get("name"));
        assertEquals("ArtArmL", object(createResult.get("readback")).get("drawableAId"));
        assertEquals("ArtTorso", object(createResult.get("readback")).get("drawableBId"));
        assertEquals(1, object(created.get("history")).get("entriesAdded"));

        final Map<String, Object> sameDrawable = output(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of(
                        "operation", "create",
                        "name", "Invalid Seam",
                        "drawableAId", "ArtArmL",
                        "drawableBId", "ArtArmL")));
        assertFalse((Boolean) sameDrawable.get("ok"));
        assertEquals("NOT_APPLIED", sameDrawable.get("outcome"));
        assertEquals("INVALID_ARGUMENT", object(sameDrawable.get("error")).get("code"));

        final Map<String, Object> missingMesh = output(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of(
                        "operation", "create",
                        "name", "Missing Mesh Seam",
                        "drawableAId", "ArtMissing",
                        "drawableBId", "ArtTorso")));
        assertFalse((Boolean) missingMesh.get("ok"));
        assertEquals("NOT_APPLIED", missingMesh.get("outcome"));
        assertEquals("ART_MESH_NOT_FOUND", object(missingMesh.get("error")).get("code"));

        final Map<String, Object> deleted =
                output(tools.call(McpGlueDomain.GLUES_WRITE, Map.of("operation", "delete", "id", createdId)));
        assertTrue((Boolean) deleted.get("ok"), deleted.toString());
        assertEquals("delete", deleted.get("operation"));
        assertEquals("APPLIED", deleted.get("outcome"));
        final Map<String, Object> deleteResult = object(deleted.get("result"));
        assertEquals("Arm Seam", object(deleteResult.get("before")).get("name"));
        assertNull(deleteResult.get("after"));
        assertNull(deleteResult.get("readback"));
        assertEquals(1, object(deleted.get("history")).get("entriesAdded"));

        final Map<String, Object> deleteMissing =
                output(tools.call(McpGlueDomain.GLUES_WRITE, Map.of("operation", "delete", "id", createdId)));
        assertFalse((Boolean) deleteMissing.get("ok"));
        assertEquals("NOT_APPLIED", deleteMissing.get("outcome"));
        assertEquals("GLUE_NOT_FOUND", object(deleteMissing.get("error")).get("code"));
    }

    @Test
    void transactionCanReferenceGlueReadAndWriteOutputsAndCommitsOneHistoryEntry() {
        final FakeGlue glue = new FakeGlue("GlueA", "Glue", 0, 0.5F, "ArtA", "ArtB", List.of("ParamA"));
        final FakeFacade facade = new FakeFacade(List.of(glue));
        final McpExecutionBridge execution = new McpExecutionBridge(immediateScheduler());
        final McpToolCatalog tools = McpTransactionDomain.attach(
                new McpGlueDomain(facade, execution).tools(),
                new GroupingTransactionService(facade),
                execution,
                catalog -> catalog);

        final Map<String, Object> output = output(tools.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of(
                        "label",
                        "Adjust GlueA",
                        "steps",
                        List.of(
                                Map.of(
                                        "id",
                                        "read",
                                        "tool",
                                        McpGlueDomain.GLUES_READ,
                                        "arguments",
                                        Map.of("operation", "get", "id", "GlueA")),
                                Map.of(
                                        "id",
                                        "rename",
                                        "tool",
                                        McpGlueDomain.GLUES_WRITE,
                                        "arguments",
                                        Map.of(
                                                "operation", "set_name",
                                                "id", ref("read", "/result/id"),
                                                "name", "Adjusted glue")),
                                Map.of(
                                        "id",
                                        "intensity",
                                        "tool",
                                        McpGlueDomain.GLUES_WRITE,
                                        "arguments",
                                        Map.of(
                                                "operation",
                                                "set_intensity",
                                                "id",
                                                ref("rename", "/result/readback/id"),
                                                "intensity",
                                                0.8)),
                                Map.of(
                                        "id",
                                        "drawableA",
                                        "tool",
                                        McpGlueDomain.GLUES_WRITE,
                                        "arguments",
                                        Map.of(
                                                "operation", "set_drawable_a",
                                                "id", ref("intensity", "/result/readback/id"),
                                                "drawableId", "ArtB")),
                                Map.of(
                                        "id",
                                        "drawableB",
                                        "tool",
                                        McpGlueDomain.GLUES_WRITE,
                                        "arguments",
                                        Map.of(
                                                "operation", "set_drawable_b",
                                                "id", ref("drawableA", "/result/readback/id"),
                                                "drawableId", "ArtA")),
                                Map.of(
                                        "id",
                                        "identifier",
                                        "tool",
                                        McpGlueDomain.GLUES_WRITE,
                                        "arguments",
                                        Map.of(
                                                "operation", "set_id",
                                                "id", ref("drawableB", "/result/readback/id"),
                                                "newId", "GlueRenamed")),
                                Map.of(
                                        "id",
                                        "verify",
                                        "tool",
                                        McpGlueDomain.GLUES_READ,
                                        "arguments",
                                        Map.of("operation", "get", "id", ref("identifier", "/result/readback/id")))))));

        assertTrue((Boolean) output.get("ok"));
        assertEquals("COMMITTED", output.get("outcome"));
        assertEquals(7, array(output.get("steps")).size());
        final Map<String, Object> receipt = object(output.get("receipt"));
        assertEquals("Adjust GlueA", receipt.get("label"));
        assertEquals(11L, ((Number) object(receipt.get("historyBefore")).get("revision")).longValue());
        assertEquals(12L, ((Number) object(receipt.get("historyAfter")).get("revision")).longValue());
        assertEquals(new GlueId("GlueRenamed"), glue.id());
        assertEquals("Adjusted glue", glue.name());
        assertEquals(0.8F, glue.intensity());
        assertEquals(new ArtMeshId("ArtB"), glue.drawableAId());
        assertEquals(new ArtMeshId("ArtA"), glue.drawableBId());
        assertEquals(1, facade.history.entries().size());
    }

    private static Map<String, Object> ref(final String step, final String pointer) {
        return Map.of("$ref", Map.of("step", step, "pointer", pointer));
    }

    @Test
    void readFailuresDistinguishAbsentGlueAndAbsentActiveModel() {
        final McpExecutionBridge execution = new McpExecutionBridge(immediateScheduler());
        final McpToolCatalog available = new McpGlueDomain(
                        new FakeFacade(
                                List.of(new FakeGlue("GlueA", "Glue", 0, 0.5F, "ArtA", "ArtB", List.of("ParamA")))),
                        execution)
                .tools();

        final Map<String, Object> missing =
                output(available.call(McpGlueDomain.GLUES_READ, Map.of("operation", "get", "id", "GlueMissing")));
        assertFalse((Boolean) missing.get("ok"));
        assertEquals("AVAILABLE", missing.get("availability"));
        assertEquals("GLUE_NOT_FOUND", object(missing.get("error")).get("code"));
        assertTrue(missing.get("stateToken") instanceof Map<?, ?>);
        assertEquals("5.3.02", object(missing.get("provider")).get("activeVersion"));

        final McpToolCatalog absent = new McpGlueDomain(new FakeFacade(List.of(), false), execution).tools();
        final Map<String, Object> noModel = output(absent.call(McpGlueDomain.GLUES_READ, Map.of("operation", "list")));
        assertFalse((Boolean) noModel.get("ok"));
        assertEquals("UNAVAILABLE", noModel.get("availability"));
        assertEquals("NO_ACTIVE_MODEL", object(noModel.get("error")).get("code"));
        assertEquals(null, noModel.get("stateToken"));
    }

    @Test
    void unsupportedGlueProviderVersionFailsClosedBeforeReadingOrWriting() {
        final FakeGlue glue = new FakeGlue("GlueA", "Glue", 0, 0.5F, "ArtA", "ArtB", List.of("ParamA"));
        final McpToolCatalog tools = new McpGlueDomain(
                        new FakeFacade(List.of(glue), true, "5.4.00"), new McpExecutionBridge(immediateScheduler()))
                .tools();

        final Map<String, Object> read = output(tools.call(McpGlueDomain.GLUES_READ, Map.of("operation", "list")));
        assertFalse((Boolean) read.get("ok"));
        assertEquals("UNAVAILABLE", read.get("availability"));
        assertEquals("NO_VERIFIED_PROVIDER", object(read.get("error")).get("code"));

        final Map<String, Object> write = output(tools.call(
                McpGlueDomain.GLUES_WRITE, Map.of("operation", "set_intensity", "id", "GlueA", "intensity", 0.8)));
        assertFalse((Boolean) write.get("ok"));
        assertEquals("UNAVAILABLE", write.get("outcome"));
        assertEquals("NO_VERIFIED_PROVIDER", object(write.get("error")).get("code"));
        assertEquals(0.5F, glue.intensity());
    }

    @Test
    void noOpStaleAndUnavailableOperationsDoNotChangeGlueOrHistory() {
        final FakeGlue glue = new FakeGlue("GlueA", "Glue", 0, 0.5F, "ArtA", "ArtB", List.of("ParamA"));
        final FakeFacade facade = new FakeFacade(List.of(glue));
        final McpToolCatalog tools = new McpGlueDomain(facade, new McpExecutionBridge(immediateScheduler())).tools();

        final Map<String, Object> current = state(tools, "GlueA");
        final Map<String, Object> noChange = output(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of("operation", "set_intensity", "id", "GlueA", "intensity", 0.5, "expectedState", current)));
        assertEquals("NO_CHANGE", noChange.get("outcome"));
        assertEquals(0, object(noChange.get("history")).get("entriesAdded"));
        assertEquals(11L, ((Number) object(noChange.get("history")).get("revisionAfter")).longValue());

        final Map<String, Object> staleState = new java.util.LinkedHashMap<>(current);
        staleState.put("historyRevision", 10L);
        final Map<String, Object> stale = output(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of("operation", "set_intensity", "id", "GlueA", "intensity", 0.75, "expectedState", staleState)));
        assertFalse((Boolean) stale.get("ok"));
        assertEquals("REJECTED_STALE", stale.get("outcome"));
        assertEquals(0.5F, glue.intensity());
        assertEquals(11L, facade.history.revision());

        final Map<String, Object> staleCreate = output(tools.call(
                McpGlueDomain.GLUES_WRITE,
                Map.of(
                        "operation", "create",
                        "name", "Stale Glue",
                        "drawableAId", "ArtA",
                        "drawableBId", "ArtB",
                        "expectedState", staleState)));
        assertFalse((Boolean) staleCreate.get("ok"));
        assertEquals("REJECTED_STALE", staleCreate.get("outcome"));

        final Map<String, Object> staleDelete = output(tools.call(
                McpGlueDomain.GLUES_WRITE, Map.of("operation", "delete", "id", "GlueA", "expectedState", staleState)));
        assertFalse((Boolean) staleDelete.get("ok"));
        assertEquals("REJECTED_STALE", staleDelete.get("outcome"));

        assertEquals(0.5F, glue.intensity());
        assertEquals(11L, facade.history.revision());
    }

    @Test
    void writeFailuresDistinguishPermissionRollbackAndUnknownOutcome() {
        final McpExecutionBridge execution = new McpExecutionBridge(immediateScheduler());

        final FakeGlue deniedGlue = new FakeGlue("GlueDenied", "Denied", 0, 0.5F, "ArtA", "ArtB", List.of("ParamA"));
        deniedGlue.failIntensityBefore(new SecurityException("denied"));
        final Map<String, Object> denied = output(new McpGlueDomain(new FakeFacade(List.of(deniedGlue)), execution)
                .tools()
                .call(
                        McpGlueDomain.GLUES_WRITE,
                        Map.of(
                                "operation", "set_intensity",
                                "id", "GlueDenied",
                                "intensity", 0.8)));
        assertEquals("NOT_APPLIED", denied.get("outcome"));
        assertEquals("PERMISSION_DENIED", object(denied.get("error")).get("code"));
        assertEquals(0.5F, deniedGlue.intensity());

        final FakeGlue restoredGlue =
                new FakeGlue("GlueRestored", "Restored", 0, 0.5F, "ArtA", "ArtB", List.of("ParamA"));
        restoredGlue.failIntensityAfter(new IllegalStateException("native write failed after compensation"), true);
        final Map<String, Object> restored = output(new McpGlueDomain(new FakeFacade(List.of(restoredGlue)), execution)
                .tools()
                .call(
                        McpGlueDomain.GLUES_WRITE,
                        Map.of(
                                "operation", "set_intensity",
                                "id", "GlueRestored",
                                "intensity", 0.8)));
        assertEquals("ROLLED_BACK", restored.get("outcome"));
        assertEquals("WRITE_ROLLED_BACK", object(restored.get("error")).get("code"));
        assertEquals(0.5F, restoredGlue.intensity());

        final FakeGlue unknownGlue = new FakeGlue("GlueUnknown", "Unknown", 0, 0.5F, "ArtA", "ArtB", List.of("ParamA"));
        unknownGlue.failIntensityAfter(new IllegalStateException("native write failed without recovery"), false);
        final Map<String, Object> unknown = output(new McpGlueDomain(new FakeFacade(List.of(unknownGlue)), execution)
                .tools()
                .call(
                        McpGlueDomain.GLUES_WRITE,
                        Map.of(
                                "operation", "set_intensity",
                                "id", "GlueUnknown",
                                "intensity", 0.8)));
        assertEquals("OUTCOME_UNKNOWN", unknown.get("outcome"));
        assertEquals("WRITE_FAILED", object(unknown.get("error")).get("code"));
        assertEquals(0.8F, unknownGlue.intensity());
    }

    private static Map<String, Object> state(final McpToolCatalog tools, final String id) {
        return object(output(tools.call(McpGlueDomain.GLUES_READ, Map.of("operation", "get", "id", id)))
                .get("stateToken"));
    }

    private static void assertApplied(final Map<String, Object> envelope) {
        assertEquals("APPLIED", output(envelope).get("outcome"));
    }

    private static UiScheduler immediateScheduler() {
        return FakeDirectUiScheduler.immediateWithUnsupportedLater();
    }

    private static final class FakeFacade implements CubismFacade {
        private final FakeModel model;
        private final boolean active;
        private String providerVersion;
        private final ModelSnapshot modelSnapshot =
                new ModelSnapshot("model-1", "Model", List.of(), List.of(), List.of(), List.of());
        private final DocumentSnapshot document =
                new DocumentSnapshot("document-1", "Model", "model.cmo3", Optional.empty(), Optional.of(modelSnapshot));
        private HistorySnapshot history =
                new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 7, 11, 0, List.of(), false, false);

        private FakeFacade(final List<FakeGlue> glues) {
            this(glues, true, "5.3.02");
        }

        private FakeFacade(final List<FakeGlue> glues, final boolean active) {
            this(glues, active, "5.3.02");
        }

        private FakeFacade(final List<FakeGlue> glues, final boolean active, final String providerVersion) {
            this.providerVersion = providerVersion;
            this.model = new FakeModel(glues, () -> this.providerVersion, this::recordHistoryChange);
            this.active = active;
            glues.forEach(glue -> glue.onChanged = this::recordHistoryChange);
        }

        private boolean transactionActive;
        private int pendingHistoryChanges;

        private void recordHistoryChange() {
            if (transactionActive) {
                pendingHistoryChanges++;
            } else {
                appendHistoryEntry("Glue change");
            }
        }

        private void appendHistoryEntry(final String label) {
            final List<HistoryEntry> entries = new ArrayList<>(history.entries());
            entries.add(new HistoryEntry(entries.size(), label, true));
            history = new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    history.generation(),
                    history.revision() + 1,
                    entries.size(),
                    entries,
                    true,
                    false);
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
            return active ? Optional.of(document) : Optional.empty();
        }

        @Override
        public Optional<ModelSnapshot> activeModel() {
            return active ? Optional.of(modelSnapshot) : Optional.empty();
        }

        @Override
        public boolean isHostPresent() {
            return active;
        }

        @Override
        public CubismModelAccess model() {
            return () -> {
                if (!active) throw new IllegalStateException("No active Cubism model");
                return model;
            };
        }

        @Override
        public CubismHistory history() {
            return new CubismHistory() {
                @Override
                public HistorySnapshot snapshot() {
                    return history;
                }

                @Override
                public HistoryMoveResult moveTo(
                        final long expectedGeneration, final long expectedRevision, final int position) {
                    throw new UnsupportedOperationException();
                }
            };
        }
    }

    private static final class GroupingTransactionService implements AuthoringTransactionService {

        private final FakeFacade facade;
        private int sequence;

        private GroupingTransactionService(final FakeFacade facade) {
            this.facade = facade;
        }

        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            final HistorySnapshot before = facade.history;
            facade.transactionActive = true;
            facade.pendingHistoryChanges = 0;
            try {
                final T value = work.run();
                final boolean changed = facade.pendingHistoryChanges > 0;
                if (changed) facade.appendHistoryEntry(options.label());
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "transaction-" + ++sequence,
                        options.label(),
                        before,
                        facade.history,
                        changed ? Optional.of("history-entry-" + sequence) : Optional.empty());
                return changed
                        ? AuthoringTransactionResult.committed(value, receipt)
                        : AuthoringTransactionResult.noChange(value, receipt);
            } catch (Exception failure) {
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "transaction-" + ++sequence, options.label(), before, facade.history, Optional.empty());
                return AuthoringTransactionResult.rolledBack(receipt, "mcp.glue.transaction.failed");
            } finally {
                facade.transactionActive = false;
                facade.pendingHistoryChanges = 0;
            }
        }
    }

    private static final class FakeModel extends dev.turboism.test.fake.FakeModel {
        private final List<FakeGlue> backingGlues;
        private final java.util.function.Supplier<String> providerVersion;
        private final Runnable onChanged;
        private int createdSequence;

        private FakeModel(
                final List<FakeGlue> glueList,
                final java.util.function.Supplier<String> providerVersion,
                final Runnable onChanged) {
            this.backingGlues = new ArrayList<>(glueList);
            this.providerVersion = providerVersion;
            this.onChanged = onChanged;
            glueList.forEach(this::addGlue);
            withGlueProviderVersion(() -> Optional.of(providerVersion.get()));
        }

        @Override
        public dev.turboism.sdk.cubism.model.Glues glues() {
            return new dev.turboism.sdk.cubism.model.Glues() {
                @Override
                public List<Glue> all() {
                    return List.copyOf(backingGlues);
                }

                @Override
                public Glue find(final GlueId id) {
                    return backingGlues.stream()
                            .filter(glue -> glue.id().equals(id))
                            .findFirst()
                            .orElseThrow(() -> new java.util.NoSuchElementException("Absent glue: " + id.value()));
                }

                @Override
                public Glue create(final String name, final ArtMeshId drawableA, final ArtMeshId drawableB) {
                    return create(name, drawableA, drawableB, List.of());
                }

                @Override
                public Glue create(
                        final String name,
                        final ArtMeshId drawableA,
                        final ArtMeshId drawableB,
                        final List<GlueVertexBinding> vertexBindings) {
                    if (drawableA.equals(drawableB)) {
                        throw new IllegalArgumentException(
                                "Glue targets drawableA and drawableB must be distinct ArtMeshes.");
                    }
                    if ("ArtMissing".equals(drawableA.value()) || "ArtMissing".equals(drawableB.value())) {
                        throw new java.util.NoSuchElementException("Cubism ArtMesh is absent: ArtMissing");
                    }
                    final FakeGlue created = new FakeGlue(
                            "GlueCreated_" + (++createdSequence),
                            name,
                            backingGlues.size(),
                            1.0F,
                            drawableA.value(),
                            drawableB.value(),
                            List.of(),
                            vertexBindings);
                    created.onChanged = onChanged;
                    backingGlues.add(created);
                    onChanged.run();
                    return created;
                }

                @Override
                public void remove(final GlueId id) {
                    final boolean removed =
                            backingGlues.removeIf(glue -> glue.id().equals(id));
                    if (!removed) {
                        throw new java.util.NoSuchElementException("Absent glue: " + id.value());
                    }
                    onChanged.run();
                }

                @Override
                public Optional<String> providerVersion() {
                    return Optional.of(providerVersion.get());
                }
            };
        }
    }

    private static final class FakeGlue implements Glue {
        private GlueId id;
        private String name;
        private final int index;
        private float intensity;
        private ArtMeshId drawableAId;
        private ArtMeshId drawableBId;
        private final List<ParameterId> parameterIds;
        private List<GlueVertexBinding> vertexBindings;
        private Runnable onChanged = () -> {};
        private RuntimeException intensityFailureBefore;
        private RuntimeException intensityFailureAfter;
        private boolean restoreIntensityAfterFailure;

        private FakeGlue(
                final String id,
                final String name,
                final int index,
                final float intensity,
                final String drawableAId,
                final String drawableBId,
                final List<String> parameterIds) {
            this(id, name, index, intensity, drawableAId, drawableBId, parameterIds, List.of());
        }

        private FakeGlue(
                final String id,
                final String name,
                final int index,
                final float intensity,
                final String drawableAId,
                final String drawableBId,
                final List<String> parameterIds,
                final List<GlueVertexBinding> vertexBindings) {
            this.id = new GlueId(id);
            this.name = name;
            this.index = index;
            this.intensity = intensity;
            this.drawableAId = new ArtMeshId(drawableAId);
            this.drawableBId = new ArtMeshId(drawableBId);
            this.parameterIds = parameterIds.stream().map(ParameterId::new).toList();
            this.vertexBindings = List.copyOf(vertexBindings);
        }

        @Override
        public GlueId id() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public void setName(final String value) {
            if (!name.equals(value)) {
                name = value;
                onChanged.run();
            }
        }

        @Override
        public void setId(final GlueId value) {
            if (!id.equals(value)) {
                id = value;
                onChanged.run();
            }
        }

        private void failIntensityBefore(final RuntimeException failure) {
            intensityFailureBefore = failure;
        }

        private void failIntensityAfter(final RuntimeException failure, final boolean restore) {
            intensityFailureAfter = failure;
            restoreIntensityAfterFailure = restore;
        }

        @Override
        public float intensity() {
            return intensity;
        }

        @Override
        public void setIntensity(final float value) {
            if (intensityFailureBefore != null) throw intensityFailureBefore;
            if (Float.compare(intensity, value) != 0) {
                final float original = intensity;
                intensity = value;
                if (intensityFailureAfter != null) {
                    if (restoreIntensityAfterFailure) intensity = original;
                    throw intensityFailureAfter;
                }
                onChanged.run();
            }
        }

        @Override
        public void setDrawableA(final ArtMeshId value) {
            if (!drawableAId.equals(value)) {
                drawableAId = value;
                onChanged.run();
            }
        }

        @Override
        public void setDrawableB(final ArtMeshId value) {
            if (!drawableBId.equals(value)) {
                drawableBId = value;
                onChanged.run();
            }
        }

        @Override
        public int index() {
            return index;
        }

        @Override
        public int drawableA() {
            return 0;
        }

        @Override
        public int drawableB() {
            return 1;
        }

        @Override
        public IntSequence parameters() {
            return new IntSequence() {
                @Override
                public int size() {
                    return parameterIds.size();
                }

                @Override
                public int get(final int index) {
                    return index;
                }
            };
        }

        @Override
        public ArtMeshId drawableAId() {
            return drawableAId;
        }

        @Override
        public ArtMeshId drawableBId() {
            return drawableBId;
        }

        @Override
        public List<ParameterId> parameterIds() {
            return parameterIds;
        }

        @Override
        public List<GlueVertexBinding> vertexBindings() {
            return vertexBindings;
        }

        @Override
        public void setVertexBindings(final List<GlueVertexBinding> value) {
            final List<GlueVertexBinding> copy = List.copyOf(value);
            if (!vertexBindings.equals(copy)) {
                vertexBindings = copy;
                onChanged.run();
            }
        }
    }

    @SuppressWarnings("unchecked")
    @Test
    void loneSurrogatesInHostDataAreReplacedNotMisreported() {
        // A lone surrogate in host-provided names cannot be strict-JSON
        // encoded; the envelope must replace it with U+FFFD and still return
        // the result, not an INVALID_ARGUMENT encoding failure.
        final FakeGlue glue = new FakeGlue(
                "GlueLone",
                "lone " + (char) 0xD800 + " surrogate " + (char) 0xDC00,
                0,
                0.5F,
                "ArtA",
                "ArtB",
                List.of("ParamA"));
        final McpGlueDomain domain =
                new McpGlueDomain(new FakeFacade(List.of(glue)), new McpExecutionBridge(immediateScheduler()));

        final Map<String, Object> envelope = domain.tools().call(McpGlueDomain.GLUES_READ, Map.of("operation", "list"));
        final Map<String, Object> output = output(envelope);

        assertTrue((Boolean) output.get("ok"), "unencodable host text must not fail the read");
        final Map<String, Object> result = object(output.get("result"));
        final Map<String, Object> projected = object(array(result.get("items")).get(0));
        assertEquals("lone \uFFFD surrogate \uFFFD", projected.get("name"));
        // The text channel and the structured channel carry the same encoded value.
        final Map<String, Object> block = object(array(envelope.get("content")).get(0));
        final Object reparsed = dev.turboism.sdk.json.Json.parseObject(
                ((String) block.get("text")).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        final Map<String, Object> reparsedItem = object(
                array(object(object(reparsed).get("result")).get("items")).get(0));
        assertEquals(
                projected.get("name"),
                reparsedItem.get("name"),
                "content text must carry the same sanitized name as structuredContent");
    }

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
