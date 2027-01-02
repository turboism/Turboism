package dev.turboism.plugin.historypanel.service;

import static dev.turboism.plugin.historypanel.service.HistoryPanelTestFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryEntryId;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryParameterCoordinate;
import dev.turboism.sdk.cubism.history.HistoryRelationChange;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiInlineLabel;
import dev.turboism.sdk.ui.resource.CubismIcon;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class HistoryPanelServiceTest {

    @Test
    void rendersEntriesInsideScrollWithCheckboxPerRowAndNoTopButtons() {
        final HistorySnapshot snapshot = available(
                1,
                2,
                1,
                List.of(
                        new HistoryEntry(
                                0,
                                "Set Parameter Value",
                                true,
                                Optional.of(action("ParamAngleX", "-19.8", "-4.199999")),
                                Optional.of(new HistoryEntryId("entry-0")),
                                Optional.empty()),
                        new HistoryEntry(
                                1,
                                "Set Parameter Value",
                                true,
                                Optional.of(action("ParamAngleX", "-4.199999", "12.599998")),
                                Optional.of(new HistoryEntryId("entry-1")),
                                Optional.empty())),
                true,
                false);

        final PanelView view = render(snapshot);

        final PanelView.Column layout = (PanelView.Column) view;
        final PanelView.SpaceBetween status =
                (PanelView.SpaceBetween) layout.children().get(0);
        assertEquals(PanelView.text("History"), status.left());
        assertEquals(PanelView.text("2 entries"), status.right());
        final PanelView.Scroll scroll = (PanelView.Scroll) layout.children().get(2);
        final PanelView.Column column = (PanelView.Column) scroll.child();
        final List<PanelView> children = column.children();
        assertEquals(3, children.size(), "children=" + children);
        assertTrue(children.get(0) instanceof PanelView.Toggle, "first entry toggle");
        assertTrue(children.get(1) instanceof PanelView.Separator, "row separator between entries");
        assertTrue(children.get(2) instanceof PanelView.Toggle, "second entry toggle");
        final String text = flatten(view);
        assertFalse(text.contains("cursor"), "no cursor statistics");
        assertFalse(text.contains("Set Parameter Value"), "semantic rows do not repeat the raw host label");
        assertTrue(text.contains("Parameter(ParamAngleX) value changed from -4.199999 to 12.599998"), text);
        assertFalse(text.contains("jump to that state"), "no bottom click hint");
        assertFalse(text.contains("unattributed"), "host-unattributed origin is hidden from panel rows");

        // Top level carries no undo/redo buttons.
        assertFalse(hasButton(view, "history.panel.undo"), "top undo button removed");
        assertFalse(hasButton(view, "history.panel.redo"), "top redo button removed");

        // Each row leads with a checkbox: applied (index < cursor) checked and
        // full color; undone (index >= cursor) unchecked and grayed.
        final List<PanelView.Toggle> toggles = toggles(view);
        assertEquals(2, toggles.size());
        assertTrue(toggles.get(0).selected(), "applied entry is checked");
        assertFalse(toggles.get(0).grayed(), "applied entry keeps its color");
        assertFalse(toggles.get(1).selected(), "undone entry is unchecked");
        assertTrue(toggles.get(1).grayed(), "undone entry label is grayed");
    }

    @Test
    void eachEntryIsOneWrappingToggleWithRetainedIdentityAndDetail() {
        final HistorySnapshot snapshot = available(
                1,
                2,
                1,
                List.of(
                        new HistoryEntry(
                                0,
                                "Set Parameter Value",
                                true,
                                Optional.of(action("ParamAngleX", "-19.8", "-4.199999")),
                                Optional.of(new HistoryEntryId("entry-0")),
                                Optional.empty()),
                        new HistoryEntry(
                                1,
                                "Set Parameter Value",
                                true,
                                Optional.of(action("ParamAngleX", "-4.199999", "12.599998")),
                                Optional.of(new HistoryEntryId("entry-1")),
                                Optional.empty())),
                true,
                false);

        final PanelView view = render(snapshot);
        final List<PanelView.Toggle> toggles = toggles(view);
        assertEquals(2, toggles.size(), "exactly one functional Toggle per entry");

        // The wrapping toggle carries the full label plus the structured
        // detail in one label, so long entries wrap inside the viewport.
        final PanelView.Toggle first = toggles.get(0);
        assertEquals("history.entry.toggle.ZW50cnktMA", first.id());
        assertEquals(HistoryPanelService.MOVE_ACTION_ID, first.actionId());
        assertTrue(first.label().startsWith("Parameter(ParamAngleX)"), first.label());
        assertTrue(
                first.label().contains("Parameter(ParamAngleX) value changed from -19.8 to -4.199999"), first.label());
        assertTrue(first.selected(), "applied entry is checked");
        assertFalse(first.grayed(), "applied entry keeps its color");

        final PanelView.Toggle second = toggles.get(1);
        assertEquals("history.entry.toggle.ZW50cnktMQ", second.id());
        assertEquals(HistoryPanelService.MOVE_ACTION_ID, second.actionId());
        assertTrue(second.label().startsWith("Parameter(ParamAngleX)"), second.label());
        assertTrue(
                second.label().contains("Parameter(ParamAngleX) value changed from -4.199999 to 12.599998"),
                second.label());
        assertFalse(second.selected(), "undone entry is unchecked");
        assertTrue(second.grayed(), "undone entry label is grayed");
    }

    @Test
    void rendersArtmeshDefaultShapeAsDomainSemantics() {
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Host technical label",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.turboism("runtime.editor-model", "cubism.art-mesh.set-multiply-color"),
                List.of(new HistoryTarget("ART_MESH", Optional.of("ArtMesh1"), Optional.of("Face shadow"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("multiplyColor"),
                        Optional.empty(),
                        Optional.of("#66ccff"),
                        new HistoryEditContext(
                                HistoryEditContext.Kind.DEFAULT_FORM, Optional.of("default-form"), List.of()))),
                Optional.empty(),
                Optional.of("history.before-value-unavailable"));
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Host technical label",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("artmesh-default")),
                Optional.empty(),
                detail);
        final HistorySnapshot snapshot = available(1, 1, 1, List.of(entry), true, false);

        final PanelView.Toggle toggle = toggles(service(new FakeHistory(snapshot), new RecordingUiHost())
                        .render(snapshot))
                .get(0);

        assertNotNull(toggle.inlineLabel());
        assertEquals("Artmesh icon Face shadow Set multiply color (#66ccff) \u00b7 default shape", toggle.label());
        assertTrue(toggle.label().contains("#66ccff"), toggle.label());
        assertFalse(toggle.label().contains("Host technical label"), toggle.label());
    }

    @Test
    void rendersCompleteParameterTupleForArtmeshKeyform() {
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Host technical label",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("ArtMesh1"), Optional.of("Face shadow"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("multiplyColor"),
                        Optional.of("#ffffff"),
                        Optional.of("#66ccff"),
                        new HistoryEditContext(
                                HistoryEditContext.Kind.KEYFORM,
                                Optional.of("form-1"),
                                List.of(
                                        new HistoryParameterCoordinate(
                                                new HistoryTarget(
                                                        "PARAMETER",
                                                        Optional.of("ParamAngleX"),
                                                        Optional.of("Angle X")),
                                                "30"),
                                        new HistoryParameterCoordinate(
                                                new HistoryTarget(
                                                        "PARAMETER",
                                                        Optional.of("ParamAngleY"),
                                                        Optional.of("Angle Y")),
                                                "-10"))))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Host technical label",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("artmesh-keyform")),
                Optional.empty(),
                detail);
        final HistorySnapshot snapshot = available(1, 1, 1, List.of(entry), true, false);

        final PanelView.Toggle toggle = toggles(service(new FakeHistory(snapshot), new RecordingUiHost())
                        .render(snapshot))
                .get(0);

        assertNotNull(toggle.inlineLabel());
        assertEquals(
                "Artmesh icon Face shadow Set multiply color (#ffffff \u2192 #66ccff) \u00b7 keyform [Angle X=30, Angle Y=-10]",
                toggle.label());
        assertTrue(toggle.label().contains("Angle X=30"), toggle.label());
        assertTrue(toggle.label().contains("#ffffff"), toggle.label());
    }

    @Test
    void aProvenSingleChildRelationRendersTheTypedRelationInsteadOfTheHostLabel() {
        // r90 human-in-loop evidence: the host recorded an ArtMesh joining a Part as one
        // grouped move labeled by the host. The row must render the typed relation copy
        // instead of falling back to the raw host label.
        final HistoryTarget child = new HistoryTarget("ART_MESH", Optional.of("art-1"), Optional.of("图形网格"));
        final HistoryTarget nextParent = new HistoryTarget("PART", Optional.of("part-1"), Optional.of("PSD剪切蒙版导入测试"));
        final HistoryRelationChange relation = new HistoryRelationChange(
                HistoryRelationChange.Kind.PART_MEMBERSHIP,
                new HistoryRelationChange.Endpoint(
                        HistoryRelationChange.State.TARGET,
                        Optional.of(new HistoryTarget("PART", Optional.of("part-0"), Optional.of("杂项")))),
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(nextParent)));
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                context(HistoryEditContext.Kind.OBJECT),
                Optional.of(relation));
        final HistoryEntryDetail childDetail = new HistoryEntryDetail(
                "Add Part",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(child),
                List.of(change),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail groupDetail = new HistoryEntryDetail(
                "物体的移动",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 1, List.of(childDetail), false)),
                Optional.empty());
        final HistoryEntry entry = new HistoryEntry(
                0,
                "物体的移动",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("grouped-part-join")),
                Optional.empty(),
                groupDetail);
        final HistorySnapshot snapshot = available(1, 1, 1, List.of(entry), true, false);

        final PanelView.Toggle row = toggles(service(new FakeHistory(snapshot), new RecordingUiHost())
                        .render(snapshot))
                .get(0);

        assertNotNull(row.inlineLabel());
        assertFalse(row.label().contains("物体的移动"), row.label());
        assertTrue(row.label().contains("图形网格"), row.label());
        assertTrue(row.label().contains("joins"), row.label());
        assertTrue(row.label().contains("PSD剪切蒙版导入测试"), row.label());
    }

    @Test
    void trustedSingleTargetRowsUseClosedIconsAndNeverInferMoveFromVertexPositions() {
        final HistorySnapshot snapshot = available(
                1,
                1,
                3,
                List.of(
                        richEntry(
                                0,
                                "art-entry",
                                "ART_MESH",
                                "<literal>&mesh",
                                HistoryChange.Operation.SET,
                                Optional.of("vertexPositions"),
                                HistoryEditContext.Kind.DEFAULT_FORM),
                        richEntry(
                                1,
                                "warp-entry",
                                "WARP_DEFORMER",
                                "Warp name",
                                HistoryChange.Operation.ADD,
                                Optional.empty(),
                                HistoryEditContext.Kind.OBJECT),
                        richEntry(
                                2,
                                "rotation-entry",
                                "ROTATION_DEFORMER",
                                "Rotation name",
                                HistoryChange.Operation.REMOVE,
                                Optional.empty(),
                                HistoryEditContext.Kind.OBJECT)),
                true,
                false);

        final List<PanelView.Toggle> rows = toggles(render(snapshot));

        assertEquals(3, rows.size());
        assertEquals(CubismIcon.ART_MESH, icon(rows.get(0)).icon().icon());
        assertEquals(CubismIcon.WARP_DEFORMER, icon(rows.get(1)).icon().icon());
        assertEquals(CubismIcon.ROTATION_DEFORMER, icon(rows.get(2)).icon().icon());
        assertEquals("Artmesh icon <literal>&mesh Vertex move", rows.get(0).label());
        assertEquals("Warp deformer icon Warp name Add", rows.get(1).label());
        assertEquals("Rotation deformer icon Rotation name Remove", rows.get(2).label());
        assertFalse(rows.get(0).label().contains("Move"), rows.get(0).label());
        assertFalse(
                rows.get(0).label().contains("Set vertex positions"),
                rows.get(0).label());
        assertTrue(rows.get(0).label().contains("<literal>&mesh"), rows.get(0).label());
    }

    @ParameterizedTest(name = "{0} move renders subject with icon and headline")
    @CsvSource({
        "WARP_DEFORMER, A, '(2.0,-1.0)', Warp deformer icon A Move",
        "ART_MESH, Face mesh, '(0.5,0.25)', Artmesh icon Face mesh Move",
        "ROTATION_DEFORMER, Dial, '(10.0,20.0)', Rotation deformer icon Dial Move"
    })
    void aProvenMoveRendersTheMovedSubjectWithNativeIconAndHeadline(
            String kind, String name, String delta, String expectedLabel) {
        final HistorySnapshot snapshot =
                available(1, 1, 1, List.of(moveEntry(0, "test-move", kind, name, delta)), true, false);

        final PanelView.Toggle row = toggles(render(snapshot)).get(0);

        assertEquals(CubismIcon.valueOf(kind), icon(row).icon().icon());
        assertEquals(expectedLabel, row.label());
        assertNotNull(row.inlineLabel());
    }

    @Test
    void vertexSelectionShowsTheNamesAndArtMeshIconForAllProvenTargets() {
        final var targets = List.of(
                new HistoryTarget("ART_MESH", Optional.of("mesh-a"), Optional.of("Face")),
                new HistoryTarget("ART_MESH", Optional.of("mesh-b"), Optional.of("Brow")));
        final var editContext = context(HistoryEditContext.Kind.OBJECT);
        final var detail = new HistoryEntryDetail(
                "Drag selection",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                targets,
                List.of(
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("vertexSelection"),
                                Optional.of("0"),
                                Optional.of("4"),
                                editContext),
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(1),
                                Optional.of("vertexSelection"),
                                Optional.of("0"),
                                Optional.of("2"),
                                editContext)),
                Optional.empty(),
                Optional.empty());
        final var entry = new HistoryEntry(
                0,
                detail.summary(),
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("vertex-selection")),
                Optional.empty(),
                detail);

        final var row =
                toggles(render(available(1, 1, 1, List.of(entry), true, false))).get(0);

        assertEquals("Artmesh icon Face, Brow Select vertices", row.label());
        assertEquals(List.of(CubismIcon.ART_MESH), icons(row));
    }

    @Test
    void aHoistedMoveGroupRendersTheSameRichRowAsALoneMove() {
        // A canvas drag decoded as a uniform single-subject group carries the hoisted subject and
        // one MOVE change at the root; the attached children must not hide the rich row.
        final HistoryTarget warp = new HistoryTarget("WARP_DEFORMER", Optional.of("warp-1"), Optional.of("A"));
        final HistoryChange move = new HistoryChange(
                HistoryChange.Operation.MOVE,
                Optional.of(0),
                Optional.of("translation"),
                Optional.empty(),
                Optional.of("(2.0,-1.0)"),
                context(HistoryEditContext.Kind.OBJECT));
        final HistoryEntryDetail keyformChild = new HistoryEntryDetail(
                "Move",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(warp),
                List.of(new HistoryChange(
                        HistoryChange.Operation.MOVE,
                        Optional.of(0),
                        Optional.of("translation"),
                        Optional.empty(),
                        Optional.of("(2.0,-1.0)"),
                        context(HistoryEditContext.Kind.DEFAULT_FORM))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail hoisted = new HistoryEntryDetail(
                "Move",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(warp),
                List.of(move),
                Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(keyformChild, keyformChild), false)),
                Optional.empty());
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Raw move",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("grouped-move")),
                Optional.empty(),
                hoisted);
        final HistorySnapshot snapshot = available(1, 1, 1, List.of(entry), true, false);

        final PanelView.Toggle row = toggles(service(new FakeHistory(snapshot), new RecordingUiHost())
                        .render(snapshot))
                .get(0);

        assertNotNull(row.inlineLabel(), "a hoisted single-subject group keeps the rich row");
        assertEquals("Warp deformer icon A Move", row.label());
    }

    @Test
    void provenKeyformMovesOverrideTheNativeControlEditLabel() {
        final String nativeLabel = "デフォーマ・コントロール編集";
        final HistoryTarget warp = new HistoryTarget("WARP_DEFORMER", Optional.of("warp-1"), Optional.of("A"));
        final HistoryChange move = new HistoryChange(
                HistoryChange.Operation.MOVE,
                Optional.of(0),
                Optional.of("translation"),
                Optional.empty(),
                Optional.of("(0.1,-0.2)"),
                context(HistoryEditContext.Kind.UNKNOWN));
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                nativeLabel,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(warp),
                List.of(move, move),
                Optional.empty(),
                Optional.of("history.form-scope-unresolved"));
        final HistoryEntry entry = new HistoryEntry(
                0,
                nativeLabel,
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("warp-move")),
                Optional.empty(),
                detail);
        final HistorySnapshot snapshot = available(1, 1, 1, List.of(entry), true, false);

        assertEquals(
                "Warp deformer icon A Move", toggles(render(snapshot)).get(0).label());
    }

    @Test
    void rendersTypedRelationsFromCapturedEndpointsWithStableActions() {
        final HistoryTarget joinMesh =
                new HistoryTarget("ART_MESH", Optional.of("join-mesh"), Optional.of("Mesh join"));
        final HistoryTarget childA = new HistoryTarget("ART_MESH", Optional.of("mesh-a"), Optional.of("A frozen"));
        final HistoryTarget oldWarpB =
                new HistoryTarget("WARP_DEFORMER", Optional.of("warp-b"), Optional.of("B captured"));
        final HistoryTarget newRotationC =
                new HistoryTarget("ROTATION_DEFORMER", Optional.of("rotation-c"), Optional.of("C captured"));
        final HistoryTarget deformerChild =
                new HistoryTarget("WARP_DEFORMER", Optional.of("warp-child"), Optional.of("Deformer child"));
        final HistoryTarget oldRotation =
                new HistoryTarget("ROTATION_DEFORMER", Optional.of("rotation-old"), Optional.of("Old deformer"));
        final HistoryTarget partJoinChild =
                new HistoryTarget("ROTATION_DEFORMER", Optional.of("rotation-join"), Optional.of("Part join"));
        final HistoryTarget partParent =
                new HistoryTarget("PART", Optional.of("part-parent"), Optional.of("Part parent"));
        final HistoryTarget partChild =
                new HistoryTarget("ART_MESH", Optional.of("part-child"), Optional.of("Part child"));
        final HistoryTarget oldPart = new HistoryTarget("PART", Optional.of("part-old"), Optional.of("Old part"));

        final List<HistoryEntry> entries = List.of(
                relationEntry(
                        0,
                        "deformer-root-join",
                        List.of(joinMesh),
                        0,
                        HistoryRelationChange.Kind.DEFORMER_PARENT,
                        rootEndpoint(),
                        targetEndpoint(oldWarpB),
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        Optional.empty()),
                relationEntry(
                        1,
                        "deformer-reparent",
                        List.of(new HistoryTarget("PART", Optional.of("decoy"), Optional.of("Decoy")), childA),
                        1,
                        HistoryRelationChange.Kind.DEFORMER_PARENT,
                        targetEndpoint(oldWarpB),
                        targetEndpoint(newRotationC),
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        Optional.empty()),
                relationEntry(
                        2,
                        "deformer-detach",
                        List.of(deformerChild),
                        0,
                        HistoryRelationChange.Kind.DEFORMER_PARENT,
                        targetEndpoint(oldRotation),
                        rootEndpoint(),
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        Optional.empty()),
                relationEntry(
                        3,
                        "part-root-join",
                        List.of(partJoinChild),
                        0,
                        HistoryRelationChange.Kind.PART_MEMBERSHIP,
                        rootEndpoint(),
                        targetEndpoint(partParent),
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        Optional.empty()),
                relationEntry(
                        4,
                        "part-detach",
                        List.of(partChild),
                        0,
                        HistoryRelationChange.Kind.PART_MEMBERSHIP,
                        targetEndpoint(oldPart),
                        rootEndpoint(),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.turboism("relation.test", "detach"),
                        Optional.of("history.detail.relation-partial")),
                relationEntry(
                        5,
                        "unknown-relation",
                        List.of(joinMesh),
                        0,
                        HistoryRelationChange.Kind.PART_MEMBERSHIP,
                        unknownEndpoint(),
                        targetEndpoint(partParent),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        Optional.of("history.detail.relation-unknown")));
        final HistorySnapshot snapshot = available(6, 6, 6, entries, true, false);

        final List<PanelView.Toggle> rows = toggles(render(snapshot));

        assertEquals(6, rows.size());
        for (int index = 0; index < rows.size(); index++) {
            assertEquals(HistoryPanelService.MOVE_ACTION_ID, rows.get(index).actionId());
            assertEquals(
                    HistoryPanelService.toggleControlId(
                            entries.get(index).entryId().orElseThrow().value()),
                    rows.get(index).id());
        }
        assertEquals(List.of(CubismIcon.ART_MESH, CubismIcon.WARP_DEFORMER), icons(rows.get(0)));
        assertEquals(
                "Artmesh icon Mesh join is set under Warp deformer icon B captured as its child",
                rows.get(0).label());
        assertEquals(List.of(CubismIcon.ART_MESH, CubismIcon.ROTATION_DEFORMER), icons(rows.get(1)));
        assertEquals(
                "Artmesh icon A frozen is set under Rotation deformer icon C captured as its child",
                rows.get(1).label());
        assertTrue(rows.get(1).label().contains("A frozen"), rows.get(1).label());
        assertTrue(rows.get(1).label().contains("C captured"), rows.get(1).label());
        assertFalse(rows.get(1).label().contains("Decoy"), rows.get(1).label());
        assertEquals(
                "Warp deformer icon Deformer child leaves deformer Rotation deformer icon Old deformer",
                rows.get(2).label());
        assertEquals(List.of(CubismIcon.ROTATION_DEFORMER, CubismIcon.PART), icons(rows.get(3)));
        assertEquals(
                "Rotation deformer icon Part join joins Part icon Part parent",
                rows.get(3).label());
        assertEquals(
                "Artmesh icon Part child leaves part Part icon Old part",
                rows.get(4).label());
        assertEquals(List.of(CubismIcon.ART_MESH, CubismIcon.PART), icons(rows.get(4)));
        assertFalse(rows.get(4).label().contains("partial detail"), rows.get(4).label());
        assertEquals(List.of(CubismIcon.ART_MESH), icons(rows.get(5)));
        assertTrue(rows.get(5).label().contains("Partial edit"), rows.get(5).label());
        assertFalse(
                rows.get(5).label().contains("unknown-relation"), rows.get(5).label());
        assertFalse(rows.get(5).label().contains("partial detail"), rows.get(5).label());
        assertFalse(rows.get(5).label().contains("joins"), rows.get(5).label());
    }

    @Test
    void rendersArtPathPartMembershipWithParentPartIconAndFailsClosedOnUnknownEndpoint() {
        final HistoryTarget artPath = new HistoryTarget("ART_PATH", Optional.of("art-path-1"), Optional.of("Outline"));
        final HistoryTarget oldPart = new HistoryTarget("PART", Optional.of("part-old"), Optional.of("Old part"));
        final HistoryTarget newPart = new HistoryTarget("PART", Optional.of("part-new"), Optional.of("New part"));

        final List<HistoryEntry> entries = List.of(
                relationEntry(
                        0,
                        "art-path-reparent",
                        List.of(artPath),
                        0,
                        HistoryRelationChange.Kind.PART_MEMBERSHIP,
                        targetEndpoint(oldPart),
                        targetEndpoint(newPart),
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        Optional.empty()),
                relationEntry(
                        1,
                        "art-path-join",
                        List.of(artPath),
                        0,
                        HistoryRelationChange.Kind.PART_MEMBERSHIP,
                        rootEndpoint(),
                        targetEndpoint(newPart),
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        Optional.empty()),
                relationEntry(
                        2,
                        "art-path-detach",
                        List.of(artPath),
                        0,
                        HistoryRelationChange.Kind.PART_MEMBERSHIP,
                        targetEndpoint(oldPart),
                        rootEndpoint(),
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        Optional.empty()),
                relationEntry(
                        3,
                        "art-path-unknown",
                        List.of(artPath),
                        0,
                        HistoryRelationChange.Kind.PART_MEMBERSHIP,
                        unknownEndpoint(),
                        targetEndpoint(newPart),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        Optional.of("history.detail.relation-unknown")));

        final List<PanelView.Toggle> rows = toggles(render(available(4, 4, 4, entries, true, false)));

        assertEquals(4, rows.size());
        assertEquals(List.of(CubismIcon.PART), icons(rows.get(0)));
        assertEquals("Outline joins Part icon New part", rows.get(0).label());
        assertEquals(List.of(CubismIcon.PART), icons(rows.get(1)));
        assertEquals("Outline joins Part icon New part", rows.get(1).label());
        assertEquals(List.of(CubismIcon.PART), icons(rows.get(2)));
        assertEquals("Outline leaves part Part icon Old part", rows.get(2).label());
        assertEquals(List.of(), icons(rows.get(3)));
        assertFalse(rows.get(3).label().contains("joins"), rows.get(3).label());
        assertFalse(rows.get(3).label().contains("ART_PATH"), rows.get(3).label());
    }

    @Test
    void preservesMaxLengthSupplementaryDisplayNameInRichFallback() {
        final String maxName = "💠".repeat(128);
        assertEquals(256, maxName.length(), "supplementary name reaches the SDK UTF-16 bound");
        final HistorySnapshot snapshot = available(
                1,
                1,
                1,
                List.of(richEntry(
                        0,
                        "max-name",
                        "ART_MESH",
                        maxName,
                        HistoryChange.Operation.SET,
                        Optional.of("multiplyColor"),
                        HistoryEditContext.Kind.OBJECT)),
                true,
                false);

        final PanelView.Toggle row = toggles(service(new FakeHistory(snapshot), new RecordingUiHost())
                        .render(snapshot))
                .get(0);

        assertNotNull(row.inlineLabel());
        assertEquals(HistoryPanelService.MOVE_ACTION_ID, row.actionId());
        assertEquals(HistoryPanelService.toggleControlId("max-name"), row.id());
        assertEquals("Artmesh icon " + maxName + " Set multiply color (before \u2192 after)", row.label());
        assertEquals(row.label(), row.inlineLabel().fallbackText());
        assertTrue(
                row.inlineLabel().runs().stream()
                        .filter(UiInlineLabel.TextRun.class::isInstance)
                        .map(UiInlineLabel.TextRun.class::cast)
                        .allMatch(run -> run.text().length() <= UiInlineLabel.MAX_RUN_TEXT_LENGTH),
                "every generated text run stays within the SDK bound");
        assertTrue(
                row.inlineLabel().fallbackText().length() <= UiInlineLabel.MAX_TOTAL_TEXT_LENGTH,
                "the complete fallback stays within the SDK bound");
    }

    @Test
    void unknownPropertyTargetOrContextKeepsConservativeTextFallback() {
        final HistorySnapshot snapshot = available(
                1,
                1,
                4,
                List.of(
                        partialEntry(
                                0,
                                "unknown-property",
                                "Unknown property",
                                "ART_MESH",
                                "Mesh",
                                "foregroundColor",
                                HistoryEditContext.Kind.DEFAULT_FORM),
                        partialEntry(
                                1,
                                "unknown-target",
                                "Unknown target",
                                "UNKNOWN_TARGET",
                                "Mystery",
                                "multiplyColor",
                                HistoryEditContext.Kind.DEFAULT_FORM),
                        partialEntry(
                                2,
                                "unknown-context",
                                "Unknown context",
                                "ART_MESH",
                                "Mesh",
                                "multiplyColor",
                                HistoryEditContext.Kind.UNKNOWN),
                        new HistoryEntry(
                                3,
                                "Host label",
                                true,
                                Optional.empty(),
                                Optional.of(new HistoryEntryId("label-only")),
                                Optional.empty(),
                                HistoryEntryDetail.labelOnly("Fallback summary"))),
                true,
                false);

        final List<PanelView.Toggle> rows = toggles(render(snapshot));

        assertEquals(4, rows.size());
        assertEquals(List.of(CubismIcon.ART_MESH), icons(rows.get(0)));
        assertEquals(List.of(), icons(rows.get(1)));
        assertTrue(
                rows.get(1).label().startsWith("Mystery Partial edit"),
                rows.get(1).label());
        assertEquals(List.of(CubismIcon.ART_MESH), icons(rows.get(2)));
        assertTrue(rows.get(3).inlineLabel() == null, "unknown source titles have no icon");
        assertTrue(rows.get(0).label().contains("Partial edit"), rows.get(0).label());
        assertFalse(
                rows.get(0).label().contains("Unknown property"), rows.get(0).label());
        assertTrue(rows.get(1).label().contains("Partial edit"), rows.get(1).label());
        assertFalse(rows.get(1).label().contains("Unknown target"), rows.get(1).label());
        assertTrue(rows.get(2).label().contains("Partial edit"), rows.get(2).label());
        assertFalse(rows.get(2).label().contains("Unknown context"), rows.get(2).label());
        assertTrue(rows.get(3).label().contains("Editor action"), rows.get(3).label());
        assertFalse(rows.get(3).label().contains("Host label"), rows.get(3).label());
        assertFalse(
                rows.get(3).label().contains("Fallback summary"), rows.get(3).label());
    }

    @Test
    void rendersGroupAsOneRowWithoutGroupedChanges() {
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Edit model group",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(
                        Optional.empty(),
                        2,
                        List.of(
                                HistoryEntryDetail.labelOnly("Add parameter"),
                                HistoryEntryDetail.labelOnly("Rename part")),
                        false)),
                Optional.of("history.detail.group-partial"));
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Group",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("group-entry")),
                Optional.empty(),
                detail);
        final HistorySnapshot snapshot = available(1, 1, 1, List.of(entry), true, false);

        final PanelView view = render(snapshot);
        final String text = flatten(view);

        assertEquals(1, toggles(view).size(), "a group remains one navigable history row");
        assertTrue(toggles(view).get(0).inlineLabel() == null, "group rows stay conservative");
        assertTrue(toggles(view).get(0).label().startsWith("Grouped edit"), text);
        assertFalse(text.contains("Edit model group"), text);
        assertFalse(text.contains("Add parameter"), "group children are not rendered");
        assertFalse(text.contains("Rename part"), "group children are not rendered");
        assertFalse(text.contains("grouped changes"), "group change affordance is removed");
        assertFalse(text.contains("unattributed"), "host-unattributed origin is hidden");
        assertFalse(hasCollapsibleSection(view), "group row has no expandable child section");
    }

    @Test
    void localizesKnownControlEditsWhenAFullDescriptionIsUnavailable() {
        final String nativeLabel =
                "\u30c7\u30d5\u30a9\u30fc\u30de\u30fb\u30b3\u30f3\u30c8\u30ed\u30fc\u30eb\u7de8\u96c6";
        final String runtimeLabel = "Set Warp canvas-space controls";
        final HistoryEntryDetail nativeDetail = new HistoryEntryDetail(
                nativeLabel,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(
                        new HistoryGroup(Optional.empty(), 1, List.of(HistoryEntryDetail.labelOnly("Edit")), false)),
                Optional.of("history.detail.group-partial"));
        final HistoryChange controlChange = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("keyformPositionsBatch"),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail runtimeDetail = new HistoryEntryDetail(
                runtimeLabel,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.turboism("runtime.editor-model", "cubism.warp-deformer.keyforms.set-positions"),
                List.of(new HistoryTarget("WARP_DEFORMER", Optional.of("Warp1"), Optional.of("Body warp"))),
                List.of(controlChange),
                Optional.empty(),
                Optional.of("history.capture.warp-keyforms-summary"));
        final HistoryEntryDetail otherWarp = new HistoryEntryDetail(
                runtimeLabel,
                runtimeDetail.detailLevel(),
                runtimeDetail.origin(),
                List.of(new HistoryTarget("WARP_DEFORMER", Optional.of("Warp2"), Optional.of("Face warp"))),
                List.of(controlChange),
                Optional.empty(),
                runtimeDetail.degradationCode());
        final HistoryEntryDetail groupDetail = new HistoryEntryDetail(
                "Batch warp edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.turboism("runtime.editor-model", "authoring.transaction"),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(runtimeDetail, otherWarp), false)),
                Optional.of("history.detail.transaction-partial"));
        final HistorySnapshot snapshot = available(
                1,
                1,
                3,
                List.of(
                        new HistoryEntry(
                                0,
                                nativeLabel,
                                true,
                                Optional.empty(),
                                Optional.of(new HistoryEntryId("native-edit")),
                                Optional.empty(),
                                nativeDetail),
                        new HistoryEntry(
                                1,
                                runtimeLabel,
                                true,
                                Optional.empty(),
                                Optional.of(new HistoryEntryId("runtime-edit")),
                                Optional.empty(),
                                runtimeDetail),
                        new HistoryEntry(
                                2,
                                groupDetail.summary(),
                                true,
                                Optional.empty(),
                                Optional.of(new HistoryEntryId("runtime-group")),
                                Optional.empty(),
                                groupDetail)),
                true,
                false);

        final List<PanelView.Toggle> rows = toggles(render(snapshot));

        assertTrue(
                rows.get(0).inlineLabel() == null,
                "unstructured host label must not match warp control edit by Japanese string");
        assertEquals("Grouped edit · 0 affected", rows.get(0).label());
        assertFalse(rows.get(0).label().contains(nativeLabel), rows.get(0).label());
        assertEquals(List.of(CubismIcon.WARP_DEFORMER), icons(rows.get(1)));
        assertEquals(List.of(CubismIcon.WARP_DEFORMER), icons(rows.get(2)));
        assertEquals(
                "Warp deformer icon Body warp Control point edit", rows.get(1).label());
        assertEquals(
                "Warp deformer icon Body warp, Face warp Control point edit",
                rows.get(2).label());
    }

    @Test
    void aggregatedGroupShowsOnlyItsSummaryNotTheFirstChangeOrRemainder() {
        final HistoryEntryDetail child = HistoryEntryDetail.fromAction(
                "Hidden child", action("ParamAngleX", "0", "10"), HistoryOrigin.hostUnattributed());
        final HistoryEntryDetail group = new HistoryEntryDetail(
                "Batch parameter adjustment",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.turboism("plugin.test", "batch"),
                child.targets(),
                List.of(child.changes().get(0), child.changes().get(0)),
                Optional.of(new HistoryGroup(Optional.of("tx"), 2, List.of(child, child), false)),
                Optional.empty());
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Raw group label",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("group")),
                Optional.of("tx"),
                group);
        final HistorySnapshot snapshot = available(1, 1, 1, List.of(entry), true, false);
        final PanelView view = render(snapshot);
        final String label = toggles(view).get(0).label();
        assertTrue(label.startsWith("Grouped edit"), label);
        assertFalse(label.contains("Batch parameter adjustment"), label);
        assertFalse(label.contains("Raw group label"), label);
        assertFalse(label.contains("ParamAngleX"), label);
        assertFalse(label.contains("changed from"), label);
        assertFalse(label.contains("+1"), label);
        assertFalse(label.contains("Turboism"), label);
        assertEquals(1, toggles(view).size());
        assertFalse(hasCollapsibleSection(view));
        assertEquals(2, entry.detail().group().orElseThrow().children().size());
    }

    @Test
    void labelOnlyRowUsesLocalizedFallbackInsteadOfRawHostLabelOrSummary() {
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Host operation",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("unknown")),
                Optional.empty(),
                HistoryEntryDetail.labelOnly("Fallback summary"));
        final HistorySnapshot snapshot = available(1, 1, 1, List.of(entry), true, false);
        final String label = toggles(service(new FakeHistory(snapshot), new RecordingUiHost())
                        .render(snapshot))
                .get(0)
                .label();
        assertTrue(label.startsWith("Editor action ·"), label);
        assertFalse(label.contains("Host operation"), label);
        assertFalse(label.contains("Fallback summary"), label);
    }

    @Test
    void hidesTurboismOriginForLabelOnlyEntries() {
        final HistoryEntryDetail detail = HistoryEntryDetail.labelOnly(
                "Known edit",
                HistoryOrigin.turboism("dev.turboism.test", "test.operation"),
                "history.detail.label-only");
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Known edit",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("known-origin")),
                Optional.empty(),
                detail);
        final HistorySnapshot snapshot = available(1, 1, 1, List.of(entry), true, false);

        final String text = flatten(render(snapshot));

        assertFalse(text.contains("Turboism"), text);
    }

    @Test
    void rendersUnavailableStateWithoutEntries() {
        final PanelView view = service(new FakeHistory(HistorySnapshot.unavailable()), new RecordingUiHost())
                .render(HistorySnapshot.unavailable());

        final String text = flatten(view);
        assertTrue(text.contains("History unavailable"), text);
        assertFalse(text.contains("[toggle:"), "unavailable state renders no checkboxes");
    }

    @Test
    void labelsEntriesWithoutStructuredDetail() {
        final HistorySnapshot snapshot =
                available(1, 0, 0, List.of(new HistoryEntry(0, "Native Action", true, Optional.empty())), true, false);

        final PanelView view = render(snapshot);
        final String text = flatten(view);
        assertTrue(text.contains("Editor action"), text);
        assertFalse(text.contains("Native Action"), text);
        assertTrue(text.contains("no structured detail"), text);
        final PanelView.Toggle toggle = toggles(view).get(0);
        assertTrue(toggle.grayed(), "missing stable ID disables navigation");
        assertEquals("history.entry.unavailable.0", toggle.actionId());
    }

    @Test
    void enableRefreshesImmediatelyWithoutSchedulingPollAndSupportsRefreshNowAndIdempotentClose() {
        final FakeHistory history = new FakeHistory(available(1, 0, 0, List.of(), false, false));
        final RecordingUiHost uiHost = new RecordingUiHost();
        final RecordingTaskScheduler tasks = new RecordingTaskScheduler();
        final HistoryPanelService service =
                new HistoryPanelService(history, uiHost, tasks, new NullLogger(), new FakeLocalization());

        final Registration registration = service.enable();

        // One immediate refresh, zero fixed-delay poll tasks.
        assertEquals(1, uiHost.panels().size());
        assertEquals(0, tasks.requests().size(), "no fixed-delay poll task should be scheduled");
        assertEquals(0, tasks.handles().size());

        // Event-driven refreshNow() picks up a snapshot change.
        history.push(available(2, 1, 1, List.of(new HistoryEntry(0, "Write", true, Optional.empty())), true, false));
        service.refreshNow();
        assertEquals(1, uiHost.panels().size());
        assertEquals(1, toggles(uiHost.panels().get(0).content()).size());

        // Close is idempotent and removes the contributed panel.
        registration.close();
        registration.close();
        assertEquals(0, uiHost.panels().size());

        // refreshNow() after close is a no-op.
        history.push(
                available(3, 1, 1, List.of(new HistoryEntry(0, "AfterClose", true, Optional.empty())), true, false));
        service.refreshNow();
        assertEquals(0, uiHost.panels().size());
    }

    @ParameterizedTest(name = "{0} scheduler does not break event-driven panel enable")
    @ValueSource(strings = {"rejecting", "throwing"})
    void unusedSchedulerKeepsPanelUsableWithoutSchedulingOrWarning(String schedulerType) {
        final FakeHistory history = new FakeHistory(available(1, 0, 0, List.of(), false, false));
        final RecordingUiHost uiHost = new RecordingUiHost();
        final RecordingLogger logger = new RecordingLogger();
        final PluginTaskScheduler scheduler =
                "rejecting".equals(schedulerType) ? new RecordingTaskScheduler(true) : new ThrowingTaskScheduler();
        final HistoryPanelService service =
                new HistoryPanelService(history, uiHost, scheduler, logger, new FakeLocalization());

        final Registration registration = service.enable();

        assertEquals(1, uiHost.panels().size(), "initial refresh keeps the panel usable");
        if ("rejecting".equals(schedulerType)) {
            assertEquals(0, ((RecordingTaskScheduler) scheduler).requests().size());
            assertEquals(0, ((RecordingTaskScheduler) scheduler).handles().size());
        }
        assertTrue(logger.warns().isEmpty(), "no poller warning should be logged: " + logger.warns());
        registration.close();
        assertEquals(0, uiHost.panels().size());
    }

    @Test
    void enableRegistersPanelAndRefreshNowUpdatesUntilClose() {
        final FakeHistory history = new FakeHistory(available(1, 0, 0, List.of(), false, false));
        final RecordingUiHost uiHost = new RecordingUiHost();
        final RecordingTaskScheduler tasks = new RecordingTaskScheduler();
        final HistoryPanelService service =
                new HistoryPanelService(history, uiHost, tasks, new NullLogger(), new FakeLocalization());

        final Registration registration = service.enable();

        assertEquals(1, uiHost.panels().size());
        assertEquals(0, toggles(uiHost.panels().get(0).content()).size());
        assertEquals(0, tasks.requests().size());

        // A snapshot change is picked up when refreshNow() is invoked by a lifecycle event.
        history.push(available(2, 1, 1, List.of(new HistoryEntry(0, "Write", true, Optional.empty())), true, false));
        service.refreshNow();
        assertEquals(1, uiHost.panels().size());
        assertEquals(1, toggles(uiHost.panels().get(0).content()).size());

        registration.close();
        assertEquals(0, uiHost.panels().size());
    }

    @Test
    void unchangedSnapshotDoesNotRecontribute() {
        final FakeHistory history = new FakeHistory(available(1, 0, 0, List.of(), false, false));
        final RecordingUiHost uiHost = new RecordingUiHost();
        final RecordingTaskScheduler tasks = new RecordingTaskScheduler();
        final HistoryPanelService service =
                new HistoryPanelService(history, uiHost, tasks, new NullLogger(), new FakeLocalization());

        service.enable();
        service.refreshNow();
        service.refreshNow();

        assertEquals(1, uiHost.panels().size());
        assertEquals(1, uiHost.registrations().size(), "unchanged snapshots never re-contribute");
    }

    private static UiInlineLabel.IconRun icon(final PanelView.Toggle toggle) {
        return (UiInlineLabel.IconRun) toggle.inlineLabel().runs().stream()
                .filter(UiInlineLabel.IconRun.class::isInstance)
                .findFirst()
                .orElseThrow();
    }

    private static List<CubismIcon> icons(final PanelView.Toggle toggle) {
        return toggle.inlineLabel().runs().stream()
                .filter(UiInlineLabel.IconRun.class::isInstance)
                .map(UiInlineLabel.IconRun.class::cast)
                .map(run -> run.icon().icon())
                .toList();
    }

    private static HistoryEntry relationEntry(
            final int index,
            final String entryId,
            final List<HistoryTarget> targets,
            final int childIndex,
            final HistoryRelationChange.Kind kind,
            final HistoryRelationChange.Endpoint before,
            final HistoryRelationChange.Endpoint after,
            final HistoryAction.DetailLevel detailLevel,
            final HistoryOrigin origin,
            final Optional<String> degradation) {
        final HistoryRelationChange relation = new HistoryRelationChange(kind, before, after);
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(childIndex),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                context(HistoryEditContext.Kind.OBJECT),
                Optional.of(relation));
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Relation " + entryId, detailLevel, origin, targets, List.of(change), Optional.empty(), degradation);
        return new HistoryEntry(
                index,
                "Native relation " + entryId,
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId(entryId)),
                Optional.empty(),
                detail);
    }

    private static HistoryRelationChange.Endpoint targetEndpoint(final HistoryTarget target) {
        return new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(target));
    }

    private static HistoryRelationChange.Endpoint rootEndpoint() {
        return new HistoryRelationChange.Endpoint(HistoryRelationChange.State.ROOT, Optional.empty());
    }

    private static HistoryRelationChange.Endpoint unknownEndpoint() {
        return new HistoryRelationChange.Endpoint(HistoryRelationChange.State.UNKNOWN, Optional.empty());
    }

    private static HistoryEntry richEntry(
            final int index,
            final String entryId,
            final String targetType,
            final String displayName,
            final HistoryChange.Operation operation,
            final Optional<String> property,
            final HistoryEditContext.Kind contextKind) {
        final HistoryTarget target =
                new HistoryTarget(targetType, Optional.of(entryId + "-target"), Optional.of(displayName));
        final HistoryChange change = new HistoryChange(
                operation,
                Optional.of(0),
                property,
                operation == HistoryChange.Operation.SET ? Optional.of("before") : Optional.empty(),
                operation == HistoryChange.Operation.SET ? Optional.of("after") : Optional.empty(),
                context(contextKind));
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Rich entry",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                Optional.empty());
        return new HistoryEntry(
                index,
                "Raw " + displayName,
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId(entryId)),
                Optional.empty(),
                detail);
    }

    private static HistoryEntry moveEntry(
            final int index,
            final String entryId,
            final String targetType,
            final String displayName,
            final String delta) {
        final HistoryTarget target =
                new HistoryTarget(targetType, Optional.of(entryId + "-target"), Optional.of(displayName));
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Move",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(new HistoryChange(
                        HistoryChange.Operation.MOVE,
                        Optional.of(0),
                        Optional.of("translation"),
                        Optional.empty(),
                        Optional.of(delta),
                        context(HistoryEditContext.Kind.OBJECT))),
                Optional.empty(),
                Optional.empty());
        return new HistoryEntry(
                index,
                "Raw " + displayName,
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId(entryId)),
                Optional.empty(),
                detail);
    }

    private static HistoryEntry partialEntry(
            final int index,
            final String entryId,
            final String summary,
            final String targetType,
            final String displayName,
            final String property,
            final HistoryEditContext.Kind contextKind) {
        final HistoryTarget target =
                new HistoryTarget(targetType, Optional.of(entryId + "-target"), Optional.of(displayName));
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                summary,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.empty(),
                        Optional.of("after"),
                        context(contextKind))),
                Optional.empty(),
                Optional.of("history.detail.partial"));
        return new HistoryEntry(
                index,
                summary,
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId(entryId)),
                Optional.empty(),
                detail);
    }

    private static HistoryEditContext context(final HistoryEditContext.Kind kind) {
        return new HistoryEditContext(kind, Optional.empty(), List.of());
    }

    private static HistoryAction action(final String targetId, final String before, final String after) {
        return new HistoryAction(
                HistoryAction.Kind.SET_PARAMETER_VALUE,
                "PARAMETER",
                targetId,
                "value",
                Optional.of(before),
                Optional.of(after),
                HistoryAction.DetailLevel.FULL);
    }

    private static HistorySnapshot available(
            final long generation,
            final long revision,
            final int position,
            final List<HistoryEntry> entries,
            final boolean canUndo,
            final boolean canRedo) {
        return new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE, generation, revision, position, entries, canUndo, canRedo);
    }

    private static String flatten(final PanelView view) {
        final StringBuilder builder = new StringBuilder();
        flatten(view, builder);
        return builder.toString();
    }

    private static void flatten(final PanelView view, final StringBuilder builder) {
        if (view instanceof PanelView.Column column) {
            column.children().forEach(child -> flatten(child, builder));
        } else if (view instanceof PanelView.Row row) {
            row.children().forEach(child -> flatten(child, builder));
        } else if (view instanceof PanelView.Scroll scroll) {
            flatten(scroll.child(), builder);
        } else if (view instanceof PanelView.Button button) {
            builder.append("[button:").append(button.label()).append("]\n");
        } else if (view instanceof PanelView.Toggle toggle) {
            builder.append("[toggle:")
                    .append(toggle.selected() ? "1" : "0")
                    .append(":")
                    .append(toggle.id())
                    .append(":")
                    .append(toggle.label())
                    .append("]\n");
        } else if (view instanceof PanelView.Text text) {
            builder.append(text.value()).append('\n');
        } else if (view instanceof PanelView.CollapsibleSection section) {
            builder.append(section.title()).append('\n');
            section.children().forEach(child -> flatten(child, builder));
        }
    }

    @Test
    void groupedMultiTargetAndControlPointEditsRenderStructuredLabels() {
        final HistoryEntryDetail childA = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("ArtMesh1"), Optional.of("Face"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.MOVE,
                        Optional.of(0),
                        Optional.of("translation"),
                        Optional.empty(),
                        Optional.of("(2.0,1.0)"),
                        new HistoryEditContext(HistoryEditContext.Kind.DEFAULT_FORM, Optional.of("f1"), List.of()))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail childB = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("ArtMesh2"), Optional.of("Hair"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.MOVE,
                        Optional.of(0),
                        Optional.of("translation"),
                        Optional.empty(),
                        Optional.of("(2.0,1.0)"),
                        new HistoryEditContext(HistoryEditContext.Kind.DEFAULT_FORM, Optional.of("f2"), List.of()))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail multiTarget = new HistoryEntryDetail(
                "Edit by bounding box",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(childA, childB), false)),
                Optional.empty());
        final HistoryEntryDetail controlPoint = new HistoryEntryDetail(
                "Deformer control edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("WARP_DEFORMER", Optional.of("Warp1"), Optional.of("Body warp"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("controlPointPositions"),
                        Optional.of("points=4"),
                        Optional.of("points=4;changed=2"),
                        new HistoryEditContext(HistoryEditContext.Kind.DEFAULT_FORM, Optional.of("f3"), List.of()))),
                Optional.empty(),
                Optional.empty());
        final HistorySnapshot snapshot = available(
                1,
                2,
                2,
                List.of(
                        new HistoryEntry(
                                0,
                                "Edit by bounding box",
                                true,
                                Optional.empty(),
                                Optional.of(new HistoryEntryId("bbox-1")),
                                Optional.empty(),
                                multiTarget),
                        new HistoryEntry(
                                1,
                                "Deformer control edit",
                                true,
                                Optional.empty(),
                                Optional.of(new HistoryEntryId("warp-1")),
                                Optional.empty(),
                                controlPoint)),
                true,
                false);

        final List<PanelView.Toggle> rows = toggles(
                service(new FakeHistory(snapshot), new RecordingUiHost()).render(snapshot));

        assertEquals(2, rows.size());
        assertNotNull(rows.get(0).inlineLabel());
        assertEquals("Artmesh icon Face, Hair Move", rows.get(0).label());
        assertNotNull(rows.get(1).inlineLabel());
        assertEquals(
                "Warp deformer icon Body warp Control point edit", rows.get(1).label());
    }

    @Test
    void rendersArtPathTargetAndNewlyLocalizedProperties() {
        final HistoryEntryDetail brushEdit = new HistoryEntryDetail(
                "Host brush edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_PATH", Optional.of("ArtPath1"), Optional.of("Hair line"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("brushGuid"),
                        Optional.of("guid-1"),
                        Optional.of("guid-2"),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail curveEdit = new HistoryEntryDetail(
                "Host curve edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_PATH", Optional.of("ArtPath1"), Optional.of("Hair line"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("curveType"),
                        Optional.of("BEZIER"),
                        Optional.of("CATMULL"),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail labelColorEdit = new HistoryEntryDetail(
                "Host label color edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PARAMETER_GROUP", Optional.of("Group1"), Optional.of("Face"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("labelColor"),
                        Optional.of("#ffffff"),
                        Optional.of("#ff0000"),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
        final HistorySnapshot snapshot = available(
                1,
                3,
                3,
                List.of(
                        new HistoryEntry(
                                0,
                                "Host brush edit",
                                true,
                                Optional.empty(),
                                Optional.of(new HistoryEntryId("artpath-brush")),
                                Optional.empty(),
                                brushEdit),
                        new HistoryEntry(
                                1,
                                "Host curve edit",
                                true,
                                Optional.empty(),
                                Optional.of(new HistoryEntryId("artpath-curve")),
                                Optional.empty(),
                                curveEdit),
                        new HistoryEntry(
                                2,
                                "Host label color edit",
                                true,
                                Optional.empty(),
                                Optional.of(new HistoryEntryId("group-label-color")),
                                Optional.empty(),
                                labelColorEdit)),
                true,
                false);

        final List<PanelView.Toggle> rows = toggles(
                service(new FakeHistory(snapshot), new RecordingUiHost()).render(snapshot));

        assertEquals(3, rows.size());
        assertTrue(rows.get(0).label().contains("Hair line"), rows.get(0).label());
        assertTrue(
                rows.get(0).label().toLowerCase(java.util.Locale.ROOT).contains("brush"),
                rows.get(0).label());
        assertFalse(rows.get(0).label().contains("brushGuid"), rows.get(0).label());
        assertFalse(rows.get(0).label().contains("ART_PATH"), rows.get(0).label());

        assertTrue(rows.get(1).label().contains("Hair line"), rows.get(1).label());
        assertTrue(
                rows.get(1).label().toLowerCase(java.util.Locale.ROOT).contains("curve type"),
                rows.get(1).label());
        assertFalse(rows.get(1).label().contains("curveType"), rows.get(1).label());

        assertTrue(rows.get(2).label().contains("Face"), rows.get(2).label());
        assertTrue(
                rows.get(2).label().toLowerCase(java.util.Locale.ROOT).contains("label color"),
                rows.get(2).label());
        assertFalse(rows.get(2).label().contains("labelColor"), rows.get(2).label());
    }

    @ParameterizedTest(name = "locale {0} never leaks Japanese host titles or summaries")
    @ValueSource(strings = {"en", "ko", "zh_Hans", "zh_Hant"})
    void japaneseHostLabelsAndSummariesNeverLeakInNonJapaneseLocales(final String localeId) {
        final String japaneseLabel =
                "\u30c7\u30d5\u30a9\u30fc\u30de\u30fb\u30b3\u30f3\u30c8\u30ed\u30fc\u30eb\u7de8\u96c6";
        final String japaneseSummary = "\u30d1\u30e9\u30e1\u30fc\u30bf\u306e\u5909\u66f4";
        final HistoryEntry labelOnlyEntry = new HistoryEntry(
                0,
                japaneseLabel,
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("jp-label-only")),
                Optional.empty(),
                HistoryEntryDetail.labelOnly(japaneseSummary));
        final HistoryEntry partialGroupEntry = new HistoryEntry(
                1,
                japaneseLabel,
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("jp-group")),
                Optional.empty(),
                new HistoryEntryDetail(
                        japaneseSummary,
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.of(new HistoryGroup(
                                Optional.empty(), 1, List.of(HistoryEntryDetail.labelOnly(japaneseSummary)), false)),
                        Optional.of("history.detail.group-partial")));
        final HistorySnapshot snapshot = available(1, 2, 2, List.of(labelOnlyEntry, partialGroupEntry), true, false);
        final HistoryPanelService localizedService =
                service(new FakeHistory(snapshot), new RecordingUiHost(), bundleLocalization(localeId));

        final PanelView view = localizedService.render(snapshot);
        final String rendered = flatten(view);
        final Pattern kana = Pattern.compile("[\\u3040-\\u30FF\\uFF65-\\uFF9F]");

        assertFalse(kana.matcher(rendered).find(), "locale " + localeId + " leaked kana: " + rendered);
        assertFalse(rendered.contains(japaneseLabel), rendered);
        assertFalse(rendered.contains(japaneseSummary), rendered);
        for (final HistoryEntry entry : snapshot.entries()) {
            final String actionLabel = localizedService.entryActionLabel(entry);
            assertFalse(
                    kana.matcher(actionLabel).find(),
                    "locale " + localeId + " action label leaked kana: " + actionLabel);
            assertFalse(actionLabel.contains(japaneseLabel), actionLabel);
            assertFalse(actionLabel.contains(japaneseSummary), actionLabel);
        }
    }

    @Test
    void rendersArtPathTargetAndNewPropertiesWithLocalizedLabels() {
        final HistoryPanelService panelService =
                service(new FakeHistory(HistorySnapshot.unavailable()), new RecordingUiHost());
        assertEquals(
                Optional.of("ArtPath(Path1)"),
                panelService.target(new HistoryTarget("ART_PATH", Optional.of("Path1"), Optional.empty())));
        assertEquals(Optional.of("brush"), panelService.property("brushGuid"));
        assertEquals(Optional.of("curve type"), panelService.property("curveType"));
        assertEquals(Optional.of("label color"), panelService.property("labelColor"));

        final HistoryEntry entry = new HistoryEntry(
                0,
                "Raw ArtPath Brush",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("artpath-1")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Raw summary",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(new HistoryTarget("ART_PATH", Optional.of("Path1"), Optional.of("Contour"))),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("brushGuid"),
                                Optional.of("brush-a"),
                                Optional.of("brush-b"),
                                context(HistoryEditContext.Kind.OBJECT))),
                        Optional.empty(),
                        Optional.empty()));
        final HistorySnapshot snapshot = available(1, 1, 1, List.of(entry), true, false);
        final String label = toggles(render(snapshot)).get(0).label();
        assertEquals("Contour Set brush (brush-a \u2192 brush-b)", label);
        assertFalse(label.contains("Raw ArtPath Brush"), label);
    }

    @ParameterizedTest(name = "{0} -> {3}")
    @CsvSource({
        "history.detail.group-truncated, true, true, Large grouped edit",
        "history.detail.group-partial, true, false, Grouped edit",
        "history.detail.post-state-unavailable, false, false, Edit (state unavailable)",
        "history.detail.node-or-depth-limit, false, false, Complex edit",
        "history.detail.class-unsupported, false, false, Editor action",
        "history.detail.partial, false, false, Partial edit"
    })
    void fallbackHeadlineMapsDegradationCodesToLocalizedCopy(
            final String degradationCode,
            final boolean grouped,
            final boolean truncated,
            final String expectedHeadline) {
        final HistoryEntryDetail detail = grouped
                ? new HistoryEntryDetail(
                        "Raw host summary",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.of(new HistoryGroup(
                                Optional.empty(),
                                truncated ? 2 : 1,
                                List.of(HistoryEntryDetail.labelOnly("Child")),
                                truncated)),
                        Optional.of(degradationCode))
                : new HistoryEntryDetail(
                        "Raw host summary",
                        HistoryAction.DetailLevel.LABEL_ONLY,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.empty(),
                        Optional.of(degradationCode));
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Raw host label",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("fallback-case")),
                Optional.empty(),
                detail);
        final HistorySnapshot snapshot = available(1, 1, 1, List.of(entry), true, false);
        final String label = toggles(render(snapshot)).get(0).label();
        final String expected = "history.detail.partial".equals(degradationCode) ? "Editor action" : expectedHeadline;
        assertTrue(label.startsWith(expected), "expected '" + expected + "' in: " + label);
        assertFalse(label.contains("Raw host"), label);
    }

    @Test
    void rendersSubEditorSnapshotsAsReadOnlySectionsWithLocalizedLabelsAndFingerprintUpdates() {
        final HistorySnapshot primary = available(1, 1, 0, List.of(), false, false);
        final HistoryEntry physicsEntry = new HistoryEntry(
                0,
                "SWING.PHYSICS",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("swing-phys-0")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "SWING.PHYSICS",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(new HistoryTarget("PHYSICS_SETTINGS", Optional.of("PhysHair1"), Optional.of("Hair"))),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("physicsSettings"),
                                Optional.of("HairOld"),
                                Optional.of("HairNew"),
                                context(HistoryEditContext.Kind.OBJECT))),
                        Optional.empty(),
                        Optional.empty()));
        final HistorySnapshot subSnapshot1 = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                1L,
                1L,
                1,
                List.of(physicsEntry),
                true,
                false,
                "swing-history-scope-1",
                "swing-history-manager-1");

        final FakeHistory fakeHistory = new FakeHistory(primary, List.of(subSnapshot1));
        final RecordingUiHost uiHost = new RecordingUiHost();
        final HistoryPanelService panelService = service(fakeHistory, uiHost, bundleLocalization("en"));

        assertEquals(
                Optional.of("Physics settings(PhysHair1)"),
                panelService.target(new HistoryTarget("PHYSICS_SETTINGS", Optional.of("PhysHair1"), Optional.empty())));
        assertEquals(Optional.of("physics settings"), panelService.property("physicsSettings"));
        assertEquals(Optional.of("scene blending settings"), panelService.property("sceneBlendingSettings"));
        assertTrue(panelService.property("textureIndex").isPresent());
        assertTrue(panelService.property("tableCell").isPresent());

        final PanelView view = panelService.render(primary, List.of(subSnapshot1));
        final String text = flatten(view);
        assertTrue(text.contains("Physics Editor (1)"), text);
        assertTrue(text.contains("Hair"), text);
        assertTrue(text.contains("physics settings"), text);
        assertFalse(text.contains("SWING.PHYSICS"), text);

        // Sub-editor rows are read-only and must not expose clickable moveTo toggles
        final List<PanelView.Toggle> renderedToggles = toggles(view);
        assertTrue(
                renderedToggles.stream().noneMatch(t -> t.actionId().startsWith("history.panel.move.")),
                "sub-editor rows must not expose moveTo actions: " + renderedToggles);

        // Fingerprinting detects sub-editor snapshot changes even when primary snapshot is unchanged
        final Registration registration = panelService.enable();
        try {
            assertEquals(1, uiHost.panels().size());
            final PanelView firstRendered = uiHost.panels().get(0).content();
            panelService.refreshNow();
            assertEquals(firstRendered, uiHost.panels().get(0).content(), "identical sub-editor state must keep view");

            final HistoryEntry physicsEntry2 = new HistoryEntry(
                    1,
                    "SWING.PHYSICS",
                    true,
                    Optional.empty(),
                    Optional.of(new HistoryEntryId("swing-phys-1")),
                    Optional.empty(),
                    physicsEntry.detail());
            final HistorySnapshot subSnapshot2 = new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    1L,
                    2L,
                    2,
                    List.of(physicsEntry, physicsEntry2),
                    true,
                    false,
                    "swing-history-scope-1",
                    "swing-history-manager-1");
            fakeHistory.pushSubEditors(List.of(subSnapshot2));
            panelService.refreshNow();
            assertFalse(
                    firstRendered.equals(uiHost.panels().get(0).content()),
                    "sub-editor snapshot change must trigger a panel re-render");
        } finally {
            registration.close();
        }
    }

    @Test
    void rendersSubEditorEntriesWithAppliedAndRedoableCursorStylingAndRemainsReadOnly() {
        final HistorySnapshot primary = available(1, 1, 0, List.of(), false, false);
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "SWING.PHYSICS",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PHYSICS_SETTINGS", Optional.of("PhysHair1"), Optional.of("Hair"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("physicsSettings"),
                        Optional.of("HairOld"),
                        Optional.of("HairNew"),
                        context(HistoryEditContext.Kind.OBJECT))),
                Optional.empty(),
                Optional.empty());
        final List<HistoryEntry> entries = List.of(
                new HistoryEntry(
                        0,
                        "SWING.PHYSICS",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("sub-0")),
                        Optional.empty(),
                        detail),
                new HistoryEntry(
                        1,
                        "SWING.PHYSICS",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("sub-1")),
                        Optional.empty(),
                        detail),
                new HistoryEntry(
                        2,
                        "SWING.PHYSICS",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("sub-2")),
                        Optional.empty(),
                        detail));
        final HistorySnapshot subAtCursor1 = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                1L,
                1L,
                1,
                entries,
                true,
                true,
                "swing-history-scope-1",
                "swing-history-manager-1");

        final FakeHistory fakeHistory = new FakeHistory(primary, List.of(subAtCursor1));
        final RecordingUiHost uiHost = new RecordingUiHost();
        final HistoryPanelService panelService = service(fakeHistory, uiHost, bundleLocalization("en"));

        final PanelView viewAt1 = panelService.render(primary, List.of(subAtCursor1));
        final PanelView.Column layout1 = (PanelView.Column) viewAt1;
        final PanelView.Scroll scroll1 = (PanelView.Scroll) layout1.children().get(2);
        final PanelView.Column rows1 = (PanelView.Column) scroll1.child();
        final List<PanelView.Text> subTexts1 = rows1.children().stream()
                .filter(PanelView.Text.class::isInstance)
                .map(PanelView.Text.class::cast)
                .filter(t -> !t.value().startsWith("Physics Editor"))
                .toList();
        assertEquals(3, subTexts1.size(), "expected 3 sub-editor entry rows: " + subTexts1);
        assertFalse(subTexts1.get(0).grayed(), "entry 0 (index < position 1) must be applied (not grayed)");
        assertTrue(subTexts1.get(1).grayed(), "entry 1 (index >= position 1) must be redoable (grayed)");
        assertTrue(subTexts1.get(2).grayed(), "entry 2 (index >= position 1) must be redoable (grayed)");
        assertTrue(toggles(viewAt1).isEmpty(), "sub-editor rows must stay read-only without moveTo toggles");

        // Moving sub-editor cursor to 2 updates entry 1 to applied and keeps entry 2 redoable
        final HistorySnapshot subAtCursor2 = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                1L,
                2L,
                2,
                entries,
                true,
                true,
                "swing-history-scope-1",
                "swing-history-manager-1");
        final PanelView viewAt2 = panelService.render(primary, List.of(subAtCursor2));
        final PanelView.Column layout2 = (PanelView.Column) viewAt2;
        final PanelView.Scroll scroll2 = (PanelView.Scroll) layout2.children().get(2);
        final PanelView.Column rows2 = (PanelView.Column) scroll2.child();
        final List<PanelView.Text> subTexts2 = rows2.children().stream()
                .filter(PanelView.Text.class::isInstance)
                .map(PanelView.Text.class::cast)
                .filter(t -> !t.value().startsWith("Physics Editor"))
                .toList();
        assertEquals(3, subTexts2.size());
        assertFalse(subTexts2.get(0).grayed(), "entry 0 must remain applied");
        assertFalse(subTexts2.get(1).grayed(), "entry 1 (index < position 2) must now be applied");
        assertTrue(subTexts2.get(2).grayed(), "entry 2 (index >= position 2) must remain redoable");
    }

    @Test
    void rendersHoistedNamelessTier2SubEditorEntriesWithValuesIconsAndDomainHeaders() {
        final HistorySnapshot primary = available(1, 1, 0, List.of(), false, false);

        // 1) Hoisted single-child Atlas resize edit (displayName = Optional.empty(), retains audit group)
        final HistoryEntryDetail atlasChild = new HistoryEntryDetail(
                "SWING.ATLAS_EDITOR",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ATLAS_CANVAS", Optional.empty(), Optional.empty())),
                List.of(HistoryChange.set(0, "atlasSize", "1024x1024", "2048x2048")),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail atlasHoisted = new HistoryEntryDetail(
                "SWING.ATLAS_EDITOR",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                atlasChild.targets(),
                atlasChild.changes(),
                Optional.of(new HistoryGroup(Optional.empty(), 1, List.of(atlasChild), false)),
                Optional.empty());
        final HistoryEntry atlasEntry = new HistoryEntry(
                0,
                "SWING.ATLAS_EDITOR",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("sub-atlas-0")),
                Optional.empty(),
                atlasHoisted);

        // 2) Unhoisted group with single proven nameless child (promotedChildLabel fallback path)
        final HistoryEntryDetail physChild = new HistoryEntryDetail(
                "SWING.PHYSICS",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PHYSICS_SETTINGS_SET", Optional.empty(), Optional.empty())),
                List.of(HistoryChange.set(0, "physicsSettingsSet", "count=1,fps=30", "count=2,fps=60")),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail physUnhoistedSingleProven = new HistoryEntryDetail(
                "SWING.PHYSICS",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 1, List.of(physChild), false)),
                Optional.empty());
        final HistoryEntry physEntry = new HistoryEntry(
                0,
                "SWING.PHYSICS",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("sub-phys-0")),
                Optional.empty(),
                physUnhoistedSingleProven);

        // 3) Movie Editor entry
        final HistoryEntryDetail movieDetail = new HistoryEntryDetail(
                "SWING.MOVIE_EDITOR",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("MOVIE_SCENE", Optional.empty(), Optional.empty())),
                List.of(HistoryChange.set(0, "sceneBounds", "0..100", "0..200")),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry movieEntry = new HistoryEntry(
                0,
                "SWING.MOVIE_EDITOR",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("sub-movie-0")),
                Optional.empty(),
                movieDetail);

        // 4) Icon-bearing sub-editor entry (bridged ArtMesh edit) preserves UiInlineLabel without Toggle
        final HistoryEntryDetail artMeshDetail = new HistoryEntryDetail(
                "SWING.BRIDGE",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("FaceMesh"))),
                List.of(HistoryChange.set(0, "opacity", "0.5", "1.0")),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry bridgedEntry = new HistoryEntry(
                0,
                "SWING.BRIDGE",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("sub-bridge-0")),
                Optional.empty(),
                artMeshDetail);

        final HistorySnapshot atlasSub = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                1L,
                1L,
                1,
                List.of(atlasEntry),
                true,
                false,
                "s-atlas",
                "m-atlas");
        final HistorySnapshot physSub = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE, 1L, 1L, 1, List.of(physEntry), true, false, "s-phys", "m-phys");
        final HistorySnapshot movieSub = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                1L,
                1L,
                1,
                List.of(movieEntry),
                true,
                false,
                "s-movie",
                "m-movie");
        final HistoryEntry physEntryAtIndex1 = new HistoryEntry(
                1,
                "SWING.PHYSICS",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("sub-phys-1")),
                Optional.empty(),
                physUnhoistedSingleProven);
        final HistorySnapshot mixedSub = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                1L,
                1L,
                2,
                List.of(atlasEntry, physEntryAtIndex1),
                true,
                false,
                "s-mixed",
                "m-mixed");
        final HistorySnapshot bridgedSub = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                1L,
                1L,
                1,
                List.of(bridgedEntry),
                true,
                false,
                "s-bridge",
                "m-bridge");

        // Verify English rendering
        final HistoryPanelService enService = service(
                new FakeHistory(primary, List.of(atlasSub, physSub, movieSub, mixedSub, bridgedSub)),
                new RecordingUiHost(),
                bundleLocalization("en"));
        final PanelView enView = enService.render(primary, List.of(atlasSub, physSub, movieSub, mixedSub, bridgedSub));
        final String enText = flatten(enView);
        assertTrue(enText.contains("Texture Atlas Editor (1)"), enText);
        assertTrue(enText.contains("Physics Editor (1)"), enText);
        assertTrue(enText.contains("Movie Editor (1)"), enText);
        assertTrue(enText.contains("Sub-editor History (2)"), enText);
        assertTrue(enText.contains("Sub-editor History (1)"), enText);
        assertTrue(
                enText.contains("Texture Atlas canvas") && enText.contains("1024x1024") && enText.contains("2048x2048"),
                enText);
        assertTrue(
                enText.contains("Physics settings set")
                        && enText.contains("count=1,fps=30")
                        && enText.contains("count=2,fps=60"),
                enText);
        assertFalse(enText.contains("Grouped edit"), enText);
        assertTrue(toggles(enView).isEmpty(), "sub-editor rows must remain read-only without Toggle");

        // Verify UiInlineLabel icon preservation on the ArtMesh sub-editor row
        final PanelView.Column enLayout = (PanelView.Column) enView;
        final PanelView.Scroll enScroll = (PanelView.Scroll) enLayout.children().get(2);
        final PanelView.Column enRows = (PanelView.Column) enScroll.child();
        final List<PanelView.Text> iconTexts = enRows.children().stream()
                .filter(PanelView.Text.class::isInstance)
                .map(PanelView.Text.class::cast)
                .filter(t -> t.inlineLabel() != null
                        && t.inlineLabel().runs().stream()
                                .anyMatch(r -> r instanceof UiInlineLabel.IconRun iconRun
                                        && iconRun.icon().icon() == CubismIcon.ART_MESH))
                .toList();
        assertEquals(1, iconTexts.size(), "icon-bearing sub-editor row must preserve UiInlineLabel");
        assertTrue(
                iconTexts.get(0).value().contains("FaceMesh"), iconTexts.get(0).value());

        // Verify Simplified Chinese rendering
        final HistoryPanelService zhService = service(
                new FakeHistory(primary, List.of(atlasSub, physSub, movieSub, mixedSub)),
                new RecordingUiHost(),
                bundleLocalization("zh_Hans"));
        final PanelView zhView = zhService.render(primary, List.of(atlasSub, physSub, movieSub, mixedSub));
        final String zhText = flatten(zhView);
        assertTrue(zhText.contains("纹理集编辑器 (1)"), zhText);
        assertTrue(zhText.contains("物理编辑器 (1)"), zhText);
        assertTrue(zhText.contains("影片编辑器 (1)"), zhText);
        assertTrue(zhText.contains("子编辑器历史 (2)"), zhText);
        assertTrue(zhText.contains("1024x1024") && zhText.contains("2048x2048"), zhText);
        assertFalse(zhText.contains("分组编辑"), zhText);
    }

    @ParameterizedTest(name = "{0}.{1} -> {2} / {3}")
    @CsvSource({
        "PHYSICS_SETTINGS, settings, Physics settings, settings",
        "MOTION_SYNC, settings, MotionSync, settings",
        "EFFECT_PARAMETER_GROUPS, controller, Effect parameter groups, controller",
        "DEFORM_PATH, binding, Deform Path, binding",
        "BLEND_SHAPE_BINDING, binding, BlendShape binding, binding",
        "BLEND_SHAPE_KEYFORM, keyform, BlendShape keyform, keyform",
        "ROTATE_3D, rotate3d, 3D rotation, 3D rotation",
        "ANIMATION_DOCUMENT, scenes, Animation document, scenes",
        "ANIMATION_SCENE, scene, Animation scene, scene",
        "ANIMATION_TRACK, track, Animation track, track",
        "ANIMATION_ATTRIBUTE, attribute, Animation attribute, attribute"
    })
    void rendersDomainTargetsAndPropertiesFrom1039WithoutGenericFallback(
            final String targetType,
            final String property,
            final String expectedTargetLabel,
            final String expectedPropertyLabel) {
        final HistoryEntryDetail namedDetail = new HistoryEntryDetail(
                "Raw host summary",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of("id-1"), Optional.of("ItemA"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.of("1"),
                        Optional.of("2"),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                        Optional.empty())),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry namedEntry = new HistoryEntry(
                0,
                "Raw host label",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("domain-1039-named-" + targetType)),
                Optional.empty(),
                namedDetail);
        final String namedLabel = toggles(renderWithBundle(available(1, 1, 1, List.of(namedEntry), true, false)))
                .get(0)
                .label();
        assertTrue(namedLabel.contains("ItemA"), "expected item name in: " + namedLabel);
        assertTrue(
                namedLabel.contains(expectedPropertyLabel),
                "expected property label '" + expectedPropertyLabel + "' in: " + namedLabel);
        assertFalse(namedLabel.contains("Model edit"), namedLabel);
        assertFalse(namedLabel.contains("Partial edit"), namedLabel);
        assertFalse(namedLabel.contains("Raw host"), namedLabel);

        final HistoryEntryDetail idOnlyDetail = new HistoryEntryDetail(
                "Raw host summary",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of("id-1"), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.of("1"),
                        Optional.of("2"),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                        Optional.empty())),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry idOnlyEntry = new HistoryEntry(
                0,
                "Raw host label",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("domain-1039-idonly-" + targetType)),
                Optional.empty(),
                idOnlyDetail);
        final String idOnlyLabel = toggles(renderWithBundle(available(1, 1, 1, List.of(idOnlyEntry), true, false)))
                .get(0)
                .label();
        assertTrue(
                idOnlyLabel.contains(expectedTargetLabel),
                "expected target label '" + expectedTargetLabel + "' in: " + idOnlyLabel);
        assertTrue(
                idOnlyLabel.contains(expectedPropertyLabel),
                "expected property label '" + expectedPropertyLabel + "' in: " + idOnlyLabel);
        assertFalse(idOnlyLabel.contains("Model edit"), idOnlyLabel);
        assertFalse(idOnlyLabel.contains("Partial edit"), idOnlyLabel);
        assertFalse(idOnlyLabel.contains("Raw host"), idOnlyLabel);
    }

    @ParameterizedTest(name = "{0} {1} ({2}) -> {3}")
    @CsvSource({
        "ADD, ATLAS_ITEM, atlasIndex, Texture Atlas item",
        "REMOVE, ATLAS_ITEM, atlasIndex, Texture Atlas item",
        "ADD, MOVIE_TRACK, trackIndex, Movie track",
        "REMOVE, MOVIE_TRACK, trackIndex, Movie track",
        "ADD, ART_PATH_BRUSH, brushGuid, ArtPath brush",
        "REMOVE, PARAM_CTRL_MARKER, value, Parameter control marker"
    })
    void rendersAddAndRemoveWithRecognizedPropertyForNamedAndIdOnlyTargets(
            final HistoryChange.Operation operation,
            final String targetType,
            final String property,
            final String expectedTargetLabel) {
        final HistoryEntryDetail namedDetail = new HistoryEntryDetail(
                "Raw host summary",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of("id-named"), Optional.of("NamedItem"))),
                List.of(new HistoryChange(
                        operation,
                        Optional.of(0),
                        Optional.of(property),
                        operation == HistoryChange.Operation.REMOVE ? Optional.of("2") : Optional.empty(),
                        operation == HistoryChange.Operation.ADD ? Optional.of("2") : Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                        Optional.empty())),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry namedEntry = new HistoryEntry(
                0,
                "Raw host label",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("named-" + operation + "-" + targetType)),
                Optional.empty(),
                namedDetail);
        final String namedLabel = toggles(renderWithBundle(available(1, 1, 1, List.of(namedEntry), true, false)))
                .get(0)
                .label();
        final String expectedRichAction = operation == HistoryChange.Operation.ADD ? "Add" : "Remove";
        assertTrue(
                namedLabel.contains(expectedRichAction),
                "expected action '" + expectedRichAction + "' in: " + namedLabel);
        assertTrue(namedLabel.contains("NamedItem"), "expected target name in: " + namedLabel);
        assertFalse(namedLabel.contains("Model edit"), namedLabel);

        final HistoryEntryDetail idOnlyDetail = new HistoryEntryDetail(
                "Raw host summary",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of("id-only"), Optional.empty())),
                List.of(new HistoryChange(
                        operation,
                        Optional.of(0),
                        Optional.of(property),
                        operation == HistoryChange.Operation.REMOVE ? Optional.of("2") : Optional.empty(),
                        operation == HistoryChange.Operation.ADD ? Optional.of("2") : Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                        Optional.empty())),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry idOnlyEntry = new HistoryEntry(
                0,
                "Raw host label",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("idonly-" + operation + "-" + targetType)),
                Optional.empty(),
                idOnlyDetail);
        final String idOnlyLabel = toggles(renderWithBundle(available(1, 1, 1, List.of(idOnlyEntry), true, false)))
                .get(0)
                .label();
        assertTrue(idOnlyLabel.contains(expectedTargetLabel), "expected target label in: " + idOnlyLabel);
        assertFalse(idOnlyLabel.contains("Model edit"), idOnlyLabel);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "SWING.ANIME, Animation Editor edit",
        "SWING.ATLAS_EDITOR, Texture Atlas Editor edit",
        "SWING.BRIDGE, Editor bridge edit",
        "SWING.COMPOUND, Compound action edit",
        "SWING.DESIGN_LAYER, Design Layer edit",
        "SWING.LEGACY_UI, Legacy UI edit",
        "SWING.MORPH_EDITOR, BlendShape Editor edit",
        "SWING.MOVIE_EDITOR, Movie Editor edit",
        "SWING.MOVIE_TRACK, Movie Track edit",
        "SWING.PHYSICS, Physics Editor edit",
        "SWING.SCENE_BLENDING, Scene Blending edit",
        "SWING.SWING_CORE, Editor core edit",
        "SWING.SWING_UI, Editor UI edit",
        "SWING.TEMPLATE, Template edit",
        "SWING.UNKNOWN, Sub-editor edit"
    })
    void rendersSwingTier1ProjectedHeadlinesWithDomainName(
            final String swingTargetType, final String expectedHeadline) {
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Raw swing summary",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(swingTargetType, Optional.of(swingTargetType), Optional.empty())),
                List.of(),
                Optional.empty(),
                Optional.of("history.swing.tier1-projected"));
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Raw swing label",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("swing-tier1-" + swingTargetType)),
                Optional.empty(),
                detail);
        final String label = toggles(renderWithBundle(available(1, 1, 1, List.of(entry), true, false)))
                .get(0)
                .label();
        assertTrue(label.startsWith(expectedHeadline), "expected '" + expectedHeadline + "' in: " + label);
        assertFalse(label.contains("Raw swing"), label);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "history.detail.add-remove-polymorphic-fallback, Item added or removed",
        "history.detail.add-remove-shape-invalid, Add/remove edit (incomplete)",
        "history.detail.brush-add-remove-shape-invalid, ArtPath brush edit (incomplete)",
        "history.detail.extension-add-remove-shape-invalid, Extension edit (incomplete)",
        "history.detail.morph-target-shape-invalid, BlendShape edit (incomplete)",
        "history.detail.param-ctrl-shape-invalid, Parameter control edit (incomplete)",
        "history.detail.native-target-unavailable, Edit (target unavailable)",
        "history.detail.lambda-undo-opaque, Editor callback action",
        "history.detail.local-simple-undo-opaque, Local editor action",
        "history.detail.custom-empty-undo, Custom editor action",
        "history.detail.undoable-base-fallback, Generic undo action",
        "history.swing.compound-partial, Grouped sub-editor edit",
        "history.swing.depth-or-node-limit, Complex sub-editor edit",
        "history.swing.decoder-failed, Sub-editor edit (unavailable)",
        "history.swing.atlas.item-partial, Texture Atlas item edit (partial)",
        "history.swing.atlas.layer-order-partial, Texture Atlas layer reorder (partial)",
        "history.swing.atlas.resize-partial, Texture Atlas resize (partial)",
        "history.swing.atlas.tab-partial, Texture Atlas tab switch (partial)",
        "history.swing.movie.attr-partial, Movie attribute edit (partial)",
        "history.swing.movie.bounds-partial, Movie track bounds edit (partial)",
        "history.swing.movie.duration-partial, Movie track duration edit (partial)",
        "history.swing.movie.marker-partial, Movie track marker edit (partial)",
        "history.swing.movie.membership-partial, Movie track add/remove (partial)",
        "history.swing.movie.rename-partial, Movie track rename (partial)",
        "history.swing.movie.start-partial, Movie track move (partial)",
        "history.swing.physics.preset-partial, Physics preset edit (partial)",
        "history.swing.physics.settings-partial, Physics settings edit (partial)",
        "history.swing.physics.settings-set-partial, Physics settings set edit (partial)",
        "history.swing.scene-blending.settings-partial, Scene Blending settings edit (partial)",
        "history.swing.template.transform-partial, Template transform edit (partial)"
    })
    void renders1046And1047DegradationCodesToLocalizedHeadlines(
            final String degradationCode, final String expectedHeadline) {
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Raw host summary",
                HistoryAction.DetailLevel.LABEL_ONLY,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.empty(),
                Optional.of(degradationCode));
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Raw host label",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("degradation-" + degradationCode)),
                Optional.empty(),
                detail);
        final String label = toggles(renderWithBundle(available(1, 1, 1, List.of(entry), true, false)))
                .get(0)
                .label();
        assertTrue(label.startsWith(expectedHeadline), "expected '" + expectedHeadline + "' in: " + label);
        assertFalse(label.contains("Raw host"), label);
    }

    @Test
    void rendersBridgedEntriesWithJapaneseHostLabelsUsingLocalizedVocabularyOnly() {
        final String japaneseHostLabel = "\u4e0d\u900f\u660e\u5ea6\u3092\u5909\u66f4";
        final HistoryEntryDetail nativeArtMeshDetail = new HistoryEntryDetail(
                japaneseHostLabel,
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("ArtMesh_Eye"), Optional.of("Eye"))),
                List.of(HistoryChange.set(0, "opacity", "1.0", "0.5")),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry bridgedNativeEntry = new HistoryEntry(
                0,
                japaneseHostLabel,
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("bridge-native-jp")),
                Optional.empty(),
                nativeArtMeshDetail);

        final HistoryEntryDetail tier1BridgeDetail = new HistoryEntryDetail(
                japaneseHostLabel,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("SWING.BRIDGE", Optional.empty(), Optional.empty())),
                List.of(),
                Optional.empty(),
                Optional.of("history.swing.tier1-projected"));
        final HistoryEntry bridgedFallbackEntry = new HistoryEntry(
                1,
                japaneseHostLabel,
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("bridge-tier1-jp")),
                Optional.empty(),
                tier1BridgeDetail);

        final HistorySnapshot snapshot =
                available(1, 2, 2, List.of(bridgedNativeEntry, bridgedFallbackEntry), true, false);
        final HistoryPanelService panelService =
                service(new FakeHistory(snapshot), new RecordingUiHost(), bundleLocalization("messages"));
        final List<PanelView.Toggle> rows = toggles(panelService.render(snapshot));

        assertEquals(2, rows.size());
        assertEquals(
                "Artmesh icon Eye Set opacity (1.0 \u2192 0.5)", rows.get(0).label());
        assertFalse(rows.get(0).label().contains(japaneseHostLabel), rows.get(0).label());
        assertFalse(panelService.entryActionLabel(bridgedNativeEntry).contains(japaneseHostLabel));

        assertTrue(
                rows.get(1).label().startsWith("Editor bridge edit"),
                "expected localized bridge headline in: " + rows.get(1).label());
        assertFalse(rows.get(1).label().contains(japaneseHostLabel), rows.get(1).label());
        assertFalse(panelService.entryActionLabel(bridgedFallbackEntry).contains(japaneseHostLabel));
    }

    @Test
    void namedPartialMultiChangeRowRetainsSemanticActionInsteadOfDegradingToFallback() {
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Raw host partial label",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("ArtMesh1"), Optional.of("HairMesh"))),
                List.of(HistoryChange.set(0, "opacity", "0.2", "0.8"), HistoryChange.set(0, "drawOrder", "100", "200")),
                Optional.empty(),
                Optional.of("history.capture.before-unavailable"));
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Raw host partial label",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("named-partial-multi")),
                Optional.empty(),
                detail);
        final HistorySnapshot snapshot = available(1, 1, 1, List.of(entry), true, false);
        final PanelView.Toggle row = toggles(renderWithBundle(snapshot)).get(0);

        assertTrue(row.label().contains("HairMesh"), row.label());
        assertTrue(row.label().contains("Set opacity"), row.label());
        assertTrue(row.label().endsWith(" +1"), row.label());
        assertFalse(row.label().contains("Partial edit"), row.label());
        assertFalse(row.label().contains("Raw host partial label"), row.label());
    }

    @Test
    void groupedMultiTargetLabelRendersNonIconDeclaredTargetsWithoutDegradingToGroupedEdit() {
        final HistoryEntryDetail childA = new HistoryEntryDetail(
                "Param A",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.of("Angle X"))),
                List.of(HistoryChange.set(0, "value", "0", "15")),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail childB = new HistoryEntryDetail(
                "Param B",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PARAMETER", Optional.of("ParamAngleY"), Optional.of("Angle Y"))),
                List.of(HistoryChange.set(0, "value", "0", "-10")),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail group = new HistoryEntryDetail(
                "Raw group",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(childA, childB), false)),
                Optional.empty());
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Raw group",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("group-params")),
                Optional.empty(),
                group);
        final HistorySnapshot snapshot = available(1, 1, 1, List.of(entry), true, false);
        final PanelView.Toggle row = toggles(renderWithBundle(snapshot)).get(0);

        assertNotNull(row.inlineLabel(), "non-icon multi-target group should produce UiInlineLabel");
        assertEquals("Angle X, Angle Y Set value", row.label());
        assertFalse(row.label().contains("0 \u2192 15"), row.label());
        assertFalse(row.label().contains("Grouped edit"), row.label());
    }

    @Test
    void subEditorHeaderResolvesNativeSubEditorDomainsDeclaratively() {
        final HistoryEntry motionSyncEntry = new HistoryEntry(
                0,
                "MotionSync",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("ms-0")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "MotionSync",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(new HistoryTarget("MOTION_SYNC", Optional.of("ms-1"), Optional.of("LipSync"))),
                        List.of(HistoryChange.set(0, "settings", "1", "2")),
                        Optional.empty(),
                        Optional.empty()));
        final HistoryEntry animationEntry = new HistoryEntry(
                0,
                "Animation",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("anim-0")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Animation",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(new HistoryTarget("ANIMATION_TRACK", Optional.of("t-1"), Optional.of("Idle"))),
                        List.of(HistoryChange.set(0, "trackName", "A", "B")),
                        Optional.empty(),
                        Optional.empty()));
        final HistoryEntry blendShapeEntry = new HistoryEntry(
                0,
                "BlendShape",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("bs-0")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "BlendShape",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(new HistoryTarget("BLEND_SHAPE_KEYFORM", Optional.of("bs-1"), Optional.of("Smile"))),
                        List.of(HistoryChange.set(0, "keyValue", "0", "1")),
                        Optional.empty(),
                        Optional.empty()));

        final HistorySnapshot main = available(1, 1, 0, List.of(), false, false);
        final HistorySnapshot msSub = available(2, 1, 1, List.of(motionSyncEntry), true, false);
        final HistorySnapshot animSub = available(3, 1, 1, List.of(animationEntry), true, false);
        final HistorySnapshot bsSub = available(4, 1, 1, List.of(blendShapeEntry), true, false);

        final HistoryPanelService panelService = service(
                new FakeHistory(main, List.of(msSub, animSub, bsSub)),
                new RecordingUiHost(),
                bundleLocalization("messages"));
        final String rendered = flatten(panelService.render(main, List.of(msSub, animSub, bsSub)));

        assertTrue(rendered.contains("MotionSync (1)"), rendered);
        assertTrue(rendered.contains("Animation Editor (1)"), rendered);
        assertTrue(rendered.contains("BlendShape Editor (1)"), rendered);
        assertFalse(rendered.contains("Sub-editor History (1)"), rendered);
    }

    @Test
    void structuredValueTokensLocalizeRecursivelyAndFallbackGracefullyOnLongValues() {
        final String nestedValue = dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                "SUMMARY_LIST",
                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "AUTO_YURE_SYNC", dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true)),
                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("IMAGE_SIZE", "64", "32"),
                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "REVERSED",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("ITEM_COUNT", "3")));
        final HistoryEntry tokenEntry = new HistoryEntry(
                0,
                "Token edit",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("tok-0")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Token edit",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(new HistoryTarget("AUTO_YURE", Optional.of("ay-1"), Optional.of("HairSway"))),
                        List.of(HistoryChange.set(
                                0,
                                "autoYureConfig",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false),
                                nestedValue)),
                        Optional.empty(),
                        Optional.empty()));
        final String longName = "M".repeat(250);
        final String longBefore = "a".repeat(250);
        final String longAfter = "b".repeat(250);
        final List<HistoryParameterCoordinate> manyCoordinates = new ArrayList<>();
        for (int i = 0; i < 18; i++) {
            manyCoordinates.add(new HistoryParameterCoordinate(
                    new HistoryTarget("PARAMETER", Optional.of("P" + i), Optional.of("P".repeat(240))), "10"));
        }
        final HistoryEditContext longKeyform =
                new HistoryEditContext(HistoryEditContext.Kind.KEYFORM, Optional.of("kf-1"), manyCoordinates);
        final HistoryEntry overflowEntry = new HistoryEntry(
                1,
                "Overflow edit",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("ovr-1")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Overflow edit",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(new HistoryTarget("ART_MESH", Optional.of("m-1"), Optional.of(longName))),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("opacity"),
                                Optional.of(longBefore),
                                Optional.of(longAfter),
                                longKeyform)),
                        Optional.empty(),
                        Optional.empty()));

        final HistorySnapshot snapshot = available(1, 2, 2, List.of(tokenEntry, overflowEntry), true, false);
        final List<PanelView.Toggle> rows = toggles(renderWithBundle(snapshot));

        assertEquals(
                "HairSway Set Auto Sway Settings (No \u2192 Sync: Yes, Image (64\u00d732), Reversed (3 items))",
                rows.get(0).label());
        assertFalse(rows.get(0).label().contains("@hv:"), rows.get(0).label());

        assertNotNull(rows.get(1).inlineLabel(), "overflowing value must fall back gracefully to concise rich label");
        assertEquals("Artmesh icon " + longName + " Set opacity", rows.get(1).label());
    }

    @Test
    void standardizedDecoderValueTokensLocalizeAcrossAllFiveLocalesWithoutEnglishDebugLeaks() {
        final String unknown = dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("UNKNOWN");
        final List<HistoryEntry> entries = List.of(
                tokenEntry(
                        0,
                        "EDITABLE_MESH",
                        "mesh-1",
                        "meshGeometry",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "SUMMARY_LIST",
                                List.of(
                                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                                "MESH_POINT_COUNT", "4"),
                                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                                "DOMAIN_POINTS",
                                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                                        "ITEM_COUNT", "4")),
                                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                                "MESH_EDGES",
                                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                                        "ITEM_COUNT", "2")),
                                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                                "MESH_DELAUNAY",
                                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(
                                                        false)))),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "SUMMARY_LIST",
                                List.of(
                                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                                "MESH_TARGET_MESHES",
                                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                                        "ENTRY_COUNT", "2")),
                                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                                "MESH_STROKED_PATHS",
                                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                                        "ITEM_COUNT", "3")),
                                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                                "MESH_MERGED_PATH",
                                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true)),
                                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                                "MESH_WEIGHT_INFO",
                                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(
                                                        true))))),
                tokenEntry(
                        1,
                        "ART_MESH",
                        "m-topo",
                        "meshTopology",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("MESH_TOPOLOGY", "2", "1"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("MESH_TOPOLOGY", "3", "2")),
                tokenEntry(
                        2,
                        "TRACK",
                        "t-fa",
                        "formAnimation",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "FORM_ANIMATION_ALL_FRAMES", "1", "2", "0", "0"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "FORM_ANIMATION_ALL_FRAMES", "1", "3", "1", "2")),
                tokenEntry(
                        3,
                        "ART_MESH",
                        "m-pts",
                        "vertexPositions",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("POINTS_COUNT", "4"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("POINTS_CHANGED", "5", "2")),
                tokenEntry(
                        4,
                        "MOVIE_TRACK",
                        "mt-1",
                        "movieBounds",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "MOVIE_TRACK_BOUNDS", "0", "0", "120"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "MOVIE_TRACK_BOUNDS", "10", "5", "100")),
                tokenEntry(
                        5,
                        "PHYSICS_PRESET",
                        "pp-1",
                        "physicsPreset",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "PHYSICS_PRESET_SUMMARY", "1", unknown, "2"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "PHYSICS_SETTINGS_SET_SUMMARY", "3", unknown)),
                tokenEntry(
                        6,
                        "SCENE_BLENDING_SETTINGS",
                        "sb-1",
                        "sceneBlendingSettings",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "SCENE_BLENDING_SETTINGS_SUMMARY", "1", unknown),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "SCENE_BLENDING_SETTINGS_SUMMARY", "2", "4")),
                tokenEntry(
                        7,
                        "LEGACY_UI_EDIT",
                        "lu-1",
                        "legacyUiState",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("PARAM_COUNT", "1"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "PAINT_GRADIENT", "rgba(0,1,0,1)", "rgba(0,0,1,1)")),
                tokenEntry(
                        8,
                        "LEGACY_UI_EDIT",
                        "lu-2",
                        "legacyUiState",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("PAINT_NAMED", "Custom"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("PAINT_GENERIC")),
                tokenEntry(
                        9,
                        "LEGACY_UI_EDIT",
                        "lu-3",
                        "legacyUiState",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("OPACITY_VALUE", "0.75"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "STROKE_OPACITY_VALUE", "0.5")),
                tokenEntry(
                        10,
                        "LEGACY_UI_EDIT",
                        "lu-4",
                        "legacyUiState",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("POINT_WEIGHT", "1.5"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "NAMED_POINT_WEIGHT", "Draw_1", "2.5")),
                tokenEntry(
                        11,
                        "ANIME_SCENE",
                        "as-1",
                        "sceneFade",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "MOVIE_SCENE_FADE", "0", "250"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "MOVIE_SCENE_FADE", "150", "500")));

        final HistorySnapshot snapshot = available(10, entries.size(), entries.size(), entries, true, false);
        final List<String> debugLeaks = List.of(
                "@hv:",
                "pointCount=",
                "vertices=",
                "triangles=",
                "globalTargets=",
                "points=",
                "changed=",
                "start=",
                "offset=",
                "duration=",
                "model=",
                "input=",
                "output=",
                "count=",
                "fps=",
                "playlists=",
                "sceneGroups=",
                "params[",
                "gradient(",
                "paint[",
                "opacity=",
                "strokeOpacity=",
                "point(w=",
                "(w=",
                "size=",
                "len=");
        for (final String bundle : List.of("en", "zh_Hans", "zh_Hant", "ja", "ko")) {
            final var localization = bundleLocalization(bundle);
            final List<PanelView.Toggle> rows =
                    toggles(service(new FakeHistory(snapshot), new RecordingUiHost(), localization)
                            .render(snapshot));
            assertEquals(entries.size(), rows.size(), bundle);
            final String unknownText = localization.text("history.value.unknown");
            for (final PanelView.Toggle row : rows) {
                final String label = row.label();
                for (final String leak : debugLeaks) {
                    assertFalse(label.contains(leak), bundle + " leaked '" + leak + "' in: " + label);
                }
            }
            assertTrue(
                    rows.get(5).label().contains(unknownText),
                    bundle + ": " + rows.get(5).label());
            assertTrue(
                    rows.get(6).label().contains(unknownText),
                    bundle + ": " + rows.get(6).label());
            assertFalse(
                    rows.get(5).label().contains("?"),
                    bundle + ": " + rows.get(5).label());
            assertFalse(
                    rows.get(6).label().contains("?"),
                    bundle + ": " + rows.get(6).label());
        }
    }

    @Test
    void localizesEncodedValueTokensInTargetDisplayNamesAcrossAllFiveLocales() {
        final String unknown = dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("UNKNOWN");
        final String beforeSummary = dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                "PHYSICS_PRESET_SUMMARY", "1", unknown, "2");
        final String afterSummary = dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                "PHYSICS_PRESET_SUMMARY", "2", "3", unknown);
        final String secondSummary = dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                "PHYSICS_PRESET_SUMMARY", unknown, "4", "5");

        final HistoryTarget primaryTarget =
                new HistoryTarget("PHYSICS_PRESET", Optional.empty(), Optional.of(afterSummary));
        final HistoryTarget unnamedTarget = new HistoryTarget("PHYSICS_PRESET", Optional.empty(), Optional.empty());
        final HistoryTarget secondTarget =
                new HistoryTarget("PHYSICS_PRESET", Optional.empty(), Optional.of(secondSummary));

        // Matches SwingPhysicsUndoDecoder.decodePresetEdit single-target FULL shape (richInlineLabel path).
        final HistoryEntry singleTargetPreset = new HistoryEntry(
                0,
                "Physics Preset Edit",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("physics-preset-single")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Physics Preset Edit",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(primaryTarget),
                        List.of(HistoryChange.set(0, "physicsPreset", beforeSummary, afterSummary)),
                        Optional.empty(),
                        Optional.empty()));

        // Grouped multi-target edit (groupedMultiTargetLabel -> targetNames path) with an unnamed target edge case.
        final HistoryEntryDetail groupedChildOne = new HistoryEntryDetail(
                "Physics Preset Child 1",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(primaryTarget, unnamedTarget),
                List.of(HistoryChange.set(0, "physicsPreset", beforeSummary, afterSummary)),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail groupedChildTwo = new HistoryEntryDetail(
                "Physics Preset Child 2",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(secondTarget),
                List.of(HistoryChange.set(0, "physicsPreset", beforeSummary, secondSummary)),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry groupedMultiTargetPreset = new HistoryEntry(
                1,
                "Grouped Physics Preset Edit",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("physics-preset-grouped")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Grouped Physics Preset Edit",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.of(new HistoryGroup(
                                Optional.empty(), 2, List.of(groupedChildOne, groupedChildTwo), false)),
                        Optional.empty()));

        // Fallback partial row without direct changes (rowPresentation -> targetNames path).
        final HistoryEntry fallbackMultiTargetPreset = new HistoryEntry(
                2,
                "Partial Physics Preset Edit",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("physics-preset-fallback")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Partial Physics Preset Edit",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(primaryTarget, unnamedTarget, secondTarget),
                        List.of(),
                        Optional.empty(),
                        Optional.of("history.swing.physics.preset-partial")));

        final List<HistoryEntry> entries =
                List.of(singleTargetPreset, groupedMultiTargetPreset, fallbackMultiTargetPreset);
        final HistorySnapshot snapshot = available(2, entries.size(), entries.size(), entries, true, false);
        final List<String> debugLeaks = List.of("@hv:", "model=", "input=", "output=", "count=", "fps=");

        for (final String bundle : List.of("en", "zh_Hans", "zh_Hant", "ja", "ko")) {
            final var localization = bundleLocalization(bundle);
            final List<PanelView.Toggle> rows =
                    toggles(service(new FakeHistory(snapshot), new RecordingUiHost(), localization)
                            .render(snapshot));
            assertEquals(entries.size(), rows.size(), bundle);
            final String unknownText = localization.text("history.value.unknown");
            final String expectedAfter =
                    localization.format("history.value.physics.preset-summary", "2", "3", unknownText);
            final String expectedSecond =
                    localization.format("history.value.physics.preset-summary", unknownText, "4", "5");
            final String expectedJoined = expectedAfter + ", " + expectedSecond;

            for (final PanelView.Toggle row : rows) {
                final String label = row.label();
                for (final String leak : debugLeaks) {
                    assertFalse(label.contains(leak), bundle + " leaked '" + leak + "' in: " + label);
                }
                assertFalse(label.contains("?"), bundle + " leaked '?' in: " + label);
            }

            assertNotNull(rows.get(0).inlineLabel(), bundle + " single-target row should use richInlineLabel");
            assertTrue(
                    rows.get(0).label().contains(expectedAfter),
                    bundle + " single-target row missing localized displayName: "
                            + rows.get(0).label());
            assertTrue(
                    rows.get(1).label().contains(expectedJoined),
                    bundle + " grouped multi-target row missing localized targetNames: "
                            + rows.get(1).label());
            assertTrue(
                    rows.get(2).label().contains(expectedJoined),
                    bundle + " fallback multi-target row missing localized targetNames: "
                            + rows.get(2).label());
        }
    }

    private static HistoryEntry tokenEntry(
            final int index,
            final String targetType,
            final String targetId,
            final String property,
            final String before,
            final String after) {
        return new HistoryEntry(
                index,
                "Token edit " + index,
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("std-tok-" + index)),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Token edit " + index,
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of(targetId))),
                        List.of(HistoryChange.set(0, property, before, after)),
                        Optional.empty(),
                        Optional.empty()));
    }

    @Test
    void rendersUnnamedSetWithoutAfterForBeforeOnlyPlainAndEncodedValuesAndBothEmpty() {
        final HistoryTarget unnamedMesh = new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.empty());
        final HistoryTarget unnamedDoc = new HistoryTarget("DOCUMENT", Optional.empty(), Optional.empty());
        final HistoryEditContext objectContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        final HistoryEditContext defaultFormContext =
                new HistoryEditContext(HistoryEditContext.Kind.DEFAULT_FORM, Optional.empty(), List.of());
        final HistoryEditContext keyformContext = new HistoryEditContext(
                HistoryEditContext.Kind.KEYFORM,
                Optional.of("kf-1"),
                List.of(new HistoryParameterCoordinate(
                        new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.of("Angle X")), "10")));

        final HistoryEntry beforeOnlyPlain = new HistoryEntry(
                0,
                "Before-only plain",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("set-before-plain")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Before-only plain",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(unnamedMesh),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("opacity"),
                                Optional.of("0.5"),
                                Optional.empty(),
                                keyformContext)),
                        Optional.empty(),
                        Optional.of("history.detail.post-state-unavailable")));

        final HistoryEntry beforeOnlyEncoded = new HistoryEntry(
                0,
                "Before-only token",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("set-before-token")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Before-only token",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(unnamedMesh),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("autoYureConfig"),
                                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false)),
                                Optional.empty(),
                                objectContext)),
                        Optional.empty(),
                        Optional.of("history.detail.post-state-unavailable")));

        final HistoryEntry bothEmpty = new HistoryEntry(
                1,
                "Both empty",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("set-both-empty")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Both empty",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(unnamedDoc),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("selection"),
                                Optional.empty(),
                                Optional.empty(),
                                defaultFormContext)),
                        Optional.empty(),
                        Optional.of("history.detail.post-state-unavailable")));

        final HistorySnapshot fakeSnapshot = available(1, 2, 2, List.of(beforeOnlyPlain, bothEmpty), true, false);
        final List<PanelView.Toggle> fakeRows = toggles(render(fakeSnapshot));

        assertEquals(
                "Artmesh icon Artmesh(mesh-1) at keyform [Angle X=10] opacity changed from 0.5 · 1 affected",
                fakeRows.get(0).label());
        assertEquals(
                "Document default shape selection changed · 1 affected",
                fakeRows.get(1).label());

        final HistorySnapshot bundleSnapshot = available(1, 2, 2, List.of(beforeOnlyEncoded, bothEmpty), true, false);
        final List<PanelView.Toggle> bundleRows = toggles(renderWithBundle(bundleSnapshot));

        assertEquals(
                "Artmesh icon Artmesh(mesh-1) Auto Sway Settings changed from No · 1 affected",
                bundleRows.get(0).label());
        assertFalse(
                bundleRows.get(0).label().contains("@hv:"), bundleRows.get(0).label());
        assertTrue(
                bundleRows.get(1).label().contains("selection changed"),
                bundleRows.get(1).label());
        assertFalse(
                bundleRows.get(1).label().contains("Edit (state unavailable)"),
                bundleRows.get(1).label());
    }

    @Test
    void unnamedSetWithoutAfterFallsBackSafelyWhenPropertyOrContextIsMissing() {
        final HistoryTarget unnamedMesh = new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.empty());
        final HistoryEditContext objectContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        final HistoryEditContext unknownContext =
                new HistoryEditContext(HistoryEditContext.Kind.UNKNOWN, Optional.empty(), List.of());
        final HistoryEditContext emptyKeyformContext =
                new HistoryEditContext(HistoryEditContext.Kind.KEYFORM, Optional.of("kf-empty"), List.of());

        final HistoryEntry missingProperty = new HistoryEntry(
                0,
                "Missing property",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("fb-missing-prop")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Missing property",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(unnamedMesh),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.empty(),
                                Optional.of("0.5"),
                                Optional.empty(),
                                objectContext)),
                        Optional.empty(),
                        Optional.of("history.detail.post-state-unavailable")));

        final HistoryEntry unknownProperty = new HistoryEntry(
                1,
                "Unknown property",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("fb-unknown-prop")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Unknown property",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(unnamedMesh),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("unregisteredPropertyName"),
                                Optional.of("0.5"),
                                Optional.empty(),
                                objectContext)),
                        Optional.empty(),
                        Optional.of("history.detail.post-state-unavailable")));

        final HistoryEntry unknownContextEntry = new HistoryEntry(
                2,
                "Unknown context",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("fb-unknown-ctx")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Unknown context",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(unnamedMesh),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("opacity"),
                                Optional.of("0.5"),
                                Optional.empty(),
                                unknownContext)),
                        Optional.empty(),
                        Optional.of("history.detail.post-state-unavailable")));

        final HistoryEntry emptyKeyformEntry = new HistoryEntry(
                3,
                "Empty keyform",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("fb-empty-kf")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Empty keyform",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(unnamedMesh),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("opacity"),
                                Optional.empty(),
                                Optional.empty(),
                                emptyKeyformContext)),
                        Optional.empty(),
                        Optional.of("history.detail.post-state-unavailable")));

        final HistorySnapshot snapshot = available(
                1,
                4,
                4,
                List.of(missingProperty, unknownProperty, unknownContextEntry, emptyKeyformEntry),
                true,
                false);
        final List<PanelView.Toggle> rows = toggles(renderWithBundle(snapshot));

        for (final PanelView.Toggle row : rows) {
            assertEquals("Artmesh icon Edit (state unavailable) · 1 affected", row.label());
        }
    }

    private static PanelView renderWithBundle(final HistorySnapshot snapshot) {
        return service(new FakeHistory(snapshot), new RecordingUiHost(), bundleLocalization("messages"))
                .render(snapshot);
    }

    private static boolean hasButton(final PanelView view, final String id) {
        if (view instanceof PanelView.Button button) {
            return button.id().equals(id);
        }
        if (view instanceof PanelView.Column column) {
            return column.children().stream().anyMatch(child -> hasButton(child, id));
        }
        if (view instanceof PanelView.Row row) {
            return row.children().stream().anyMatch(child -> hasButton(child, id));
        }
        if (view instanceof PanelView.Scroll scroll) {
            return hasButton(scroll.child(), id);
        }
        return false;
    }

    private static boolean hasCollapsibleSection(final PanelView view) {
        if (view instanceof PanelView.CollapsibleSection) return true;
        if (view instanceof PanelView.Scroll scroll) return hasCollapsibleSection(scroll.child());
        if (view instanceof PanelView.Column column) {
            return column.children().stream().anyMatch(HistoryPanelServiceTest::hasCollapsibleSection);
        }
        if (view instanceof PanelView.Row row) {
            return row.children().stream().anyMatch(HistoryPanelServiceTest::hasCollapsibleSection);
        }
        return false;
    }

    @Test
    void rowPresentationCacheReusesInlineLabelsAcrossCursorMovesAndToggleIdRoundTrips() {
        final HistoryEntry first = richEntry(
                0,
                "cached-0",
                "ART_MESH",
                "Face",
                HistoryChange.Operation.SET,
                Optional.of("multiplyColor"),
                HistoryEditContext.Kind.OBJECT);
        final HistoryEntry second = richEntry(
                1,
                "cached-1",
                "ART_MESH",
                "Hair",
                HistoryChange.Operation.SET,
                Optional.of("multiplyColor"),
                HistoryEditContext.Kind.OBJECT);
        final HistorySnapshot atTwo = available(1, 1, 2, List.of(first, second), true, false);
        final HistorySnapshot atOne = available(1, 2, 1, List.of(first, second), true, true);
        final FakeHistory history = new FakeHistory(atTwo);
        final RecordingUiHost uiHost = new RecordingUiHost();
        final HistoryPanelService svc = service(history, uiHost);

        final List<PanelView.Toggle> firstRender = toggles(svc.render(atTwo));
        final List<PanelView.Toggle> secondRender = toggles(svc.render(atOne));

        assertSame(
                firstRender.get(0).inlineLabel(),
                secondRender.get(0).inlineLabel(),
                "unchanged entry must reuse cached RowPresentation inline label");
        assertSame(
                firstRender.get(1).inlineLabel(),
                secondRender.get(1).inlineLabel(),
                "cursor move must reuse cached RowPresentation inline label");
        assertTrue(firstRender.get(1).selected());
        assertFalse(secondRender.get(1).selected());
        assertTrue(secondRender.get(1).grayed());
        assertEquals(
                Optional.of("cached-0"),
                HistoryPanelService.decodeToggleEntryId(firstRender.get(0).id()));
        assertEquals(Optional.empty(), HistoryPanelService.decodeToggleEntryId("history.entry.toggle.unavailable.0"));
        assertEquals(Optional.empty(), HistoryPanelService.decodeToggleEntryId("other.id"));
    }

    @Test
    void partialMorphKeyformWithoutCoordinatesFallsBackWhileFullMorphKeyformRendersContext() {
        final HistoryTarget namedMesh = new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("Face"));
        final HistoryEditContext incompleteMorph =
                new HistoryEditContext(HistoryEditContext.Kind.MORPH_KEYFORM, Optional.of("morph-empty"), List.of());
        final HistoryEditContext completeMorph = new HistoryEditContext(
                HistoryEditContext.Kind.MORPH_KEYFORM,
                Optional.of("morph-1"),
                List.of(new HistoryParameterCoordinate(
                        new HistoryTarget("PARAMETER", Optional.of("ParamBlend"), Optional.of("Blend")), "1.0")));

        final HistoryEntry partialEntry = new HistoryEntry(
                0,
                "Partial morph edit",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("morph-partial")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Partial morph edit",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(namedMesh),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("opacity"),
                                Optional.of("1.0"),
                                Optional.of("0.5"),
                                incompleteMorph)),
                        Optional.empty(),
                        Optional.of("history.keyform-coordinates-incomplete")));
        final HistoryEntry fullEntry = new HistoryEntry(
                1,
                "Full morph edit",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("morph-full")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Full morph edit",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(namedMesh),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("opacity"),
                                Optional.of("1.0"),
                                Optional.of("0.5"),
                                completeMorph)),
                        Optional.empty(),
                        Optional.empty()));

        final PanelView view = render(available(1, 2, 2, List.of(partialEntry, fullEntry), true, false));
        final List<PanelView.Toggle> rows = toggles(view);
        assertEquals(2, rows.size());
        assertTrue(
                rows.get(0).label().contains("history.entry.fallback.keyform-coordinates-incomplete"),
                rows.get(0).label());
        assertFalse(rows.get(0).label().contains("1.0"), rows.get(0).label());
        assertTrue(rows.get(1).label().contains("Blend=1.0"), rows.get(1).label());
    }

    @Test
    void namedBeforeOnlySetRendersLocalizedBeforeValueAndPreservesContext() {
        final HistoryTarget namedMesh = new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("Face"));
        final HistoryEditContext objectContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        final HistoryEditContext keyformContext = new HistoryEditContext(
                HistoryEditContext.Kind.KEYFORM,
                Optional.of("kf-1"),
                List.of(new HistoryParameterCoordinate(
                        new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.of("Angle X")), "10")));

        final HistoryEntry plainBeforeOnly = new HistoryEntry(
                0,
                "Before-only plain",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("named-set-before-plain")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Before-only plain",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(namedMesh),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("opacity"),
                                Optional.of("0.5"),
                                Optional.empty(),
                                objectContext)),
                        Optional.empty(),
                        Optional.of("history.detail.post-state-unavailable")));
        final HistoryEntry encodedWithContext = new HistoryEntry(
                1,
                "Before-only encoded",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("named-set-before-encoded")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Before-only encoded",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(namedMesh),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("visible"),
                                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false)),
                                Optional.empty(),
                                keyformContext)),
                        Optional.empty(),
                        Optional.of("history.detail.post-state-unavailable")));

        final List<PanelView.Toggle> rows = toggles(
                renderWithBundle(available(1, 2, 2, List.of(plainBeforeOnly, encodedWithContext), true, false)));
        assertEquals(2, rows.size());
        assertEquals("Artmesh icon Face Set opacity (from 0.5)", rows.get(0).label());
        assertEquals(
                "Artmesh icon Face Set visibility (from No) · keyform [Angle X=10]",
                rows.get(1).label());
        assertFalse(rows.get(1).label().contains("@hv:"), rows.get(1).label());
    }

    @Test
    void groupedMultiTargetHandlesIdenticalValuesMixedTypesHeterogeneousPropertiesAndTruncation() {
        final HistoryEntryDetail sameValueA = new HistoryEntryDetail(
                "Param A",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.of("Angle X"))),
                List.of(HistoryChange.set(0, "value", "0", "15")),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail sameValueB = new HistoryEntryDetail(
                "Param B",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PARAMETER", Optional.of("ParamAngleY"), Optional.of("Angle Y"))),
                List.of(HistoryChange.set(0, "value", "0", "15")),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry sameValuesGroup = new HistoryEntry(
                0,
                "Same values",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("group-same-values")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Same values",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(sameValueA, sameValueB), false)),
                        Optional.empty()));

        final HistoryEntryDetail mixedMesh = new HistoryEntryDetail(
                "Mesh",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("ArtMesh1"), Optional.of("Face"))),
                List.of(HistoryChange.set(0, "opacity", "1.0", "0.5")),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail mixedWarp = new HistoryEntryDetail(
                "Warp",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("WARP_DEFORMER", Optional.of("Warp1"), Optional.of("Body warp"))),
                List.of(HistoryChange.set(0, "opacity", "1.0", "0.5")),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry mixedTypeGroup = new HistoryEntry(
                1,
                "Mixed types",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("group-mixed-types")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Mixed types",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(mixedMesh, mixedWarp), false)),
                        Optional.empty()));

        final HistoryEntryDetail drawOrderChild = new HistoryEntryDetail(
                "Mesh drawOrder",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("ArtMesh2"), Optional.of("Hair"))),
                List.of(HistoryChange.set(0, "drawOrder", "500", "510")),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry heterogeneousGroup = new HistoryEntry(
                2,
                "Heterogeneous",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("group-heterogeneous")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Heterogeneous",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(mixedMesh, drawOrderChild), false)),
                        Optional.empty()));

        final HistoryEntry truncatedGroup = new HistoryEntry(
                3,
                "Truncated",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("group-truncated")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Truncated",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.of(new HistoryGroup(Optional.empty(), 10, List.of(sameValueA, sameValueB), true)),
                        Optional.of("history.detail.group-truncated")));

        final List<PanelView.Toggle> rows = toggles(renderWithBundle(available(
                1, 4, 4, List.of(sameValuesGroup, mixedTypeGroup, heterogeneousGroup, truncatedGroup), true, false)));
        assertEquals(4, rows.size());
        assertEquals("Angle X, Angle Y Set value (0 \u2192 15)", rows.get(0).label());
        assertEquals(List.of(), icons(rows.get(1)), "mixed-type group must omit single-type icon");
        assertEquals("Face, Body warp Set opacity (1.0 \u2192 0.5)", rows.get(1).label());
        assertTrue(rows.get(2).label().contains("Grouped edit"), rows.get(2).label());
        assertFalse(rows.get(2).label().contains("Set opacity"), rows.get(2).label());
        assertTrue(
                rows.get(3).label().contains("Large grouped edit"), rows.get(3).label());
        assertFalse(rows.get(3).label().contains("Set value"), rows.get(3).label());
    }

    @Test
    void groupedMultiTargetRelationRendersTargetContainerInsteadOfGenericMove() {
        final HistoryTarget meshA = new HistoryTarget("ART_MESH", Optional.of("ArtMesh1"), Optional.of("Face"));
        final HistoryTarget meshB = new HistoryTarget("ART_MESH", Optional.of("ArtMesh2"), Optional.of("Hair"));
        final HistoryTarget warpA = new HistoryTarget("WARP_DEFORMER", Optional.of("Warp1"), Optional.of("Body warp"));
        final HistoryTarget partA = new HistoryTarget("PART", Optional.of("Part1"), Optional.of("Head"));
        final HistoryTarget partB = new HistoryTarget("PART", Optional.of("Part2"), Optional.of("Body"));
        final HistoryTarget parentWarp =
                new HistoryTarget("WARP_DEFORMER", Optional.of("WarpParent"), Optional.of("Root warp"));
        final HistoryRelationChange.Endpoint root =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.ROOT, Optional.empty());
        final HistoryRelationChange.Endpoint headPart =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(partA));
        final HistoryRelationChange.Endpoint bodyPart =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(partB));
        final HistoryRelationChange.Endpoint warpParentEndpoint =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(parentWarp));
        final HistoryEditContext objectContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());

        final HistoryEntryDetail meshAToPart = new HistoryEntryDetail(
                "Move A",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(meshA),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        objectContext,
                        Optional.of(new HistoryRelationChange(
                                HistoryRelationChange.Kind.PART_MEMBERSHIP, root, headPart)))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail meshBToPart = new HistoryEntryDetail(
                "Move B",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(meshB),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        objectContext,
                        Optional.of(new HistoryRelationChange(
                                HistoryRelationChange.Kind.PART_MEMBERSHIP, bodyPart, headPart)))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry samePartGroup = new HistoryEntry(
                0,
                "Batch move to part",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("group-part-reparent")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Batch move to part",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(meshAToPart, meshBToPart), false)),
                        Optional.empty()));

        final HistoryEntryDetail meshAToWarp = new HistoryEntryDetail(
                "Reparent mesh",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(meshA),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        objectContext,
                        Optional.of(new HistoryRelationChange(
                                HistoryRelationChange.Kind.DEFORMER_PARENT, root, warpParentEndpoint)))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail warpAToWarp = new HistoryEntryDetail(
                "Reparent warp",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(warpA),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        objectContext,
                        Optional.of(new HistoryRelationChange(
                                HistoryRelationChange.Kind.DEFORMER_PARENT, root, warpParentEndpoint)))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry mixedDeformerGroup = new HistoryEntry(
                1,
                "Batch reparent deformer",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("group-deformer-reparent")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Batch reparent deformer",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(meshAToWarp, warpAToWarp), false)),
                        Optional.empty()));

        final HistoryEntryDetail meshBToOtherPart = new HistoryEntryDetail(
                "Move B other",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(meshB),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        objectContext,
                        Optional.of(new HistoryRelationChange(
                                HistoryRelationChange.Kind.PART_MEMBERSHIP, root, bodyPart)))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry mismatchedParentGroup = new HistoryEntry(
                2,
                "Mismatched parents",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("group-mismatched-parents")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Mismatched parents",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.of(
                                new HistoryGroup(Optional.empty(), 2, List.of(meshAToPart, meshBToOtherPart), false)),
                        Optional.empty()));

        final List<PanelView.Toggle> rows = toggles(renderWithBundle(
                available(1, 3, 3, List.of(samePartGroup, mixedDeformerGroup, mismatchedParentGroup), true, false)));
        assertEquals(3, rows.size());
        assertEquals(List.of(CubismIcon.ART_MESH, CubismIcon.PART), icons(rows.get(0)));
        assertEquals("Artmesh icon Face, Hair joins Part icon Head", rows.get(0).label());
        assertFalse(rows.get(0).label().endsWith(" Move"), rows.get(0).label());
        assertEquals(List.of(CubismIcon.WARP_DEFORMER), icons(rows.get(1)));
        assertEquals(
                "Face, Body warp is set under Warp deformer icon Root warp as its child",
                rows.get(1).label());
        assertTrue(rows.get(2).label().contains("Grouped edit"), rows.get(2).label());
    }

    @Test
    void emptyAndBlankChangeValuesRenderWithoutDanglingArrowsInEnglishAndChinese() {
        final HistoryEditContext objectContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        final HistoryTarget namedMesh = new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("Face"));
        final HistoryTarget unnamedMesh = new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.empty());

        final List<HistoryEntry> entries = List.of(
                // Named target, before present, after Optional.empty()
                new HistoryEntry(
                        0,
                        "Edit",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("named-cleared-empty")),
                        Optional.empty(),
                        new HistoryEntryDetail(
                                "Edit",
                                HistoryAction.DetailLevel.PARTIAL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(namedMesh),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.SET,
                                        Optional.of(0),
                                        Optional.of("targetDeformer"),
                                        Optional.of("warp-1"),
                                        Optional.empty(),
                                        objectContext)),
                                Optional.empty(),
                                Optional.of("history.after-value-unavailable"))),
                // Named target, before present, legacy after Optional.of("")
                new HistoryEntry(
                        1,
                        "Edit",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("named-cleared-blank")),
                        Optional.empty(),
                        new HistoryEntryDetail(
                                "Edit",
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(namedMesh),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.SET,
                                        Optional.of(0),
                                        Optional.of("targetDeformer"),
                                        Optional.of("warp-1"),
                                        Optional.of(""),
                                        objectContext)),
                                Optional.empty(),
                                Optional.empty())),
                // Named target, legacy before Optional.of(""), after present
                new HistoryEntry(
                        2,
                        "Edit",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("named-init-blank")),
                        Optional.empty(),
                        new HistoryEntryDetail(
                                "Edit",
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(namedMesh),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.SET,
                                        Optional.of(0),
                                        Optional.of("targetDeformer"),
                                        Optional.of(""),
                                        Optional.of("warp-2"),
                                        objectContext)),
                                Optional.empty(),
                                Optional.empty())),
                // Named target, both blank
                new HistoryEntry(
                        3,
                        "Edit",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("named-both-blank")),
                        Optional.empty(),
                        new HistoryEntryDetail(
                                "Edit",
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(namedMesh),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.SET,
                                        Optional.of(0),
                                        Optional.of("targetDeformer"),
                                        Optional.of(""),
                                        Optional.of(""),
                                        objectContext)),
                                Optional.empty(),
                                Optional.empty())),
                // Unnamed target, before present, legacy after Optional.of("")
                new HistoryEntry(
                        4,
                        "Edit",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("unnamed-cleared-blank")),
                        Optional.empty(),
                        new HistoryEntryDetail(
                                "Edit",
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(unnamedMesh),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.SET,
                                        Optional.of(0),
                                        Optional.of("targetDeformer"),
                                        Optional.of("warp-1"),
                                        Optional.of(""),
                                        objectContext)),
                                Optional.empty(),
                                Optional.empty())),
                // Unnamed target, MOVE with legacy after Optional.of("")
                new HistoryEntry(
                        5,
                        "Move",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("unnamed-move-blank")),
                        Optional.empty(),
                        new HistoryEntryDetail(
                                "Move",
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(unnamedMesh),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.MOVE,
                                        Optional.of(0),
                                        Optional.of("position"),
                                        Optional.of("10, 20"),
                                        Optional.of(""),
                                        objectContext)),
                                Optional.empty(),
                                Optional.empty())));

        final HistorySnapshot snapshot = available(1, entries.size(), entries.size(), entries, true, false);

        final List<PanelView.Toggle> enRows =
                toggles(service(new FakeHistory(snapshot), new RecordingUiHost(), bundleLocalization("messages"))
                        .render(snapshot));
        assertEquals(6, enRows.size());
        assertEquals(
                "Artmesh icon Face Set parent deformer (from warp-1)",
                enRows.get(0).label());
        assertEquals(
                "Artmesh icon Face Set parent deformer (from warp-1)",
                enRows.get(1).label());
        assertEquals(
                "Artmesh icon Face Set parent deformer (warp-2)", enRows.get(2).label());
        assertEquals("Artmesh icon Face Set parent deformer", enRows.get(3).label());
        assertTrue(
                enRows.get(4).label().contains("Artmesh(mesh-1) parent deformer changed from warp-1"),
                enRows.get(4).label());
        assertFalse(enRows.get(4).label().contains(" to "), enRows.get(4).label());
        assertFalse(enRows.get(5).label().contains("\u2192"), enRows.get(5).label());
        for (final PanelView.Toggle row : enRows) {
            assertFalse(row.label().contains("\u2192 )"), row.label());
            assertFalse(row.label().contains("(\u2192"), row.label());
        }

        final List<PanelView.Toggle> zhRows =
                toggles(service(new FakeHistory(snapshot), new RecordingUiHost(), bundleLocalization("zh_Hans"))
                        .render(snapshot));
        assertEquals(6, zhRows.size());
        assertEquals("图形网格图标 Face 设置父级变形器（由 warp-1 变更）", zhRows.get(0).label());
        assertEquals("图形网格图标 Face 设置父级变形器（由 warp-1 变更）", zhRows.get(1).label());
        assertEquals("图形网格图标 Face 设置父级变形器（warp-2）", zhRows.get(2).label());
        assertEquals("图形网格图标 Face 设置父级变形器", zhRows.get(3).label());
        assertTrue(
                zhRows.get(4).label().contains("父级变形器由 warp-1 变更"),
                zhRows.get(4).label());
        assertFalse(zhRows.get(4).label().contains("变更为"), zhRows.get(4).label());
        assertFalse(zhRows.get(5).label().contains("\u2192"), zhRows.get(5).label());
        for (final PanelView.Toggle row : zhRows) {
            assertFalse(row.label().contains("\u2192 ）"), row.label());
            assertFalse(row.label().contains("（\u2192"), row.label());
        }
    }

    @Test
    void singleTargetNestedMultiKeyformGroupsRenderSemanticActionInsteadOfGroupedEdit() {
        final HistoryTarget face = new HistoryTarget("ART_MESH", Optional.of("ArtMesh1"), Optional.of("Face"));
        final HistoryTarget warp = new HistoryTarget("WARP_DEFORMER", Optional.of("Warp1"), Optional.of("Body warp"));
        final HistoryTarget angleX = new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.of("Angle X"));
        final HistoryEditContext keyformZero = new HistoryEditContext(
                HistoryEditContext.Kind.KEYFORM,
                Optional.of("kf-0"),
                List.of(new HistoryParameterCoordinate(angleX, "0")));
        final HistoryEditContext keyformThirty = new HistoryEditContext(
                HistoryEditContext.Kind.KEYFORM,
                Optional.of("kf-30"),
                List.of(new HistoryParameterCoordinate(angleX, "30")));

        // 1) Nested GroupUndo[GroupUndo[SimpleUndo x 2 keyforms]] for opacity on one ArtMesh
        final HistoryEntryDetail opacityKf0 = new HistoryEntryDetail(
                "Opacity kf0",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(face),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("opacity"),
                        Optional.of("1.0"),
                        Optional.of("0.5"),
                        keyformZero)),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail opacityKf30 = new HistoryEntryDetail(
                "Opacity kf30",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(face),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("opacity"),
                        Optional.of("1.0"),
                        Optional.of("0.5"),
                        keyformThirty)),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail innerOpacityGroup = new HistoryEntryDetail(
                "Inner opacity group",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(opacityKf0, opacityKf30), false)),
                Optional.empty());
        final HistoryEntryDetail outerOpacityGroup = new HistoryEntryDetail(
                "Outer opacity group",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 1, List.of(innerOpacityGroup), false)),
                Optional.empty());

        // 2) Nested GroupUndo[GroupUndo[SimpleUndo x 2 keyforms]] for vertex move on one ArtMesh
        final HistoryEntryDetail vertexKf0 = new HistoryEntryDetail(
                "Vertex kf0",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(face),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("vertexPositions"),
                        Optional.of("0,0"),
                        Optional.of("10,5"),
                        keyformZero)),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail vertexKf30 = new HistoryEntryDetail(
                "Vertex kf30",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(face),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("vertexPositions"),
                        Optional.of("0,0"),
                        Optional.of("20,10"),
                        keyformThirty)),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail innerVertexGroup = new HistoryEntryDetail(
                "Inner vertex group",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(vertexKf0, vertexKf30), false)),
                Optional.empty());
        final HistoryEntryDetail outerVertexGroup = new HistoryEntryDetail(
                "Outer vertex group",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 1, List.of(innerVertexGroup), false)),
                Optional.empty());

        // 3) Nested GroupUndo[GroupUndo[SimpleUndo x 2 keyforms]] for control-point edit on one WarpDeformer
        final HistoryEntryDetail controlKf0 = new HistoryEntryDetail(
                "Control kf0",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(warp),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("controlPointPositions"),
                        Optional.of("0,0"),
                        Optional.of("4,8"),
                        keyformZero)),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail controlKf30 = new HistoryEntryDetail(
                "Control kf30",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(warp),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("controlPointPositions"),
                        Optional.of("0,0"),
                        Optional.of("8,16"),
                        keyformThirty)),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail innerControlGroup = new HistoryEntryDetail(
                "Inner control group",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(controlKf0, controlKf30), false)),
                Optional.empty());
        final HistoryEntryDetail outerControlGroup = new HistoryEntryDetail(
                "Outer control group",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 1, List.of(innerControlGroup), false)),
                Optional.empty());

        final List<HistoryEntry> entries = List.of(
                new HistoryEntry(
                        0,
                        "Raw opacity group",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("single-target-opacity")),
                        Optional.empty(),
                        outerOpacityGroup),
                new HistoryEntry(
                        1,
                        "Raw vertex group",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("single-target-vertex")),
                        Optional.empty(),
                        outerVertexGroup),
                new HistoryEntry(
                        2,
                        "Raw control group",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("single-target-control")),
                        Optional.empty(),
                        outerControlGroup));
        final HistorySnapshot snapshot = available(1, entries.size(), entries.size(), entries, true, false);
        final List<PanelView.Toggle> rows = toggles(renderWithBundle(snapshot));

        assertEquals(3, rows.size());
        assertNotNull(rows.get(0).inlineLabel());
        assertEquals(List.of(CubismIcon.ART_MESH), icons(rows.get(0)));
        assertEquals("Artmesh icon Face Set opacity", rows.get(0).label());
        assertFalse(rows.get(0).label().contains("Grouped edit"), rows.get(0).label());

        assertNotNull(rows.get(1).inlineLabel());
        assertEquals(List.of(CubismIcon.ART_MESH), icons(rows.get(1)));
        assertEquals("Artmesh icon Face Vertex move", rows.get(1).label());

        assertNotNull(rows.get(2).inlineLabel());
        assertEquals(List.of(CubismIcon.WARP_DEFORMER), icons(rows.get(2)));
        assertEquals(
                "Warp deformer icon Body warp Control point edit", rows.get(2).label());
    }

    @Test
    void namedTargetAddRemoveMoveIncludeKeyformAndDefaultFormContextAndFallbackWhenTooLong() {
        final HistoryTarget face = new HistoryTarget("ART_MESH", Optional.of("ArtMesh1"), Optional.of("Face"));
        final HistoryTarget angleX =
                new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.of("ParamAngleX"));
        final HistoryEditContext morphKeyform = new HistoryEditContext(
                HistoryEditContext.Kind.MORPH_KEYFORM,
                Optional.of("morph-1"),
                List.of(new HistoryParameterCoordinate(angleX, "1")));
        final HistoryEditContext keyform = new HistoryEditContext(
                HistoryEditContext.Kind.KEYFORM,
                Optional.of("kf-30"),
                List.of(new HistoryParameterCoordinate(angleX, "30")));
        final HistoryEditContext defaultForm =
                new HistoryEditContext(HistoryEditContext.Kind.DEFAULT_FORM, Optional.of("default"), List.of());
        final HistoryEditContext objectContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        final List<HistoryParameterCoordinate> longCoordinates = new ArrayList<>();
        final String longPrefix = "Axis".repeat(50) + "_";
        for (int i = 0; i < 22; i++) {
            final String axisName = longPrefix + i;
            longCoordinates.add(new HistoryParameterCoordinate(
                    new HistoryTarget("PARAMETER", Optional.of("ParamVeryLongAxisName_" + i), Optional.of(axisName)),
                    "0.5"));
        }
        final HistoryEditContext overflowKeyform = new HistoryEditContext(
                HistoryEditContext.Kind.MORPH_KEYFORM, Optional.of("morph-overflow"), longCoordinates);

        final List<HistoryEntry> entries = List.of(
                new HistoryEntry(
                        0,
                        "Add morph",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("add-morph")),
                        Optional.empty(),
                        new HistoryEntryDetail(
                                "Add morph",
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(face),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.ADD,
                                        Optional.of(0),
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty(),
                                        morphKeyform)),
                                Optional.empty(),
                                Optional.empty())),
                new HistoryEntry(
                        1,
                        "Remove morph",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("remove-morph")),
                        Optional.empty(),
                        new HistoryEntryDetail(
                                "Remove morph",
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(face),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.REMOVE,
                                        Optional.of(0),
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty(),
                                        morphKeyform)),
                                Optional.empty(),
                                Optional.empty())),
                new HistoryEntry(
                        2,
                        "Move keyform",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("move-keyform")),
                        Optional.empty(),
                        new HistoryEntryDetail(
                                "Move keyform",
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(face),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.MOVE,
                                        Optional.of(0),
                                        Optional.of("translation"),
                                        Optional.empty(),
                                        Optional.of("10, 5"),
                                        keyform)),
                                Optional.empty(),
                                Optional.empty())),
                new HistoryEntry(
                        3,
                        "Remove default form",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("remove-default")),
                        Optional.empty(),
                        new HistoryEntryDetail(
                                "Remove default form",
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(face),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.REMOVE,
                                        Optional.of(0),
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty(),
                                        defaultForm)),
                                Optional.empty(),
                                Optional.empty())),
                new HistoryEntry(
                        4,
                        "Add object",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("add-object")),
                        Optional.empty(),
                        new HistoryEntryDetail(
                                "Add object",
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(face),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.ADD,
                                        Optional.of(0),
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty(),
                                        objectContext)),
                                Optional.empty(),
                                Optional.empty())),
                new HistoryEntry(
                        5,
                        "Add overflow",
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId("add-overflow")),
                        Optional.empty(),
                        new HistoryEntryDetail(
                                "Add overflow",
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(face),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.ADD,
                                        Optional.of(0),
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty(),
                                        overflowKeyform)),
                                Optional.empty(),
                                Optional.empty())));
        final HistorySnapshot snapshot = available(1, entries.size(), entries.size(), entries, true, false);
        final List<PanelView.Toggle> rows = toggles(renderWithBundle(snapshot));

        assertEquals(6, rows.size());
        assertEquals(
                "Artmesh icon Face Add \u00b7 keyform [ParamAngleX=1]",
                rows.get(0).label());
        assertEquals(
                "Artmesh icon Face Remove \u00b7 keyform [ParamAngleX=1]",
                rows.get(1).label());
        assertEquals(
                "Artmesh icon Face Move \u00b7 keyform [ParamAngleX=30]",
                rows.get(2).label());
        assertEquals(
                "Artmesh icon Face Remove \u00b7 default shape", rows.get(3).label());
        assertEquals("Artmesh icon Face Add", rows.get(4).label());
        assertFalse(rows.get(4).label().contains("\u00b7"), rows.get(4).label());
        assertNotNull(rows.get(5).inlineLabel(), "overflow should fall back to concise inline action");
        assertEquals("Artmesh icon Face Add", rows.get(5).label());
    }

    @Test
    void localizesMovieTrackVisibleAndEditableChangesAcrossAllFiveLocalesWithoutRawTokens() {
        final HistoryTarget track =
                new HistoryTarget("MOVIE_TRACK", Optional.of("Track_1"), Optional.of("Voice Track"));
        final HistoryEditContext objectContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        final String boolTrue = dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true);
        final String boolFalse = dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false);

        final HistoryEntry visibleOnly = new HistoryEntry(
                0,
                "Track State",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("movie-track-visible")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Track State",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(track),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("visible"),
                                Optional.of(boolTrue),
                                Optional.of(boolFalse),
                                objectContext)),
                        Optional.empty(),
                        Optional.empty()));
        final HistoryEntry editableOnly = new HistoryEntry(
                1,
                "Track State",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("movie-track-editable")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Track State",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(track),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("editable"),
                                Optional.of(boolFalse),
                                Optional.of(boolTrue),
                                objectContext)),
                        Optional.empty(),
                        Optional.empty()));
        final HistoryEntry bothChanged = new HistoryEntry(
                2,
                "Track State",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("movie-track-both")),
                Optional.empty(),
                new HistoryEntryDetail(
                        "Track State",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(track),
                        List.of(
                                new HistoryChange(
                                        HistoryChange.Operation.SET,
                                        Optional.of(0),
                                        Optional.of("visible"),
                                        Optional.of(boolTrue),
                                        Optional.of(boolFalse),
                                        objectContext),
                                new HistoryChange(
                                        HistoryChange.Operation.SET,
                                        Optional.of(0),
                                        Optional.of("editable"),
                                        Optional.of(boolTrue),
                                        Optional.of(boolFalse),
                                        objectContext)),
                        Optional.empty(),
                        Optional.empty()));

        final List<HistoryEntry> entries = List.of(visibleOnly, editableOnly, bothChanged);
        final HistorySnapshot snapshot = available(2, entries.size(), entries.size(), entries, true, false);
        for (final String bundle : List.of("en", "zh_Hans", "zh_Hant", "ja", "ko")) {
            final var localization = bundleLocalization(bundle);
            final List<PanelView.Toggle> rows =
                    toggles(service(new FakeHistory(snapshot), new RecordingUiHost(), localization)
                            .render(snapshot));
            assertEquals(3, rows.size(), bundle);
            final String visibleProp = localization.text("history.property.visible");
            final String editableProp = localization.text("history.property.editable");
            final String yesText = localization.text("history.value.boolean.true");
            final String noText = localization.text("history.value.boolean.false");

            final String visibleLabel = rows.get(0).label();
            assertTrue(visibleLabel.contains("Voice Track"), bundle + ": " + visibleLabel);
            assertTrue(visibleLabel.contains(visibleProp), bundle + ": " + visibleLabel);
            assertTrue(visibleLabel.contains(yesText), bundle + ": " + visibleLabel);
            assertTrue(visibleLabel.contains(noText), bundle + ": " + visibleLabel);

            final String editableLabel = rows.get(1).label();
            assertTrue(editableLabel.contains("Voice Track"), bundle + ": " + editableLabel);
            assertTrue(editableLabel.contains(editableProp), bundle + ": " + editableLabel);
            assertTrue(editableLabel.contains(yesText), bundle + ": " + editableLabel);
            assertTrue(editableLabel.contains(noText), bundle + ": " + editableLabel);

            for (final PanelView.Toggle row : rows) {
                assertFalse(row.label().contains("@hv:"), bundle + " leaked raw token in: " + row.label());
            }
        }
    }

    @Test
    void parameterGroupAddAndPropertyEntriesRenderRichInlineLabelWhenDisplayNamePresent() {
        final HistoryEntryDetail addGroupWithName = new HistoryEntryDetail(
                "Add Parameter Group",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PARAMETER_GROUP", Optional.of("ParamGroup1"), Optional.of("Face"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.ADD,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail labelColorWithName = new HistoryEntryDetail(
                "Label color",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PARAMETER_GROUP", Optional.of("ParamGroup1"), Optional.of("Face"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("labelColor"),
                        Optional.of("#112233"),
                        Optional.of("#aabbcc"),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail addGroupWithoutName = new HistoryEntryDetail(
                "Add Parameter Group",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PARAMETER_GROUP", Optional.of("ParamGroup2"), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.ADD,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
        final HistorySnapshot snapshot = available(
                1,
                3,
                3,
                List.of(
                        new HistoryEntry(
                                0,
                                "Add Parameter Group",
                                true,
                                Optional.empty(),
                                Optional.of(new HistoryEntryId("pg-add-named")),
                                Optional.empty(),
                                addGroupWithName),
                        new HistoryEntry(
                                1,
                                "Label color",
                                true,
                                Optional.empty(),
                                Optional.of(new HistoryEntryId("pg-color-named")),
                                Optional.empty(),
                                labelColorWithName),
                        new HistoryEntry(
                                2,
                                "Add Parameter Group",
                                true,
                                Optional.empty(),
                                Optional.of(new HistoryEntryId("pg-add-unnamed")),
                                Optional.empty(),
                                addGroupWithoutName)),
                true,
                false);

        final List<PanelView.Toggle> rows = toggles(
                service(new FakeHistory(snapshot), new RecordingUiHost()).render(snapshot));

        assertEquals(3, rows.size());
        assertNotNull(rows.get(0).inlineLabel(), "named PARAMETER_GROUP add should render richInlineLabel");
        assertTrue(
                rows.get(0).inlineLabel().fallbackText().contains("Face"),
                rows.get(0).label());
        assertNotNull(rows.get(1).inlineLabel(), "named PARAMETER_GROUP labelColor should render richInlineLabel");
        assertTrue(
                rows.get(1).inlineLabel().fallbackText().contains("Face"),
                rows.get(1).label());
        assertTrue(
                rows.get(2).inlineLabel() == null,
                "unnamed PARAMETER_GROUP should skip richInlineLabel when displayName is empty");
    }

    private static List<PanelView.Toggle> toggles(final PanelView view) {
        final List<PanelView.Toggle> result = new ArrayList<>();
        collectToggles(view, result);
        return result;
    }

    private static void collectToggles(final PanelView view, final List<PanelView.Toggle> result) {
        if (view instanceof PanelView.Toggle toggle) {
            result.add(toggle);
        } else if (view instanceof PanelView.Column column) {
            column.children().forEach(child -> collectToggles(child, result));
        } else if (view instanceof PanelView.Row row) {
            row.children().forEach(child -> collectToggles(child, result));
        } else if (view instanceof PanelView.Scroll scroll) {
            collectToggles(scroll.child(), result);
        }
    }
}
