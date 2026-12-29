package dev.turboism.plugin.commandpalette.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.commandpalette.domain.CommandMatcher;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import java.util.List;
import org.junit.jupiter.api.Test;

class CommandMatcherModelEntityTest {

    private static final CommandMatcher.Entry COPY_CMD =
            CommandMatcher.Entry.command(EditorCommand.COPY, "copy", "Copy");
    private static final CommandMatcher.Entry HAIR_MESH = CommandMatcher.Entry.modelObject(
            new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshHair"), "Hair Front", "ArtMesh");
    private static final CommandMatcher.Entry HEAD_WARP = CommandMatcher.Entry.modelObject(
            new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "D_Head"), "Head Warp", "Warp");
    private static final CommandMatcher.Entry NECK_ROT = CommandMatcher.Entry.modelObject(
            new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "R_Neck"), "Neck Rotation", "Rotation");
    private static final CommandMatcher.Entry FACE_PART = CommandMatcher.Entry.modelObject(
            new ModelObjectReference(ModelObjectKind.PART, "PartFace"), "Face Part", "Part");
    private static final CommandMatcher.Entry ANGLE_PARAM =
            CommandMatcher.Entry.parameter(new ParameterId("ParamAngleX"), "Angle X", "Param");

    private static final List<CommandMatcher.Entry> ALL_ENTRIES =
            List.of(COPY_CMD, HAIR_MESH, HEAD_WARP, NECK_ROT, FACE_PART, ANGLE_PARAM);

    @Test
    void atPrefixMatchesOnlyModelEntities() {
        assertTrue(CommandMatcher.isEntityPrefixed("@"));
        assertTrue(CommandMatcher.isSearchQuery("@"));

        final List<CommandMatcher.Match> matches = CommandMatcher.match("@", ALL_ENTRIES);
        assertEquals(5, matches.size());
        assertTrue(matches.stream().allMatch(m -> m.entry().kind() == CommandMatcher.Kind.MODEL_ENTITY));
    }

    @Test
    void typedPrefixesFilterToSpecificEntityKinds() {
        final List<CommandMatcher.Match> meshes = CommandMatcher.match("@mesh", ALL_ENTRIES);
        assertEquals(
                List.of(HAIR_MESH),
                meshes.stream().map(CommandMatcher.Match::entry).toList());

        final List<CommandMatcher.Match> deformers = CommandMatcher.match("@def", ALL_ENTRIES);
        assertEquals(2, deformers.size());
        assertTrue(deformers.stream()
                .allMatch(m -> m.entry().entityKind() == CommandMatcher.EntityKind.WARP_DEFORMER
                        || m.entry().entityKind() == CommandMatcher.EntityKind.ROTATION_DEFORMER));

        final List<CommandMatcher.Match> parts = CommandMatcher.match("@part", ALL_ENTRIES);
        assertEquals(
                List.of(FACE_PART),
                parts.stream().map(CommandMatcher.Match::entry).toList());

        final List<CommandMatcher.Match> params = CommandMatcher.match("@param", ALL_ENTRIES);
        assertEquals(
                List.of(ANGLE_PARAM),
                params.stream().map(CommandMatcher.Match::entry).toList());
    }

    @Test
    void prefixedFuzzyQueryMatchesNameAndRawIdAndPreservesPrefixInCompletion() {
        final List<CommandMatcher.Match> byName = CommandMatcher.match("@mesh hai", ALL_ENTRIES);
        assertEquals(1, byName.size());
        assertEquals(HAIR_MESH, byName.get(0).entry());
        assertTrue(byName.get(0).nameHits().length > 0);

        final String completion = CommandMatcher.completion("@mesh hai", byName.get(0));
        assertNotNull(completion);
        assertTrue(completion.startsWith("@mesh "), "completion should preserve @mesh prefix: " + completion);
        assertEquals("@mesh Hair Front", completion);

        final List<CommandMatcher.Match> byRawId = CommandMatcher.match("@param anglex", ALL_ENTRIES);
        assertEquals(1, byRawId.size());
        assertEquals(ANGLE_PARAM, byRawId.get(0).entry());
    }

    @Test
    void unprefixedQueryMatchesCommandsAndEntitiesWhileBlankQueryExcludesEntities() {
        assertFalse(CommandMatcher.isEntityPrefixed("hair"));
        final List<CommandMatcher.Match> unprefixed = CommandMatcher.match("hair", ALL_ENTRIES);
        assertEquals(
                List.of(HAIR_MESH),
                unprefixed.stream().map(CommandMatcher.Match::entry).toList());

        final List<PaletteRow> blankRows = PaletteRow.buildRows("", ALL_ENTRIES, List.of(), "Recent", "All Commands");
        final List<CommandMatcher.Entry> blankEntries = blankRows.stream()
                .filter(PaletteRow.Item.class::isInstance)
                .map(row -> ((PaletteRow.Item) row).match().entry())
                .toList();
        assertEquals(List.of(COPY_CMD), blankEntries);

        final List<PaletteRow> entityRows = PaletteRow.buildRows("@", ALL_ENTRIES, List.of(), "Recent", "All Commands");
        assertEquals(5, entityRows.size());
        assertTrue(entityRows.stream().allMatch(PaletteRow.Item.class::isInstance));
    }

    @Test
    void incompleteAtPrefixesCompleteDeterministicallyEvenWithoutMatches() {
        assertEquals("@mesh ", CommandMatcher.completion("@", null));
        assertEquals("@mesh ", CommandMatcher.completion("@m", null));
        assertEquals("@mesh ", CommandMatcher.completion("@Me", null));
        assertEquals("@mesh ", CommandMatcher.completion("@mesh", null));
        assertEquals("@def ", CommandMatcher.completion("@d", null));
        assertEquals("@def ", CommandMatcher.completion("@de", null));
        assertEquals("@part ", CommandMatcher.completion("@p", null));
        assertEquals("@part ", CommandMatcher.completion("@pa", null));
        assertEquals("@param ", CommandMatcher.completion("@para", null));
        assertEquals("@artmesh ", CommandMatcher.completion("@a", null));
        assertEquals("@deformer ", CommandMatcher.completion("@defo", null));
        assertEquals("@parameter ", CommandMatcher.completion("@parame", null));
        assertEquals("  @mesh ", CommandMatcher.completion("  @m", null));

        // Completed prefix with trailing space does not re-trigger prefix completion when no term is typed.
        assertEquals(null, CommandMatcher.completion("@ ", null));
        assertEquals(null, CommandMatcher.completion("@mesh ", null));
        assertEquals(null, CommandMatcher.completion("@z", null));

        // Non-prefix @ search terms still fall back to entity name/ID completion when a match exists.
        final List<CommandMatcher.Match> directMatch = CommandMatcher.match("@hai", ALL_ENTRIES);
        assertEquals("@Hair Front", CommandMatcher.completion("@hai", directMatch.get(0)));
        final List<CommandMatcher.Match> spacedMatch = CommandMatcher.match("@ hai", ALL_ENTRIES);
        assertEquals("@ Hair Front", CommandMatcher.completion("@ hai", spacedMatch.get(0)));
    }
}
