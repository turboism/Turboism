package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryRelationChange;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@code ART_PATH} decoding across form list undo, basic-data undo, property undo,
 * keyform-grid undo, part-membership undo, and fail-closed selector omission.
 */
class ArtPathHistoryDecoderTest {

    @Test
    void listUndoDecodesArtPathOpacityDrawOrderDeformationAndUniformTranslation() {
        final ArtPathSource source = new ArtPathSource("ArtPath1", "Hair line", new Grid(List.of(), Map.of()));
        final VerifiedMemberResolver resolver = resolver(allArtPathSelectors());

        // Opacity change
        final ArtPathForm opBefore = new ArtPathForm(source, "f-def", 1.0f, 500, List.of(pt(0, 0), pt(10, 0)));
        final ArtPathForm opAfter = new ArtPathForm(source, "f-def", 0.5f, 500, List.of(pt(0, 0), pt(10, 0)));
        final var opRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(opBefore), List.of(opAfter)), "Opacity");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, opRes.outcome());
        final var opDetail = opRes.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, opDetail.detailLevel());
        assertEquals("ART_PATH", opDetail.targets().get(0).type());
        assertEquals(Optional.of("ArtPath1"), opDetail.targets().get(0).id());
        assertEquals(Optional.of("opacity"), opDetail.changes().get(0).property());
        assertEquals(Optional.of("1.0"), opDetail.changes().get(0).before());
        assertEquals(Optional.of("0.5"), opDetail.changes().get(0).after());

        // DrawOrder change
        final ArtPathForm doAfter = new ArtPathForm(source, "f-def", 1.0f, 520, List.of(pt(0, 0), pt(10, 0)));
        final var doRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(opBefore), List.of(doAfter)), "DrawOrder");
        final var doDetail = doRes.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, doDetail.detailLevel());
        assertEquals("ART_PATH", doDetail.targets().get(0).type());
        assertEquals(Optional.of("drawOrder"), doDetail.changes().get(0).property());
        assertEquals(Optional.of("500"), doDetail.changes().get(0).before());
        assertEquals(Optional.of("520"), doDetail.changes().get(0).after());

        // Non-uniform control point deformation -> SET controlPointPositions
        final ArtPathForm defAfter = new ArtPathForm(source, "f-def", 1.0f, 500, List.of(pt(0, 0), pt(15, 3)));
        final var defRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(opBefore), List.of(defAfter)), "Edit points");
        final var defDetail = defRes.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, defDetail.detailLevel());
        assertEquals(HistoryChange.Operation.SET, defDetail.changes().get(0).operation());
        assertEquals(
                Optional.of("controlPointPositions"), defDetail.changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_COUNT", "2")),
                defDetail.changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "2", "1")),
                defDetail.changes().get(0).after());

        // Uniform translation of all control points -> MOVE translation
        final ArtPathForm moveAfter = new ArtPathForm(source, "f-def", 1.0f, 500, List.of(pt(4, -2), pt(14, -2)));
        final var moveRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(opBefore), List.of(moveAfter)), "Move path");
        final var moveDetail = moveRes.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, moveDetail.detailLevel());
        assertEquals(HistoryChange.Operation.MOVE, moveDetail.changes().get(0).operation());
        assertEquals(Optional.of("translation"), moveDetail.changes().get(0).property());
        assertEquals(Optional.of("(4.0,-2.0)"), moveDetail.changes().get(0).after());
    }

    @Test
    void basicDataUndoDecodesArtPathNameVisibleAndLocked() {
        final ArtPathSource source = new ArtPathSource("ArtPath1", "Hair line", new Grid(List.of(), Map.of()));
        final ArtPathBasicData target = new ArtPathBasicData(source, "Bang line", false, true);
        final ArtPathBasicData before = new ArtPathBasicData(source, "Hair line", true, false);
        final ArtPathBasicData after = new ArtPathBasicData(source, "Bang line", false, true);

        final var result = new NativeHistoryDecoderRegistry()
                .decode(resolver(allArtPathSelectors()), new SimpleEntry(target, before, after), "Edit ArtPath");

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("ART_PATH", detail.targets().get(0).type());
        assertEquals(Optional.of("ArtPath1"), detail.targets().get(0).id());
        assertEquals(3, detail.changes().size());
        assertEquals(Optional.of("name"), detail.changes().get(0).property());
        assertEquals(Optional.of("Hair line"), detail.changes().get(0).before());
        assertEquals(Optional.of("Bang line"), detail.changes().get(0).after());
        assertEquals(Optional.of("visible"), detail.changes().get(1).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                detail.changes().get(1).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(false)),
                detail.changes().get(1).after());
        assertEquals(Optional.of("locked"), detail.changes().get(2).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(false)),
                detail.changes().get(2).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                detail.changes().get(2).after());
    }

    @Test
    void propertyUndoDecodesArtPathAndNewlyAllowlistedPropertiesAndRejectsBoundedCollections() {
        final ArtPathSource artPath = new ArtPathSource("ArtPath1", "Hair line", new Grid(List.of(), Map.of()));
        final GlueSource glue = new GlueSource("Glue1", "Neck glue");
        final VerifiedMemberResolver resolver = resolver(allArtPathSelectors());

        // ART_PATH brushGuid
        final var brushRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new PropertyEntry("brushGuid", artPath, "guid-a", "guid-b"), "Set brush");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, brushRes.outcome());
        final var brushDetail = brushRes.detail().orElseThrow();
        assertEquals("ART_PATH", brushDetail.targets().get(0).type());
        assertEquals(Optional.of("brushGuid"), brushDetail.changes().get(0).property());
        assertEquals(Optional.of("guid-a"), brushDetail.changes().get(0).before());
        assertEquals(Optional.of("guid-b"), brushDetail.changes().get(0).after());

        // ART_PATH curveType
        final var curveRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new PropertyEntry("curveType", artPath, "BEZIER", "CATMULL"), "Set curve");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, curveRes.outcome());
        assertEquals(
                Optional.of("curveType"),
                curveRes.detail().orElseThrow().changes().get(0).property());

        // GLUE drawableA
        final var glueRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new PropertyEntry("drawableA", glue, "ArtMesh1", "ArtMesh2"), "Set glue target");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, glueRes.outcome());
        final var glueDetail = glueRes.detail().orElseThrow();
        assertEquals("GLUE", glueDetail.targets().get(0).type());
        assertEquals(Optional.of("drawableA"), glueDetail.changes().get(0).property());
        assertEquals(Optional.of("ArtMesh1"), glueDetail.changes().get(0).before());
        assertEquals(Optional.of("ArtMesh2"), glueDetail.changes().get(0).after());

        // BOUNDED_COLLECTION property stays rejected without calling toString()
        final var explosive = new Object() {
            @Override
            public String toString() {
                throw new AssertionError("toString must never be called on untrusted BOUNDED_COLLECTION value");
            }
        };
        final var boundedRes = new NativeHistoryDecoderRegistry()
                .decode(
                        resolver,
                        new PropertyEntry("controlPointPositions", artPath, explosive, explosive),
                        "Set points");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, boundedRes.outcome());
        assertTrue(boundedRes.detail().isEmpty());
    }

    @Test
    void keyFormGridAndPartMembershipDecodeArtPathTargets() {
        final ArtPathSource artPath = new ArtPathSource("ArtPath1", "Hair line", new Grid(List.of(), Map.of()));
        final PartSource partA = new PartSource("PartA", "Head");
        final VerifiedMemberResolver resolver = resolver(allArtPathSelectors());

        // KeyFormGridUndo on ART_PATH
        final var gridRes = new NativeHistoryDecoderRegistry()
                .decode(
                        resolver,
                        new KeyFormGridUndoEntry(
                                artPath,
                                List.of("k1"),
                                List.of("k1", "k2"),
                                new Grid(List.of(), Map.of()),
                                new Grid(List.of(new Binding()), Map.of())),
                        "Edit keyforms");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, gridRes.outcome());
        final var gridDetail = gridRes.detail().orElseThrow();
        assertEquals("ART_PATH", gridDetail.targets().get(0).type());
        assertEquals(Optional.of("keyforms"), gridDetail.changes().get(0).property());
        assertEquals(Optional.of("1"), gridDetail.changes().get(0).before());
        assertEquals(Optional.of("2"), gridDetail.changes().get(0).after());
        assertEquals(Optional.of("keyformBindings"), gridDetail.changes().get(1).property());
        assertEquals(Optional.of("0"), gridDetail.changes().get(1).before());
        assertEquals(Optional.of("1"), gridDetail.changes().get(1).after());

        // Part membership on ART_PATH
        final var leave = new NativeHistoryDecoderRegistry()
                .decode(resolver, new PartMembershipEntry(partA, artPath, 0, false), "Remove from part");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, leave.outcome());
        final var leaveDetail = leave.detail().orElseThrow();
        assertEquals("ART_PATH", leaveDetail.targets().get(0).type());
        assertEquals(Optional.of("ArtPath1"), leaveDetail.targets().get(0).id());
        assertEquals(
                HistoryRelationChange.Kind.PART_MEMBERSHIP,
                leaveDetail.changes().get(0).relation().orElseThrow().kind());
        assertEquals(
                Optional.of("PartA"),
                leaveDetail
                        .changes()
                        .get(0)
                        .relation()
                        .orElseThrow()
                        .before()
                        .target()
                        .orElseThrow()
                        .id());
    }

    @Test
    void missingOptionalArtPathSelectorsFailClosedWithoutDegradingArtMesh() {
        // Strip the two new ART_PATH-specific selectors; ART_PATH basic-data & form must fail closed
        // while ART_MESH basic-data still decodes FULL.
        final List<StaticSelector> withoutArtPathSpecific = allArtPathSelectors().stream()
                .filter(s -> !s.alias().equals("cubism.editor-history.semantic.art-path-form.source")
                        && !s.alias().equals("cubism.editor-history.semantic.basic-data.art-path.class"))
                .toList();
        final VerifiedMemberResolver resolver = resolver(withoutArtPathSpecific);

        final ArtPathSource artPath = new ArtPathSource("ArtPath1", "Hair line", new Grid(List.of(), Map.of()));
        final var artPathBasic = new NativeHistoryDecoderRegistry()
                .decode(
                        resolver,
                        new SimpleEntry(
                                new ArtPathBasicData(artPath, "B", true, false),
                                new ArtPathBasicData(artPath, "A", true, false),
                                new ArtPathBasicData(artPath, "B", true, false)),
                        "Edit ArtPath");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, artPathBasic.outcome());

        final ArtPathForm fBefore = new ArtPathForm(artPath, "f-def", 1.0f, 500, List.of(pt(0, 0)));
        final ArtPathForm fAfter = new ArtPathForm(artPath, "f-def", 0.5f, 500, List.of(pt(0, 0)));
        final var artPathForm = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(fBefore), List.of(fAfter)), "Opacity");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, artPathForm.outcome());

        final ArtMeshSource mesh = new ArtMeshSource("ArtMesh1", "Face");
        final var meshBasic = new NativeHistoryDecoderRegistry()
                .decode(
                        resolver,
                        new SimpleEntry(
                                new ArtMeshBasicData(mesh, "Face 2", true, false, false),
                                new ArtMeshBasicData(mesh, "Face", true, false, false),
                                new ArtMeshBasicData(mesh, "Face 2", true, false, false)),
                        "Rename ArtMesh");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, meshBasic.outcome());
        assertEquals(
                HistoryAction.DetailLevel.FULL, meshBasic.detail().orElseThrow().detailLevel());
        assertEquals(
                "ART_MESH", meshBasic.detail().orElseThrow().targets().get(0).type());
    }

    @Test
    void listUndoDecodesArtPathMultiplyAndScreenColors() {
        final ArtPathSource source = new ArtPathSource("ArtPath1", "Hair line", new Grid(List.of(), Map.of()));
        final VerifiedMemberResolver resolver = resolver(allArtPathSelectors());
        final List<ArtPathPoint> pts = List.of(pt(0, 0), pt(10, 0));

        final ArtPathForm before = new ArtPathForm(
                source, "f-def", 1.0f, 500, new FloatColor(1.0f, 1.0f, 1.0f), new FloatColor(0.0f, 0.0f, 0.0f), pts);

        // Multiply color only
        final ArtPathForm multiplyAfter = new ArtPathForm(
                source, "f-def", 1.0f, 500, new FloatColor(1.0f, 0.5f, 0.0f), new FloatColor(0.0f, 0.0f, 0.0f), pts);
        final var multiplyRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(multiplyAfter)), "Multiply color");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, multiplyRes.outcome());
        final var multiplyDetail = multiplyRes.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, multiplyDetail.detailLevel());
        assertEquals(1, multiplyDetail.changes().size());
        assertEquals(
                Optional.of("multiplyColor"), multiplyDetail.changes().get(0).property());
        assertEquals(
                Optional.of(SemanticHistoryValueCodec.rgb(255, 255, 255)),
                multiplyDetail.changes().get(0).before());
        assertEquals(
                Optional.of(SemanticHistoryValueCodec.rgb(255, 128, 0)),
                multiplyDetail.changes().get(0).after());

        // Screen color only
        final ArtPathForm screenAfter = new ArtPathForm(
                source, "f-def", 1.0f, 500, new FloatColor(1.0f, 1.0f, 1.0f), new FloatColor(0.0f, 0.2f, 1.0f), pts);
        final var screenRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(screenAfter)), "Screen color");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, screenRes.outcome());
        final var screenDetail = screenRes.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, screenDetail.detailLevel());
        assertEquals(1, screenDetail.changes().size());
        assertEquals(Optional.of("screenColor"), screenDetail.changes().get(0).property());
        assertEquals(
                Optional.of(SemanticHistoryValueCodec.rgb(0, 0, 0)),
                screenDetail.changes().get(0).before());
        assertEquals(
                Optional.of(SemanticHistoryValueCodec.rgb(0, 51, 255)),
                screenDetail.changes().get(0).after());
    }

    @Test
    void listUndoDecodesArtPathControlPointAttributesAndCountChanges() {
        final ArtPathSource source = new ArtPathSource("ArtPath1", "Hair line", new Grid(List.of(), Map.of()));
        final VerifiedMemberResolver resolver = resolver(allArtPathSelectors());

        final ArtPathPoint p0 = pt(0, 0, 1.0f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), false);
        final ArtPathPoint p1 = pt(10, 0, 1.0f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), false);
        final ArtPathForm before = new ArtPathForm(source, "f-def", 1.0f, 500, List.of(p0, p1));

        // Width-only edit
        final ArtPathForm widthAfter = new ArtPathForm(
                source,
                "f-def",
                1.0f,
                500,
                List.of(p0, pt(10, 0, 2.5f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), false)));
        final var widthDetail = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(widthAfter)), "Edit point width")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, widthDetail.detailLevel());
        assertEquals(1, widthDetail.changes().size());
        assertEquals(
                Optional.of("controlPointWidths"), widthDetail.changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_COUNT", "2")),
                widthDetail.changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "2", "1")),
                widthDetail.changes().get(0).after());

        // Opacity-only edit
        final ArtPathForm opacityAfter = new ArtPathForm(
                source,
                "f-def",
                1.0f,
                500,
                List.of(p0, pt(10, 0, 1.0f, 0.4f, new FloatColor(1.0f, 1.0f, 1.0f), false)));
        final var opacityDetail = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(opacityAfter)), "Edit point opacity")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, opacityDetail.detailLevel());
        assertEquals(1, opacityDetail.changes().size());
        assertEquals(
                Optional.of("controlPointOpacities"),
                opacityDetail.changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "2", "1")),
                opacityDetail.changes().get(0).after());

        // Color-only edit
        final ArtPathForm colorAfter = new ArtPathForm(
                source,
                "f-def",
                1.0f,
                500,
                List.of(p0, pt(10, 0, 1.0f, 1.0f, new FloatColor(0.0f, 0.5f, 1.0f), false)));
        final var colorDetail = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(colorAfter)), "Edit point color")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, colorDetail.detailLevel());
        assertEquals(1, colorDetail.changes().size());
        assertEquals(
                Optional.of("controlPointColors"), colorDetail.changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "2", "1")),
                colorDetail.changes().get(0).after());

        // Corner-only edit
        final ArtPathForm cornerAfter = new ArtPathForm(
                source, "f-def", 1.0f, 500, List.of(p0, pt(10, 0, 1.0f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), true)));
        final var cornerDetail = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(cornerAfter)), "Toggle point corner")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, cornerDetail.detailLevel());
        assertEquals(1, cornerDetail.changes().size());
        assertEquals(
                Optional.of("controlPointCorners"),
                cornerDetail.changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "2", "1")),
                cornerDetail.changes().get(0).after());

        // Combined edit + control point addition (2 -> 3 points, with shared index 1 width also modified)
        final ArtPathPoint p1Modified = pt(10, 0, 3.0f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), false);
        final ArtPathPoint p2Added = pt(20, 5, 1.0f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), false);
        final ArtPathForm addedAfter = new ArtPathForm(source, "f-def", 1.0f, 500, List.of(p0, p1Modified, p2Added));
        final var addedDetail = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(addedAfter)), "Add control point")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, addedDetail.detailLevel());
        assertEquals(5, addedDetail.changes().size());
        assertEquals(
                Optional.of("controlPointPositions"),
                addedDetail.changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "3", "1")),
                addedDetail.changes().get(0).after());
        assertEquals(
                Optional.of("controlPointWidths"), addedDetail.changes().get(1).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "3", "2")),
                addedDetail.changes().get(1).after());
        assertEquals(
                Optional.of("controlPointOpacities"),
                addedDetail.changes().get(2).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "3", "1")),
                addedDetail.changes().get(2).after());
        assertEquals(
                Optional.of("controlPointColors"), addedDetail.changes().get(3).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "3", "1")),
                addedDetail.changes().get(3).after());
        assertEquals(
                Optional.of("controlPointCorners"), addedDetail.changes().get(4).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "3", "1")),
                addedDetail.changes().get(4).after());
    }

    @Test
    void invalidArtPathPointValuesDegradeWithoutThrowingAndPreserveOtherFields() {
        final ArtPathSource source = new ArtPathSource("ArtPath1", "Hair line", new Grid(List.of(), Map.of()));
        final VerifiedMemberResolver resolver = resolver(allArtPathSelectors());
        final ArtPathPoint validPt = pt(0, 0, 1.0f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), false);
        final ArtPathForm before = new ArtPathForm(source, "f-def", 1.0f, 500, List.of(validPt));

        // NaN width + valid corner toggle -> PARTIAL with history.value-codec-unavailable, corner change preserved
        final ArtPathForm nanWidthAfter = new ArtPathForm(
                source, "f-def", 1.0f, 500, List.of(pt(0, 0, Float.NaN, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), true)));
        final var nanRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(nanWidthAfter)), "NaN width");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, nanRes.outcome());
        final var nanDetail = nanRes.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nanDetail.detailLevel());
        assertEquals(Optional.of("history.value-codec-unavailable"), nanDetail.degradationCode());
        assertEquals(1, nanDetail.changes().size());
        assertEquals(
                Optional.of("controlPointCorners"), nanDetail.changes().get(0).property());

        // Infinite opacity + valid width edit -> PARTIAL with history.value-codec-unavailable, width change preserved
        final ArtPathForm infOpacityAfter = new ArtPathForm(
                source,
                "f-def",
                1.0f,
                500,
                List.of(pt(0, 0, 2.0f, Float.POSITIVE_INFINITY, new FloatColor(1.0f, 1.0f, 1.0f), false)));
        final var infDetail = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(infOpacityAfter)), "Inf opacity")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, infDetail.detailLevel());
        assertEquals(Optional.of("history.value-codec-unavailable"), infDetail.degradationCode());
        assertEquals(1, infDetail.changes().size());
        assertEquals(
                Optional.of("controlPointWidths"), infDetail.changes().get(0).property());

        // Out-of-range color channel -> PARTIAL with history.value-codec-unavailable, opacity preserved
        final ArtPathForm badColorAfter = new ArtPathForm(
                source, "f-def", 0.75f, 500, List.of(pt(0, 0, 1.0f, 1.0f, new FloatColor(1.5f, 0.0f, 0.0f), false)));
        final var badColorDetail = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(badColorAfter)), "Out-of-range color")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, badColorDetail.detailLevel());
        assertEquals(Optional.of("history.value-codec-unavailable"), badColorDetail.degradationCode());
        assertEquals(1, badColorDetail.changes().size());
        assertEquals(Optional.of("opacity"), badColorDetail.changes().get(0).property());

        // Null point color -> PARTIAL with history.value-codec-unavailable, drawOrder preserved
        final ArtPathForm nullColorAfter =
                new ArtPathForm(source, "f-def", 1.0f, 510, List.of(pt(0, 0, 1.0f, 1.0f, null, false)));
        final var nullColorDetail = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(nullColorAfter)), "Null color")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nullColorDetail.detailLevel());
        assertEquals(Optional.of("history.value-codec-unavailable"), nullColorDetail.degradationCode());
        assertEquals(1, nullColorDetail.changes().size());
        assertEquals(Optional.of("drawOrder"), nullColorDetail.changes().get(0).property());
    }

    @Test
    void missingAnyNewlyRequiredArtPathSelectorFailsClosed() {
        final ArtPathSource artPath = new ArtPathSource("ArtPath1", "Hair line", new Grid(List.of(), Map.of()));
        final ArtPathForm fBefore = new ArtPathForm(artPath, "f-def", 1.0f, 500, List.of(pt(0, 0)));
        final ArtPathForm fAfter = new ArtPathForm(artPath, "f-def", 0.5f, 500, List.of(pt(0, 0)));

        for (final String requiredAlias : List.of(
                "cubism.editor-model.drawable-form.multiply-color",
                "cubism.editor-model.drawable-form.screen-color",
                "cubism.editor-model.art-path-point.width",
                "cubism.editor-model.art-path-point.opacity",
                "cubism.editor-model.art-path-point.color",
                "cubism.editor-model.art-path-point.corner",
                "cubism.editor-model.float-color.alpha")) {
            final List<StaticSelector> reduced = allArtPathSelectors().stream()
                    .filter(s -> !s.alias().equals(requiredAlias))
                    .toList();
            final var res = new NativeHistoryDecoderRegistry()
                    .decode(resolver(reduced), new ListEntry(List.of(fBefore), List.of(fAfter)), "Opacity");
            assertEquals(
                    NativeHistoryDecodeResult.Outcome.UNSUPPORTED,
                    res.outcome(),
                    "Expected fail-closed UNSUPPORTED when missing " + requiredAlias);
        }
    }

    @Test
    void listUndoDecodesArtPathAlphaOnlyFormAndControlPointColorEdits() {
        final ArtPathSource source = new ArtPathSource("ArtPath1", "Hair line", new Grid(List.of(), Map.of()));
        final VerifiedMemberResolver resolver = resolver(allArtPathSelectors());
        final ArtPathPoint p0 = pt(0, 0, 1.0f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f, 1.0f), false);
        final ArtPathPoint p1 = pt(10, 0, 1.0f, 1.0f, new FloatColor(1.0f, 0.5f, 0.0f, 1.0f), false);
        final List<ArtPathPoint> pts = List.of(p0, p1);

        final ArtPathForm before = new ArtPathForm(
                source,
                "f-def",
                1.0f,
                500,
                new FloatColor(1.0f, 1.0f, 1.0f, 1.0f),
                new FloatColor(0.0f, 0.0f, 0.0f, 0.5f),
                pts);

        // Multiply color alpha-only edit (1.0 -> 0.5 => #ffffff -> #ffffff80)
        final ArtPathForm multiplyAlphaAfter = new ArtPathForm(
                source,
                "f-def",
                1.0f,
                500,
                new FloatColor(1.0f, 1.0f, 1.0f, 0.5f),
                new FloatColor(0.0f, 0.0f, 0.0f, 0.5f),
                pts);
        final var multiplyRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(multiplyAlphaAfter)), "Multiply alpha");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, multiplyRes.outcome());
        final var multiplyDetail = multiplyRes.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, multiplyDetail.detailLevel());
        assertEquals(1, multiplyDetail.changes().size());
        assertEquals(
                Optional.of("multiplyColor"), multiplyDetail.changes().get(0).property());
        assertEquals(Optional.of("#ffffff"), multiplyDetail.changes().get(0).before());
        assertEquals(Optional.of("#ffffff80"), multiplyDetail.changes().get(0).after());

        // Screen color alpha-only edit (0.5 -> 1.0 => #00000080 -> #000000)
        final ArtPathForm screenAlphaAfter = new ArtPathForm(
                source,
                "f-def",
                1.0f,
                500,
                new FloatColor(1.0f, 1.0f, 1.0f, 1.0f),
                new FloatColor(0.0f, 0.0f, 0.0f, 1.0f),
                pts);
        final var screenRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(screenAlphaAfter)), "Screen alpha");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, screenRes.outcome());
        final var screenDetail = screenRes.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, screenDetail.detailLevel());
        assertEquals(1, screenDetail.changes().size());
        assertEquals(Optional.of("screenColor"), screenDetail.changes().get(0).property());
        assertEquals(Optional.of("#00000080"), screenDetail.changes().get(0).before());
        assertEquals(Optional.of("#000000"), screenDetail.changes().get(0).after());

        // Control point color alpha-only edit (p1 alpha 1.0 -> 0.25)
        final ArtPathPoint p1AlphaChanged = pt(10, 0, 1.0f, 1.0f, new FloatColor(1.0f, 0.5f, 0.0f, 0.25f), false);
        final ArtPathForm pointAlphaAfter = new ArtPathForm(
                source,
                "f-def",
                1.0f,
                500,
                new FloatColor(1.0f, 1.0f, 1.0f, 1.0f),
                new FloatColor(0.0f, 0.0f, 0.0f, 0.5f),
                List.of(p0, p1AlphaChanged));
        final var pointRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(pointAlphaAfter)), "Point color alpha");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, pointRes.outcome());
        final var pointDetail = pointRes.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, pointDetail.detailLevel());
        assertEquals(1, pointDetail.changes().size());
        assertEquals(
                Optional.of("controlPointColors"), pointDetail.changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_COUNT", "2")),
                pointDetail.changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "2", "1")),
                pointDetail.changes().get(0).after());

        // Out-of-range alpha channel degrades cleanly while preserving other valid edits
        final ArtPathForm invalidAlphaAfter = new ArtPathForm(
                source,
                "f-def",
                0.8f,
                500,
                new FloatColor(1.0f, 1.0f, 1.0f, 1.5f),
                new FloatColor(0.0f, 0.0f, 0.0f, 0.5f),
                pts);
        final var invalidAlphaRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(before), List.of(invalidAlphaAfter)), "Invalid alpha");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, invalidAlphaRes.outcome());
        final var invalidAlphaDetail = invalidAlphaRes.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, invalidAlphaDetail.detailLevel());
        assertEquals(Optional.of("history.value-codec-unavailable"), invalidAlphaDetail.degradationCode());
        assertEquals(1, invalidAlphaDetail.changes().size());
        assertEquals(Optional.of("opacity"), invalidAlphaDetail.changes().get(0).property());
    }

    @Test
    void listUndoHandlesEmptyPointListsPointRemovalAndMalformedPointAttributes() {
        final ArtPathSource source = new ArtPathSource("ArtPath1", "Hair line", new Grid(List.of(), Map.of()));
        final VerifiedMemberResolver resolver = resolver(allArtPathSelectors());
        final ArtPathPoint p0 = pt(0, 0, 1.0f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), false);
        final ArtPathPoint p1 = pt(10, 0, 1.0f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), false);
        final ArtPathPoint p2 = pt(20, 0, 1.0f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), false);

        // Empty point lists with no other changes -> NO_CHANGE
        final ArtPathForm emptyBefore = new ArtPathForm(source, "f-def", 1.0f, 500, List.of());
        final ArtPathForm emptySame = new ArtPathForm(source, "f-def", 1.0f, 500, List.of());
        final var emptyNoChange = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(emptyBefore), List.of(emptySame)), "Unchanged empty");
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, emptyNoChange.outcome());

        // Empty point lists with opacity change -> FULL opacity change only
        final ArtPathForm emptyOpacityAfter = new ArtPathForm(source, "f-def", 0.5f, 500, List.of());
        final var emptyOpacityRes = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(emptyBefore), List.of(emptyOpacityAfter)), "Empty opacity");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, emptyOpacityRes.outcome());
        final var emptyOpacityDetail = emptyOpacityRes.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, emptyOpacityDetail.detailLevel());
        assertEquals(1, emptyOpacityDetail.changes().size());
        assertEquals(Optional.of("opacity"), emptyOpacityDetail.changes().get(0).property());

        // Point removal (3 -> 1 points, with remaining point width also changed => 2 removed + 1 modified = 3)
        final ArtPathForm threePoints = new ArtPathForm(source, "f-def", 1.0f, 500, List.of(p0, p1, p2));
        final ArtPathForm onePointRemoved = new ArtPathForm(
                source, "f-def", 1.0f, 500, List.of(pt(0, 0, 2.0f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), false)));
        final var removedDetail = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(threePoints), List.of(onePointRemoved)), "Remove points")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, removedDetail.detailLevel());
        assertEquals(5, removedDetail.changes().size());
        assertEquals(
                Optional.of("controlPointPositions"),
                removedDetail.changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_COUNT", "3")),
                removedDetail.changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "1", "2")),
                removedDetail.changes().get(0).after());
        assertEquals(
                Optional.of("controlPointWidths"),
                removedDetail.changes().get(1).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "1", "3")),
                removedDetail.changes().get(1).after());

        // Null list entry degrades control points cleanly while preserving form opacity
        final ArtPathForm nullEntryAfter = new ArtPathForm(source, "f-def", 0.6f, 500, Arrays.asList(p0, null));
        final var nullEntryDetail = new NativeHistoryDecoderRegistry()
                .decode(resolver, new ListEntry(List.of(threePoints), List.of(nullEntryAfter)), "Null point entry")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nullEntryDetail.detailLevel());
        assertEquals(Optional.of("history.value-codec-unavailable"), nullEntryDetail.degradationCode());
        assertEquals(1, nullEntryDetail.changes().size());
        assertEquals(Optional.of("opacity"), nullEntryDetail.changes().get(0).property());

        // Malformed point attributes: non-Boolean corner, non-Number width/opacity
        final List<StaticSelector> malformedSelectors = new ArrayList<>();
        for (final StaticSelector selector : allArtPathSelectors()) {
            switch (selector.alias()) {
                case "cubism.editor-model.art-path-point.class" ->
                    malformedSelectors.add(StaticSelector.classSelector(
                            "cubism.editor-model.art-path-point.class", internal(MalformedArtPathPoint.class)));
                case "cubism.editor-model.art-path-point.curve-position" ->
                    malformedSelectors.add(method(
                            "cubism.editor-model.art-path-point.curve-position",
                            MalformedArtPathPoint.class,
                            "getCurvePosition",
                            desc(SplinePoint.class)));
                case "cubism.editor-model.art-path-point.width" ->
                    malformedSelectors.add(method(
                            "cubism.editor-model.art-path-point.width",
                            MalformedArtPathPoint.class,
                            "getWidth",
                            "()Ljava/lang/Object;"));
                case "cubism.editor-model.art-path-point.opacity" ->
                    malformedSelectors.add(method(
                            "cubism.editor-model.art-path-point.opacity",
                            MalformedArtPathPoint.class,
                            "getOpacity",
                            "()Ljava/lang/Object;"));
                case "cubism.editor-model.art-path-point.color" ->
                    malformedSelectors.add(method(
                            "cubism.editor-model.art-path-point.color",
                            MalformedArtPathPoint.class,
                            "getColor",
                            desc(FloatColor.class)));
                case "cubism.editor-model.art-path-point.corner" ->
                    malformedSelectors.add(method(
                            "cubism.editor-model.art-path-point.corner",
                            MalformedArtPathPoint.class,
                            "isCorner",
                            "()Ljava/lang/Object;"));
                default -> malformedSelectors.add(selector);
            }
        }
        final VerifiedMemberResolver malformedResolver = resolver(malformedSelectors);
        final MalformedArtPathPoint validMalformed = new MalformedArtPathPoint(
                new SplinePoint(new Vec(0, 0)), 1.0f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), false);
        final ArtPathForm malformedBefore = new ArtPathForm(source, "f-def", 1.0f, 500, List.of(validMalformed));

        // Non-Boolean corner + valid width edit
        final ArtPathForm badCornerAfter = new ArtPathForm(
                source,
                "f-def",
                1.0f,
                500,
                List.of(new MalformedArtPathPoint(
                        new SplinePoint(new Vec(0, 0)), 2.5f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), "not-a-bool")));
        final var badCornerDetail = new NativeHistoryDecoderRegistry()
                .decode(malformedResolver, new ListEntry(List.of(malformedBefore), List.of(badCornerAfter)), "Corner")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, badCornerDetail.detailLevel());
        assertEquals(Optional.of("history.value-codec-unavailable"), badCornerDetail.degradationCode());
        assertEquals(1, badCornerDetail.changes().size());
        assertEquals(
                Optional.of("controlPointWidths"),
                badCornerDetail.changes().get(0).property());

        // Non-Number width & opacity + valid corner toggle
        final ArtPathForm badNumbersAfter = new ArtPathForm(
                source,
                "f-def",
                1.0f,
                500,
                List.of(new MalformedArtPathPoint(
                        new SplinePoint(new Vec(0, 0)),
                        "not-a-width",
                        "not-an-opacity",
                        new FloatColor(1.0f, 1.0f, 1.0f),
                        true)));
        final var badNumbersDetail = new NativeHistoryDecoderRegistry()
                .decode(malformedResolver, new ListEntry(List.of(malformedBefore), List.of(badNumbersAfter)), "Numbers")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, badNumbersDetail.detailLevel());
        assertEquals(Optional.of("history.value-codec-unavailable"), badNumbersDetail.degradationCode());
        assertEquals(1, badNumbersDetail.changes().size());
        assertEquals(
                Optional.of("controlPointCorners"),
                badNumbersDetail.changes().get(0).property());
    }

    private static ArtPathPoint pt(final float x, final float y) {
        return pt(x, y, 1.0f, 1.0f, new FloatColor(1.0f, 1.0f, 1.0f), false);
    }

    private static ArtPathPoint pt(
            final float x,
            final float y,
            final float width,
            final float opacity,
            final FloatColor color,
            final boolean corner) {
        return new ArtPathPoint(new SplinePoint(new Vec(x, y)), width, opacity, color, corner);
    }

    private static VerifiedMemberResolver resolver(final List<StaticSelector> selectors) {
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                ArtPathHistoryDecoderTest.class.getClassLoader());
    }

    private static List<StaticSelector> allArtPathSelectors() {
        final List<StaticSelector> selectors = new ArrayList<>();
        // List / Simple / Property / PartMembership / KeyFormGrid undo classes & methods
        selectors.add(
                StaticSelector.classSelector("cubism.editor-history.semantic.list.class", internal(ListEntry.class)));
        selectors.add(
                method("cubism.editor-history.semantic.list.target", ListEntry.class, "target", "()Ljava/util/List;"));
        selectors.add(
                method("cubism.editor-history.semantic.list.undo", ListEntry.class, "undo", "()Ljava/util/List;"));
        selectors.add(
                method("cubism.editor-history.semantic.list.redo", ListEntry.class, "redo", "()Ljava/util/List;"));

        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.simple.class", internal(SimpleEntry.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.simple.target", SimpleEntry.class, "target", "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-history.semantic.simple.undo", SimpleEntry.class, "undo", "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-history.semantic.simple.redo", SimpleEntry.class, "redo", "()Ljava/lang/Object;"));

        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.property.class", internal(PropertyEntry.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.property.name", PropertyEntry.class, "name", "()Ljava/lang/String;"));
        selectors.add(method(
                "cubism.editor-history.semantic.property.object",
                PropertyEntry.class,
                "object",
                "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-history.semantic.property.property",
                PropertyEntry.class,
                "property",
                "()Lkotlin/reflect/KMutableProperty1;"));
        selectors.add(
                method("cubism.editor-history.semantic.property.can-redo", PropertyEntry.class, "canRedo", "()Z"));
        selectors.add(method(
                "cubism.editor-history.semantic.property.previous",
                PropertyEntry.class,
                "previous",
                "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-history.semantic.property.post", PropertyEntry.class, "post", "()Ljava/lang/Object;"));

        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.part-membership.class", internal(PartMembershipEntry.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.part-membership.part",
                PartMembershipEntry.class,
                "part",
                "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-history.semantic.part-membership.child",
                PartMembershipEntry.class,
                "child",
                "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-history.semantic.part-membership.index", PartMembershipEntry.class, "index", "()I"));
        selectors.add(method(
                "cubism.editor-history.semantic.part-membership.is-add", PartMembershipEntry.class, "isAdd", "()Z"));

        // Model targets
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.art-mesh-source.class", internal(ArtMeshSource.class)));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.art-path-source.class", internal(ArtPathSource.class)));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(WarpSource.class)));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.rotation-source.class", internal(RotationSource.class)));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(PartSource.class)));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(GlueSource.class)));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                NamedSource.class,
                "getId",
                desc(HostId.class)));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                NamedSource.class,
                "getLocalName",
                "()Ljava/lang/String;"));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.visible", NamedSource.class, "isVisible", "()Z"));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.locked", NamedSource.class, "isLocked", "()Z"));
        selectors.add(method("cubism.editor-model.art-mesh-source.culling", ArtMeshSource.class, "isCulling", "()Z"));
        selectors.add(method("cubism.editor-model.warp-source.col", WarpSource.class, "getCol", "()I"));
        selectors.add(method("cubism.editor-model.warp-source.row", WarpSource.class, "getRow", "()I"));
        selectors.add(method("cubism.editor-model.part-source.id", PartSource.class, "getId", desc(HostId.class)));
        selectors.add(method("cubism.editor-model.part-id.value", HostId.class, "getString", "()Ljava/lang/String;"));
        selectors.add(method("cubism.editor-model.id.value", HostId.class, "getString", "()Ljava/lang/String;"));

        // Form context & ART_PATH form
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.art-path-form.class", internal(ArtPathForm.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.art-path-form.source",
                ArtPathForm.class,
                "getSource",
                desc(ArtPathSource.class)));
        selectors.add(
                method("cubism.editor-history.semantic.form.guid", ArtPathForm.class, "getGuid", desc(FormGuid.class)));
        selectors.add(
                method("cubism.editor-model.form-guid.value", FormGuid.class, "getValue", "()Ljava/lang/String;"));
        selectors.add(method("cubism.editor-model.drawable-form.opacity", ArtPathForm.class, "getOpacity", "()F"));
        selectors.add(method("cubism.editor-model.drawable-form.draw-order", ArtPathForm.class, "getDrawOrder", "()I"));
        selectors.add(method(
                "cubism.editor-model.drawable-form.multiply-color",
                ArtPathForm.class,
                "getMultiplyColor",
                desc(FloatColor.class)));
        selectors.add(method(
                "cubism.editor-model.drawable-form.screen-color",
                ArtPathForm.class,
                "getScreenColor",
                desc(FloatColor.class)));
        selectors.add(method(
                "cubism.editor-model.art-path-form.positions",
                ArtPathForm.class,
                "getPositions",
                "()Ljava/util/List;"));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.art-path-point.class", internal(ArtPathPoint.class)));
        selectors.add(method(
                "cubism.editor-model.art-path-point.curve-position",
                ArtPathPoint.class,
                "getCurvePosition",
                desc(SplinePoint.class)));
        selectors.add(method("cubism.editor-model.art-path-point.width", ArtPathPoint.class, "getWidth", "()F"));
        selectors.add(method("cubism.editor-model.art-path-point.opacity", ArtPathPoint.class, "getOpacity", "()F"));
        selectors.add(method(
                "cubism.editor-model.art-path-point.color", ArtPathPoint.class, "getColor", desc(FloatColor.class)));
        selectors.add(method("cubism.editor-model.art-path-point.corner", ArtPathPoint.class, "isCorner", "()Z"));
        selectors.add(
                method("cubism.editor-model.spline-curve-point.point", SplinePoint.class, "getPoint", desc(Vec.class)));
        selectors.add(method("cubism.editor-model.vector.x", Vec.class, "getX", "()F"));
        selectors.add(method("cubism.editor-model.vector.y", Vec.class, "getY", "()F"));
        selectors.add(method("cubism.editor-model.float-color.red", FloatColor.class, "r", "()F"));
        selectors.add(method("cubism.editor-model.float-color.green", FloatColor.class, "g", "()F"));
        selectors.add(method("cubism.editor-model.float-color.blue", FloatColor.class, "b", "()F"));
        selectors.add(method("cubism.editor-model.float-color.alpha", FloatColor.class, "a", "()F"));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable.keyforms",
                ArtPathSource.class,
                "getKeyforms",
                "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable.keyform-grid",
                ArtPathSource.class,
                "getKeyFormGrid",
                desc(Grid.class)));
        selectors.add(
                method("cubism.editor-model.keyform-grid.bindings", Grid.class, "getBindings", "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
                Grid.class,
                "formsForGuid",
                "(" + desc(FormGuid.class).substring(2) + ")Ljava/util/List;"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.keyform-on-grid.class", internal(KeyformOnGrid.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-on-grid.access-key",
                KeyformOnGrid.class,
                "accessKey",
                desc(AccessKey.class)));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.keyform-access-key.class", internal(AccessKey.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-access-key.coordinates",
                AccessKey.class,
                "coordinates",
                "()Ljava/util/List;"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.key-on-parameter.class", internal(KeyOnParam.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.key-on-parameter.binding",
                KeyOnParam.class,
                "binding",
                desc(Binding.class)));
        selectors.add(
                method("cubism.editor-history.semantic.key-on-parameter.value", KeyOnParam.class, "value", "()F"));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.keyform-binding.class", internal(Binding.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-binding.parameter",
                Binding.class,
                "parameter",
                desc(ParamSource.class)));
        selectors.add(
                method("cubism.editor-model.parameter-source.id", ParamSource.class, "getId", desc(HostId.class)));
        selectors.add(method(
                "cubism.editor-model.parameter-source.name", ParamSource.class, "getName", "()Ljava/lang/String;"));

        // Basic data
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.class", internal(BasicDataBase.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.basic-data.original",
                BasicDataBase.class,
                "original",
                "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-history.semantic.basic-data.local-name",
                BasicDataBase.class,
                "localName",
                "()Ljava/lang/String;"));
        selectors.add(
                method("cubism.editor-history.semantic.basic-data.visible", BasicDataBase.class, "visible", "()Z"));
        selectors.add(method("cubism.editor-history.semantic.basic-data.locked", BasicDataBase.class, "locked", "()Z"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.art-mesh.class", internal(ArtMeshBasicData.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.basic-data.art-mesh.culling",
                ArtMeshBasicData.class,
                "culling",
                "()Z"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.art-path.class", internal(ArtPathBasicData.class)));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.warp.class", internal(WarpBasicData.class)));
        selectors.add(method("cubism.editor-history.semantic.basic-data.warp.col", WarpBasicData.class, "col", "()I"));
        selectors.add(method("cubism.editor-history.semantic.basic-data.warp.row", WarpBasicData.class, "row", "()I"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.rotation.class", internal(RotationBasicData.class)));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.part.class", internal(PartBasicData.class)));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.glue.class", internal(GlueBasicData.class)));

        // KeyFormGrid undo
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.keyform-grid-undo.class", internal(KeyFormGridUndoEntry.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.target",
                KeyFormGridUndoEntry.class,
                "target",
                "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.before",
                KeyFormGridUndoEntry.class,
                "before",
                "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.after",
                KeyFormGridUndoEntry.class,
                "after",
                "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.before-grid",
                KeyFormGridUndoEntry.class,
                "beforeGrid",
                desc(Grid.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.after-grid",
                KeyFormGridUndoEntry.class,
                "afterGrid",
                desc(Grid.class)));

        return selectors;
    }

    static final class HostId {
        private final String value;

        HostId(final String value) {
            this.value = value;
        }

        public String getString() {
            return value;
        }
    }

    static final class FormGuid {
        private final String value;

        FormGuid(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    static final class FloatColor {
        private final float red;
        private final float green;
        private final float blue;
        private final float alpha;

        FloatColor(final float red, final float green, final float blue) {
            this(red, green, blue, 1.0f);
        }

        FloatColor(final float red, final float green, final float blue, final float alpha) {
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.alpha = alpha;
        }

        public float r() {
            return red;
        }

        public float g() {
            return green;
        }

        public float b() {
            return blue;
        }

        public float a() {
            return alpha;
        }
    }

    abstract static class NamedSource {
        private final HostId id;
        private final String name;

        NamedSource(final String id, final String name) {
            this.id = new HostId(id);
            this.name = name;
        }

        public HostId getId() {
            return id;
        }

        public String getLocalName() {
            return name;
        }

        public boolean isVisible() {
            return true;
        }

        public boolean isLocked() {
            return false;
        }
    }

    static final class ArtMeshSource extends NamedSource {
        ArtMeshSource(final String id, final String name) {
            super(id, name);
        }

        public boolean isCulling() {
            return false;
        }
    }

    static final class ArtPathSource extends NamedSource {
        private final Grid grid;

        ArtPathSource(final String id, final String name, final Grid grid) {
            super(id, name);
            this.grid = grid;
        }

        public Grid getKeyFormGrid() {
            return grid;
        }

        public List<Object> getKeyforms() {
            return List.of();
        }
    }

    static final class WarpSource extends NamedSource {
        WarpSource(final String id, final String name) {
            super(id, name);
        }

        public int getCol() {
            return 2;
        }

        public int getRow() {
            return 2;
        }
    }

    static final class RotationSource extends NamedSource {
        RotationSource(final String id, final String name) {
            super(id, name);
        }
    }

    static final class PartSource extends NamedSource {
        PartSource(final String id, final String name) {
            super(id, name);
        }

        @Override
        public HostId getId() {
            return super.getId();
        }
    }

    static final class GlueSource extends NamedSource {
        GlueSource(final String id, final String name) {
            super(id, name);
        }
    }

    static final class ParamSource {
        private final HostId id;
        private final String name;

        ParamSource(final String id, final String name) {
            this.id = new HostId(id);
            this.name = name;
        }

        public HostId getId() {
            return id;
        }

        public String getName() {
            return name;
        }
    }

    static final class Binding {
        public ParamSource parameter() {
            return null;
        }
    }

    static final class KeyOnParam {
        public Binding binding() {
            return null;
        }

        public float value() {
            return 0f;
        }
    }

    static final class AccessKey {
        public List<KeyOnParam> coordinates() {
            return List.of();
        }
    }

    static final class KeyformOnGrid {
        public AccessKey accessKey() {
            return new AccessKey();
        }
    }

    static final class Vec {
        private final float x;
        private final float y;

        Vec(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }
    }

    static final class SplinePoint {
        private final Vec point;

        SplinePoint(final Vec point) {
            this.point = point;
        }

        public Vec getPoint() {
            return point;
        }
    }

    static final class ArtPathPoint {
        private final SplinePoint curvePosition;
        private final float width;
        private final float opacity;
        private final FloatColor color;
        private final boolean corner;

        ArtPathPoint(
                final SplinePoint curvePosition,
                final float width,
                final float opacity,
                final FloatColor color,
                final boolean corner) {
            this.curvePosition = curvePosition;
            this.width = width;
            this.opacity = opacity;
            this.color = color;
            this.corner = corner;
        }

        public SplinePoint getCurvePosition() {
            return curvePosition;
        }

        public float getWidth() {
            return width;
        }

        public float getOpacity() {
            return opacity;
        }

        public FloatColor getColor() {
            return color;
        }

        public boolean isCorner() {
            return corner;
        }
    }

    static final class MalformedArtPathPoint {
        private final SplinePoint curvePosition;
        private final Object width;
        private final Object opacity;
        private final FloatColor color;
        private final Object corner;

        MalformedArtPathPoint(
                final SplinePoint curvePosition,
                final Object width,
                final Object opacity,
                final FloatColor color,
                final Object corner) {
            this.curvePosition = curvePosition;
            this.width = width;
            this.opacity = opacity;
            this.color = color;
            this.corner = corner;
        }

        public SplinePoint getCurvePosition() {
            return curvePosition;
        }

        public Object getWidth() {
            return width;
        }

        public Object getOpacity() {
            return opacity;
        }

        public FloatColor getColor() {
            return color;
        }

        public Object isCorner() {
            return corner;
        }
    }

    static final class ArtPathForm {
        private final ArtPathSource source;
        private final FormGuid guid;
        private float opacity;
        private int drawOrder;
        private FloatColor multiplyColor;
        private FloatColor screenColor;
        private List<?> positions;

        ArtPathForm(
                final ArtPathSource source,
                final String id,
                final float opacity,
                final int drawOrder,
                final List<?> positions) {
            this(
                    source,
                    id,
                    opacity,
                    drawOrder,
                    new FloatColor(1.0f, 1.0f, 1.0f),
                    new FloatColor(0.0f, 0.0f, 0.0f),
                    positions);
        }

        ArtPathForm(
                final ArtPathSource source,
                final String id,
                final float opacity,
                final int drawOrder,
                final FloatColor multiplyColor,
                final FloatColor screenColor,
                final List<?> positions) {
            this.source = source;
            this.guid = new FormGuid(id);
            this.opacity = opacity;
            this.drawOrder = drawOrder;
            this.multiplyColor = multiplyColor;
            this.screenColor = screenColor;
            this.positions = positions;
        }

        ArtPathForm deepCopy() {
            return new ArtPathForm(
                    source, guid.getValue(), opacity, drawOrder, multiplyColor, screenColor, List.copyOf(positions));
        }

        void reinitFrom(final ArtPathForm other) {
            this.opacity = other.opacity;
            this.drawOrder = other.drawOrder;
            this.multiplyColor = other.multiplyColor;
            this.screenColor = other.screenColor;
            this.positions = List.copyOf(other.positions);
        }

        public ArtPathSource getSource() {
            return source;
        }

        public FormGuid getGuid() {
            return guid;
        }

        public float getOpacity() {
            return opacity;
        }

        public int getDrawOrder() {
            return drawOrder;
        }

        public FloatColor getMultiplyColor() {
            return multiplyColor;
        }

        public FloatColor getScreenColor() {
            return screenColor;
        }

        public List<?> getPositions() {
            return positions;
        }
    }

    static final class Grid {
        private final List<Binding> bindings;
        private final Map<String, List<KeyformOnGrid>> byGuid;

        Grid(final List<Binding> bindings, final Map<String, List<KeyformOnGrid>> byGuid) {
            this.bindings = bindings;
            this.byGuid = byGuid;
        }

        public List<Binding> getBindings() {
            return bindings;
        }

        public List<KeyformOnGrid> formsForGuid(final FormGuid guid) {
            return byGuid.getOrDefault(guid.getValue(), List.of());
        }
    }

    abstract static class BasicDataBase {
        private final Object original;
        private final String localName;
        private final boolean visible;
        private final boolean locked;

        BasicDataBase(final Object original, final String localName, final boolean visible, final boolean locked) {
            this.original = original;
            this.localName = localName;
            this.visible = visible;
            this.locked = locked;
        }

        public Object original() {
            return original;
        }

        public String localName() {
            return localName;
        }

        public boolean visible() {
            return visible;
        }

        public boolean locked() {
            return locked;
        }
    }

    static final class ArtMeshBasicData extends BasicDataBase {
        private final boolean culling;

        ArtMeshBasicData(
                final Object original,
                final String localName,
                final boolean visible,
                final boolean locked,
                final boolean culling) {
            super(original, localName, visible, locked);
            this.culling = culling;
        }

        public boolean culling() {
            return culling;
        }
    }

    static final class ArtPathBasicData extends BasicDataBase {
        ArtPathBasicData(final Object original, final String localName, final boolean visible, final boolean locked) {
            super(original, localName, visible, locked);
        }
    }

    static final class WarpBasicData extends BasicDataBase {
        WarpBasicData(final Object original, final String localName, final boolean visible, final boolean locked) {
            super(original, localName, visible, locked);
        }

        public int col() {
            return 2;
        }

        public int row() {
            return 2;
        }
    }

    static final class RotationBasicData extends BasicDataBase {
        RotationBasicData(final Object original, final String localName, final boolean visible, final boolean locked) {
            super(original, localName, visible, locked);
        }
    }

    static final class PartBasicData extends BasicDataBase {
        PartBasicData(final Object original, final String localName, final boolean visible, final boolean locked) {
            super(original, localName, visible, locked);
        }
    }

    static final class GlueBasicData extends BasicDataBase {
        GlueBasicData(final Object original, final String localName, final boolean visible, final boolean locked) {
            super(original, localName, visible, locked);
        }
    }

    static final class KeyFormGridUndoEntry {
        private final Object target;
        private final List<Object> before;
        private final List<Object> after;
        private final Grid beforeGrid;
        private final Grid afterGrid;

        KeyFormGridUndoEntry(
                final Object target,
                final List<Object> before,
                final List<Object> after,
                final Grid beforeGrid,
                final Grid afterGrid) {
            this.target = target;
            this.before = before;
            this.after = after;
            this.beforeGrid = beforeGrid;
            this.afterGrid = afterGrid;
        }

        public Object target() {
            return target;
        }

        public List<Object> before() {
            return before;
        }

        public List<Object> after() {
            return after;
        }

        public Grid beforeGrid() {
            return beforeGrid;
        }

        public Grid afterGrid() {
            return afterGrid;
        }
    }

    static final class ListEntry {
        private final List<Object> undo;
        private final List<Object> redo;

        ListEntry(final List<Object> undo, final List<Object> redo) {
            this.undo = undo;
            this.redo = redo;
        }

        public List<Object> target() {
            return redo;
        }

        public List<Object> undo() {
            return undo;
        }

        public List<Object> redo() {
            return redo;
        }
    }

    static final class InPlaceArtPathListEntry {
        private final ArrayList<ArtPathForm> targetList;
        private final List<ArtPathForm> shallowUndo;
        private final List<ArtPathForm> deepUndo;
        private List<ArtPathForm> shallowRedo;
        private List<ArtPathForm> deepRedo;

        InPlaceArtPathListEntry(final ArrayList<ArtPathForm> targetList) {
            this.targetList = targetList;
            this.shallowUndo = new ArrayList<>(targetList);
            this.deepUndo = targetList.stream().map(ArtPathForm::deepCopy).toList();
        }

        void undo() {
            this.shallowRedo = new ArrayList<>(targetList);
            this.deepRedo = targetList.stream().map(ArtPathForm::deepCopy).toList();
            for (int i = 0; i < targetList.size(); i++) {
                targetList.get(i).reinitFrom(deepUndo.get(i));
            }
        }

        void redo() {
            for (int i = 0; i < targetList.size(); i++) {
                targetList.get(i).reinitFrom(deepRedo.get(i));
            }
        }

        public ArrayList<ArtPathForm> getTargetList() {
            return targetList;
        }

        public List<ArtPathForm> getTargetListEntriesForUndo() {
            return shallowUndo;
        }

        public List<ArtPathForm> getTargetListEntriesForRedo() {
            return shallowRedo;
        }

        public List<ArtPathForm> getDeepCopiedEntriesForUndo() {
            return deepUndo;
        }

        public List<ArtPathForm> getDeepCopiedEntriesForRedo() {
            return deepRedo;
        }
    }

    @Test
    void inPlaceArtPathListUndoDecodesAcrossTopOfStackUndoAndRedo() {
        final ArtPathSource source = new ArtPathSource("ArtPath1", "Hair line", new Grid(List.of(), Map.of()));
        final ArtPathForm live = new ArtPathForm(source, "f-def", 1.0f, 500, List.of(pt(0, 0), pt(10, 0)));
        final InPlaceArtPathListEntry entry = new InPlaceArtPathListEntry(new ArrayList<>(List.of(live)));

        // Mutate live form in-place (opacity + drawOrder + point position).
        live.reinitFrom(new ArtPathForm(source, "f-def", 0.5f, 520, List.of(pt(0, 0), pt(15, 3))));

        final List<StaticSelector> selectors = new ArrayList<>();
        for (final StaticSelector selector : allArtPathSelectors()) {
            if (!selector.alias().startsWith("cubism.editor-history.semantic.list.")) {
                selectors.add(selector);
            }
        }
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.list.class", internal(InPlaceArtPathListEntry.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.list.target",
                InPlaceArtPathListEntry.class,
                "getTargetList",
                "()Ljava/util/ArrayList;"));
        selectors.add(method(
                "cubism.editor-history.semantic.list.undo",
                InPlaceArtPathListEntry.class,
                "getDeepCopiedEntriesForUndo",
                "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-history.semantic.list.redo",
                InPlaceArtPathListEntry.class,
                "getDeepCopiedEntriesForRedo",
                "()Ljava/util/List;"));

        final VerifiedMemberResolver deepCopyResolver = resolver(selectors);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        assertArtPathInPlaceDiff(registry.decode(deepCopyResolver, entry, "Edit ArtPath", true));
        entry.undo();
        assertEquals(1.0f, live.getOpacity());
        assertArtPathInPlaceDiff(registry.decode(deepCopyResolver, entry, "Edit ArtPath", false));
        entry.redo();
        assertEquals(0.5f, live.getOpacity());
        assertArtPathInPlaceDiff(registry.decode(deepCopyResolver, entry, "Edit ArtPath", true));
    }

    private static void assertArtPathInPlaceDiff(final NativeHistoryDecodeResult result) {
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("ART_PATH", detail.targets().get(0).type());
        assertEquals("ArtPath1", detail.targets().get(0).id().orElseThrow());
        final java.util.Map<String, HistoryChange> byProperty = new java.util.HashMap<>();
        for (final HistoryChange change : detail.changes()) {
            byProperty.put(change.property().orElseThrow(), change);
        }
        assertEquals("1.0", byProperty.get("opacity").before().orElseThrow());
        assertEquals("0.5", byProperty.get("opacity").after().orElseThrow());
        assertEquals("500", byProperty.get("drawOrder").before().orElseThrow());
        assertEquals("520", byProperty.get("drawOrder").after().orElseThrow());
        assertTrue(byProperty.containsKey("controlPointPositions"));
    }

    static final class SimpleEntry {
        private final Object target;
        private final Object undo;
        private final Object redo;

        SimpleEntry(final Object target, final Object undo, final Object redo) {
            this.target = target;
            this.undo = undo;
            this.redo = redo;
        }

        public Object target() {
            return target;
        }

        public Object undo() {
            return undo;
        }

        public Object redo() {
            return redo;
        }
    }

    static final class PropertyEntry {
        private final String name;
        private final Object object;
        private final kotlin.reflect.KMutableProperty1<?, ?> property;
        private final Object previous;
        private final Object post;
        private final boolean canRedo;

        PropertyEntry(final String propertyName, final Object object, final Object previous, final Object post) {
            this("Setting", object, TestKotlinMutableProperty.nameOnly(propertyName), previous, post, true);
        }

        PropertyEntry(
                final String name,
                final Object object,
                final kotlin.reflect.KMutableProperty1<?, ?> property,
                final Object previous,
                final Object post,
                final boolean canRedo) {
            this.name = name;
            this.object = object;
            this.property = property;
            this.previous = previous;
            this.post = post;
            this.canRedo = canRedo;
        }

        public String name() {
            return name;
        }

        public Object object() {
            return object;
        }

        public kotlin.reflect.KMutableProperty1<?, ?> property() {
            return property;
        }

        public boolean canRedo() {
            return canRedo;
        }

        public Object previous() {
            return previous;
        }

        public Object post() {
            return post;
        }
    }

    static final class PartMembershipEntry {
        private final Object part;
        private final Object child;
        private final int index;
        private final boolean isAdd;

        PartMembershipEntry(final Object part, final Object child, final int index, final boolean isAdd) {
            this.part = part;
            this.child = child;
            this.index = index;
            this.isAdd = isAdd;
        }

        public Object part() {
            return part;
        }

        public Object child() {
            return child;
        }

        public int index() {
            return index;
        }

        public boolean isAdd() {
            return isAdd;
        }
    }
}
