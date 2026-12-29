package dev.turboism.plugin.acp.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

final class AcpMarkdownExporterTest {

    @Test
    void formatsAllConversationRolesAndMetadataHeader() {
        final AcpSessionSummary summary =
                new AcpSessionSummary("session-1", "Rigging Review", "2026-08-25T10:00:00Z", "model.cmo3", true);
        final List<AcpMarkdownExporter.Entry> entries = List.of(
                new AcpMarkdownExporter.Entry(
                        "user", "Claude Code", "2026-08-25T09:58:00Z", "Inspect arm deformer.", "", "", "", 0, ""),
                new AcpMarkdownExporter.Entry(
                        "user-attachment", "Claude Code", "2026-08-25T09:58:01Z", "reference.png", "", "", "", 0, ""),
                new AcpMarkdownExporter.Entry(
                        "tool",
                        "Claude Code",
                        "2026-08-25T09:58:05Z",
                        "{\"deformer\":\"ArmL\"}",
                        "call-1",
                        "inspect",
                        "running",
                        0,
                        ""),
                new AcpMarkdownExporter.Entry(
                        "result",
                        "Claude Code",
                        "2026-08-25T09:58:06Z",
                        "```json\n{\"ok\":true}\n```",
                        "call-1",
                        "inspect",
                        "completed",
                        0,
                        ""),
                new AcpMarkdownExporter.Entry(
                        "assistant",
                        "Claude Code",
                        "2026-08-25T09:59:00Z",
                        "Adjusted the warp deformer.",
                        "",
                        "",
                        "",
                        2,
                        "Move Deformer, Edit Keyform"),
                new AcpMarkdownExporter.Entry(
                        "switch", "Codex", "2026-08-25T09:59:30Z", "Claude Code", "", "", "", 0, ""),
                new AcpMarkdownExporter.Entry(
                        "checkpoint", "Codex", "2026-08-25T10:00:00Z", "", "", "", "", 1, "Set Parameter Value"));

        final String markdown = AcpMarkdownExporter.toMarkdown(summary, entries);
        assertTrue(markdown.startsWith("# Rigging Review\n"));
        assertTrue(markdown.contains("- **Model:** model.cmo3"));
        assertTrue(markdown.contains("- **Updated:** 2026-08-25T10:00:00Z"));
        assertTrue(markdown.contains("## User · 2026-08-25T09:58:00Z\n\nInspect arm deformer."));
        assertTrue(markdown.contains("### User Attachment · 2026-08-25T09:58:01Z\n\n- reference.png"));
        assertTrue(markdown.contains("### Tool (`inspect`) #call-1 [running] · 2026-08-25T09:58:05Z"));
        assertTrue(markdown.contains("~~~~\n```json\n{\"ok\":true}\n```\n~~~~"));
        assertTrue(
                markdown.contains("## Assistant (Claude Code) · 2026-08-25T09:59:00Z\n\nAdjusted the warp deformer."));
        assertTrue(markdown.contains("> Checkpoint: 2 steps (Move Deformer, Edit Keyform)"));
        assertTrue(markdown.contains("> Switched harness: Claude Code -> Codex (2026-08-25T09:59:30Z)"));
        assertTrue(markdown.contains("> Checkpoint: 1 step (Set Parameter Value)"));
    }

    @Test
    void sanitizesSuggestedFileNameAndEnsuresMarkdownExtension() {
        assertEquals("Rigging-Review.md", AcpMarkdownExporter.suggestedFileName("Rigging: Review?*", "abc"));
        assertEquals("CON-chat.md", AcpMarkdownExporter.suggestedFileName("CON", "abc"));
        assertEquals("session-42.md", AcpMarkdownExporter.suggestedFileName("   ///   ", "session-42"));
        assertEquals("conversation.md", AcpMarkdownExporter.suggestedFileName("", ""));

        assertEquals(Path.of("/tmp/notes.md"), AcpMarkdownExporter.ensureMarkdownExtension(Path.of("/tmp/notes")));
        assertEquals(Path.of("/tmp/notes.md"), AcpMarkdownExporter.ensureMarkdownExtension(Path.of("/tmp/notes.md")));
        assertEquals(
                Path.of("/tmp/notes.MARKDOWN"),
                AcpMarkdownExporter.ensureMarkdownExtension(Path.of("/tmp/notes.MARKDOWN")));
    }
}
