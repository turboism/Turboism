package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.*;
import dev.turboism.sdk.cubism.command.*;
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
    void readToolRegistrationIsReadOnlyAndNotTransactionEligible() {
        var f = new Fixture();
        assertEquals(1, f.tools.definitions().size());
        assertTrue(f.tools.registration(McpDocumentLifecycleDomain.READ).exactOutputSchema());
        assertFalse(f.tools.registration(McpDocumentLifecycleDomain.READ).transactionEligible());
        assertEquals(
                McpOperationEffect.READ,
                f.tools.registration(McpDocumentLifecycleDomain.READ).effect());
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
                case "activeModel" -> active == null ? Optional.empty() : active.model();
                case "isHostPresent" -> active != null || projectId != null;
                default -> throw new AssertionError(n);
            };
        });
        final EditorCommandService service =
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
        final McpToolCatalog tools =
                new McpDocumentLifecycleDomain(facade, service, execution, this::binding, () -> now).tools();

        Fixture() {
            docs.add(active);
        }

        void guard() {
            if (noReads) throw new AssertionError("result/replay read host");
            reads++;
            if (readFailure) throw new IllegalStateException("read failed");
        }

        Map<String, Object> binding() {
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
