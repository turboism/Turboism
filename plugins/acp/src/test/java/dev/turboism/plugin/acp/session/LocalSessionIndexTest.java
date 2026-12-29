package dev.turboism.plugin.acp.session;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpSession;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class LocalSessionIndexTest {
    @TempDir
    Path directory;

    private LocalSessionIndex index(String harness, String executable) {
        return new LocalSessionIndex(directory, harness, new AgentLaunchSpec(List.of(executable), directory));
    }

    @Test
    void remembersOnlyOwnedSessionsAcrossReopen() throws Exception {
        var index = index("codex", "codex");
        assertTrue(index.sessions().isEmpty());
        index.remember("ours", "标题");
        assertEquals(
                List.of("ours"),
                index("codex", "codex").sessions().stream()
                        .map(AcpSessionSummary::sessionId)
                        .toList());
        assertEquals("标题", index.sessions().get(0).title());
    }

    @Test
    void isolatesHarnessesAndCustomConnectionConfigurations() throws Exception {
        index("codex", "codex").remember("same-id", "Codex");
        index("pi", "pi").remember("same-id", "Pi");
        assertEquals("Codex", index("codex", "codex").sessions().get(0).title());
        assertEquals("Pi", index("pi", "pi").sessions().get(0).title());
        assertTrue(index("custom", "/other/agent").sessions().isEmpty());
        index("custom", "/first/agent").remember("first", "First");
        assertTrue(index("custom", "/second/agent").sessions().isEmpty());
    }

    @Test
    void rememberingAgainUpdatesWithoutDuplicateOrErasingTitle() throws Exception {
        var index = index("pi", "pi");
        index.remember("one", "First request");
        index.remember("two", "Second request");
        index.remember("one", "");
        assertEquals(
                List.of("one", "two"),
                index.sessions().stream().map(AcpSessionSummary::sessionId).toList());
        assertEquals("First request", index.sessions().get(0).title());
    }

    @Test
    void importsOwnedRowsOnceAndPreservesHistoryAfterNativeSessionReplacement() throws Exception {
        final var previous = index("codex", "codex");
        previous.remember("old", "Earlier chat");
        final var archive = new ConversationHistory(directory, org.junit.jupiter.api.Assertions::fail);
        archive.useAgent("codex", "Codex");
        archive.importIndex(previous.sessions(), "old");
        assertEquals("old", archive.nativeId());
        archive.bind(new AcpSession("temporary", List.of()), false, "");
        archive.append(
                List.of(ConversationHistory.Message.text(ConversationHistory.USER, "Codex", "Saved request")), true);
        final var reopened = new ConversationHistory(directory, org.junit.jupiter.api.Assertions::fail);
        reopened.useAgent("codex", "Codex");
        reopened.importIndex(previous.sessions(), "old");
        assertEquals(1, reopened.sessions().size());
        assertNull(reopened.nativeId());
        reopened.bind(new AcpSession("another", List.of()), false, "");
        assertTrue(reopened.handoff().contains("Saved request"));
    }

    @Test
    void damagedLastConversationDoesNotHideOtherLocalChats() throws Exception {
        final var archive = new ConversationHistory(directory, org.junit.jupiter.api.Assertions::fail);
        archive.useAgent("codex", "Codex");
        archive.bind(new AcpSession("first", List.of()), false, "");
        final String first = archive.id();
        archive.append(List.of(ConversationHistory.Message.text(ConversationHistory.USER, "Codex", "Earlier")), true);
        archive.select(null);
        archive.bind(new AcpSession("second", List.of()), false, "");
        final var damaged =
                directory.resolve("conversations").resolve(archive.id()).resolve("messages.jsonl");
        Files.writeString(damaged, "{");
        final List<Exception> errors = new ArrayList<>();
        final var recovered = new ConversationHistory(directory, errors::add);
        assertEquals(1, errors.size());
        assertNull(recovered.id());
        recovered.select(first);
        assertEquals("Earlier", recovered.messages().get(0).text());
        assertEquals("{", Files.readString(damaged));
    }

    @Test
    void forgetsSessionsAndDeletesConversationDirectory() throws Exception {
        final var index = index("codex", "codex");
        index.remember("remote-1", "First");
        index.remember("remote-2", "Second");
        index.forget("remote-1");
        assertEquals(
                List.of("remote-2"),
                index.sessions().stream().map(AcpSessionSummary::sessionId).toList());

        final var archive = new ConversationHistory(directory, org.junit.jupiter.api.Assertions::fail);
        archive.useAgent("codex", "Codex");
        final var durable = new AcpClient.AcpCapabilities(true, false, false, true, true, false, false);
        archive.bind(new AcpSession("remote-1", List.of(), durable), false, "");
        final String firstId = archive.id();
        archive.select(null);
        archive.bind(new AcpSession("remote-2", List.of(), durable), false, "");
        final String secondId = archive.id();

        assertEquals("remote-1", archive.nativeId(firstId));
        assertTrue(archive.delete(firstId));
        assertFalse(archive.contains(firstId));
        assertFalse(Files.exists(directory.resolve("conversations").resolve(firstId)));
        assertEquals(secondId, archive.id());

        assertTrue(archive.delete(secondId));
        assertNull(archive.id());
        assertFalse(Files.exists(directory.resolve("conversations").resolve("current")));
        assertTrue(archive.sessions().isEmpty());
    }

    @Test
    void corruptIndexIsNotSilentlyOverwritten() throws Exception {
        var index = index("pi", "pi");
        index.remember("one", "Saved");
        Path file;
        try (var files = Files.list(directory.resolve("session-index"))) {
            file = files.findFirst().orElseThrow();
        }
        Files.writeString(file, "not json");
        assertThrows(java.io.IOException.class, () -> index.remember("two", "New"));
        assertEquals("not json", Files.readString(file));
    }

    @Test
    void renamePinAndLegacyEntriesWithoutPinnedFieldWorkConsistently() throws Exception {
        final var index = index("codex", "codex");
        index.remember("first", "First");
        index.remember("second", "Second");

        assertTrue(index.rename("first", "  Renamed First \n"));
        assertTrue(index.setPinned("second", true));

        final List<AcpSessionSummary> ordered = index("codex", "codex").sessions();
        assertEquals(
                List.of("second", "first"),
                ordered.stream().map(AcpSessionSummary::sessionId).toList());
        assertEquals(
                List.of(true, false),
                ordered.stream().map(AcpSessionSummary::pinned).toList());
        assertEquals("Renamed First", ordered.get(1).title());

        // remember() preserves pinned state.
        index.remember("second", "");
        assertTrue(index("codex", "codex").sessions().get(0).pinned());

        // Legacy index without "pinned" field parses cleanly as false.
        final Path file;
        try (var files = Files.list(directory.resolve("session-index"))) {
            file = files.findFirst().orElseThrow();
        }
        Files.writeString(
                file,
                "{\"version\":1,\"sessions\":[{\"id\":\"legacy\",\"title\":\"Legacy\",\"updatedAt\":\"2026-01-01T00:00:00Z\"}]}");
        final List<AcpSessionSummary> legacy = index("codex", "codex").sessions();
        assertEquals(1, legacy.size());
        assertEquals("legacy", legacy.get(0).sessionId());
        assertFalse(legacy.get(0).pinned());
    }
}
