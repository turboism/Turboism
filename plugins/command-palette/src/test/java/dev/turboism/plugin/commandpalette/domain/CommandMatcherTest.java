package dev.turboism.plugin.commandpalette.domain;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Matching and completion rules for {@link CommandMatcher}: subsequence semantics over
 * normalized text (separators and case ignored), hit indices in original coordinates,
 * best-match ordering and prefix completion.
 */
class CommandMatcherTest {

    // The command constant is only the row identity here; id/name are what matching reads.
    private static final List<CommandMatcher.Entry> ENTRIES = List.of(
            entry(EditorCommand.NEW_MODEL, "new.model", "New Model"),
            entry(EditorCommand.SAVE, "save", "Save"),
            entry(EditorCommand.OPEN_ABOUT, "save.as", "Save As"),
            entry(EditorCommand.UNDO, "undo", "Undo"));

    private static CommandMatcher.Entry entry(final EditorCommand command, final String id, final String name) {
        return CommandMatcher.Entry.command(command, id, name);
    }

    @Test
    void blankQueryMatchesNothing() {
        assertTrue(CommandMatcher.match("", ENTRIES).isEmpty());
        assertTrue(CommandMatcher.match("   ", ENTRIES).isEmpty());
        assertTrue(CommandMatcher.match("...", ENTRIES).isEmpty());
    }

    @Test
    void substringQueryMatchesNameAndId() {
        final List<CommandMatcher.Match> matches = CommandMatcher.match("save", ENTRIES);
        assertEquals(2, matches.size());
        assertEquals("save", matches.get(0).entry().id());
    }

    @Test
    void separatorInsensitiveQueryMatchesDottedId() {
        final List<CommandMatcher.Match> matches = CommandMatcher.match("newmodel", ENTRIES);
        assertEquals(1, matches.size());
        assertEquals(EditorCommand.NEW_MODEL, matches.get(0).entry().command());
        // Original-coordinate hits skip the dropped separator: n e w . m o d e l
        assertArrayEquals(new int[] {0, 1, 2, 4, 5, 6, 7, 8}, matches.get(0).idHits());
    }

    @Test
    void caseIsIgnored() {
        final List<CommandMatcher.Match> matches = CommandMatcher.match("UNDO", ENTRIES);
        assertEquals(1, matches.size());
        assertEquals(EditorCommand.UNDO, matches.get(0).entry().command());
    }

    @Test
    void subsequenceQueryMatchesAcrossWords() {
        final List<CommandMatcher.Match> matches = CommandMatcher.match("nm", ENTRIES);
        assertTrue(matches.stream().anyMatch(m -> m.entry().command() == EditorCommand.NEW_MODEL));
    }

    @Test
    void nonSubsequenceDoesNotMatch() {
        assertTrue(CommandMatcher.match("zzz", ENTRIES).isEmpty());
    }

    @Test
    void contiguousBeatsScattered() {
        final List<CommandMatcher.Entry> entries =
                List.of(entry(EditorCommand.SAVE, "save", "Save"), entry(EditorCommand.UNDO, "s.a.v.e", "S_A_V_E"));
        final List<CommandMatcher.Match> matches = CommandMatcher.match("save", entries);
        assertEquals("save", matches.get(0).entry().id());
    }

    @Test
    void completionPrefersNamePrefixThenId() {
        final List<CommandMatcher.Match> matches = CommandMatcher.match("new", ENTRIES);
        assertEquals("New Model", CommandMatcher.completion("new", matches.get(0)));

        final List<CommandMatcher.Match> idMatches = CommandMatcher.match("sav", ENTRIES);
        final String completion = CommandMatcher.completion("sav", idMatches.get(0));
        assertTrue(completion.equals("Save") || completion.equals("save"));
    }

    @Test
    void completionIsNullWithoutPrefix() {
        final List<CommandMatcher.Match> matches = CommandMatcher.match("nm", ENTRIES);
        assertNull(CommandMatcher.completion("nm", matches.get(0)));
    }

    @Test
    void projectEntryMatchesDisplayNameAndPathFragments() {
        final CommandMatcher.Entry model = CommandMatcher.Entry.project(
                new RecentFileId("1"), "Haru.cmo3", "/workspace/models/Haru.cmo3", ".cmo3");
        final CommandMatcher.Entry animation = CommandMatcher.Entry.project(
                new RecentFileId("2"), "Intro.can3", "C:\\Projects\\Live2D\\Intro.can3", ".can3");
        final List<CommandMatcher.Entry> entries = List.of(model, animation);

        assertEquals(CommandMatcher.Kind.PROJECT, model.kind());
        assertEquals("project:1", model.id());
        assertEquals("/workspace/models/Haru.cmo3", model.secondaryText());
        assertEquals(".cmo3", model.shortcut());

        // Match by display name
        final List<CommandMatcher.Match> byName = CommandMatcher.match("haru", entries);
        assertEquals(1, byName.size());
        assertEquals(model.id(), byName.get(0).entry().id());
        assertArrayEquals(new int[] {0, 1, 2, 3}, byName.get(0).nameHits());

        // Match by path fragment ignoring '/' and '\' separators
        final List<CommandMatcher.Match> byUnixPath = CommandMatcher.match("models/haru", entries);
        assertEquals(1, byUnixPath.size());
        assertEquals(model.id(), byUnixPath.get(0).entry().id());
        assertTrue(byUnixPath.get(0).idHits().length > 0);

        final List<CommandMatcher.Match> byWinPath = CommandMatcher.match("live2dintro", entries);
        assertEquals(1, byWinPath.size());
        assertEquals(animation.id(), byWinPath.get(0).entry().id());
        assertTrue(byWinPath.get(0).idHits().length > 0);

        // Completion completes the project display name when prefix matches
        assertEquals("Haru.cmo3", CommandMatcher.completion("har", byName.get(0)));
    }

    @Test
    void precomputedMatchMatchesReferenceHitsAndZeroAllocatesOnMisses() {
        final List<CommandMatcher.Entry> catalog = new java.util.ArrayList<>(5_000);
        for (int i = 0; i < 5_000; i++) {
            catalog.add(CommandMatcher.Entry.action("test.plugin", "ArtMesh_Layer_" + i, "Hair Strand " + i));
        }
        // Verify exact hit-index equivalence on matching queries (including full-width and separators).
        for (final String query : List.of("hair42", "layer999", "Ｈａｉｒ", "hs1234", "zzz_no_match")) {
            final List<CommandMatcher.Match> matches = CommandMatcher.match(query, catalog);
            final String normalized = CommandMatcher.normalize(query);
            for (final CommandMatcher.Match match : matches) {
                final int[] expectedName =
                        CommandMatcher.hits(normalized, match.entry().name());
                final int[] expectedId =
                        CommandMatcher.hits(normalized, match.entry().secondaryText());
                assertArrayEquals(expectedName == null ? new int[0] : expectedName, match.nameHits());
                assertArrayEquals(expectedId == null ? new int[0] : expectedId, match.idHits());
            }
        }

        // Warm up JIT, then verify non-matching scan over 5,000 entries allocates no per-entry int[] arrays.
        final String missQuery = "qxzwv";
        for (int i = 0; i < 20; i++) {
            assertTrue(CommandMatcher.match(missQuery, catalog).isEmpty());
        }
        final java.lang.management.ThreadMXBean threadBean = java.lang.management.ManagementFactory.getThreadMXBean();
        if (threadBean instanceof com.sun.management.ThreadMXBean sunBean
                && sunBean.isThreadAllocatedMemorySupported()) {
            @SuppressWarnings("deprecation")
            final long tid = Thread.currentThread().getId();
            final long before = sunBean.getThreadAllocatedBytes(tid);
            final List<CommandMatcher.Match> result = CommandMatcher.match(missQuery, catalog);
            final long after = sunBean.getThreadAllocatedBytes(tid);
            assertTrue(result.isEmpty());
            // Previously 5,000 entries x 4 int[] allocations > 500 KB per keystroke; now only tiny query/list overhead.
            assertTrue(
                    (after - before) < 4_096,
                    "Expected near-zero allocation on 5,000-entry miss scan, got " + (after - before) + " bytes");
        }
    }
}
