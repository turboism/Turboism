package dev.turboism.plugin.acp.session;

import static dev.turboism.plugin.acp.session.ConversationHistory.ASSISTANT;
import static dev.turboism.plugin.acp.session.ConversationHistory.CHECKPOINT;
import static dev.turboism.plugin.acp.session.ConversationHistory.SWITCH;
import static dev.turboism.plugin.acp.session.ConversationHistory.USER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpSession;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Local conversation ownership across harness switches. */
final class ConversationHistoryTest {

    private static final AcpClient.AcpCapabilities DURABLE =
            new AcpClient.AcpCapabilities(true, true, false, false, false, false, false);

    @TempDir
    Path temporaryDirectory;

    private Path state;

    private ConversationHistory history() throws Exception {
        state = temporaryDirectory.resolve("state/dev.turboism.plugin.acp");
        return new ConversationHistory(state, failure -> {
            throw new AssertionError(failure);
        });
    }

    private static AgentLaunchSpec spec(final String executable) {
        return new AgentLaunchSpec(
                List.of(executable), Path.of(".").toAbsolutePath().normalize());
    }

    private static String scope(final String harness, final String executable) {
        return LocalSessionIndex.identity(harness, spec(executable));
    }

    private static ConversationHistory.Message message(
            final String role, final String agent, final String time, final String text) {
        return new ConversationHistory.Message(role, agent, time, text, "", "", "");
    }

    @Test
    void switchingHarnessHandsTheConversationOverExactlyOnce() throws Exception {
        final ConversationHistory history = history();
        history.useAgent(scope("claude", "claude"), "Claude Code");
        history.bind(new AcpSession("native-a", List.of(), DURABLE), false, "");
        history.append(
                List.of(
                        message(USER, "Claude Code", "2026-01-01T00:00:00Z", "Original request"),
                        message(ASSISTANT, "Claude Code", "2026-01-01T00:01:00Z", "Answer A")),
                true);
        assertEquals("", history.handoff());

        history.useAgent(scope("codex", "codex"), "Codex");
        assertNull(history.nativeId());
        assertEquals("", history.handoff(), "a harness without a binding has nothing to replay");
        history.bind(new AcpSession("native-b", List.of(), DURABLE), false, "");

        final String handoff = history.handoff();
        assertTrue(handoff.startsWith("\n\nConversation handoff."), handoff);
        assertTrue(handoff.contains("<chat-history-summary>"), handoff);
        assertTrue(handoff.contains("came from Claude Code"), handoff);
        assertTrue(handoff.contains("it now continues on Codex"), handoff);
        assertTrue(handoff.contains("Conversation: Original request"), handoff);
        assertTrue(handoff.contains("Answer A"), handoff);
        assertTrue(handoff.endsWith("</chat-history-summary>\n"), handoff);

        history.markHandedOff();
        assertEquals("", history.handoff(), "the same records must not be replayed on the next turn");
    }

    @Test
    void switchingBackRestoresEachHarnessSessionAndSharesTheNewerTurns() throws Exception {
        final ConversationHistory history = history();
        history.useAgent(scope("claude", "claude"), "Claude Code");
        history.bind(new AcpSession("native-a", List.of(), DURABLE), false, "");
        history.append(List.of(message(USER, "Claude Code", "2026-01-01T00:00:00Z", "Original request")), true);

        history.useAgent(scope("codex", "codex"), "Codex");
        history.bind(new AcpSession("native-b", List.of(), DURABLE), false, "");
        history.append(
                List.of(
                        message(USER, "Codex", "2026-01-01T00:02:00Z", "New request"),
                        message(ASSISTANT, "Codex", "2026-01-01T00:03:00Z", "Answer B")),
                true);

        history.useAgent(scope("claude", "claude"), "Claude Code");
        assertEquals("native-a", history.nativeId(), "switching back must reuse the original session");
        final String handoff = history.handoff();
        assertTrue(handoff.contains("New request"), handoff);
        assertEquals(
                1,
                handoff.split("Original request", -1).length - 1,
                "only the conversation title may repeat the first request: " + handoff);

        history.useAgent(scope("codex", "codex"), "Codex");
        assertEquals("native-b", history.nativeId());
        assertEquals("", history.handoff(), "Codex already owns its own turns");
    }

    @Test
    void switchMarkerIsPersistedAndNeverSentAsHistory() throws Exception {
        final ConversationHistory history = history();
        history.useAgent(scope("claude", "claude"), "Claude Code");
        history.bind(new AcpSession("native-a", List.of(), DURABLE), false, "");
        history.append(List.of(message(USER, "Claude Code", "2026-01-01T00:00:00Z", "Original request")), true);
        history.recordSwitch("Claude Code", "Codex");
        assertTrue(
                history.messages().stream().anyMatch(row -> SWITCH.equals(row.role())),
                "the transcript must show where the harness changed");
        history.recordSwitch("Codex", "Codex");
        assertEquals(
                1,
                history.messages().stream()
                        .filter(row -> SWITCH.equals(row.role()))
                        .count());

        history.useAgent(scope("codex", "codex"), "Codex");
        history.bind(new AcpSession("native-b", List.of(), DURABLE), false, "");
        final String handoff = history.handoff();
        assertTrue(handoff.contains("Original request"), handoff);
        assertFalse(handoff.contains("\"role\":\"switch\""), handoff);

        final ConversationHistory reopened = history();
        assertTrue(
                reopened.messages().stream().anyMatch(row -> SWITCH.equals(row.role())),
                "the marker survives a restart");
    }

    @Test
    void sessionsAreOrderedByRecentActivity() throws Exception {
        final ConversationHistory history = history();
        history.useAgent(scope("claude", "claude"), "Claude Code");
        history.bind(new AcpSession("native-a", List.of(), DURABLE), false, "");
        history.append(List.of(message(USER, "Claude Code", "2026-01-01T00:00:00Z", "Older")), true);
        history.select(null);
        history.bind(new AcpSession("native-b", List.of(), DURABLE), false, "");
        history.append(List.of(message(USER, "Claude Code", "2026-03-01T00:00:00Z", "Newer")), true);

        assertEquals(
                List.of("Newer", "Older"),
                history.sessions().stream().map(AcpSessionSummary::title).toList());

        final ConversationHistory reopened = history();
        assertEquals(
                List.of("Newer", "Older"),
                reopened.sessions().stream().map(AcpSessionSummary::title).toList());
    }

    @Test
    void conversationsKeepTheModelTheyStartedIn() throws Exception {
        final ConversationHistory history = history();
        history.useAgent(scope("claude", "claude"), "Claude Code");
        history.bind(new AcpSession("native-a", List.of(), DURABLE), false, "猫儿少女.cmo3");
        history.append(List.of(message(USER, "Claude Code", "2026-01-01T00:00:00Z", "Original request")), true);
        assertEquals("猫儿少女.cmo3", history.sessions().get(0).model());

        history.useAgent(scope("codex", "codex"), "Codex");
        history.bind(new AcpSession("native-b", List.of(), DURABLE), false, "Another.cmo3");
        assertEquals(
                "猫儿少女.cmo3", history.sessions().get(0).model(), "a conversation keeps the model it was started in");

        final ConversationHistory reopened = history();
        assertEquals("猫儿少女.cmo3", reopened.sessions().get(0).model());
    }

    @Test
    void handoffIgnoresSwitchMarkersThatCarryNoTurns() throws Exception {
        final ConversationHistory history = history();
        history.useAgent(scope("claude", "claude"), "Claude Code");
        history.bind(new AcpSession("native-a", List.of(), DURABLE), false, "");
        history.append(List.of(message(USER, "Claude Code", "2026-01-01T00:00:00Z", "Original request")), true);
        history.useAgent(scope("codex", "codex"), "Codex");
        history.bind(new AcpSession("native-b", List.of(), DURABLE), false, "");
        history.markHandedOff();
        history.recordSwitch("Claude Code", "Codex");
        assertEquals("", history.handoff(), "a marker alone is not history worth replaying");
    }

    @Test
    void handoffIsEmptyBeforeAnyConversationIsSelected() throws Exception {
        final ConversationHistory history = history();
        history.useAgent(scope("claude", "claude"), "Claude Code");
        assertEquals("", history.handoff());
        history.markHandedOff();
        assertEquals("", history.handoff());
    }

    @Test
    void persistsReadOnlyCheckpointSummaryOnlyAndSkipsStandaloneCheckpointsInHandoff() throws Exception {
        final ConversationHistory history = history();
        history.useAgent(scope("claude", "claude"), "Claude Code");
        history.bind(new AcpSession("native-a", List.of(), DURABLE), false, "model.cmo3");
        history.append(
                List.of(
                        message(USER, "Claude Code", "2026-01-01T00:00:00Z", "Move arm and blink"),
                        new ConversationHistory.Message(
                                ASSISTANT,
                                "Claude Code",
                                "2026-01-01T00:00:05Z",
                                "Updated the model.",
                                "",
                                "",
                                "",
                                3,
                                "Move Deformer, Set Parameter Value, Edit Keyform"),
                        new ConversationHistory.Message(
                                CHECKPOINT, "Claude Code", "2026-01-01T00:00:09Z", "", "", "", "", 1, "Partial Write")),
                true);

        final List<Path> transcriptFiles;
        try (var stream = Files.walk(state.resolve("conversations"))) {
            transcriptFiles = stream.filter(
                            path -> "messages.jsonl".equals(path.getFileName().toString()))
                    .toList();
        }
        assertEquals(1, transcriptFiles.size());
        final String raw = Files.readString(transcriptFiles.get(0), StandardCharsets.UTF_8);
        assertTrue(raw.contains("\"checkpointSteps\":3"));
        assertTrue(raw.contains("\"checkpointLabels\":\"Move Deformer, Set Parameter Value, Edit Keyform\""));
        assertFalse(raw.contains("documentBindingId"));
        assertFalse(raw.contains("managerBindingId"));
        assertFalse(raw.contains("generation"));
        assertFalse(raw.contains("revision"));
        assertFalse(raw.contains("startPosition"));
        assertFalse(raw.contains("endPosition"));
        // Plain user message should not serialize empty checkpoint fields.
        final String userLine = raw.lines()
                .filter(line -> line.contains("\"Move arm and blink\""))
                .findFirst()
                .orElseThrow();
        assertFalse(userLine.contains("checkpointSteps"));
        assertFalse(userLine.contains("checkpointLabels"));

        // Reopen and verify round-trip + handoff skips standalone CHECKPOINT rows.
        final ConversationHistory reopened = history();
        reopened.useAgent(scope("claude", "claude"), "Claude Code");
        reopened.select(reopened.sessions().get(0).sessionId());
        final List<ConversationHistory.Message> reloaded = reopened.messages();
        assertEquals(3, reloaded.size());
        assertEquals(0, reloaded.get(0).checkpointSteps());
        assertEquals("", reloaded.get(0).checkpointLabels());
        assertEquals(3, reloaded.get(1).checkpointSteps());
        assertEquals(
                "Move Deformer, Set Parameter Value, Edit Keyform",
                reloaded.get(1).checkpointLabels());
        assertEquals(CHECKPOINT, reloaded.get(2).role());
        assertEquals(1, reloaded.get(2).checkpointSteps());
        assertEquals("Partial Write", reloaded.get(2).checkpointLabels());

        reopened.useAgent(scope("codex", "codex"), "Codex");
        reopened.bind(new AcpSession("native-b", List.of(), DURABLE), false, "");
        final String handoff = reopened.handoff();
        assertTrue(handoff.contains("Move arm and blink"));
        assertTrue(handoff.contains("Updated the model."));
        assertFalse(handoff.contains("Partial Write"));
    }

    @Test
    void parseClampsOverflowAndNegativeCheckpointStepsWithoutThrowing() {
        final String overflowLine =
                "{\"role\":\"assistant\",\"agent\":\"Claude Code\",\"time\":\"2026-01-01T00:00:00Z\","
                        + "\"text\":\"ok\",\"call\":\"\",\"kind\":\"\",\"status\":\"\","
                        + "\"checkpointSteps\":9999999999999999,\"checkpointLabels\":\"Edit\"}";
        final ConversationHistory.Message overflow = ConversationHistory.Message.parse(overflowLine);
        assertEquals(Integer.MAX_VALUE, overflow.checkpointSteps());
        assertEquals("Edit", overflow.checkpointLabels());

        final String negativeLine =
                "{\"role\":\"assistant\",\"agent\":\"Claude Code\",\"time\":\"2026-01-01T00:00:00Z\","
                        + "\"text\":\"ok\",\"call\":\"\",\"kind\":\"\",\"status\":\"\","
                        + "\"checkpointSteps\":-9999999999999999}";
        final ConversationHistory.Message negative = ConversationHistory.Message.parse(negativeLine);
        assertEquals(0, negative.checkpointSteps());

        final String floatOverflowLine =
                "{\"role\":\"assistant\",\"agent\":\"Claude Code\",\"time\":\"2026-01-01T00:00:00Z\","
                        + "\"text\":\"ok\",\"call\":\"\",\"kind\":\"\",\"status\":\"\","
                        + "\"checkpointSteps\":1e30}";
        final ConversationHistory.Message floatOverflow = ConversationHistory.Message.parse(floatOverflowLine);
        assertEquals(Integer.MAX_VALUE, floatOverflow.checkpointSteps());
    }

    @Test
    void renameNormalizesClipsAtSurrogateBoundaryAndPreservesUpdatedTimestamp() throws Exception {
        final ConversationHistory history = history();
        history.useAgent(scope("claude", "claude"), "Claude Code");
        history.bind(new AcpSession("native-a", List.of(), DURABLE), false, "model.cmo3");
        history.append(List.of(message(USER, "Claude Code", "2026-01-01T00:00:00Z", "Initial")), true);
        final String id = history.id();

        assertTrue(history.rename(id, "  \tRenamed\u0007   Title \n "));
        final AcpSessionSummary renamed = history.sessions().get(0);
        assertEquals("Renamed Title", renamed.title());
        assertEquals("2026-01-01T00:00:00Z", renamed.updatedAt());

        // 79 ASCII chars + surrogate pair emoji -> must not split the surrogate pair at index 80.
        final String overlong = "a".repeat(79) + "\uD83D\uDE00tail";
        assertTrue(history.rename(id, overlong));
        final String clipped = history.sessions().get(0).title();
        assertEquals(79, clipped.length());
        assertEquals("a".repeat(79), clipped);

        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class, () -> history.rename(id, "   \r\n\t  "));
        assertFalse(history.rename("missing-id", "Valid"));

        final ConversationHistory reopened = history();
        assertEquals("a".repeat(79), reopened.sessions().get(0).title());
    }

    @Test
    void pinnedSessionsSortFirstWithinActivityGroupsAndPreserveUpdatedTimestamp() throws Exception {
        final ConversationHistory history = history();
        history.useAgent(scope("claude", "claude"), "Claude Code");
        history.bind(new AcpSession("native-a", List.of(), DURABLE), false, "");
        final String oldestId = history.id();
        history.append(List.of(message(USER, "Claude Code", "2026-01-01T00:00:00Z", "Oldest")), true);

        history.select(null);
        history.bind(new AcpSession("native-b", List.of(), DURABLE), false, "");
        final String middleId = history.id();
        history.append(List.of(message(USER, "Claude Code", "2026-02-01T00:00:00Z", "Middle")), true);

        history.select(null);
        history.bind(new AcpSession("native-c", List.of(), DURABLE), false, "");
        history.append(List.of(message(USER, "Claude Code", "2026-03-01T00:00:00Z", "Newest")), true);

        assertTrue(history.setPinned(oldestId, true));
        assertTrue(history.setPinned(middleId, true));
        assertEquals(
                List.of("Middle", "Oldest", "Newest"),
                history.sessions().stream().map(AcpSessionSummary::title).toList());
        assertEquals(
                List.of(true, true, false),
                history.sessions().stream().map(AcpSessionSummary::pinned).toList());
        assertEquals("2026-01-01T00:00:00Z", history.summary(oldestId).updatedAt());

        final ConversationHistory reopened = history();
        assertEquals(
                List.of("Middle", "Oldest", "Newest"),
                reopened.sessions().stream().map(AcpSessionSummary::title).toList());

        assertTrue(reopened.setPinned(middleId, false));
        assertEquals(
                List.of("Oldest", "Newest", "Middle"),
                reopened.sessions().stream().map(AcpSessionSummary::title).toList());
    }

    @Test
    void legacyMetadataWithoutPinnedFieldDefaultsToFalseAndMessagesReadsWithoutSwitching() throws Exception {
        final ConversationHistory history = history();
        history.useAgent(scope("claude", "claude"), "Claude Code");
        history.bind(new AcpSession("native-a", List.of(), DURABLE), false, "first.cmo3");
        final String firstId = history.id();
        history.append(List.of(message(USER, "Claude Code", "2026-01-01T00:00:00Z", "First chat")), true);

        history.select(null);
        history.bind(new AcpSession("native-b", List.of(), DURABLE), false, "second.cmo3");
        final String secondId = history.id();
        history.append(List.of(message(USER, "Claude Code", "2026-02-01T00:00:00Z", "Second chat")), true);

        // Strip "pinned" from firstId's metadata.json to simulate legacy format.
        final Path metadata = state.resolve("conversations").resolve(firstId).resolve("metadata.json");
        final String legacyJson = Files.readString(metadata, StandardCharsets.UTF_8)
                .replace(",\"pinned\":false", "")
                .replace("\"pinned\":false,", "");
        Files.writeString(metadata, legacyJson, StandardCharsets.UTF_8);

        final ConversationHistory reopened = history();
        assertEquals(secondId, reopened.id());
        assertFalse(reopened.summary(firstId).pinned());
        final List<ConversationHistory.Message> firstMessages = reopened.messages(firstId);
        assertEquals(1, firstMessages.size());
        assertEquals("First chat", firstMessages.get(0).text());
        assertEquals(secondId, reopened.id(), "reading another session's messages must not change selection");
        assertEquals("Second chat", reopened.messages().get(0).text());
    }

    @Test
    void deleteRemovesReadOnlyFilesAndDoesNotFollowSymbolicLinks() throws Exception {
        final ConversationHistory history = history();
        history.useAgent(scope("claude", "claude"), "Claude Code");
        history.bind(new AcpSession("native-a", List.of(), DURABLE), false, "model.cmo3");
        final String id = history.id();
        history.append(List.of(message(USER, "Claude Code", "2026-01-01T00:00:00Z", "Cleanup test")), true);

        final Path conversationDir = state.resolve("conversations").resolve(id);
        final Path readOnlyFile = conversationDir.resolve("readonly.txt");
        Files.writeString(readOnlyFile, "locked", StandardCharsets.UTF_8);
        assertTrue(readOnlyFile.toFile().setReadOnly());

        final Path externalDir = temporaryDirectory.resolve("external-target");
        Files.createDirectories(externalDir);
        final Path externalSentinel = externalDir.resolve("keep.txt");
        Files.writeString(externalSentinel, "must-survive", StandardCharsets.UTF_8);
        final Path symlink = conversationDir.resolve("external-link");
        boolean symlinkCreated = false;
        try {
            Files.createSymbolicLink(symlink, externalDir);
            symlinkCreated = true;
        } catch (UnsupportedOperationException | java.io.IOException ignored) {
            // Symlinks may require elevated privileges on some Windows environments.
        }

        assertTrue(history.delete(id));
        assertFalse(Files.exists(conversationDir), "conversation directory must be deleted");
        if (symlinkCreated) {
            assertTrue(Files.exists(externalSentinel), "delete must not follow symbolic links into external targets");
            assertEquals("must-survive", Files.readString(externalSentinel, StandardCharsets.UTF_8));
        }
    }
}
