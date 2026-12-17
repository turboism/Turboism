package dev.turboism.plugin.pasteinplace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.edit.EditObjectNode;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import java.util.List;
import org.junit.jupiter.api.Test;

class InPlacePlacementPlannerTest {

    private static EditObjectNode node(final String id, final EditObjectKind kind, final EditObjectNode... children) {
        return new EditObjectNode(id, new ModelObjectId(id), kind, List.of(children));
    }

    private static PlacementPlan plan(
            final EditObjectNode before, final List<String> selected, final EditObjectNode after) {
        final InPlacePlacementPlanner.Outcome outcome =
                InPlacePlacementPlanner.plan(PaletteTree.of(before), selected, PaletteTree.of(after));
        final InPlacePlacementPlanner.Planned planned =
                assertInstanceOf(InPlacePlacementPlanner.Planned.class, outcome);
        return planned.plan();
    }

    private static String rejection(
            final EditObjectNode before, final List<String> selected, final EditObjectNode after) {
        final InPlacePlacementPlanner.Outcome outcome =
                InPlacePlacementPlanner.plan(PaletteTree.of(before), selected, PaletteTree.of(after));
        return assertInstanceOf(InPlacePlacementPlanner.Rejected.class, outcome).code();
    }

    @Test
    void copiesReturnToTheirSourceParentsUnderDifferentSubtrees() {
        final var before = node(
                "root",
                EditObjectKind.PART,
                node("partA", EditObjectKind.PART, node("meshA1", EditObjectKind.ART_MESH)),
                node("partB", EditObjectKind.PART, node("meshB1", EditObjectKind.ART_MESH)));
        final var after = node(
                "root",
                EditObjectKind.PART,
                node("copyA1", EditObjectKind.ART_MESH),
                node("copyB1", EditObjectKind.ART_MESH),
                node("partA", EditObjectKind.PART, node("meshA1", EditObjectKind.ART_MESH)),
                node("partB", EditObjectKind.PART, node("meshB1", EditObjectKind.ART_MESH)));

        final PlacementPlan plan = plan(before, List.of("meshA1", "meshB1"), after);

        assertEquals(
                List.of(new PlacementPlan.Move("copyA1", "partA", 0), new PlacementPlan.Move("copyB1", "partB", 0)),
                plan.moves());
    }

    @Test
    void copiesOfNestedSubtreesKeepTheirWholeHierarchy() {
        final var before = node(
                "root",
                EditObjectKind.PART,
                node(
                        "partA",
                        EditObjectKind.PART,
                        node("meshA1", EditObjectKind.ART_MESH),
                        node("meshA2", EditObjectKind.ART_MESH)),
                node("partB", EditObjectKind.PART));
        final var after = node(
                "root",
                EditObjectKind.PART,
                node(
                        "copyPartA",
                        EditObjectKind.PART,
                        node("copyA1", EditObjectKind.ART_MESH),
                        node("copyA2", EditObjectKind.ART_MESH)),
                node(
                        "partA",
                        EditObjectKind.PART,
                        node("meshA1", EditObjectKind.ART_MESH),
                        node("meshA2", EditObjectKind.ART_MESH)),
                node("partB", EditObjectKind.PART));

        final PlacementPlan plan = plan(before, List.of("partA"), after);

        assertTrue(plan.isEmpty());
    }

    @Test
    void aCopyPastedIntoAnotherParentMovesBackOnlyWhenItMust() {
        final var before = node(
                "root",
                EditObjectKind.PART,
                node("partA", EditObjectKind.PART, node("meshA1", EditObjectKind.ART_MESH)),
                node("partB", EditObjectKind.PART, node("meshB1", EditObjectKind.ART_MESH)));
        final var after = node(
                "root",
                EditObjectKind.PART,
                node("partA", EditObjectKind.PART, node("meshA1", EditObjectKind.ART_MESH)),
                node(
                        "partB",
                        EditObjectKind.PART,
                        node("copyA1", EditObjectKind.ART_MESH),
                        node("copyB1", EditObjectKind.ART_MESH),
                        node("meshB1", EditObjectKind.ART_MESH)));

        final PlacementPlan plan = plan(before, List.of("meshA1", "meshB1"), after);

        assertEquals(List.of(new PlacementPlan.Move("copyA1", "partA", 0)), plan.moves());
    }

    @Test
    void severalCopiesInOneParentLandAboveTheirOwnSource() {
        final var before = node(
                "root",
                EditObjectKind.PART,
                node(
                        "partA",
                        EditObjectKind.PART,
                        node("m1", EditObjectKind.ART_MESH),
                        node("m2", EditObjectKind.ART_MESH),
                        node("m3", EditObjectKind.ART_MESH)));
        final var after = node(
                "root",
                EditObjectKind.PART,
                node(
                        "partA",
                        EditObjectKind.PART,
                        node("c1", EditObjectKind.ART_MESH),
                        node("c3", EditObjectKind.ART_MESH),
                        node("m1", EditObjectKind.ART_MESH),
                        node("m2", EditObjectKind.ART_MESH),
                        node("m3", EditObjectKind.ART_MESH)));

        final PlacementPlan plan = plan(before, List.of("m1", "m3"), after);

        assertEquals(
                List.of(new PlacementPlan.Move("c1", "partA", 1), new PlacementPlan.Move("c3", "partA", 3)),
                plan.moves());
    }

    @Test
    void resolveOrdersSourcesByPalettePosition() {
        final var before = node(
                "root", EditObjectKind.PART, node("m1", EditObjectKind.ART_MESH), node("m2", EditObjectKind.ART_MESH));

        final InPlacePlacementPlanner.Outcome outcome =
                InPlacePlacementPlanner.resolve(PaletteTree.of(before), List.of("m2", "m1"));

        final InPlacePlacementPlanner.Resolved resolved =
                assertInstanceOf(InPlacePlacementPlanner.Resolved.class, outcome);
        assertEquals(
                List.of("m1", "m2"),
                resolved.sources().stream().map(node -> node.id()).toList());
    }

    @Test
    void nestedSelectionsAreRefused() {
        final var before = node(
                "root",
                EditObjectKind.PART,
                node("partA", EditObjectKind.PART, node("meshA1", EditObjectKind.ART_MESH)));

        assertEquals("nested-selection", rejection(before, List.of("partA", "meshA1"), before));
    }

    @Test
    void glueSelectionsAreRefused() {
        final var before = node(
                "root", EditObjectKind.PART, node("partA", EditObjectKind.PART, node("glue1", EditObjectKind.GLUE)));

        assertEquals("unsupported-kind", rejection(before, List.of("glue1"), before));
    }

    @Test
    void missingPastedObjectsAreRefused() {
        final var before = node("root", EditObjectKind.PART, node("m1", EditObjectKind.ART_MESH));

        assertEquals("copy-count", rejection(before, List.of("m1"), before));
    }

    @Test
    void mismatchedPastedKindsAreRefused() {
        final var before = node("root", EditObjectKind.PART, node("m1", EditObjectKind.ART_MESH));
        final var after = node(
                "root",
                EditObjectKind.PART,
                node("copy1", EditObjectKind.WARP_DEFORMER),
                node("m1", EditObjectKind.ART_MESH));

        assertEquals("copy-kind", rejection(before, List.of("m1"), after));
    }

    @Test
    void renamedCopiesAreStillPlacedInOrder() {
        final var before = node(
                "root", EditObjectKind.PART, node("m1", EditObjectKind.ART_MESH), node("m2", EditObjectKind.ART_MESH));
        final var after = node(
                "root",
                EditObjectKind.PART,
                node("m1 copy", EditObjectKind.ART_MESH),
                node("m2 copy", EditObjectKind.ART_MESH),
                node("m1", EditObjectKind.ART_MESH),
                node("m2", EditObjectKind.ART_MESH));

        final InPlacePlacementPlanner.Outcome outcome =
                InPlacePlacementPlanner.plan(PaletteTree.of(before), List.of("m1", "m2"), PaletteTree.of(after));

        final InPlacePlacementPlanner.Planned planned =
                assertInstanceOf(InPlacePlacementPlanner.Planned.class, outcome);
        assertEquals(2, planned.warnings().size());
        assertEquals(2, planned.plan().moves().size());
    }
}
