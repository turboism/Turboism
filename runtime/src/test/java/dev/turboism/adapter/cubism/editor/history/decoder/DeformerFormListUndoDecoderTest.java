package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class DeformerFormListUndoDecoderTest {

    @Test
    void aWarpOpacityEditDecodesWithTheDeformerTarget() {
        final Source source = new Source("Warp1", "Body warp", new Grid(List.of(), Map.of()));
        final WarpForm before = warp(source, "form-default", 1.0F, QUAD);
        final WarpForm after = warp(source, "form-default", 0.5F, QUAD);

        final var detail = new NativeHistoryDecoderRegistry()
                .decode(resolver(), new ListEntry(List.of(before), List.of(after)), "Edit")
                .detail()
                .orElseThrow();

        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("WARP_DEFORMER", detail.targets().get(0).type());
        assertEquals("Warp1", detail.targets().get(0).id().orElseThrow());
        assertEquals("Body warp", detail.targets().get(0).displayName().orElseThrow());
        final var change = detail.changes().get(0);
        assertEquals(HistoryChange.Operation.SET, change.operation());
        assertEquals("opacity", change.property().orElseThrow());
        assertEquals("1.0", change.before().orElseThrow());
        assertEquals("0.5", change.after().orElseThrow());
        assertEquals(HistoryEditContext.Kind.DEFAULT_FORM, change.context().kind());
    }

    @Test
    void aUniformWarpPointShiftIsAProvenMove() {
        // A whole-object drag moves every control point by the same delta: the compared snapshots
        // prove the translation, so the entry carries MOVE and the signed delta, not a count.
        final Source source = new Source("Warp1", "Body warp", new Grid(List.of(), Map.of()));
        final WarpForm before = warp(source, "form-default", 1.0F, QUAD);
        final float[] shifted = {2.0F, -1.0F, 3.0F, -1.0F, 3.0F, 0.0F, 2.0F, 0.0F};
        final WarpForm after = warp(source, "form-default", 1.0F, shifted);

        final var detail = new NativeHistoryDecoderRegistry()
                .decode(resolver(), new ListEntry(List.of(before), List.of(after)), "Move")
                .detail()
                .orElseThrow();

        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals(1, detail.changes().size());
        final var change = detail.changes().get(0);
        assertEquals(HistoryChange.Operation.MOVE, change.operation());
        assertEquals("translation", change.property().orElseThrow());
        assertTrue(change.before().isEmpty());
        assertEquals("(2.0,-1.0)", change.after().orElseThrow());
    }

    @Test
    void aWholeWarpMoveSurvivesFloatRoundingAcrossKeyforms() {
        final Source source = new Source("Warp1", "Body warp", new Grid(List.of(), Map.of()));
        final float[] translated = {0.1F, -0.2F, 1.1F, -0.2F, 1.1F, 0.8F, 0.1F, 0.8F};
        final GroupEntry group = new GroupEntry(List.of(
                new SimpleEntry(warp(source, "form-a", 1.0F, translated), warp(source, "form-a", 1.0F, QUAD), null),
                new SimpleEntry(warp(source, "form-b", 1.0F, translated), warp(source, "form-b", 1.0F, QUAD), null)));

        final var detail = new NativeHistoryDecoderRegistry()
                .decode(resolver(), group, "デフォーマ・コントロール編集", true)
                .detail()
                .orElseThrow();

        assertEquals(1, detail.changes().size());
        assertEquals(HistoryChange.Operation.MOVE, detail.changes().get(0).operation());
        assertEquals("translation", detail.changes().get(0).property().orElseThrow());
    }

    @Test
    void nestedGroupWarpControlPointEditDecodesToStructuredWarpControlPointPositions() {
        final Source source = new Source("Warp1", "Body warp", new Grid(List.of(), Map.of()));
        final float[] dragged = {0.5F, 0.0F, 1.5F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F};
        final GroupEntry inner = new GroupEntry(List.of(
                new SimpleEntry(warp(source, "form-a", 1.0F, dragged), warp(source, "form-a", 1.0F, QUAD), null),
                new SimpleEntry(warp(source, "form-b", 1.0F, QUAD), warp(source, "form-b", 1.0F, QUAD), null)));
        final GroupEntry outer = new GroupEntry(List.of(inner));

        final var detail = new NativeHistoryDecoderRegistry()
                .decode(resolver(), outer, "modify control", true)
                .detail()
                .orElseThrow();

        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals(1, detail.targets().size());
        assertEquals("WARP_DEFORMER", detail.targets().get(0).type());
        assertEquals("Warp1", detail.targets().get(0).id().orElseThrow());
        assertEquals(1, detail.changes().size());
        assertEquals(HistoryChange.Operation.SET, detail.changes().get(0).operation());
        assertEquals("controlPointPositions", detail.changes().get(0).property().orElseThrow());
    }

    @Test
    void translatingOnlySomeWarpPointsStaysAControlPointEdit() {
        final Source source = new Source("Warp1", "Body warp", new Grid(List.of(), Map.of()));
        final WarpForm before = warp(source, "form-default", 1.0F, QUAD);
        final float[] dragged = {0.5F, 0.0F, 1.5F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F};
        final WarpForm after = warp(source, "form-default", 1.0F, dragged);

        final var detail = new NativeHistoryDecoderRegistry()
                .decode(resolver(), new ListEntry(List.of(before), List.of(after)), "Edit")
                .detail()
                .orElseThrow();

        final var change = detail.changes().get(0);
        assertEquals(HistoryChange.Operation.SET, change.operation());
        assertEquals("controlPointPositions", change.property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken("POINTS_COUNT", "4"),
                change.before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "4", "2"),
                change.after().orElseThrow());
    }

    @Test
    void aLaterNaNPointDegradesInsteadOfBecomingTrustedGeometry() {
        final HistoryEntryDetail detail =
                decodeWarpPositions(QUAD, new float[] {2.0F, -1.0F, 3.0F, -1.0F, Float.NaN, 0.0F, 2.0F, 0.0F});

        assertInvalidPositionDetail(detail);
    }

    @Test
    void aLaterInfinityPointDegradesInsteadOfBecomingTrustedGeometry() {
        final HistoryEntryDetail detail = decodeWarpPositions(
                QUAD, new float[] {2.0F, -1.0F, 3.0F, -1.0F, Float.POSITIVE_INFINITY, 0.0F, 2.0F, 0.0F});

        assertInvalidPositionDetail(detail);
    }

    @Test
    void anUnchangedNaNPointDoesNotDisappearAsNoChange() {
        final float[] nonFinite = {0.0F, 0.0F, Float.NaN, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F};
        final HistoryEntryDetail detail = decodeWarpPositions(nonFinite, nonFinite.clone());

        assertInvalidPositionDetail(detail);
    }

    @Test
    void anOverflowingFinitePointDeltaDegradesInsteadOfBecomingAMove() {
        final float max = Float.MAX_VALUE;
        final HistoryEntryDetail detail = decodeWarpPositions(
                new float[] {max, 0.0F, max, 1.0F, max, 2.0F, max, 3.0F},
                new float[] {-max, 0.0F, -max, 1.0F, -max, 2.0F, -max, 3.0F});

        assertInvalidPositionDetail(detail);
    }

    @Test
    void aRotationOriginOnlyChangeIsAProvenMove() {
        // A rotation deformer moves by dragging its single anchor point: an origin-only change is
        // the proven translation, reported as MOVE with the absolute before/after point.
        final Source source = new Source("Rot1", "Arm rotation", new Grid(List.of(), Map.of()));
        final RotationForm before = rotation(source, "form-default", 0.0F, 10.0F, 20.0F);
        final RotationForm after = rotation(source, "form-default", 0.0F, 14.0F, 24.0F);

        final var detail = new NativeHistoryDecoderRegistry()
                .decode(resolver(), new ListEntry(List.of(before), List.of(after)), "Move")
                .detail()
                .orElseThrow();

        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("ROTATION_DEFORMER", detail.targets().get(0).type());
        assertEquals(
                1,
                detail.changes().size(),
                () -> detail.changes().stream()
                        .map(c -> c.operation() + ":" + c.property().orElse("?") + " "
                                + c.before().orElse("") + "->" + c.after().orElse(""))
                        .toList()
                        .toString());
        final var change = detail.changes().get(0);
        assertEquals(HistoryChange.Operation.MOVE, change.operation());
        assertEquals("translation", change.property().orElseThrow());
        assertEquals("(10.0,20.0)", change.before().orElseThrow());
        assertEquals("(14.0,24.0)", change.after().orElseThrow());
    }

    @Test
    void aRotationOriginPlusAngleIsNotAMove() {
        final Source source = new Source("Rot1", "Arm rotation", new Grid(List.of(), Map.of()));
        final RotationForm before =
                new RotationForm(source, new Guid("form-default"), 1.0F, 0.0F, 10.0F, 20.0F, 1.0F, false, false);
        final RotationForm after =
                new RotationForm(source, new Guid("form-default"), 1.0F, 45.0F, 14.0F, 24.0F, 1.0F, false, false);

        final var detail = new NativeHistoryDecoderRegistry()
                .decode(resolver(), new ListEntry(List.of(before), List.of(after)), "Edit")
                .detail()
                .orElseThrow();

        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals(2, detail.changes().size());
        assertEquals("angle", detail.changes().get(0).property().orElseThrow());
        assertEquals("origin", detail.changes().get(1).property().orElseThrow());
        assertTrue(detail.changes().stream().noneMatch(change -> change.operation() == HistoryChange.Operation.MOVE));
    }

    @Test
    void inPlaceWarpAndRotationListUndoDecodeAcrossTopOfStackUndoAndRedo() {
        final VerifiedMemberResolver deepCopyResolver = inPlaceListResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // 1. Warp deformer in-place edit (opacity + controlPointPositions)
        final Source warpSource = new Source("Warp1", "Body warp", new Grid(List.of(), Map.of()));
        final WarpForm liveWarp = warp(warpSource, "form-default", 1.0F, QUAD.clone());
        final InPlaceListEntry<WarpForm> warpEntry =
                new InPlaceListEntry<>(new ArrayList<>(List.of(liveWarp)), WarpForm::deepCopy, WarpForm::reinitFrom);
        final float[] dragged = {0.5F, 0.0F, 1.5F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F};
        liveWarp.reinitFrom(warp(warpSource, "form-default", 0.5F, dragged));

        assertWarpInPlaceDiff(registry.decode(deepCopyResolver, warpEntry, "Edit warp", true));
        warpEntry.undo();
        assertEquals(1.0F, liveWarp.opacity());
        assertWarpInPlaceDiff(registry.decode(deepCopyResolver, warpEntry, "Edit warp", false));
        warpEntry.redo();
        assertEquals(0.5F, liveWarp.opacity());
        assertWarpInPlaceDiff(registry.decode(deepCopyResolver, warpEntry, "Edit warp", true));

        // 2. Rotation deformer in-place edit (angle + origin)
        final Source rotSource = new Source("Rot1", "Arm rotation", new Grid(List.of(), Map.of()));
        final RotationForm liveRot =
                new RotationForm(rotSource, new Guid("form-default"), 1.0F, 0.0F, 10.0F, 20.0F, 1.0F, false, false);
        final InPlaceListEntry<RotationForm> rotEntry = new InPlaceListEntry<>(
                new ArrayList<>(List.of(liveRot)), RotationForm::deepCopy, RotationForm::reinitFrom);
        liveRot.reinitFrom(
                new RotationForm(rotSource, new Guid("form-default"), 1.0F, 45.0F, 14.0F, 24.0F, 1.0F, false, false));

        assertRotationInPlaceDiff(registry.decode(deepCopyResolver, rotEntry, "Edit rotation", true));
        rotEntry.undo();
        assertEquals(0.0F, liveRot.angle());
        assertRotationInPlaceDiff(registry.decode(deepCopyResolver, rotEntry, "Edit rotation", false));
        rotEntry.redo();
        assertEquals(45.0F, liveRot.angle());
        assertRotationInPlaceDiff(registry.decode(deepCopyResolver, rotEntry, "Edit rotation", true));
    }

    @Test
    void rotationFormReflectFlagsEncodeCanonicalBooleanTokens() {
        final Source rotSource = new Source("Rot1", "Arm rotation", new Grid(List.of(), Map.of()));
        final RotationForm before =
                new RotationForm(rotSource, new Guid("form-default"), 1.0F, 0.0F, 10.0F, 20.0F, 1.0F, false, true);
        final RotationForm after =
                new RotationForm(rotSource, new Guid("form-default"), 1.0F, 0.0F, 10.0F, 20.0F, 1.0F, true, false);

        final HistoryEntryDetail detail = new NativeHistoryDecoderRegistry()
                .decode(resolver(), new ListEntry(List.of(before), List.of(after)), "Toggle reflect")
                .detail()
                .orElseThrow();

        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        final Map<String, HistoryChange> byProperty = new HashMap<>();
        for (final HistoryChange change : detail.changes()) {
            byProperty.put(change.property().orElseThrow(), change);
        }
        assertEquals(
                HistoryVocabulary.encodeBoolean(false),
                byProperty.get("reflectX").before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeBoolean(true),
                byProperty.get("reflectX").after().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeBoolean(true),
                byProperty.get("reflectY").before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeBoolean(false),
                byProperty.get("reflectY").after().orElseThrow());
    }

    private static void assertWarpInPlaceDiff(final NativeHistoryDecodeResult result) {
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("WARP_DEFORMER", detail.targets().get(0).type());
        assertEquals("Warp1", detail.targets().get(0).id().orElseThrow());
        final Map<String, HistoryChange> byProperty = new HashMap<>();
        for (final HistoryChange change : detail.changes()) {
            byProperty.put(change.property().orElseThrow(), change);
        }
        assertEquals("1.0", byProperty.get("opacity").before().orElseThrow());
        assertEquals("0.5", byProperty.get("opacity").after().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "4", "2"),
                byProperty.get("controlPointPositions").after().orElseThrow());
    }

    private static void assertRotationInPlaceDiff(final NativeHistoryDecodeResult result) {
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("ROTATION_DEFORMER", detail.targets().get(0).type());
        assertEquals("Rot1", detail.targets().get(0).id().orElseThrow());
        assertEquals(2, detail.changes().size());
        assertEquals("angle", detail.changes().get(0).property().orElseThrow());
        assertEquals("0.0", detail.changes().get(0).before().orElseThrow());
        assertEquals("45.0", detail.changes().get(0).after().orElseThrow());
        assertEquals("origin", detail.changes().get(1).property().orElseThrow());
    }

    private static VerifiedMemberResolver inPlaceListResolver() {
        final List<StaticSelector> selectors = List.of(
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.list.class", internal(InPlaceListEntry.class)),
                method(
                        "cubism.editor-history.semantic.list.target",
                        InPlaceListEntry.class,
                        "getTargetList",
                        "()Ljava/util/ArrayList;"),
                method(
                        "cubism.editor-history.semantic.list.undo",
                        InPlaceListEntry.class,
                        "getDeepCopiedEntriesForUndo",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.list.redo",
                        InPlaceListEntry.class,
                        "getDeepCopiedEntriesForRedo",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.warp-form.class", internal(WarpForm.class)),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.rotation-form.class", internal(RotationForm.class)),
                method(
                        "cubism.editor-history.semantic.deformer-form.source",
                        DeformerForm.class,
                        "source",
                        desc(Source.class)),
                method("cubism.editor-history.semantic.form.guid", DeformerForm.class, "guid", desc(Guid.class)),
                method("cubism.editor-model.form-guid.value", Guid.class, "value", "()Ljava/lang/String;"),
                method("cubism.editor-model.deformer-form.opacity", DeformerForm.class, "opacity", "()F"),
                method(
                        "cubism.editor-model.deformer-form.multiply-color",
                        DeformerForm.class,
                        "multiply",
                        desc(Color.class)),
                method(
                        "cubism.editor-model.deformer-form.screen-color",
                        DeformerForm.class,
                        "screen",
                        desc(Color.class)),
                method("cubism.editor-model.warp-form.positions", WarpForm.class, "positions", "()[F"),
                method("cubism.editor-model.rotation-form.angle", RotationForm.class, "angle", "()F"),
                method("cubism.editor-model.rotation-form.origin-x", RotationForm.class, "originX", "()F"),
                method("cubism.editor-model.rotation-form.origin-y", RotationForm.class, "originY", "()F"),
                method("cubism.editor-model.rotation-form.scale", RotationForm.class, "scale", "()F"),
                method("cubism.editor-model.rotation-form.reflect-x", RotationForm.class, "reflectX", "()Z"),
                method("cubism.editor-model.rotation-form.reflect-y", RotationForm.class, "reflectY", "()Z"),
                method("cubism.editor-model.float-color.red", Color.class, "red", "()F"),
                method("cubism.editor-model.float-color.green", Color.class, "green", "()F"),
                method("cubism.editor-model.float-color.blue", Color.class, "blue", "()F"),
                method("cubism.editor-model.parameter-controllable-source.id", Source.class, "id", desc(HostId.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.local-name",
                        Source.class,
                        "name",
                        "()Ljava/lang/String;"),
                method("cubism.editor-model.id.value", HostId.class, "value", "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.parameter-controllable.keyform-grid",
                        Source.class,
                        "grid",
                        desc(Grid.class)),
                method("cubism.editor-model.keyform-grid.bindings", Grid.class, "bindings", "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
                        Grid.class,
                        "formsForGuid",
                        "(" + type(Guid.class) + ")Ljava/util/List;"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.keyform-on-grid.class", internal(KeyformOnGrid.class)),
                method(
                        "cubism.editor-history.semantic.keyform-on-grid.access-key",
                        KeyformOnGrid.class,
                        "accessKey",
                        desc(AccessKey.class)),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.keyform-access-key.class", internal(AccessKey.class)),
                method(
                        "cubism.editor-history.semantic.keyform-access-key.coordinates",
                        AccessKey.class,
                        "coordinates",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.key-on-parameter.class", internal(KeyOnParameter.class)),
                method(
                        "cubism.editor-history.semantic.key-on-parameter.binding",
                        KeyOnParameter.class,
                        "binding",
                        desc(Binding.class)),
                method("cubism.editor-history.semantic.key-on-parameter.value", KeyOnParameter.class, "value", "()F"),
                StaticSelector.classSelector("cubism.editor-model.keyform-binding.class", internal(Binding.class)),
                method(
                        "cubism.editor-history.semantic.keyform-binding.parameter",
                        Binding.class,
                        "parameter",
                        desc(Parameter.class)),
                method("cubism.editor-model.parameter-source.id", Parameter.class, "id", desc(HostId.class)),
                method("cubism.editor-model.parameter-source.name", Parameter.class, "name", "()Ljava/lang/String;"));
        return TestVerifiedResolvers.create(
                "5.3.03",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                DeformerFormListUndoDecoderTest.class.getClassLoader());
    }

    @Test
    void aSimpleUndoOnAWarpFormDecodesThroughItsStoredRedo() {
        final Source source = new Source("Warp1", "Body warp", new Grid(List.of(), Map.of()));
        final WarpForm before = warp(source, "form-default", 1.0F, QUAD);
        final WarpForm after = warp(source, "form-default", 0.25F, QUAD);

        final var detail = new NativeHistoryDecoderRegistry()
                .decode(resolver(), new SimpleEntry(after, before, after), "Edit")
                .detail()
                .orElseThrow();

        assertEquals("WARP_DEFORMER", detail.targets().get(0).type());
        assertEquals("opacity", detail.changes().get(0).property().orElseThrow());
        assertEquals("0.25", detail.changes().get(0).after().orElseThrow());
    }

    @Test
    void aNestedWarpUndoRetainsItsNamedOwnerWithoutReadingPostState() {
        final Source source = new Source("Warp1", "Body warp", new Grid(List.of(), Map.of()));
        final WarpForm before = warp(source, "form-default", 1.0F, QUAD);
        final WarpForm live = warp(source, "form-default", 0.25F, QUAD);
        final GroupEntry entry = new GroupEntry(List.of(new SimpleEntry(live, before, null)));

        final var detail = new NativeHistoryDecoderRegistry()
                .decode(resolver(), entry, "Control point edit")
                .detail()
                .orElseThrow()
                .group()
                .orElseThrow()
                .children()
                .get(0);

        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals("Body warp", detail.targets().get(0).displayName().orElseThrow());
        assertTrue(detail.changes().isEmpty());
    }

    @Test
    void aGroupOfUniformPerKeyformMovesRetainsTheSubjectButReportsVaryingScope() {
        // The host commits a canvas drag as one SimpleUndo per keyform of the same deformer.
        // Every child proves the same MOVE on the same target, but the different coordinates make
        // one FULL aggregate scope impossible.
        final Parameter angleX = new Parameter(new HostId("ParamAngleX"), "Angle X");
        final Binding binding = new Binding(angleX);
        final Guid firstGuid = new Guid("form-a");
        final Guid secondGuid = new Guid("form-b");
        final Grid grid = new Grid(
                List.of(binding),
                Map.of(
                        firstGuid.value(),
                                List.of(new KeyformOnGrid(new AccessKey(List.of(new KeyOnParameter(binding, -30.0F))))),
                        secondGuid.value(),
                                List.of(new KeyformOnGrid(
                                        new AccessKey(List.of(new KeyOnParameter(binding, 30.0F)))))));
        final Source source = new Source("Warp1", "Body warp", grid);
        final float[] moved = {2.0F, -1.0F, 3.0F, -1.0F, 3.0F, 0.0F, 2.0F, 0.0F};
        final WarpForm firstBefore = warp(source, "form-a", 1.0F, QUAD);
        final WarpForm firstLive = warp(source, "form-a", 1.0F, moved);
        final WarpForm secondBefore = warp(source, "form-b", 1.0F, QUAD);
        final WarpForm secondLive = warp(source, "form-b", 1.0F, moved);
        final GroupEntry group = new GroupEntry(List.of(
                new SimpleEntry(firstLive, firstBefore, null), new SimpleEntry(secondLive, secondBefore, null)));

        final var detail = new NativeHistoryDecoderRegistry()
                .decode(resolver(), group, "Move", true)
                .detail()
                .orElseThrow();

        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals("history.detail.group-scope-vary", detail.degradationCode().orElseThrow());
        assertEquals(1, detail.targets().size());
        assertEquals("Warp1", detail.targets().get(0).id().orElseThrow());
        assertEquals(1, detail.changes().size());
        assertEquals(HistoryChange.Operation.MOVE, detail.changes().get(0).operation());
        assertEquals(
                HistoryEditContext.Kind.UNKNOWN,
                detail.changes().get(0).context().kind());
        assertTrue(detail.group().isPresent(), "bounded children stay attached for audit");
        assertEquals(2, detail.group().orElseThrow().children().size());
        assertTrue(detail.group().orElseThrow().children().stream()
                .allMatch(child -> child.detailLevel() == HistoryAction.DetailLevel.FULL));
    }

    @Test
    void aGroupOfMovesOnDifferentSubjectsStaysAPlainGroup() {
        final Source warpSource = new Source("Warp1", "Body warp", new Grid(List.of(), Map.of()));
        final Source otherSource = new Source("Warp2", "Sleeve warp", new Grid(List.of(), Map.of()));
        final float[] moved = {2.0F, -1.0F, 3.0F, -1.0F, 3.0F, 0.0F, 2.0F, 0.0F};
        final GroupEntry group = new GroupEntry(List.of(
                new SimpleEntry(warp(warpSource, "form-a", 1.0F, moved), warp(warpSource, "form-a", 1.0F, QUAD), null),
                new SimpleEntry(
                        warp(otherSource, "form-a", 1.0F, moved), warp(otherSource, "form-a", 1.0F, QUAD), null)));

        final var detail = new NativeHistoryDecoderRegistry()
                .decode(resolver(), group, "Move", true)
                .detail()
                .orElseThrow();

        assertTrue(detail.targets().isEmpty(), "two subjects must not be conflated into one row");
        assertTrue(detail.changes().isEmpty());
        assertEquals(2, detail.group().orElseThrow().children().size());
    }

    @Test
    void nestedDeformerControlEditWithUnchangedKeyformsHoistsToFullSubject() {
        final Source warpSource = new Source("Warp1", "Body warp", new Grid(List.of(), Map.of()));
        final float[] deformed = {0.5F, 0.0F, 1.5F, 0.25F, 1.0F, 1.0F, 0.0F, 1.0F};
        final GroupEntry inner = new GroupEntry(List.of(
                new SimpleEntry(
                        warp(warpSource, "form-a", 1.0F, deformed), warp(warpSource, "form-a", 1.0F, QUAD), null),
                new SimpleEntry(warp(warpSource, "form-b", 1.0F, QUAD), warp(warpSource, "form-b", 1.0F, QUAD), null)));
        final GroupEntry outer = new GroupEntry(List.of(inner));

        final var detail = new NativeHistoryDecoderRegistry()
                .decode(resolver(), outer, "デフォーマ・コントロール編集", true)
                .detail()
                .orElseThrow();

        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals(1, detail.targets().size());
        assertEquals("WARP_DEFORMER", detail.targets().get(0).type());
        assertEquals("Body warp", detail.targets().get(0).displayName().orElseThrow());
        assertEquals(1, detail.changes().size());
        assertEquals("controlPointPositions", detail.changes().get(0).property().orElseThrow());
    }

    private static HistoryEntryDetail decodeWarpPositions(final float[] before, final float[] after) {
        final Source source = new Source("Warp1", "Body warp", new Grid(List.of(), Map.of()));
        return new NativeHistoryDecoderRegistry()
                .decode(
                        resolver(),
                        new ListEntry(
                                List.of(warp(source, "form-default", 1.0F, before)),
                                List.of(warp(source, "form-default", 1.0F, after))),
                        "Edit")
                .detail()
                .orElseThrow();
    }

    private static void assertInvalidPositionDetail(final HistoryEntryDetail detail) {
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals("history.value-codec-unavailable", detail.degradationCode().orElseThrow());
        assertTrue(detail.changes().stream().noneMatch(change -> change.operation() == HistoryChange.Operation.MOVE));
        assertTrue(detail.changes().stream()
                .noneMatch(change -> change.before().orElse("").contains("NaN")
                        || change.before().orElse("").contains("Infinity")
                        || change.after().orElse("").contains("NaN")
                        || change.after().orElse("").contains("Infinity")));
    }

    private static final float[] QUAD = {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F};

    private static WarpForm warp(final Source source, final String guid, final float opacity, final float[] positions) {
        return new WarpForm(source, new Guid(guid), opacity, positions);
    }

    private static RotationForm rotation(
            final Source source, final String guid, final float angle, final float originX, final float originY) {
        return new RotationForm(source, new Guid(guid), 1.0F, angle, originX, originY, 1.0F, false, false);
    }

    @Test
    void warpMorphKeyformCreationDistinguishesRegularFromOpacityMorphKeyform() {
        final Parameter blendParam = new Parameter(new HostId("ParamBlendWarp"), "Blend Warp");
        final MorphTargetSet morphSet = new MorphTargetSet(List.of(
                new MorphTarget(new Guid("warp-morph-regular"), 1.0F, blendParam),
                new MorphTarget(new Guid("warp-morph-opacity"), 0.5F, blendParam)));
        final Source source = new Source("Warp1", "Body warp", new Grid(List.of(), Map.of()), morphSet);
        final WarpForm base = warp(source, "form-default", 1.0F, QUAD);
        final WarpForm regularMorph = warp(source, "warp-morph-regular", 1.0F, QUAD);
        final WarpForm opacityMorph = warp(source, "warp-morph-opacity", 0.5F, null);

        final var regularDetail = new NativeHistoryDecoderRegistry()
                .decode(
                        resolverWithMorph(),
                        new ListEntry(List.of(base), List.of(base, regularMorph)),
                        "Add Warp Morph")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, regularDetail.detailLevel());
        assertEquals(HistoryChange.Operation.ADD, regularDetail.changes().get(0).operation());
        assertEquals(
                HistoryEditContext.Kind.MORPH_KEYFORM,
                regularDetail.changes().get(0).context().kind());
        assertEquals(
                HistoryVocabulary.encodeValueToken("POINTS_COUNT", "4"),
                regularDetail.changes().get(0).after().orElseThrow());
        assertEquals(
                CubismOperation.CREATE_WARP_MORPH_KEYFORM,
                NativeHistoryOperations.resolve(regularDetail).operation());

        final var opacityDetail = new NativeHistoryDecoderRegistry()
                .decode(
                        resolverWithMorph(),
                        new ListEntry(List.of(base), List.of(base, opacityMorph)),
                        "Add Warp Opacity Morph")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, opacityDetail.detailLevel());
        assertEquals(HistoryChange.Operation.ADD, opacityDetail.changes().get(0).operation());
        assertEquals(
                HistoryEditContext.Kind.MORPH_KEYFORM,
                opacityDetail.changes().get(0).context().kind());
        assertEquals(
                HistoryVocabulary.encodeValueToken("OPACITY_VALUE", "0.5"),
                opacityDetail.changes().get(0).after().orElseThrow());
        assertEquals(
                CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM,
                NativeHistoryOperations.resolve(opacityDetail).operation());
    }

    @Test
    void rotationMorphKeyformCreationDistinguishesRegularFromOpacityMorphKeyform() {
        final Parameter blendParam = new Parameter(new HostId("ParamBlendRot"), "Blend Rot");
        final MorphTargetSet morphSet = new MorphTargetSet(List.of(
                new MorphTarget(new Guid("rot-morph-regular"), 1.0F, blendParam),
                new MorphTarget(new Guid("rot-morph-opacity"), 0.5F, blendParam)));
        final Source source = new Source("Rot1", "Arm rotation", new Grid(List.of(), Map.of()), morphSet);
        final RotationForm base = rotation(source, "form-default", 0.0F, 0.0F, 0.0F);
        final RotationForm regularMorph =
                new RotationForm(source, new Guid("rot-morph-regular"), 1.0F, 15.0F, 0.0F, 0.0F, 1.0F, false, false);
        final RotationForm opacityMorph =
                new RotationForm(source, new Guid("rot-morph-opacity"), 0.4F, 0.0F, 0.0F, 0.0F, 1.0F, false, false);

        final var regularDetail = new NativeHistoryDecoderRegistry()
                .decode(resolverWithMorph(), new ListEntry(List.of(base), List.of(base, regularMorph)), "Add Rot Morph")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, regularDetail.detailLevel());
        assertEquals(HistoryChange.Operation.ADD, regularDetail.changes().get(0).operation());
        assertEquals(
                HistoryEditContext.Kind.MORPH_KEYFORM,
                regularDetail.changes().get(0).context().kind());
        assertEquals(
                CubismOperation.CREATE_ROTATION_MORPH_KEYFORM,
                NativeHistoryOperations.resolve(regularDetail).operation());

        final var opacityDetail = new NativeHistoryDecoderRegistry()
                .decode(
                        resolverWithMorph(),
                        new ListEntry(List.of(base), List.of(base, opacityMorph)),
                        "Add Rot Opacity Morph")
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, opacityDetail.detailLevel());
        assertEquals(HistoryChange.Operation.ADD, opacityDetail.changes().get(0).operation());
        assertEquals(
                HistoryEditContext.Kind.MORPH_KEYFORM,
                opacityDetail.changes().get(0).context().kind());
        assertEquals(
                HistoryVocabulary.encodeValueToken("OPACITY_VALUE", "0.4"),
                opacityDetail.changes().get(0).after().orElseThrow());
        assertEquals(
                CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM,
                NativeHistoryOperations.resolve(opacityDetail).operation());
    }

    @Test
    void cachesMorphTargetIndexPerSourceAcrossMaxScaleDeformerFormLists() {
        final int count = NativeHistoryDecodeContext.MAX_NODES;
        final Parameter angleX = new Parameter(new HostId("ParamAngleX"), "Angle X");
        final Binding stdBinding = new Binding(angleX);
        final Parameter blendParam = new Parameter(new HostId("ParamBlendWarp"), "Blend Warp");

        final MorphAccessCounters counters = new MorphAccessCounters();
        final Map<String, List<KeyformOnGrid>> gridRows = new HashMap<>();
        final List<MorphTarget> morphTargets = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            gridRows.put(
                    "warp-grid-" + i,
                    List.of(new KeyformOnGrid(new AccessKey(List.of(new KeyOnParameter(stdBinding, (float) i))))));
            morphTargets.add(new MorphTarget(new Guid("warp-morph-" + i), 1.0F, blendParam, counters));
        }
        final Source source = new Source(
                new HostId("Warp1"),
                "Body warp",
                new Grid(List.of(stdBinding), gridRows),
                new MorphTargetSet(morphTargets, counters),
                counters);

        final List<WarpForm> before = new ArrayList<>(count);
        final List<WarpForm> after = new ArrayList<>(count);
        for (int i = 0; i < count - 2; i++) {
            before.add(warp(source, "warp-grid-" + i, 1.0F, QUAD));
            after.add(warp(source, "warp-grid-" + i, i == 0 ? 0.5F : 1.0F, QUAD));
        }
        // Include one removed morph form and one added morph form to exercise all three decodeForms loops.
        before.add(warp(source, "warp-morph-0", 1.0F, QUAD));
        after.add(warp(source, "warp-morph-1", 1.0F, QUAD));

        final var detail = new NativeHistoryDecoderRegistry()
                .decode(resolverWithMorph(), new ListEntry(before, after), "Edit And Swap Warp Morphs")
                .detail()
                .orElseThrow();

        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals(3, detail.changes().size());
        assertEquals(HistoryChange.Operation.SET, detail.changes().get(0).operation());
        assertEquals(
                HistoryEditContext.Kind.KEYFORM,
                detail.changes().get(0).context().kind());
        assertEquals(HistoryChange.Operation.ADD, detail.changes().get(1).operation());
        assertEquals(
                HistoryEditContext.Kind.MORPH_KEYFORM,
                detail.changes().get(1).context().kind());
        assertEquals(HistoryChange.Operation.REMOVE, detail.changes().get(2).operation());
        assertEquals(
                HistoryEditContext.Kind.MORPH_KEYFORM,
                detail.changes().get(2).context().kind());
        assertEquals(1, counters.morphTargetSetCalls.get());
        assertEquals(1, counters.morphTargetsCalls.get());
        assertEquals(count, counters.keyformGuidCalls.get());
    }

    private static VerifiedMemberResolver resolver() {
        return resolverWithMorph(false);
    }

    private static VerifiedMemberResolver resolverWithMorph() {
        return resolverWithMorph(true);
    }

    private static VerifiedMemberResolver resolverWithMorph(final boolean includeMorphSelectors) {
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(
                StaticSelector.classSelector("cubism.editor-history.semantic.group.class", internal(GroupEntry.class)));
        selectors.add(
                method("cubism.editor-history.semantic.group.edits", GroupEntry.class, "edits", "()Ljava/util/List;"));
        selectors.add(method("cubism.editor-history.semantic.group.count", GroupEntry.class, "count", "()I"));
        selectors.add(method(
                "cubism.editor-history.entry.presentation-name", GroupEntry.class, "label", "()Ljava/lang/String;"));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-history.semantic.list.class", internal(ListEntry.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.list.target", ListEntry.class, "target", "()Ljava/util/ArrayList;"));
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
                "cubism.editor-history.semantic.warp-form.class", internal(WarpForm.class)));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.rotation-form.class", internal(RotationForm.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.deformer-form.source",
                DeformerForm.class,
                "source",
                desc(Source.class)));
        selectors.add(method("cubism.editor-history.semantic.form.guid", DeformerForm.class, "guid", desc(Guid.class)));
        selectors.add(method("cubism.editor-model.form-guid.value", Guid.class, "value", "()Ljava/lang/String;"));
        selectors.add(method("cubism.editor-model.deformer-form.opacity", DeformerForm.class, "opacity", "()F"));
        selectors.add(method(
                "cubism.editor-model.deformer-form.multiply-color", DeformerForm.class, "multiply", desc(Color.class)));
        selectors.add(method(
                "cubism.editor-model.deformer-form.screen-color", DeformerForm.class, "screen", desc(Color.class)));
        selectors.add(method("cubism.editor-model.warp-form.positions", WarpForm.class, "positions", "()[F"));
        selectors.add(method("cubism.editor-model.rotation-form.angle", RotationForm.class, "angle", "()F"));
        selectors.add(method("cubism.editor-model.rotation-form.origin-x", RotationForm.class, "originX", "()F"));
        selectors.add(method("cubism.editor-model.rotation-form.origin-y", RotationForm.class, "originY", "()F"));
        selectors.add(method("cubism.editor-model.rotation-form.scale", RotationForm.class, "scale", "()F"));
        selectors.add(method("cubism.editor-model.rotation-form.reflect-x", RotationForm.class, "reflectX", "()Z"));
        selectors.add(method("cubism.editor-model.rotation-form.reflect-y", RotationForm.class, "reflectY", "()Z"));
        selectors.add(method("cubism.editor-model.float-color.red", Color.class, "red", "()F"));
        selectors.add(method("cubism.editor-model.float-color.green", Color.class, "green", "()F"));
        selectors.add(method("cubism.editor-model.float-color.blue", Color.class, "blue", "()F"));
        selectors.add(
                method("cubism.editor-model.parameter-controllable-source.id", Source.class, "id", desc(HostId.class)));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                Source.class,
                "name",
                "()Ljava/lang/String;"));
        selectors.add(method("cubism.editor-model.id.value", HostId.class, "value", "()Ljava/lang/String;"));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable.keyform-grid", Source.class, "grid", desc(Grid.class)));
        selectors.add(
                method("cubism.editor-model.keyform-grid.bindings", Grid.class, "bindings", "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
                Grid.class,
                "formsForGuid",
                "(" + type(Guid.class) + ")Ljava/util/List;"));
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
                "cubism.editor-history.semantic.key-on-parameter.class", internal(KeyOnParameter.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.key-on-parameter.binding",
                KeyOnParameter.class,
                "binding",
                desc(Binding.class)));
        selectors.add(
                method("cubism.editor-history.semantic.key-on-parameter.value", KeyOnParameter.class, "value", "()F"));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.keyform-binding.class", internal(Binding.class)));
        selectors.add(method(
                "cubism.editor-history.semantic.keyform-binding.parameter",
                Binding.class,
                "parameter",
                desc(Parameter.class)));
        selectors.add(method("cubism.editor-model.parameter-source.id", Parameter.class, "id", desc(HostId.class)));
        selectors.add(
                method("cubism.editor-model.parameter-source.name", Parameter.class, "name", "()Ljava/lang/String;"));
        if (includeMorphSelectors) {
            selectors.add(method(
                    "cubism.editor-model.parameter-controllable.morph-target-set",
                    Source.class,
                    "morphTargetSet",
                    desc(MorphTargetSet.class)));
            selectors.add(method(
                    "cubism.editor-model.morph-target-set.morph-targets",
                    MorphTargetSet.class,
                    "targets",
                    "()Ljava/util/List;"));
            selectors.add(method(
                    "cubism.editor-model.morph-target.keyform-guid",
                    MorphTarget.class,
                    "keyformGuid",
                    desc(Guid.class)));
            selectors.add(method("cubism.editor-model.morph-target.key-value", MorphTarget.class, "keyValue", "()F"));
            selectors.add(method(
                    "cubism.editor-model.morph-target.parameter-source",
                    MorphTarget.class,
                    "parameterSource",
                    desc(Parameter.class)));
        }
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                DeformerFormListUndoDecoderTest.class.getClassLoader());
    }

    static final class ListEntry {
        private final List<?> undo;
        private final List<?> redo;

        ListEntry(final List<?> undo, final List<?> redo) {
            this.undo = undo;
            this.redo = redo;
        }

        public ArrayList<Object> target() {
            return new ArrayList<>();
        }

        public List<?> undo() {
            return undo;
        }

        public List<?> redo() {
            return redo;
        }
    }

    record SimpleEntry(Object target, Object undo, Object redo) {}

    record GroupEntry(List<Object> edits) {
        public int count() {
            return edits.size();
        }

        public String label() {
            return "Grouped edit";
        }
    }

    /** The shared base mirrors {@code ACDeformerForm}: identity, source and appearance scalars. */
    static class DeformerForm {
        private final Source source;
        private final Guid guid;
        private float opacity;
        private Color multiply;
        private Color screen;

        DeformerForm(
                final Source source, final Guid guid, final float opacity, final Color multiply, final Color screen) {
            this.source = source;
            this.guid = guid;
            this.opacity = opacity;
            this.multiply = multiply;
            this.screen = screen;
        }

        void reinitBaseFrom(final DeformerForm other) {
            this.opacity = other.opacity;
            this.multiply = other.multiply;
            this.screen = other.screen;
        }

        public Source source() {
            return source;
        }

        public Guid guid() {
            return guid;
        }

        public float opacity() {
            return opacity;
        }

        public Color multiply() {
            return multiply;
        }

        public Color screen() {
            return screen;
        }
    }

    static final class WarpForm extends DeformerForm {
        private float[] positions;

        WarpForm(final Source source, final Guid guid, final float opacity, final float[] positions) {
            super(source, guid, opacity, new Color(1, 1, 1), new Color(0, 0, 0));
            this.positions = positions;
        }

        WarpForm deepCopy() {
            return new WarpForm(source(), guid(), opacity(), positions.clone());
        }

        void reinitFrom(final WarpForm other) {
            reinitBaseFrom(other);
            this.positions = other.positions.clone();
        }

        public float[] positions() {
            return positions;
        }
    }

    static final class RotationForm extends DeformerForm {
        private float angle;
        private float originX;
        private float originY;
        private float scale;
        private boolean reflectX;
        private boolean reflectY;

        RotationForm(
                final Source source,
                final Guid guid,
                final float opacity,
                final float angle,
                final float originX,
                final float originY,
                final float scale,
                final boolean reflectX,
                final boolean reflectY) {
            super(source, guid, opacity, new Color(1, 1, 1), new Color(0, 0, 0));
            this.angle = angle;
            this.originX = originX;
            this.originY = originY;
            this.scale = scale;
            this.reflectX = reflectX;
            this.reflectY = reflectY;
        }

        RotationForm deepCopy() {
            return new RotationForm(source(), guid(), opacity(), angle, originX, originY, scale, reflectX, reflectY);
        }

        void reinitFrom(final RotationForm other) {
            reinitBaseFrom(other);
            this.angle = other.angle;
            this.originX = other.originX;
            this.originY = other.originY;
            this.scale = other.scale;
            this.reflectX = other.reflectX;
            this.reflectY = other.reflectY;
        }

        public float angle() {
            return angle;
        }

        public float originX() {
            return originX;
        }

        public float originY() {
            return originY;
        }

        public float scale() {
            return scale;
        }

        public boolean reflectX() {
            return reflectX;
        }

        public boolean reflectY() {
            return reflectY;
        }
    }

    static final class InPlaceListEntry<T> {
        private final ArrayList<T> targetList;
        private final List<T> shallowUndo;
        private final List<T> deepUndo;
        private final java.util.function.UnaryOperator<T> copier;
        private final java.util.function.BiConsumer<T, T> reiniter;
        private List<T> shallowRedo;
        private List<T> deepRedo;

        InPlaceListEntry(
                final ArrayList<T> targetList,
                final java.util.function.UnaryOperator<T> copier,
                final java.util.function.BiConsumer<T, T> reiniter) {
            this.targetList = targetList;
            this.copier = copier;
            this.reiniter = reiniter;
            this.shallowUndo = new ArrayList<>(targetList);
            this.deepUndo = targetList.stream().map(copier).toList();
        }

        void undo() {
            this.shallowRedo = new ArrayList<>(targetList);
            this.deepRedo = targetList.stream().map(copier).toList();
            for (int i = 0; i < targetList.size(); i++) {
                reiniter.accept(targetList.get(i), deepUndo.get(i));
            }
        }

        void redo() {
            for (int i = 0; i < targetList.size(); i++) {
                reiniter.accept(targetList.get(i), deepRedo.get(i));
            }
        }

        public ArrayList<T> getTargetList() {
            return targetList;
        }

        public List<T> getTargetListEntriesForUndo() {
            return shallowUndo;
        }

        public List<T> getTargetListEntriesForRedo() {
            return shallowRedo;
        }

        public List<T> getDeepCopiedEntriesForUndo() {
            return deepUndo;
        }

        public List<T> getDeepCopiedEntriesForRedo() {
            return deepRedo;
        }
    }

    static final class MorphAccessCounters {
        final AtomicInteger morphTargetSetCalls = new AtomicInteger();
        final AtomicInteger morphTargetsCalls = new AtomicInteger();
        final AtomicInteger keyformGuidCalls = new AtomicInteger();
    }

    static final class Source {
        private final HostId id;
        private final String name;
        private final Grid grid;
        private final MorphTargetSet morphTargetSet;
        private final MorphAccessCounters counters;

        Source(final String id, final String name, final Grid grid) {
            this(new HostId(id), name, grid, null, null);
        }

        Source(final String id, final String name, final Grid grid, final MorphTargetSet morphTargetSet) {
            this(new HostId(id), name, grid, morphTargetSet, null);
        }

        Source(
                final HostId id,
                final String name,
                final Grid grid,
                final MorphTargetSet morphTargetSet,
                final MorphAccessCounters counters) {
            this.id = id;
            this.name = name;
            this.grid = grid;
            this.morphTargetSet = morphTargetSet;
            this.counters = counters;
        }

        public HostId id() {
            return id;
        }

        public String name() {
            return name;
        }

        public Grid grid() {
            return grid;
        }

        public MorphTargetSet morphTargetSet() {
            if (counters != null) {
                counters.morphTargetSetCalls.incrementAndGet();
            }
            return morphTargetSet;
        }
    }

    static final class MorphTargetSet {
        private final List<MorphTarget> targets;
        private final MorphAccessCounters counters;

        MorphTargetSet(final List<MorphTarget> targets) {
            this(targets, null);
        }

        MorphTargetSet(final List<MorphTarget> targets, final MorphAccessCounters counters) {
            this.targets = targets;
            this.counters = counters;
        }

        public List<MorphTarget> targets() {
            if (counters != null) {
                counters.morphTargetsCalls.incrementAndGet();
            }
            return targets;
        }
    }

    static final class MorphTarget {
        private final Guid keyformGuid;
        private final float keyValue;
        private final Parameter parameterSource;
        private final MorphAccessCounters counters;

        MorphTarget(final Guid keyformGuid, final float keyValue, final Parameter parameterSource) {
            this(keyformGuid, keyValue, parameterSource, null);
        }

        MorphTarget(
                final Guid keyformGuid,
                final float keyValue,
                final Parameter parameterSource,
                final MorphAccessCounters counters) {
            this.keyformGuid = keyformGuid;
            this.keyValue = keyValue;
            this.parameterSource = parameterSource;
            this.counters = counters;
        }

        public Guid keyformGuid() {
            if (counters != null) {
                counters.keyformGuidCalls.incrementAndGet();
            }
            return keyformGuid;
        }

        public float keyValue() {
            return keyValue;
        }

        public Parameter parameterSource() {
            return parameterSource;
        }
    }

    record Guid(String value) {}

    record HostId(String value) {}

    record Color(float red, float green, float blue) {}

    record Parameter(HostId id, String name) {}

    record Binding(Parameter parameter) {}

    record KeyOnParameter(Binding binding, float value) {}

    record AccessKey(List<KeyOnParameter> coordinates) {}

    record KeyformOnGrid(AccessKey accessKey) {}

    record Grid(List<Binding> bindings, Map<String, List<KeyformOnGrid>> rows) {
        public List<KeyformOnGrid> formsForGuid(final Guid guid) {
            return rows.getOrDefault(guid.value(), List.of());
        }
    }
}
