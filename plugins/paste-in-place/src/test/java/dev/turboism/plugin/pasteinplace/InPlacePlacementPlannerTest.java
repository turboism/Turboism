package dev.turboism.plugin.pasteinplace;

import dev.turboism.plugin.pasteinplace.model.InPlacePlacementPlanner;
import dev.turboism.plugin.pasteinplace.model.PaletteTree;
import dev.turboism.plugin.pasteinplace.model.PlacementPlan;
import dev.turboism.plugin.pasteinplace.model.TargetMatcher;
import dev.turboism.plugin.pasteinplace.service.InPlacePasteService;
import dev.turboism.plugin.pasteinplace.service.NativeCopyPasteInterceptor;
import dev.turboism.plugin.pasteinplace.ui.PasteToTargetsDialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.edit.EditObjectNode;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuContribution;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.Location;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ObjectKind;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;

class InPlacePlacementPlannerTest {

    private static EditObjectNode node(final String id, final EditObjectKind kind, final EditObjectNode... children) {
        return new EditObjectNode(id, new ModelObjectId(id), kind, List.of(children));
    }

    private static EditObjectNode namedNode(
            final String id, final String name, final EditObjectKind kind, final EditObjectNode... children) {
        return new EditObjectNode(name, new ModelObjectId(id), kind, List.of(children));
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
        assertEquals(1, plan.pairs().size());
        assertEquals("copyPartA", plan.pairs().get(0).copyId());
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
    void nestedSelectionsKeepTopLevelAncestorsOnly() {
        final var before = node(
                "root",
                EditObjectKind.PART,
                node("partA", EditObjectKind.PART, node("meshA1", EditObjectKind.ART_MESH)),
                node("partB", EditObjectKind.PART, node("meshB1", EditObjectKind.ART_MESH)));

        final var outcome =
                InPlacePlacementPlanner.resolve(PaletteTree.of(before), List.of("partA", "meshA1", "meshB1"));
        assertInstanceOf(InPlacePlacementPlanner.Resolved.class, outcome);
        final var resolved = (InPlacePlacementPlanner.Resolved) outcome;
        assertEquals(
                List.of("partA", "meshB1"),
                resolved.sources().stream().map(PaletteTree.Node::id).toList());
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

    @Test
    void reversedPasteOrderPairsCopiesByNameInsteadOfSwappingParents() {
        final var before = node(
                "root",
                EditObjectKind.PART,
                node("partA", EditObjectKind.PART, namedNode("meshA1", "EyeL", EditObjectKind.ART_MESH)),
                node("partB", EditObjectKind.PART, namedNode("meshB1", "EyeR", EditObjectKind.ART_MESH)));
        final var after = node(
                "root",
                EditObjectKind.PART,
                namedNode("copyB1", "EyeR", EditObjectKind.ART_MESH),
                namedNode("copyA1", "EyeL", EditObjectKind.ART_MESH),
                node("partA", EditObjectKind.PART, namedNode("meshA1", "EyeL", EditObjectKind.ART_MESH)),
                node("partB", EditObjectKind.PART, namedNode("meshB1", "EyeR", EditObjectKind.ART_MESH)));

        final PlacementPlan plan = plan(before, List.of("meshA1", "meshB1"), after);

        assertEquals(
                List.of(new PlacementPlan.Move("copyA1", "partA", 0), new PlacementPlan.Move("copyB1", "partB", 0)),
                plan.moves());
    }

    @Test
    void derivedCopyNamesMatchLongestSourcePrefixWithoutSwapping() {
        final var before = node(
                "root",
                EditObjectKind.PART,
                node("partA", EditObjectKind.PART, namedNode("m1", "Eye", EditObjectKind.ART_MESH)),
                node("partB", EditObjectKind.PART, namedNode("m2", "Eye_L", EditObjectKind.ART_MESH)));
        final var after = node(
                "root",
                EditObjectKind.PART,
                namedNode("c2", "Eye_L copy", EditObjectKind.ART_MESH),
                namedNode("c1", "Eye copy", EditObjectKind.ART_MESH),
                node("partA", EditObjectKind.PART, namedNode("m1", "Eye", EditObjectKind.ART_MESH)),
                node("partB", EditObjectKind.PART, namedNode("m2", "Eye_L", EditObjectKind.ART_MESH)));

        final PlacementPlan plan = plan(before, List.of("m1", "m2"), after);

        assertEquals(
                List.of(new PlacementPlan.Move("c1", "partA", 0), new PlacementPlan.Move("c2", "partB", 0)),
                plan.moves());
    }

    @Test
    void supportedKindsForAllRegisteredLocationsPassContextMenuValidation() {
        for (final Location location : List.of(Location.PART_TAB, Location.DEFORMER_TAB, Location.WORKSPACE_OBJECT)) {
            final Set<ObjectKind> kinds = PasteInPlacePlugin.supportedKindsFor(location);
            assertFalse(kinds.isEmpty());
            final ContextMenuContribution contribution = new ContextMenuContribution(
                    "paste-in-place." + location.name().toLowerCase(Locale.ROOT) + ".duplicate",
                    "paste-in-place.duplicate",
                    "Paste in Place",
                    null,
                    location,
                    kinds,
                    60,
                    selection -> !selection.items().isEmpty());
            assertEquals(location, contribution.location());
        }
        assertFalse(PasteInPlacePlugin.supportedKindsFor(Location.DEFORMER_TAB).contains(ObjectKind.PART));
        assertTrue(PasteInPlacePlugin.supportedKindsFor(Location.PART_TAB).contains(ObjectKind.PART));
    }

    @Test
    void nativeInterceptionAppliesOnlyToSameDocumentMultiSelection() {
        final var multi = new InPlacePasteService.CopySnapshot("doc-1", List.of("m1", "m2"), java.util.Map.of());
        final var single = new InPlacePasteService.CopySnapshot("doc-1", List.of("m1"), java.util.Map.of());

        assertTrue(multi.matchesSameProjectMultiSelection("doc-1"));
        assertFalse(multi.matchesSameProjectMultiSelection("doc-2"));
        assertFalse(multi.matchesSameProjectMultiSelection(""));
        assertFalse(multi.matchesSameProjectMultiSelection(null));
        assertFalse(single.matchesSameProjectMultiSelection("doc-1"));
    }

    @Test
    void resolveTargetDeformerPreservesClonedParentInsideCopiedSubtree() {
        final var pairs = List.of(
                new PlacementPlan.Pair("defRoot", "defRoot_copy", EditObjectKind.WARP_DEFORMER),
                new PlacementPlan.Pair("defChild", "defChild_copy", EditObjectKind.WARP_DEFORMER),
                new PlacementPlan.Pair("meshLeaf", "meshLeaf_copy", EditObjectKind.ART_MESH));
        final var copyBySource = InPlacePasteService.buildCopyIdBySourceId(pairs);

        // Subtree root keeps its external parent deformer.
        assertEquals(
                java.util.Optional.of(new dev.turboism.sdk.cubism.id.DeformerId("headDeformer")),
                InPlacePasteService.resolveTargetDeformer(
                        java.util.Optional.of(new dev.turboism.sdk.cubism.id.DeformerId("headDeformer")),
                        copyBySource));
        // Internal children remap to their cloned parent deformers instead of the originals.
        assertEquals(
                java.util.Optional.of(new dev.turboism.sdk.cubism.id.DeformerId("defRoot_copy")),
                InPlacePasteService.resolveTargetDeformer(
                        java.util.Optional.of(new dev.turboism.sdk.cubism.id.DeformerId("defRoot")), copyBySource));
        assertEquals(
                java.util.Optional.of(new dev.turboism.sdk.cubism.id.DeformerId("defChild_copy")),
                InPlacePasteService.resolveTargetDeformer(
                        java.util.Optional.of(new dev.turboism.sdk.cubism.id.DeformerId("defChild")), copyBySource));
        assertEquals(
                java.util.Optional.empty(),
                InPlacePasteService.resolveTargetDeformer(java.util.Optional.empty(), copyBySource));
    }

    @Test
    void targetMatcherMatchesEachRowAcrossLocalesAndDirections() {
        final var leftEye = new TargetMatcher.TargetOption("p1", "左眼", "头部 / 左眼");
        final var rightEye = new TargetMatcher.TargetOption("p2", "右眼", "头部 / 右眼");
        final var coatRight = new TargetMatcher.TargetOption("p3", "右", "外套前 / 右");
        final var coatLeft = new TargetMatcher.TargetOption("p4", "左", "外套前 / 左");
        final var topLid = new TargetMatcher.TargetOption("p5", "上眼皮", "眼 / 上眼皮");
        final var bottomLid = new TargetMatcher.TargetOption("p6", "下眼皮", "眼 / 下眼皮");
        final var candidates = List.of(leftEye, rightEye, coatRight, coatLeft, topLid, bottomLid);

        assertEquals(rightEye, TargetMatcher.matchParentAutomatically(leftEye, candidates));
        assertEquals(coatLeft, TargetMatcher.matchParentAutomatically(coatRight, candidates));
        assertEquals(bottomLid, TargetMatcher.matchParentAutomatically(topLid, candidates));
        assertEquals("外套前 左", TargetMatcher.autoMatchCounterpart("外套前 右"));
        assertEquals("右腿", TargetMatcher.autoMatchCounterpart("左腿"));
        assertEquals("RightEye", TargetMatcher.autoMatchCounterpart("LeftEye"));
        assertEquals("みぎ目", TargetMatcher.autoMatchCounterpart("ひだり目"));
        assertEquals("오른쪽 눈", TargetMatcher.autoMatchCounterpart("왼쪽 눈"));
        assertEquals("下まつげ", TargetMatcher.autoMatchCounterpart("上まつげ"));
        assertEquals("아래 눈꺼풀", TargetMatcher.autoMatchCounterpart("위 눈꺼풀"));
    }

    @Test
    void targetMatcherFallsBackToNativeStyleNameAndIdWhenNoDirectionMatches() {
        final var reservedNames = new java.util.LinkedHashSet<>(List.of("帽子", "帽子-2"));
        final var reservedIds = new java.util.LinkedHashSet<>(List.of("ArtMesh196", "ArtMesh197", "Eye_L"));

        assertEquals("帽子-3", TargetMatcher.resolveInitialCopyName("帽子", reservedNames));
        assertEquals("矩形 9-2", TargetMatcher.resolveInitialCopyName("矩形 9", reservedNames));
        assertEquals("ArtMesh198", TargetMatcher.resolveInitialCopyId("ArtMesh196", reservedIds));
        assertEquals("Eye_R", TargetMatcher.resolveInitialCopyId("Eye_L", reservedIds));
    }
}
