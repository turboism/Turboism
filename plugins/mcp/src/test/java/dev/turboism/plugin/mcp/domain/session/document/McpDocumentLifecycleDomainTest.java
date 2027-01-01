package dev.turboism.plugin.mcp.domain.session.document;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterStructureDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterStructureDomainTest;
import dev.turboism.plugin.mcp.domain.session.reference.McpReferenceComparison;
import dev.turboism.plugin.mcp.domain.session.reference.McpReferenceDomain;
import dev.turboism.plugin.mcp.domain.session.reference.McpReferenceTransfers;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpSchemas;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.*;
import dev.turboism.sdk.cubism.command.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;

class McpDocumentLifecycleDomainTest {
    static DocumentSnapshot doc(String id, String modelId) {
        return new DocumentSnapshot(
                id,
                "Model " + id,
                "omitted",
                Optional.empty(),
                modelId == null
                        ? Optional.empty()
                        : Optional.of(new ModelSnapshot(modelId, "Model", List.of(), List.of(), List.of(), List.of())),
                modelId == null ? DocumentKind.IMAGE : DocumentKind.MODEL,
                Optional.of("content-" + id),
                Optional.empty());
    }

    @Test
    void discoversEmptyAndMixedDocumentsWithoutFilesystemPathsOrChanges() {
        var f = new Fixture();
        f.docs.add(doc("image", null));
        var read = f.read();
        assertEquals(true, read.get("ok"), read.toString());
        var state = (Map<?, ?>) read.get("state");
        var project = (Map<?, ?>) state.get("project");
        assertEquals(2, ((List<?>) project.get("documents")).size());
        assertFalse(read.toString().contains("should-not-appear"));
        assertFalse(read.toString().contains("filePath"));
        assertEquals(0, f.commands);
        var e = new Fixture();
        e.docs.clear();
        e.active = null;
        e.projectId = null;
        var empty = e.read();
        assertEquals(true, empty.get("ok"));
        assertNull(((Map<?, ?>) empty.get("state")).get("project"));
        assertNull(((Map<?, ?>) empty.get("state")).get("activeDocument"));
    }

    @Test
    void unavailableAuthoringDoesNotPreventInventoryRead() {
        var f = new Fixture();
        f.authoringUnavailable = true;
        var read = f.read();
        assertEquals(true, read.get("ok"));
        assertNull(((Map<?, ?>) read.get("state")).get("authoringState"));
    }

    @Test
    void detectsForeignActiveDocumentAndDuplicateIdentities() {
        var g = new Fixture();
        g.docs.add(doc("other", "model-other"));
        g.active = doc("not-in-project", "foreign");
        assertEquals("STALE_STATE", g.read().get("error"));
        assertEquals(0, g.commands);

        var dup = new Fixture();
        dup.docs.add(doc("old", "model-old"));
        assertEquals(false, dup.read().get("ok"));
    }

    @Test
    void readToolRegistrationIsReadOnlyAndTransactionEligible() {
        var f = new Fixture();
        assertEquals(1, f.tools.definitions().size());
        assertTrue(f.tools.registration(McpDocumentLifecycleDomain.READ).exactOutputSchema());
        assertTrue(f.tools.registration(McpDocumentLifecycleDomain.READ).transactionEligible());
        assertEquals(
                McpOperationEffect.READ,
                f.tools.registration(McpDocumentLifecycleDomain.READ).effect());
    }

    @Test
    void pinsReferenceAcrossActivationAndGuardsQueuedWritesUntilRelease() {
        var f = new Fixture();
        var old = f.active;
        var target = doc("new", "model-new");
        f.docs.add(target);
        var documents = new McpDocumentLifecycleDomain(f.facade, f.service, f.execution, f::binding);
        var params = new McpParameterStructureDomainTest.Fixture();
        var model = McpParameterStructureDomainTest.proxy(CubismModel.class, (name, args) -> switch (name) {
            case "parts" -> McpParameterStructureDomainTest.proxy(Parts.class, (method, a) -> List.of());
            case "drawables" -> McpParameterStructureDomainTest.proxy(Drawables.class, (method, a) -> List.of());
            case "warpDeformers" ->
                McpParameterStructureDomainTest.proxy(WarpDeformers.class, (method, a) -> List.of());
            case "rotationDeformers" ->
                McpParameterStructureDomainTest.proxy(RotationDeformers.class, (method, a) -> List.of());
            case "parameters" -> params.model.parameters();
            case "parameterGroups" -> params.model.parameterGroups();
            default -> throw new UnsupportedOperationException();
        });
        java.util.function.Supplier<McpStoredAuthoringDomain.Context> context =
                () -> new McpStoredAuthoringDomain.Context(model, f.binding());
        var readers = McpToolCatalog.combine(
                new McpSpatialSummaryDomain(f.execution, context).tools(),
                new McpParameterStructureDomain(f.execution, context).tools());
        var refs = new McpReferenceDomain(f.facade, f.execution, documents, readers);
        final var spatial = (Map<?, ?>) readers.call(McpSpatialSummaryDomain.READ, Map.of("contains", "eye", "page", 2))
                .get("structuredContent");
        assertEquals(0L, ((Map<?, ?>) spatial.get("pagination")).get("total"));
        var write = McpRegisteredTool.typed(
                Map.of(
                        "name",
                        "test.write",
                        "title",
                        "Write",
                        "description",
                        "Test write",
                        "inputSchema",
                        McpSchemas.object(Map.of()),
                        "outputSchema",
                        McpSchemas.object(Map.of("ok", McpSchemas.constant(true)))),
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.UI_THREAD,
                true,
                McpVersionSupport.unscoped(),
                f.execution,
                args -> McpWriteResults.envelope(Map.of("ok", true)));
        f.tools = refs.protect(
                McpToolCatalog.combine(documents.tools(), refs.tools(), McpToolCatalog.of(List.of(write))));
        var snapshot = f.read().get("snapshotId");
        var tab =
                Map.<String, Object>of("snapshotId", snapshot, "documentId", "new", "expectedActiveDocumentId", "old");
        var pinned = f.call(
                McpReferenceDomain.SET, Map.of("snapshotId", snapshot, "documentId", "old", "modelId", "model-old"));
        assertEquals(true, pinned.get("ok"), pinned.toString());
        assertEquals(
                pinned,
                f.call(
                        McpReferenceDomain.SET,
                        Map.of("snapshotId", snapshot, "documentId", "old", "modelId", "model-old")));
        var ref = Map.<String, Object>of("referenceId", pinned.get("referenceId"));
        assertThrows(IllegalArgumentException.class, () -> f.call("test.write", Map.of()));
        assertThrows(IllegalArgumentException.class, () -> f.tools.callRaw("test.write", Map.of()));
        assertEquals(true, f.call(McpReferenceDomain.ACTIVATE, tab).get("ok"));
        assertEquals("STALE_STATE", f.call(McpReferenceDomain.ACTIVATE, tab).get("error"));
        assertEquals(1, f.commands);
        assertEquals(
                true,
                f.call(McpReferenceDomain.READY, Map.of("documentId", "new", "modelId", "model-new"))
                        .get("ready"));
        var transferArgs = Map.<String, Object>of(
                "referenceId",
                pinned.get("referenceId"),
                "documentId",
                "new",
                "modelId",
                "model-new",
                "snapshotId",
                f.read().get("snapshotId"),
                "parameterIds",
                List.of("a"));
        McpRequestRegistry.inSession("test", () -> {
            var source = refs.requireSource(transferArgs);
            refs.requireTarget(source, transferArgs);
            var request = new LinkedHashMap<>(McpReferenceTransfers.parameters(source, transferArgs));
            request.put(
                    "expectedState",
                    Map.of("documentId", "new", "modelId", "model-new", "historyGeneration", 1, "historyRevision", 0));
            assertTrue(
                    McpJsonSchema.validates(request, (Map<String, Object>) new McpParameterDomain(f.facade, f.execution)
                            .toolCatalog()
                            .registration(McpParameterDomain.PARAMETERS_WRITE)
                            .publicDefinition()
                            .get("inputSchema")));
            f.revision++;
            assertThrows(IllegalArgumentException.class, () -> refs.requireTarget(source, transferArgs));
            return true;
        });
        f.noReads = true;
        var analysis = f.call(McpReferenceDomain.ANALYZE, ref);
        assertEquals(true, analysis.get("ok"), analysis.toString());
        assertNotNull(analysis.get("structure"));
        assertEquals(
                "REFERENCE_NOT_FOUND",
                McpRequestRegistry.inSession("other", () -> f.call(McpReferenceDomain.ANALYZE, ref))
                        .get("error"));
        f.noReads = false;
        var comparison = f.call(
                McpReferenceDomain.COMPARE,
                Map.of("referenceId", pinned.get("referenceId"), "documentId", "new", "modelId", "model-new"));
        assertEquals(true, comparison.get("ok"), comparison.toString());
        assertFalse(((List<?>) comparison.get("rows")).isEmpty());
        assertEquals(true, f.call("test.write", Map.of()).get("ok"));
        f.beforeUi = () -> f.beforeUi = () -> f.active = old;
        assertThrows(IllegalArgumentException.class, () -> f.call("test.write", Map.of()));
        refs.dropSession("test");
        assertEquals(true, f.call("test.write", Map.of()).get("ok"));
    }

    @Test
    void duplicatePartNamesNeverSelectAnArbitraryTarget() {
        var part = Map.of("id", "eye", "name", "Eye");
        var source =
                new McpReferenceDomain.Reference("a", "a", Map.of("parts", List.of(part), "state", Map.of()), null);
        var target = new McpReferenceDomain.Reference(
                "b", "b", Map.of("parts", List.of(part, Map.of("id", "eye2", "name", "Eye")), "state", Map.of()), null);
        var result =
                (Map<?, ?>) McpReferenceComparison.compare(source, target, true).get("structuredContent");
        var row = (Map<?, ?>) ((List<?>) result.get("rows")).get(0);
        assertEquals("AMBIGUOUS", row.get("status"));
    }

    @Test
    void transferFitsTargetGeometryAndRequiresOneToOneRigMappings() {
        var grid = Map.of("id", "face", "kind", "warp_deformer", "name", "Face", "rows", 3, "columns", 4);
        var source = new McpReferenceDomain.Reference(
                "ref", "a", Map.of("deformers", List.of(grid), "artMeshes", List.of(Map.of("id", "eye"))), null);
        var op = McpReferenceTransfers.deformer(source, Map.of("sourceDeformerId", "face", "targetPartId", "head"));
        assertEquals("create", op.get("operation"));
        assertEquals(List.of("head"), op.get("fitPartIds"));
        assertEquals(4, op.get("columns"));
        var mapping = Map.of("templateArtMeshId", "eye", "targetArtMeshId", "left");
        var rig = McpReferenceTransfers.rigging(
                source, Map.of("templateId", "local:ref", "artMeshMappings", List.of(mapping)));
        assertEquals(true, rig.get("replaceAutoMappings"));
        assertEquals("ADD", rig.get("idMergeMode"));
        assertTrue(McpReferenceTransfers.sameIds(source.spatial().get("artMeshes"), List.of("eye")));
        assertFalse(McpReferenceTransfers.sameIds(source.spatial().get("artMeshes"), List.of("nose")));
        assertThrows(
                IllegalArgumentException.class,
                () -> McpReferenceTransfers.rigging(
                        source, Map.of("templateId", "local:ref", "artMeshMappings", List.of(mapping, mapping))));
    }

    static final class Fixture {
        List<DocumentSnapshot> docs = new ArrayList<>();
        DocumentSnapshot active = doc("old", "model-old");
        String projectId = "project", mode = "", contentSuffix = "";
        long now, revision;
        int commands, reads;
        boolean available = true, advertised = true, noReads, readFailure, authoringUnavailable;
        EditorCommandResult.Status status = EditorCommandResult.Status.EXECUTED;
        Runnable onAvailable = () -> {}, beforeUi = () -> {}, duringCommand = () -> {}, afterCommand = () -> {};
        final CubismFacade facade = McpParameterStructureDomainTest.proxy(CubismFacade.class, (n, a) -> {
            guard();
            return switch (n) {
                case "activeProject" ->
                    projectId == null
                            ? Optional.empty()
                            : Optional.of(new ProjectSnapshot(
                                    projectId,
                                    "Project",
                                    Optional.of(java.nio.file.Path.of("should-not-appear")),
                                    docs,
                                    docs.stream()
                                            .map(d -> new ProjectContentSnapshot(
                                                    "content-" + d.documentId(),
                                                    "Content" + contentSuffix,
                                                    ProjectContentKind.MODEL,
                                                    Optional.of(java.nio.file.Path.of("should-not-appear")),
                                                    List.of(d.documentId())))
                                            .toList()));
                case "activeDocument" -> Optional.ofNullable(active);
                case "controlModelTab" -> {
                    commands++;
                    if (!active.documentId().equals(a[0])) yield false;
                    active = docs.stream()
                            .filter(doc -> doc.documentId().equals(a[1]))
                            .findFirst()
                            .orElseThrow();
                    yield true;
                }
                case "activeModel" -> active == null ? Optional.empty() : active.model();
                case "isHostPresent" -> active != null || projectId != null;
                default -> throw new AssertionError(n);
            };
        });
        public final EditorCommandService service =
                McpParameterStructureDomainTest.proxy(EditorCommandService.class, (n, a) -> {
                    guard();
                    return switch (n) {
                        case "isAvailable" -> available;
                        case "available" -> {
                            onAvailable.run();
                            yield advertised ? Set.of(EditorCommand.NEW_MODEL) : Set.of();
                        }
                        case "execute" -> {
                            assertEquals(EditorCommand.NEW_MODEL, a[0]);
                            commands++;
                            duringCommand.run();
                            if (mode.equals("exception")) throw new IllegalStateException("secret failure");
                            if (mode.equals("failed"))
                                yield new EditorCommandResult(
                                        EditorCommandResult.Status.FAILED, EditorCommand.NEW_MODEL.id());
                            if (mode.equals("mismatch")) yield new EditorCommandResult(status, "save");
                            if (status == EditorCommandResult.Status.EXECUTED && !mode.equals("noop")) {
                                if (mode.equals("replace-old")) docs.clear();
                                if (mode.equals("replace-project")) projectId = "other";
                                if (projectId == null) projectId = "created-project";
                                active = doc(
                                        "created",
                                        mode.equals("image")
                                                ? null
                                                : mode.equals("reuse-model") ? "model-old" : "created-model");
                                docs.add(active);
                                if (mode.equals("two")) docs.add(doc("extra", "extra-model"));
                            }
                            afterCommand.run();
                            yield new EditorCommandResult(status, EditorCommand.NEW_MODEL.id());
                        }
                        default -> throw new AssertionError(n);
                    };
                });
        final McpExecutionBridge execution = new McpExecutionBridge(new UiScheduler() {
            public Registration runOnUiThread(Runnable r) {
                beforeUi.run();
                r.run();
                return () -> {};
            }

            public Registration runOnUiThreadLater(Runnable r, Duration delay) {
                throw new AssertionError();
            }
        });
        McpToolCatalog tools =
                new McpDocumentLifecycleDomain(facade, service, execution, this::binding, () -> now).tools();

        Fixture() {
            docs.add(active);
        }

        void guard() {
            if (noReads) throw new AssertionError("result/replay read host");
            reads++;
            if (readFailure) throw new IllegalStateException("read failed");
        }

        public Map<String, Object> binding() {
            guard();
            if (authoringUnavailable || active == null || active.model().isEmpty())
                throw new UnsupportedOperationException();
            return Map.of(
                    "documentId",
                    active.documentId(),
                    "modelId",
                    active.model().get().modelId(),
                    "historyGeneration",
                    1L,
                    "historyRevision",
                    revision,
                    "historyDocumentBinding",
                    "history-" + active.documentId(),
                    "historyManagerBinding",
                    "manager-" + active.documentId());
        }

        Map<String, Object> read() {
            return call(McpDocumentLifecycleDomain.READ, Map.of());
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(String name, Map<String, Object> args) {
            return McpRequestRegistry.inSession(
                    McpRequestRegistry.currentSessionId().isBlank() ? "test" : McpRequestRegistry.currentSessionId(),
                    () -> (Map<String, Object>) tools.call(name, args).get("structuredContent"));
        }
    }
}
