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
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies scoped conflict isolation and declarative writer-footprint scanning for
 * {@link DeformerToolUndoDecoder} entries nested inside {@link GroupUndoDecoder}.
 */
class DeformerToolGroupUndoWriterScanTest {

    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";

    @Test
    void nestedKeyformGridListAndOriginalShapeGroupDecodesAllChildrenFullAtTipAndPartialOffTip() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final OriginalShapeBackupDouble undoBackup = new OriginalShapeBackupDouble(
                true, false, CreationMethodDouble.DEFORMER_CREATED, new float[] {0f, 1f, 2f, 3f});
        final OriginalShapeBackupDouble liveBackup = new OriginalShapeBackupDouble(
                true, true, CreationMethodDouble.MANUAL, new float[] {0f, 1f, 2f, 3f, 4f, 5f});

        final GuideDouble g1 = new GuideDouble(new GuidDouble("kf-1"), 1.0f, "k1");
        final GuideDouble g2 = new GuideDouble(new GuidDouble("kf-2"), 2.0f, "k2");
        final GuideDouble g3 = new GuideDouble(new GuidDouble("kf-3"), 3.0f, "k3");
        final List<Object> liveKeyforms = new ArrayList<>(List.of(g1, g2, g3));
        final WarpSourceDouble deformer = new WarpSourceDouble(
                "warp-grid-1",
                "HeadWarp",
                liveKeyforms,
                new GridDouble(List.of("b1", "b2")),
                List.of(new OriginalShapeExtensionDouble(liveBackup)));

        // Mirrors ADeformerHandler.createUndo_forKeyformGridSourceEdit:
        // Outer GroupUndo([Inner GroupUndo([KeyFormGridUndo, ListUndo]), DeformerOriginalShapeUndo])
        final KeyFormGridEntry gridUndo =
                new KeyFormGridEntry(deformer, List.of(g1), List.of(), new GridDouble(List.of()), null);
        final ListEntry listUndo = new ListEntry("ListUndo", liveKeyforms, List.of(g1), null);
        final GroupEntry innerGroup = new GroupEntry("Inner keyform grid edit", List.of(gridUndo, listUndo));
        final DeformerOriginalShapeEntry originalShapeUndo = new DeformerOriginalShapeEntry(deformer, undoBackup, null);
        final GroupEntry outerGroup =
                new GroupEntry("Edit deformer keyform grid", List.of(innerGroup, originalShapeUndo));

        // 1. At stack tip -> all three leaves decode FULL with no post-state-unavailable.
        final HistoryEntryDetail tipDetail = registry.decode(resolver, outerGroup, outerGroup.presentationName(), true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, tipDetail.detailLevel());
        assertTrue(tipDetail.degradationCode().isEmpty());

        final List<HistoryEntryDetail> outerChildren =
                tipDetail.group().orElseThrow().children();
        assertEquals(2, outerChildren.size());

        final HistoryEntryDetail innerDetail = outerChildren.get(0);
        assertEquals(HistoryAction.DetailLevel.FULL, innerDetail.detailLevel());
        final List<HistoryEntryDetail> innerChildren =
                innerDetail.group().orElseThrow().children();
        assertEquals(2, innerChildren.size());
        assertEquals(HistoryAction.DetailLevel.FULL, innerChildren.get(0).detailLevel());
        assertTrue(innerChildren.get(0).degradationCode().isEmpty());
        assertEquals(Optional.of("3"), innerChildren.get(0).changes().get(0).after());
        assertEquals(Optional.of("2"), innerChildren.get(0).changes().get(1).after());
        assertEquals(HistoryAction.DetailLevel.FULL, innerChildren.get(1).detailLevel());
        assertTrue(innerChildren.get(1).degradationCode().isEmpty());

        final HistoryEntryDetail shapeDetail = outerChildren.get(1);
        assertEquals(HistoryAction.DetailLevel.FULL, shapeDetail.detailLevel());
        assertTrue(shapeDetail.degradationCode().isEmpty());
        assertEquals(Optional.of("warp-grid-1"), shapeDetail.targets().get(0).id());
        assertEquals(Optional.of("originalShape"), shapeDetail.changes().get(0).property());
        assertTrue(shapeDetail.changes().get(0).after().orElseThrow().contains("ORIGINAL_SHAPE_POSITIONS"));

        // 2. Off stack tip (livePostStateAllowed == false) -> keyform grid & original shape degrade to PARTIAL.
        final HistoryEntryDetail nonTipDetail = registry.decode(
                        resolver, outerGroup, outerGroup.presentationName(), false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nonTipDetail.detailLevel());
        final List<HistoryEntryDetail> nonTipOuterChildren =
                nonTipDetail.group().orElseThrow().children();
        final HistoryEntryDetail nonTipGrid =
                nonTipOuterChildren.get(0).group().orElseThrow().children().get(0);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nonTipGrid.detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), nonTipGrid.degradationCode());
        final HistoryEntryDetail nonTipShape = nonTipOuterChildren.get(1);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nonTipShape.detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), nonTipShape.degradationCode());
    }

    @Test
    void keyformGridGroupOnDeformerWithoutOriginalShapeSkipsNoChangeChildAndStaysFull() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final GuideDouble g1 = new GuideDouble(new GuidDouble("kf-1"), 1.0f, "k1");
        final GuideDouble g2 = new GuideDouble(new GuidDouble("kf-2"), 2.0f, "k2");
        final List<Object> liveKeyforms = new ArrayList<>(List.of(g1, g2));
        final WarpSourceDouble deformerWithoutOriginalShape = new WarpSourceDouble(
                "warp-no-shape", "NoShapeWarp", liveKeyforms, new GridDouble(List.of("b1")), List.of());

        final KeyFormGridEntry gridUndo = new KeyFormGridEntry(
                deformerWithoutOriginalShape, List.of(g1), List.of(), new GridDouble(List.of()), null);
        final ListEntry listUndo = new ListEntry("ListUndo", liveKeyforms, List.of(g1), null);
        final GroupEntry innerGroup = new GroupEntry("Inner keyform grid edit", List.of(gridUndo, listUndo));
        final DeformerOriginalShapeEntry emptyOriginalShapeUndo =
                new DeformerOriginalShapeEntry(deformerWithoutOriginalShape, null, null);
        final GroupEntry outerGroup =
                new GroupEntry("Edit deformer keyform grid", List.of(innerGroup, emptyOriginalShapeUndo));

        final HistoryEntryDetail detail = registry.decode(resolver, outerGroup, outerGroup.presentationName(), true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertTrue(detail.degradationCode().isEmpty(), "must not degrade to history.detail.group-partial");
        final List<HistoryEntryDetail> outerChildren =
                detail.group().orElseThrow().children();
        assertEquals(1, outerChildren.size(), "null->null DeformerOriginalShapeUndo must be skipped as NO_CHANGE");
        assertEquals(HistoryAction.DetailLevel.FULL, outerChildren.get(0).detailLevel());
    }

    @Test
    void groupWithEarlierDeformerEditAndTrailingAutoFaceSliderDecodesBothFull() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final WarpSourceDouble deformer = new WarpSourceDouble(
                "warp-af-1", "FaceWarp", List.of("k1", "k2"), new GridDouble(List.of("b1")), List.of());
        final KeyFormGridEntry earlierEdit =
                new KeyFormGridEntry(deformer, List.of("k1"), List.of(), new GridDouble(List.of()), null);
        final AutoFaceSliderObjDouble sliderObj =
                new AutoFaceSliderObjDouble(new AutoFaceSliderControlDouble(82, new AtomicInteger()));
        final AutoFaceSliderEntry sliderUndo = new AutoFaceSliderEntry(20, null, sliderObj);
        final GroupEntry group = new GroupEntry("Auto face slider drag", List.of(earlierEdit, sliderUndo));

        final HistoryEntryDetail detail = registry.decode(resolver, group, group.presentationName(), true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        final List<HistoryEntryDetail> children = detail.group().orElseThrow().children();
        assertEquals(2, children.size());
        assertEquals(HistoryAction.DetailLevel.FULL, children.get(0).detailLevel());
        assertTrue(children.get(0).degradationCode().isEmpty());

        final HistoryEntryDetail sliderDetail = children.get(1);
        assertEquals(HistoryAction.DetailLevel.FULL, sliderDetail.detailLevel());
        assertTrue(sliderDetail.degradationCode().isEmpty());
        assertEquals(Optional.of("sliderValue"), sliderDetail.changes().get(0).property());
        assertEquals(Optional.of("20"), sliderDetail.changes().get(0).before());
        assertEquals(Optional.of("82"), sliderDetail.changes().get(0).after());
    }

    @Test
    void duplicateSameScopeOriginalShapeOrAutoFaceWritersWithholdEarlierAndAllowLater() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final OriginalShapeBackupDouble backup1 =
                new OriginalShapeBackupDouble(true, false, CreationMethodDouble.DEFORMER_CREATED, new float[] {0f, 1f});
        final OriginalShapeBackupDouble backup2 =
                new OriginalShapeBackupDouble(true, true, CreationMethodDouble.MANUAL, new float[] {0f, 1f, 2f, 3f});
        final OriginalShapeBackupDouble liveBackup = new OriginalShapeBackupDouble(
                true, true, CreationMethodDouble.MANUAL, new float[] {0f, 1f, 2f, 3f, 4f, 5f});
        final WarpSourceDouble deformer = new WarpSourceDouble(
                "warp-dup-1",
                "DupWarp",
                List.of("k1"),
                new GridDouble(List.of()),
                List.of(new OriginalShapeExtensionDouble(liveBackup)));

        final GroupEntry dupShapeGroup = new GroupEntry(
                "Two original shapes",
                List.of(
                        new DeformerOriginalShapeEntry(deformer, backup1, null),
                        new DeformerOriginalShapeEntry(deformer, backup2, null)));
        final List<HistoryEntryDetail> shapeChildren = registry.decode(
                        resolver, dupShapeGroup, dupShapeGroup.presentationName(), true)
                .detail()
                .orElseThrow()
                .group()
                .orElseThrow()
                .children();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, shapeChildren.get(0).detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), shapeChildren.get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, shapeChildren.get(1).detailLevel());
        assertTrue(shapeChildren.get(1).degradationCode().isEmpty());

        final AutoFaceSliderObjDouble sharedController =
                new AutoFaceSliderObjDouble(new AutoFaceSliderControlDouble(90, new AtomicInteger()));
        final GroupEntry dupSliderGroup = new GroupEntry(
                "Two auto face sliders",
                List.of(
                        new AutoFaceSliderEntry(10, null, sharedController),
                        new AutoFaceSliderEntry(45, null, sharedController)));
        final List<HistoryEntryDetail> sliderChildren = registry.decode(
                        resolver, dupSliderGroup, dupSliderGroup.presentationName(), true)
                .detail()
                .orElseThrow()
                .group()
                .orElseThrow()
                .children();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, sliderChildren.get(0).detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), sliderChildren.get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, sliderChildren.get(1).detailLevel());
        assertEquals(Optional.of("45"), sliderChildren.get(1).changes().get(0).before());
        assertEquals(Optional.of("90"), sliderChildren.get(1).changes().get(0).after());
    }

    @Test
    void autoFaceMissingOptionalAliasOrNullControllerWithholdsOnlySelfWithoutBlockingEarlierWriter() {
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final WarpSourceDouble deformer = new WarpSourceDouble(
                "warp-af-null", "FaceWarp", List.of("k1", "k2"), new GridDouble(List.of("b1")), List.of());

        // Case 1: getObj() returns null -> earlier KeyFormGridUndo stays FULL, AutoFace degrades to PARTIAL.
        final VerifiedMemberResolver fullResolver = resolver(allSelectors());
        final GroupEntry nullObjGroup = new GroupEntry(
                "Grid + null auto face",
                List.of(
                        new KeyFormGridEntry(deformer, List.of("k1"), List.of(), new GridDouble(List.of()), null),
                        new AutoFaceSliderEntry(15, null, null)));
        final List<HistoryEntryDetail> nullObjChildren = registry.decode(
                        fullResolver, nullObjGroup, nullObjGroup.presentationName(), true)
                .detail()
                .orElseThrow()
                .group()
                .orElseThrow()
                .children();
        assertEquals(HistoryAction.DetailLevel.FULL, nullObjChildren.get(0).detailLevel());
        assertTrue(nullObjChildren.get(0).degradationCode().isEmpty());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nullObjChildren.get(1).detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), nullObjChildren.get(1).degradationCode());

        // Case 2: optional auto-face-slider.obj selector absent -> earlier writer stays FULL, AutoFace degrades.
        final List<StaticSelector> withoutObjAlias = allSelectors().stream()
                .filter(s -> !s.alias().equals("cubism.editor-history.semantic.auto-face-slider.obj"))
                .toList();
        final AutoFaceSliderObjDouble sliderObj =
                new AutoFaceSliderObjDouble(new AutoFaceSliderControlDouble(60, new AtomicInteger()));
        final GroupEntry missingAliasGroup = new GroupEntry(
                "Grid + missing alias auto face",
                List.of(
                        new KeyFormGridEntry(deformer, List.of("k1"), List.of(), new GridDouble(List.of()), null),
                        new AutoFaceSliderEntry(15, null, sliderObj)));
        final List<HistoryEntryDetail> missingAliasChildren = registry.decode(
                        resolver(withoutObjAlias), missingAliasGroup, missingAliasGroup.presentationName(), true)
                .detail()
                .orElseThrow()
                .group()
                .orElseThrow()
                .children();
        assertEquals(HistoryAction.DetailLevel.FULL, missingAliasChildren.get(0).detailLevel());
        assertTrue(missingAliasChildren.get(0).degradationCode().isEmpty());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, missingAliasChildren.get(1).detailLevel());
        assertEquals(
                Optional.of(POST_STATE_UNAVAILABLE), missingAliasChildren.get(1).degradationCode());
    }

    @Test
    void autoYureKnownLeavesDoNotTriggerUnknownBarrierWhileGenuineUnknownLeafStillWithholds() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final OriginalShapeBackupDouble undoBackup =
                new OriginalShapeBackupDouble(true, false, CreationMethodDouble.DEFORMER_CREATED, new float[] {0f, 1f});
        final OriginalShapeBackupDouble liveBackup =
                new OriginalShapeBackupDouble(true, true, CreationMethodDouble.MANUAL, new float[] {0f, 1f, 2f, 3f});
        final WarpSourceDouble deformer = new WarpSourceDouble(
                "warp-yure",
                "HairWarp",
                List.of("k1", "k2"),
                new GridDouble(List.of("b1")),
                List.of(new OriginalShapeExtensionDouble(liveBackup)));

        // AutoYureManagerUndo & AutoYureStatusUndo after KeyFormGridUndo -> no unknown barrier!
        final AutoYureManagerEntry yureManager = new AutoYureManagerEntry(
                new WarpDeformerDouble(deformer),
                new AutoYureConfigDouble(false, YureRootDirectionDouble.TOP, false),
                new AutoYureConfigDouble(true, YureRootDirectionDouble.BOTTOM, true),
                new ParameterDouble(new IdDouble("ParamHair")));
        final AutoYureStatusEntry yureStatus = new AutoYureStatusEntry(
                new GuidDouble("param-guid-1"),
                new AutoYureStatusConfigDouble(false, false, YureRootDirectionDouble.TOP, false, List.of()),
                new AutoYureStatusConfigDouble(true, true, YureRootDirectionDouble.BOTTOM, true, List.of("e1")),
                List.of("ext1"));
        final GroupEntry yureGroup = new GroupEntry(
                "Grid + AutoYure leaves",
                List.of(
                        new KeyFormGridEntry(deformer, List.of("k1"), List.of(), new GridDouble(List.of()), null),
                        yureManager,
                        yureStatus));
        final List<HistoryEntryDetail> yureChildren = registry.decode(
                        resolver, yureGroup, yureGroup.presentationName(), true)
                .detail()
                .orElseThrow()
                .group()
                .orElseThrow()
                .children();
        assertEquals(HistoryAction.DetailLevel.FULL, yureChildren.get(0).detailLevel());
        assertTrue(yureChildren.get(0).degradationCode().isEmpty());

        // Genuine unknown leaf after DeformerOriginalShapeUndo & AutoFaceDeformerSliderUndo -> both withheld!
        final AutoFaceSliderObjDouble sliderObj =
                new AutoFaceSliderObjDouble(new AutoFaceSliderControlDouble(70, new AtomicInteger()));
        final GroupEntry unknownAfterGroup = new GroupEntry(
                "Writers + unknown leaf",
                List.of(
                        new DeformerOriginalShapeEntry(deformer, undoBackup, null),
                        new AutoFaceSliderEntry(10, null, sliderObj),
                        new UnknownOpaqueUndo("OpaqueHostUndo")));
        final List<HistoryEntryDetail> unknownAfterChildren = registry.decode(
                        resolver, unknownAfterGroup, unknownAfterGroup.presentationName(), true)
                .detail()
                .orElseThrow()
                .group()
                .orElseThrow()
                .children();
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, unknownAfterChildren.get(0).detailLevel());
        assertEquals(
                Optional.of(POST_STATE_UNAVAILABLE), unknownAfterChildren.get(0).degradationCode());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, unknownAfterChildren.get(1).detailLevel());
        assertEquals(
                Optional.of(POST_STATE_UNAVAILABLE), unknownAfterChildren.get(1).degradationCode());
    }

    private static VerifiedMemberResolver resolver(final List<StaticSelector> selectors) {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                DeformerToolGroupUndoWriterScanTest.class.getClassLoader());
    }

    private static StaticSelector field(
            final String alias, final Class<?> owner, final String name, final Class<?> type) {
        return StaticSelector.field(alias, internal(owner), name, "L" + internal(type) + ";", 0);
    }

    private static List<StaticSelector> allSelectors() {
        return List.of(
                // Entry / Group
                method(
                        "cubism.editor-history.entry.presentation-name",
                        BaseUndo.class,
                        "presentationName",
                        "()Ljava/lang/String;"),
                StaticSelector.classSelector("cubism.editor-history.semantic.group.class", internal(GroupEntry.class)),
                method("cubism.editor-history.semantic.group.edits", GroupEntry.class, "edits", "()Ljava/util/List;"),
                method("cubism.editor-history.semantic.group.count", GroupEntry.class, "count", "()I"),
                // KeyFormGridUndo
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.keyform-grid-undo.class", internal(KeyFormGridEntry.class)),
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.target",
                        KeyFormGridEntry.class,
                        "target",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.before",
                        KeyFormGridEntry.class,
                        "before",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.after",
                        KeyFormGridEntry.class,
                        "after",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.before-grid",
                        KeyFormGridEntry.class,
                        "beforeGrid",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.after-grid",
                        KeyFormGridEntry.class,
                        "afterGrid",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-controllable.keyforms",
                        WarpSourceDouble.class,
                        "keyforms",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-model.parameter-controllable.keyform-grid",
                        WarpSourceDouble.class,
                        "grid",
                        desc(GridDouble.class)),
                method("cubism.editor-model.keyform-grid.bindings", GridDouble.class, "bindings", "()Ljava/util/List;"),
                // ListUndo
                StaticSelector.classSelector("cubism.editor-history.semantic.list.class", internal(ListEntry.class)),
                method("cubism.editor-history.semantic.list.target", ListEntry.class, "target", "()Ljava/util/List;"),
                method("cubism.editor-history.semantic.list.undo", ListEntry.class, "undo", "()Ljava/util/List;"),
                method("cubism.editor-history.semantic.list.redo", ListEntry.class, "redo", "()Ljava/util/List;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.guides-setting.class", internal(GuidesSettingDouble.class)),
                method(
                        "cubism.editor-model.guides-setting.guides-modeling",
                        GuidesSettingDouble.class,
                        "guidesModeling",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector("cubism.editor-model.guide-modeling.class", internal(GuideDouble.class)),
                method("cubism.editor-model.guide-modeling.guid", GuideDouble.class, "guid", desc(GuidDouble.class)),
                method("cubism.editor-model.guide-modeling.position", GuideDouble.class, "position", "()F"),
                method("cubism.editor-model.guide-modeling.memo", GuideDouble.class, "memo", "()Ljava/lang/String;"),
                // Model target projection
                StaticSelector.classSelector("cubism.editor-model.art-mesh-source.class", internal(IdDouble.class)),
                StaticSelector.classSelector("cubism.editor-model.art-path-source.class", internal(IdDouble.class)),
                StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(WarpSourceDouble.class)),
                StaticSelector.classSelector("cubism.editor-model.rotation-source.class", internal(IdDouble.class)),
                StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(IdDouble.class)),
                StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(IdDouble.class)),
                method("cubism.editor-model.part-source.id", IdDouble.class, "getValue", "()Ljava/lang/String;"),
                method("cubism.editor-model.part-id.value", IdDouble.class, "getValue", "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.parameter-controllable-source.id",
                        WarpSourceDouble.class,
                        "getId",
                        desc(IdDouble.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.local-name",
                        WarpSourceDouble.class,
                        "getLocalName",
                        "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.parameter-controllable-source.extensions",
                        WarpSourceDouble.class,
                        "getExtensions",
                        "()Ljava/util/List;"),
                method("cubism.editor-model.id.value", IdDouble.class, "getValue", "()Ljava/lang/String;"),
                method("cubism.editor-model.guid.value", GuidDouble.class, "getValue", "()Ljava/lang/String;"),
                method("cubism.editor-model.parameter.id", ParameterDouble.class, "getId", desc(IdDouble.class)),
                // DeformerOriginalShapeUndo
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.deformer-original-shape.class",
                        internal(DeformerOriginalShapeEntry.class)),
                method(
                        "cubism.editor-history.semantic.deformer-original-shape.deformer",
                        DeformerOriginalShapeEntry.class,
                        "getTargetDeformerSource",
                        desc(WarpSourceDouble.class)),
                field(
                        "cubism.editor-history.semantic.deformer-original-shape.undo-backup",
                        DeformerOriginalShapeEntry.class,
                        "undoBackup",
                        OriginalShapeBackupDouble.class),
                field(
                        "cubism.editor-history.semantic.deformer-original-shape.redo-backup",
                        DeformerOriginalShapeEntry.class,
                        "redoBackup",
                        OriginalShapeBackupDouble.class),
                method(
                        "cubism.editor-history.semantic.deformer-original-shape.backup-positions",
                        OriginalShapeBackupDouble.class,
                        "getPositions",
                        "()[F"),
                method(
                        "cubism.editor-history.semantic.deformer-original-shape.backup-auto-refresh",
                        OriginalShapeBackupDouble.class,
                        "isAutoRefresh",
                        "()Z"),
                method(
                        "cubism.editor-history.semantic.deformer-original-shape.backup-creation-method",
                        OriginalShapeBackupDouble.class,
                        "getCreationMethod",
                        desc(CreationMethodDouble.class)),
                method(
                        "cubism.editor-history.semantic.deformer-original-shape.backup-available",
                        OriginalShapeBackupDouble.class,
                        "isAvailable",
                        "()Z"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.deformer-original-shape.extension-class",
                        internal(OriginalShapeExtensionDouble.class)),
                method(
                        "cubism.editor-history.semantic.deformer-original-shape.extension-original-shape",
                        OriginalShapeExtensionDouble.class,
                        "getOriginalShape",
                        desc(OriginalShapeBackupDouble.class)),
                // AutoFaceDeformerSliderUndo
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.auto-face-slider.class", internal(AutoFaceSliderEntry.class)),
                method(
                        "cubism.editor-history.semantic.auto-face-slider.before",
                        AutoFaceSliderEntry.class,
                        "getBeforeValue",
                        "()I"),
                method(
                        "cubism.editor-history.semantic.auto-face-slider.after",
                        AutoFaceSliderEntry.class,
                        "getAfterValue",
                        "()Ljava/lang/Integer;"),
                method(
                        "cubism.editor-history.semantic.auto-face-slider.obj",
                        AutoFaceSliderEntry.class,
                        "getObj",
                        desc(AutoFaceSliderObjDouble.class)),
                method(
                        "cubism.editor-history.semantic.auto-face-slider.slider",
                        AutoFaceSliderObjDouble.class,
                        "b",
                        desc(AutoFaceSliderControlDouble.class)),
                method(
                        "cubism.editor-history.semantic.auto-face-slider.slider-value",
                        AutoFaceSliderControlDouble.class,
                        "getValue",
                        "()I"),
                // AutoYureManagerUndo & AutoYureStatusUndo
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.auto-yure-manager.class", internal(AutoYureManagerEntry.class)),
                method(
                        "cubism.editor-history.semantic.auto-yure-manager.deformer",
                        AutoYureManagerEntry.class,
                        "getTargetDeformer",
                        desc(WarpDeformerDouble.class)),
                method(
                        "cubism.editor-history.semantic.auto-yure-manager.undo-status",
                        AutoYureManagerEntry.class,
                        "getUndoStatus",
                        desc(AutoYureConfigDouble.class)),
                method(
                        "cubism.editor-history.semantic.auto-yure-manager.redo-status",
                        AutoYureManagerEntry.class,
                        "getRedoStatus",
                        desc(AutoYureConfigDouble.class)),
                method(
                        "cubism.editor-history.semantic.auto-yure-manager.parameter",
                        AutoYureManagerEntry.class,
                        "getTargetParameter",
                        desc(ParameterDouble.class)),
                method(
                        "cubism.editor-history.semantic.warp-deformer.source",
                        WarpDeformerDouble.class,
                        "getSource",
                        desc(WarpSourceDouble.class)),
                method(
                        "cubism.editor-model.auto-yure-config.sync-left-right",
                        AutoYureConfigDouble.class,
                        "isSyncLeftRight",
                        "()Z"),
                method(
                        "cubism.editor-model.auto-yure-config.root-direction",
                        AutoYureConfigDouble.class,
                        "getRootDirection",
                        desc(YureRootDirectionDouble.class)),
                method("cubism.editor-model.auto-yure-config.flip", AutoYureConfigDouble.class, "isFlip", "()Z"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.auto-yure-status.class", internal(AutoYureStatusEntry.class)),
                method(
                        "cubism.editor-history.semantic.auto-yure-status.parameter",
                        AutoYureStatusEntry.class,
                        "getTargetParameter",
                        desc(GuidDouble.class)),
                method(
                        "cubism.editor-history.semantic.auto-yure-status.undo-config",
                        AutoYureStatusEntry.class,
                        "getUndoConfig",
                        desc(AutoYureStatusConfigDouble.class)),
                method(
                        "cubism.editor-history.semantic.auto-yure-status.redo-config",
                        AutoYureStatusEntry.class,
                        "getRedoConfig",
                        desc(AutoYureStatusConfigDouble.class)),
                method(
                        "cubism.editor-history.semantic.auto-yure-status.target-extensions",
                        AutoYureStatusEntry.class,
                        "getTargetExtensions",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.auto-yure-status-config.entries",
                        AutoYureStatusConfigDouble.class,
                        "getEntries",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.auto-yure-status-config.enabled",
                        AutoYureStatusConfigDouble.class,
                        "isEnabled",
                        "()Z"),
                method(
                        "cubism.editor-history.semantic.auto-yure-status-config.sync-left-right",
                        AutoYureStatusConfigDouble.class,
                        "isSyncLeftRight",
                        "()Z"),
                method(
                        "cubism.editor-history.semantic.auto-yure-status-config.root-direction",
                        AutoYureStatusConfigDouble.class,
                        "getRootDirection",
                        desc(YureRootDirectionDouble.class)),
                method(
                        "cubism.editor-history.semantic.auto-yure-status-config.flip",
                        AutoYureStatusConfigDouble.class,
                        "isFlip",
                        "()Z"));
    }

    public abstract static class BaseUndo {
        private final String name;

        BaseUndo(final String name) {
            this.name = name;
        }

        public String presentationName() {
            return name;
        }
    }

    public static final class UnknownOpaqueUndo extends BaseUndo {
        UnknownOpaqueUndo(final String name) {
            super(name);
        }
    }

    public static final class GroupEntry extends BaseUndo {
        private final List<Object> edits;

        GroupEntry(final String name, final List<Object> edits) {
            super(name);
            this.edits = edits;
        }

        public List<Object> edits() {
            return edits;
        }

        public int count() {
            return edits.size();
        }
    }

    public static final class KeyFormGridEntry extends BaseUndo {
        private final Object target;
        private final List<Object> before;
        private final List<Object> after;
        private final Object beforeGrid;
        private final Object afterGrid;

        KeyFormGridEntry(
                final Object target,
                final List<Object> before,
                final List<Object> after,
                final Object beforeGrid,
                final Object afterGrid) {
            super("KeyFormGridUndo");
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

        public Object beforeGrid() {
            return beforeGrid;
        }

        public Object afterGrid() {
            return afterGrid;
        }
    }

    public static final class ListEntry extends BaseUndo {
        private final List<?> target;
        private final List<?> undo;
        private final List<?> redo;

        ListEntry(final String name, final List<?> target, final List<?> undo, final List<?> redo) {
            super(name);
            this.target = target;
            this.undo = undo;
            this.redo = redo;
        }

        public List<?> target() {
            return target;
        }

        public List<?> undo() {
            return undo;
        }

        public List<?> redo() {
            return redo;
        }
    }

    public static final class IdDouble {
        private final String value;

        IdDouble(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class GuidDouble {
        private final String value;

        GuidDouble(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class GuidesSettingDouble {
        public List<Object> guidesModeling() {
            return List.of();
        }
    }

    public static final class GuideDouble {
        private final GuidDouble guid;
        private final float position;
        private final String memo;

        GuideDouble(final GuidDouble guid, final float position, final String memo) {
            this.guid = guid;
            this.position = position;
            this.memo = memo;
        }

        public GuidDouble guid() {
            return guid;
        }

        public float position() {
            return position;
        }

        public String memo() {
            return memo;
        }
    }

    public static final class GridDouble {
        private final List<Object> bindings;

        GridDouble(final List<Object> bindings) {
            this.bindings = bindings;
        }

        public List<Object> bindings() {
            return bindings;
        }
    }

    public static final class WarpSourceDouble {
        private final IdDouble id;
        private final String localName;
        private final List<Object> keyforms;
        private final GridDouble grid;
        private final List<Object> extensions;

        WarpSourceDouble(
                final String id,
                final String localName,
                final List<Object> keyforms,
                final GridDouble grid,
                final List<Object> extensions) {
            this.id = new IdDouble(id);
            this.localName = localName;
            this.keyforms = keyforms;
            this.grid = grid;
            this.extensions = extensions;
        }

        public IdDouble getId() {
            return id;
        }

        public String getLocalName() {
            return localName;
        }

        public List<Object> keyforms() {
            return keyforms;
        }

        public GridDouble grid() {
            return grid;
        }

        public List<Object> getExtensions() {
            return extensions;
        }
    }

    public static final class WarpDeformerDouble {
        private final WarpSourceDouble source;

        WarpDeformerDouble(final WarpSourceDouble source) {
            this.source = source;
        }

        public WarpSourceDouble getSource() {
            return source;
        }
    }

    public static final class ParameterDouble {
        private final IdDouble id;

        ParameterDouble(final IdDouble id) {
            this.id = id;
        }

        public IdDouble getId() {
            return id;
        }
    }

    public enum CreationMethodDouble {
        DEFORMER_CREATED,
        MANUAL
    }

    public enum YureRootDirectionDouble {
        TOP,
        BOTTOM
    }

    public static final class OriginalShapeExtensionDouble {
        private final OriginalShapeBackupDouble originalShape;

        OriginalShapeExtensionDouble(final OriginalShapeBackupDouble originalShape) {
            this.originalShape = originalShape;
        }

        public OriginalShapeBackupDouble getOriginalShape() {
            return originalShape;
        }
    }

    public static final class OriginalShapeBackupDouble {
        private final boolean available;
        private final boolean autoRefresh;
        private final CreationMethodDouble creationMethod;
        private final float[] positions;

        OriginalShapeBackupDouble(
                final boolean available,
                final boolean autoRefresh,
                final CreationMethodDouble creationMethod,
                final float[] positions) {
            this.available = available;
            this.autoRefresh = autoRefresh;
            this.creationMethod = creationMethod;
            this.positions = positions;
        }

        public boolean isAvailable() {
            return available;
        }

        public boolean isAutoRefresh() {
            return autoRefresh;
        }

        public CreationMethodDouble getCreationMethod() {
            return creationMethod;
        }

        public float[] getPositions() {
            return positions;
        }
    }

    public static final class DeformerOriginalShapeEntry extends BaseUndo {
        private final WarpSourceDouble deformer;

        @SuppressWarnings("unused")
        private final OriginalShapeBackupDouble undoBackup;

        @SuppressWarnings("unused")
        private final OriginalShapeBackupDouble redoBackup;

        DeformerOriginalShapeEntry(
                final WarpSourceDouble deformer,
                final OriginalShapeBackupDouble undoBackup,
                final OriginalShapeBackupDouble redoBackup) {
            super("DeformerOriginalShapeUndo");
            this.deformer = deformer;
            this.undoBackup = undoBackup;
            this.redoBackup = redoBackup;
        }

        public WarpSourceDouble getTargetDeformerSource() {
            return deformer;
        }
    }

    public static final class AutoFaceSliderEntry extends BaseUndo {
        private final int before;
        private final Integer after;
        private final AutoFaceSliderObjDouble obj;

        AutoFaceSliderEntry(final int before, final Integer after, final AutoFaceSliderObjDouble obj) {
            super("AutoFaceDeformerSliderUndo");
            this.before = before;
            this.after = after;
            this.obj = obj;
        }

        public int getBeforeValue() {
            return before;
        }

        public Integer getAfterValue() {
            return after;
        }

        public AutoFaceSliderObjDouble getObj() {
            return obj;
        }
    }

    public static final class AutoFaceSliderObjDouble {
        private final AutoFaceSliderControlDouble slider;

        AutoFaceSliderObjDouble(final AutoFaceSliderControlDouble slider) {
            this.slider = slider;
        }

        public AutoFaceSliderControlDouble b() {
            return slider;
        }
    }

    public static final class AutoFaceSliderControlDouble {
        private final int value;
        private final AtomicInteger reads;

        AutoFaceSliderControlDouble(final int value, final AtomicInteger reads) {
            this.value = value;
            this.reads = reads;
        }

        public int getValue() {
            if (reads != null) {
                reads.incrementAndGet();
            }
            return value;
        }
    }

    public static final class AutoYureConfigDouble {
        private final boolean syncLeftRight;
        private final YureRootDirectionDouble rootDirection;
        private final boolean flip;

        AutoYureConfigDouble(
                final boolean syncLeftRight, final YureRootDirectionDouble rootDirection, final boolean flip) {
            this.syncLeftRight = syncLeftRight;
            this.rootDirection = rootDirection;
            this.flip = flip;
        }

        public boolean isSyncLeftRight() {
            return syncLeftRight;
        }

        public YureRootDirectionDouble getRootDirection() {
            return rootDirection;
        }

        public boolean isFlip() {
            return flip;
        }
    }

    public static final class AutoYureStatusConfigDouble {
        private final boolean enabled;
        private final boolean syncLeftRight;
        private final YureRootDirectionDouble rootDirection;
        private final boolean flip;
        private final List<?> entries;

        AutoYureStatusConfigDouble(
                final boolean enabled,
                final boolean syncLeftRight,
                final YureRootDirectionDouble rootDirection,
                final boolean flip,
                final List<?> entries) {
            this.enabled = enabled;
            this.syncLeftRight = syncLeftRight;
            this.rootDirection = rootDirection;
            this.flip = flip;
            this.entries = entries;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public boolean isSyncLeftRight() {
            return syncLeftRight;
        }

        public YureRootDirectionDouble getRootDirection() {
            return rootDirection;
        }

        public boolean isFlip() {
            return flip;
        }

        public List<?> getEntries() {
            return entries;
        }
    }

    public static final class AutoYureManagerEntry extends BaseUndo {
        private final WarpDeformerDouble deformer;
        private final AutoYureConfigDouble undoStatus;
        private final AutoYureConfigDouble redoStatus;
        private final ParameterDouble parameter;

        AutoYureManagerEntry(
                final WarpDeformerDouble deformer,
                final AutoYureConfigDouble undoStatus,
                final AutoYureConfigDouble redoStatus,
                final ParameterDouble parameter) {
            super("AutoYureManagerUndo");
            this.deformer = deformer;
            this.undoStatus = undoStatus;
            this.redoStatus = redoStatus;
            this.parameter = parameter;
        }

        public WarpDeformerDouble getTargetDeformer() {
            return deformer;
        }

        public AutoYureConfigDouble getUndoStatus() {
            return undoStatus;
        }

        public AutoYureConfigDouble getRedoStatus() {
            return redoStatus;
        }

        public ParameterDouble getTargetParameter() {
            return parameter;
        }
    }

    public static final class AutoYureStatusEntry extends BaseUndo {
        private final GuidDouble parameter;
        private final AutoYureStatusConfigDouble undoConfig;
        private final AutoYureStatusConfigDouble redoConfig;
        private final List<?> targetExtensions;

        AutoYureStatusEntry(
                final GuidDouble parameter,
                final AutoYureStatusConfigDouble undoConfig,
                final AutoYureStatusConfigDouble redoConfig,
                final List<?> targetExtensions) {
            super("AutoYureStatusUndo");
            this.parameter = parameter;
            this.undoConfig = undoConfig;
            this.redoConfig = redoConfig;
            this.targetExtensions = targetExtensions;
        }

        public GuidDouble getTargetParameter() {
            return parameter;
        }

        public AutoYureStatusConfigDouble getUndoConfig() {
            return undoConfig;
        }

        public AutoYureStatusConfigDouble getRedoConfig() {
            return redoConfig;
        }

        public List<?> getTargetExtensions() {
            return targetExtensions;
        }
    }
}
