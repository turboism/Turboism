package dev.turboism.plugin.acp.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.acp.support.AcpModelEntityIndex.EntityKind;
import dev.turboism.plugin.acp.support.AcpModelEntityIndex.ModelEntity;
import dev.turboism.plugin.acp.support.AcpModelEntityIndex.ModelEntitySnapshot;
import dev.turboism.plugin.acp.support.AcpModelEntityIndex.ModelEntityStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class AcpMentionSupportTest {

    @Test
    void detectsMentionTokensAtStartWhitespaceAndSeparatorsAndRejectsEmailsAndSlashCommands() {
        assertEquals(
                Optional.of(new AcpMentionSupport.MentionToken(0, 5, "Hair")),
                AcpMentionSupport.findMentionToken("@Hair", 5));
        assertEquals(
                Optional.of(new AcpMentionSupport.MentionToken(6, 12, "Param")),
                AcpMentionSupport.findMentionToken("Check @Param", 12));
        assertEquals(
                Optional.of(new AcpMentionSupport.MentionToken(1, 5, "Eye")),
                AcpMentionSupport.findMentionToken("(@Eye)", 5));
        assertEquals(
                Optional.of(new AcpMentionSupport.MentionToken(3, 6, "头部")),
                AcpMentionSupport.findMentionToken("检查、@头部", 6));
        assertEquals(
                Optional.of(new AcpMentionSupport.MentionToken(0, 1, "")), AcpMentionSupport.findMentionToken("@", 1));

        // Emails / non-boundary '@' must not trigger.
        assertEquals(Optional.empty(), AcpMentionSupport.findMentionToken("user@example.com", 16));
        assertEquals(Optional.empty(), AcpMentionSupport.findMentionToken("foo@bar", 7));

        // Leading '/' slash command token is strictly mutually exclusive with '@'.
        assertEquals(Optional.empty(), AcpMentionSupport.findMentionToken("/review@Head", 12));
        assertEquals(Optional.empty(), AcpMentionSupport.findMentionToken("/help", 5));

        // After the slash command has a space, inline '@' is allowed.
        assertEquals(
                Optional.of(new AcpMentionSupport.MentionToken(8, 13, "Head")),
                AcpMentionSupport.findMentionToken("/review @Head", 13));
    }

    @Test
    void fuzzyMatchRankMatchesByDisplayNameExactIdAndParentSummary() {
        final ModelEntity entity = new ModelEntity("ArtMesh_HairFront_01", "Hair Front", EntityKind.ART_MESH, "Head");

        assertEquals(0, AcpMentionSupport.matchRank("", entity));
        assertTrue(AcpMentionSupport.matchRank("hair", entity) >= 0);
        assertTrue(AcpMentionSupport.matchRank("ArtMesh_Hair", entity) >= 0);
        assertTrue(AcpMentionSupport.matchRank("head", entity) >= 0);
        assertTrue(AcpMentionSupport.matchRank("hrfr", entity) >= 0);
        assertEquals(-1, AcpMentionSupport.matchRank("zzznomatch", entity));
        assertEquals("@ArtMesh_HairFront_01 ", AcpMentionSupport.formatInsertText(entity));
    }

    @Test
    void extractsAndDeduplicatesMentionedEntitiesInEncounterOrder() {
        final ModelEntity hair = new ModelEntity("ArtMeshHair", "Hair Front", EntityKind.ART_MESH, "PartHead");
        final ModelEntity param = new ModelEntity("ParamAngleX", "Angle X", EntityKind.PARAMETER, "Head");
        final ModelEntitySnapshot snapshot = new ModelEntitySnapshot(List.of(hair, param), ModelEntityStatus.AVAILABLE);

        final List<ModelEntity> extracted = AcpMentionSupport.extractMentionedEntities(
                "Adjust @ParamAngleX and @ArtMeshHair, compare with @ParamAngleX (ignore user@ArtMeshHair and @Unknown).",
                snapshot);

        assertEquals(List.of(param, hair), extracted);
    }

    @Test
    void formatsStructuredContextBlockWithCapsAndBudgetTruncation() {
        final List<String> selectedIds = new ArrayList<>();
        final List<ModelEntity> entities = new ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            final String id = "ArtMesh_" + i;
            selectedIds.add(id);
            entities.add(new ModelEntity(id, "Mesh " + i, EntityKind.ART_MESH, "PartRoot"));
        }
        final ModelEntitySnapshot snapshot = new ModelEntitySnapshot(entities, ModelEntityStatus.AVAILABLE);
        final AcpSelectionContext selection = new AcpSelectionContext(
                selectedIds, Optional.of("ArtMesh_1"), Optional.of("D_Head"), Optional.of("ParamAngleX"));

        final String block = AcpMentionSupport.formatTurnContextBlock(selection, true, entities, snapshot, 64_000);

        assertTrue(block.contains("Active editor selection:"));
        assertTrue(block.contains("Selected objects (25):"));
        assertTrue(block.contains("... (+5 more)"));
        assertTrue(block.contains("Active ArtMesh: ArtMesh_1 (Mesh 1, ArtMesh)"));
        assertTrue(block.contains("Active Deformer: D_Head"));
        assertTrue(block.contains("Active Parameter: ParamAngleX"));
        assertTrue(block.contains("Referenced model entities (@mentions):"));
        assertTrue(block.contains("- @ArtMesh_1 | name=Mesh 1 | kind=ArtMesh | parent=PartRoot"));
        assertTrue(block.contains("- ... (+5 more)"));

        // Toggling selection off omits selection section while keeping mentions.
        final String mentionsOnly =
                AcpMentionSupport.formatTurnContextBlock(selection, false, List.of(entities.get(0)), snapshot, 64_000);
        assertFalse(mentionsOnly.contains("Active editor selection:"));
        assertTrue(mentionsOnly.contains("Referenced model entities (@mentions):"));

        // Empty selection and no mentions produces empty string.
        assertEquals(
                "",
                AcpMentionSupport.formatTurnContextBlock(AcpSelectionContext.EMPTY, true, List.of(), snapshot, 64_000));

        // Enforces tight character budget.
        final String truncated = AcpMentionSupport.formatTurnContextBlock(selection, true, entities, snapshot, 80);
        assertTrue(truncated.length() <= 80);
        assertTrue(truncated.endsWith("..."));
    }

    @Test
    void preloweredMatchRankMatchesOriginalMatchRankAcrossAllTiersAndEdgeCases() {
        final String[][] candidates = {
            {"Hair Front", "ArtMesh_HairFront_01", "PartHead"},
            {"Angle X", "ParamAngleX", "Head"},
            {"Left Eye", "ArtMesh_Eye_L", "Face"},
            {"", "D_NeckRot", ""},
            {null, null, "BodyGroup"},
            {"头部网格", "ArtMesh_Head_JP", "PartRoot"}
        };
        final String[] queries = {
            "", null, "hair", "HAIR", "front", "artmesh", "head", "hrfr", "px", "aex", "头部", "zzznomatch"
        };
        for (final String query : queries) {
            final String lowerQuery = AcpSlashCommandSupport.normalizeQuery(query);
            for (final String[] fields : candidates) {
                final int expected = AcpSlashCommandSupport.matchRank(query, fields[0], fields[1], fields[2]);
                final String f0 = AcpSlashCommandSupport.normalizeQuery(fields[0]);
                final String f1 = AcpSlashCommandSupport.normalizeQuery(fields[1]);
                final String f2 = AcpSlashCommandSupport.normalizeQuery(fields[2]);
                assertEquals(
                        expected,
                        AcpSlashCommandSupport.matchRankPrelowered(lowerQuery, f0, f1, f2),
                        () -> "3-arg prelowered mismatch for query=" + query + " fields=" + List.of(f0, f1, f2));
                assertEquals(
                        expected,
                        AcpSlashCommandSupport.matchRankPrelowered(lowerQuery, new String[] {f0, f1, f2}),
                        () -> "varargs prelowered mismatch for query=" + query + " fields=" + List.of(f0, f1, f2));
            }
        }
        assertEquals(-1, AcpSlashCommandSupport.matchRankPrelowered("hair"));
        assertEquals(-1, AcpSlashCommandSupport.matchRankPrelowered("hair", (String[]) null));
        assertEquals(0, AcpSlashCommandSupport.matchRankPrelowered("", (String[]) null));
    }
}
