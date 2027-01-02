package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import kotlin.reflect.KMutableProperty1;
import kotlin.reflect.KParameter;
import kotlin.reflect.KProperty1;
import kotlin.reflect.KType;
import kotlin.reflect.KTypeParameter;
import kotlin.reflect.KVisibility;
import org.junit.jupiter.api.Test;

/**
 * Composite {@link GroupUndoDecoder} regression tests covering all 6 newly-annotated exact-route
 * decoder families ({@link AddOrRemoveDecoder}, {@link PartMembershipDecoder},
 * {@link MorphTargetUndoDecoder}, {@link ParamCtrlElementUndoDecoder},
 * {@link BrushAndExtensionUndoDecoder}, and {@link TextureAtlasUpdateUndoDecoder}).
 */
class ExactRouteGroupUndoWriterScanRegressionTest {

    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";

    @Test
    void addOrRemovePreservesUnrelatedEarlierWritersAndWithholdsSameTargetUnwrappedAndCrossScopeConflicts() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtMeshDouble model = new ArtMeshDouble("ModelMain", "ModelMain");
        final ArtMeshDouble meshA = new ArtMeshDouble("MeshA", "AfterA");
        final ArtMeshDouble meshB = new ArtMeshDouble("MeshB", "AfterB");
        final ArtMeshDouble imageA = new ArtMeshDouble("img-guid-a", "ImageA");
        final LayeredImageWrapperDouble wrapperA = new LayeredImageWrapperDouble(imageA);
        final ArtMeshDouble markerA = new ArtMeshDouble("marker-guid-a", "MarkerA");
        final OriginalShapeBackupDouble undoBackup =
                new OriginalShapeBackupDouble(true, false, CreationMethodDouble.DEFORMER_CREATED, new float[] {0f, 1f});
        final OriginalShapeBackupDouble liveBackup =
                new OriginalShapeBackupDouble(true, true, CreationMethodDouble.MANUAL, new float[] {0f, 1f, 2f, 3f});
        final WarpSourceDouble warpA =
                new WarpSourceDouble("WarpA", "WarpA", List.of(new OriginalShapeExtensionDouble(liveBackup)));
        final WarpSourceDouble warpB =
                new WarpSourceDouble("WarpB", "WarpB", List.of(new OriginalShapeExtensionDouble(liveBackup)));
        final ExtensionDouble ext1 = new ExtensionDouble("ext-1");

        // 1. Unrelated earlier PropertyUndo on meshA followed by AddOrRemove (drawable, raw-image-wrapper,
        // marker-attr, extension on warpB, plus auto-deformer KNOWN_LEAF routes) -> meshA stays FULL!
        final GroupEntry unrelatedGroup = new GroupEntry(
                "Unrelated AddOrRemove siblings",
                List.of(
                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                        new DrawableAddRemoveUndo(model, meshB, true, 0),
                        new RawImageWrapperAddRemoveUndo(model, wrapperA, true, 0),
                        new MarkerAttrAddRemoveUndo(model, markerA, true, 0),
                        new ModelExtensionAddRemoveUndo(warpB, ext1, true, 0),
                        new AutoDeformerIgnoreAddRemoveUndo(model, true, 0),
                        new AutoDeformerNodeAddRemoveUndo(model, true, 0)));
        final List<HistoryEntryDetail> unrelatedChildren = decodeChildren(registry, resolver, unrelatedGroup);
        assertEquals(HistoryAction.DetailLevel.FULL, unrelatedChildren.get(0).detailLevel());
        assertTrue(unrelatedChildren.get(0).degradationCode().isEmpty());
        assertEquals(
                Optional.of("AfterA"), unrelatedChildren.get(0).changes().get(0).after());

        // 2. Same-target conflict on AddOrRemove item (meshA) -> earlier PropertyUndo withheld.
        final GroupEntry sameItemGroup = new GroupEntry(
                "Same item AddOrRemove conflict",
                List.of(
                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                        new DrawableAddRemoveUndo(model, meshA, false, 0)));
        final List<HistoryEntryDetail> sameItemChildren = decodeChildren(registry, resolver, sameItemGroup);
        assertWithheld(sameItemChildren.get(0));

        // 3. Unwrapped raw-image-wrapper conflict on underlying LayeredImage -> earlier PropertyUndo withheld.
        final GroupEntry unwrappedGroup = new GroupEntry(
                "RawImageWrapper unwrapped conflict",
                List.of(
                        propertyUndo("Rename imageA", imageA, "BeforeImg"),
                        new RawImageWrapperAddRemoveUndo(model, wrapperA, false, 0)));
        final List<HistoryEntryDetail> unwrappedChildren = decodeChildren(registry, resolver, unwrappedGroup);
        assertWithheld(unwrappedChildren.get(0));

        // 4. Field-based marker-attr item conflict -> earlier PropertyUndo withheld.
        final GroupEntry markerGroup = new GroupEntry(
                "MarkerAttr field item conflict",
                List.of(
                        propertyUndo("Rename markerA", markerA, "BeforeMarker"),
                        new MarkerAttrAddRemoveUndo(model, markerA, false, 0)));
        final List<HistoryEntryDetail> markerChildren = decodeChildren(registry, resolver, markerGroup);
        assertWithheld(markerChildren.get(0));

        // 5. ModelExtension AddOrRemove on warpA conflicts with DeformerOriginalShapeUndo on warpA,
        // while on warpB it leaves warpA FULL.
        final GroupEntry extConflictGroup = new GroupEntry(
                "DeformerOriginalShape + ModelExtension same warp",
                List.of(
                        new DeformerOriginalShapeEntry(warpA, undoBackup, null),
                        new ModelExtensionAddRemoveUndo(warpA, ext1, true, 0)));
        assertWithheld(decodeChildren(registry, resolver, extConflictGroup).get(0));

        final GroupEntry extDistinctGroup = new GroupEntry(
                "DeformerOriginalShape + ModelExtension distinct warp",
                List.of(
                        new DeformerOriginalShapeEntry(warpA, undoBackup, null),
                        new ModelExtensionAddRemoveUndo(warpB, ext1, true, 0)));
        final HistoryEntryDetail extDistinctShape =
                decodeChildren(registry, resolver, extDistinctGroup).get(0);
        assertEquals(HistoryAction.DetailLevel.FULL, extDistinctShape.detailLevel());
        assertTrue(extDistinctShape.degradationCode().isEmpty());

        // 6. Fail-closed: null owner or null item aborts scan and withholds earlier unrelated PropertyUndo.
        final GroupEntry nullOwnerGroup = new GroupEntry(
                "Null owner AddOrRemove",
                List.of(
                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                        new DrawableAddRemoveUndo(null, meshB, true, 0)));
        assertWithheld(decodeChildren(registry, resolver, nullOwnerGroup).get(0));

        final GroupEntry nullItemGroup = new GroupEntry(
                "Null item AddOrRemove",
                List.of(
                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                        new DrawableAddRemoveUndo(model, null, true, 0)));
        assertWithheld(decodeChildren(registry, resolver, nullItemGroup).get(0));
    }

    @Test
    void partMembershipBothVariantsPreserveUnrelatedAndWithholdSamePartOrChildAndFailClosedOnNull() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtMeshDouble meshA = new ArtMeshDouble("MeshA", "AfterA");
        final ArtMeshDouble meshB = new ArtMeshDouble("MeshB", "AfterB");
        final PartDouble partA = new PartDouble("PartA", "PartAfterA");
        final PartDouble partB = new PartDouble("PartB", "PartAfterB");

        // Unrelated earlier PropertyUndo on meshA stays FULL before both PartMembership variants.
        final GroupEntry unrelatedGroup = new GroupEntry(
                "Unrelated PartMembership siblings",
                List.of(
                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                        new PartMembershipEntry(partB, meshB, 0, true),
                        new PartMembershipHandlerEntry(partA, meshB, 1, false)));
        final HistoryEntryDetail unrelatedFirst =
                decodeChildren(registry, resolver, unrelatedGroup).get(0);
        assertEquals(HistoryAction.DetailLevel.FULL, unrelatedFirst.detailLevel());
        assertTrue(unrelatedFirst.degradationCode().isEmpty());

        // Same child conflict (editor variant) & same part conflict (handler variant) -> withheld.
        final GroupEntry childConflict = new GroupEntry(
                "PartMembership child conflict",
                List.of(
                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                        new PartMembershipEntry(partB, meshA, 0, true)));
        assertWithheld(decodeChildren(registry, resolver, childConflict).get(0));

        final GroupEntry partConflict = new GroupEntry(
                "PartMembershipHandler part conflict",
                List.of(
                        propertyUndo("Rename partA", partA, "PartBeforeA"),
                        new PartMembershipHandlerEntry(partA, meshB, 0, false)));
        assertWithheld(decodeChildren(registry, resolver, partConflict).get(0));

        // Fail-closed on null part or null child.
        final GroupEntry nullChild = new GroupEntry(
                "PartMembership null child",
                List.of(propertyUndo("Rename meshA", meshA, "BeforeA"), new PartMembershipEntry(partB, null, 0, true)));
        assertWithheld(decodeChildren(registry, resolver, nullChild).get(0));
    }

    @Test
    void morphTargetAllThreeRoutesPreserveUnrelatedWithholdSameTargetAndFailClosedOnMissingAliasOrNull() {
        final VerifiedMemberResolver fullResolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtMeshDouble meshA = new ArtMeshDouble("MeshA", "AfterA");
        final ArtMeshDouble meshB = new ArtMeshDouble("MeshB", "AfterB");
        final MorphTargetDouble morphB = new MorphTargetDouble(meshB, "MorphB");
        final ArtMeshDouble baseMapB = new ArtMeshDouble("MapB", "MapB");

        // 1. Unrelated earlier PropertyUndo on meshA stays FULL before all 3 MorphTarget routes.
        final GroupEntry unrelatedGroup = new GroupEntry(
                "Unrelated MorphTarget siblings",
                List.of(
                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                        new MorphTargetAddEntry(meshB, morphB, true),
                        new MorphTargetParamEntry(morphB, "old", "new"),
                        new MorphTargetBaseParamEntry(baseMapB, "ParamA", 0.0f, 1.0f)));
        final HistoryEntryDetail unrelatedFirst =
                decodeChildren(registry, fullResolver, unrelatedGroup).get(0);
        assertEquals(HistoryAction.DetailLevel.FULL, unrelatedFirst.detailLevel());
        assertTrue(unrelatedFirst.degradationCode().isEmpty());

        // 2. Conflicts on each of the 3 routes -> earlier PropertyUndo withheld.
        final MorphTargetDouble morphA = new MorphTargetDouble(meshA, "MorphA");
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "MorphAdd conflict",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new MorphTargetAddEntry(meshA, morphA, true))))
                .get(0));
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "MorphParam owner conflict",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new MorphTargetParamEntry(morphA, "old", "new"))))
                .get(0));
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "MorphBaseParam map conflict",
                                List.of(
                                        propertyUndo("Rename mapB", baseMapB, "MapBefore"),
                                        new MorphTargetBaseParamEntry(baseMapB, "ParamA", 0.0f, 1.0f))))
                .get(0));

        // 3. Fail-closed when optional alias is missing or target is null.
        final VerifiedMemberResolver withoutAddMorphAlias = resolver(allSelectors().stream()
                .filter(s -> !s.alias().equals("cubism.editor-history.semantic.morph-target-add.morph-target"))
                .toList());
        assertWithheld(decodeChildren(
                        registry,
                        withoutAddMorphAlias,
                        new GroupEntry(
                                "MorphAdd missing alias",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new MorphTargetAddEntry(meshB, morphB, true))))
                .get(0));

        final VerifiedMemberResolver withoutBaseMapAlias = resolver(allSelectors().stream()
                .filter(s -> !s.alias().equals("cubism.editor-history.semantic.morph-target-base-param.map"))
                .toList());
        assertWithheld(decodeChildren(
                        registry,
                        withoutBaseMapAlias,
                        new GroupEntry(
                                "MorphBaseParam missing alias",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new MorphTargetBaseParamEntry(baseMapB, "ParamA", 0.0f, 1.0f))))
                .get(0));

        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "MorphBaseParam null map",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new MorphTargetBaseParamEntry(null, "ParamA", 0.0f, 1.0f))))
                .get(0));
    }

    @Test
    void morphTargetAddWithholdsContainerWritersFailsClosedOnMissingContainerAliasOrNullAndIsolatesObjects() {
        final VerifiedMemberResolver fullResolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtMeshDouble meshA = new ArtMeshDouble("MeshA", "AfterA");
        final ArtMeshDouble meshB = new ArtMeshDouble("MeshB", "AfterB");
        final MorphTargetDouble morphA = new MorphTargetDouble(meshA, "MorphA");
        final MorphTargetDouble morphB = new MorphTargetDouble(meshB, "MorphB");

        // Populate live container states on meshA so non-conflicting reads decode FULL.
        meshA.getKeyformMorphTargetSet().getMorphTargets().add(morphA);
        final MorphTargetSetDouble undoMorphSetA = new MorphTargetSetDouble(meshA, List.of());

        final GuideItemDouble beforeKeyformA = new GuideItemDouble("kf-a", 0.0f, "BeforeKF");
        final GuideItemDouble afterKeyformA = new GuideItemDouble("kf-a", 1.0f, "AfterKF");
        meshA.getKeyforms().add(afterKeyformA);

        // 1. Preceding SimpleUndo(keyFormMorphTargetSet) + AddMorphTargetUndoRedo on same meshA -> withheld.
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "SimpleUndo(morphTargetSet) + MorphAdd same meshA",
                                List.of(
                                        new SimpleEntry(
                                                "Update morphTargetSet",
                                                meshA.getKeyformMorphTargetSet(),
                                                undoMorphSetA,
                                                null),
                                        new MorphTargetAddEntry(meshA, morphA, true))))
                .get(0));

        // 2. Preceding ListUndo(obj.getKeyforms()) + AddMorphTargetUndoRedo on same meshA -> withheld.
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "ListUndo(keyforms) + MorphAdd same meshA",
                                List.of(
                                        new ListEntry(
                                                "Update keyforms", meshA.getKeyforms(), List.of(beforeKeyformA), null),
                                        new MorphTargetAddEntry(meshA, morphA, true))))
                .get(0));

        // 3. Fail-closed when either container alias is missing or either container getter returns null.
        final VerifiedMemberResolver withoutKeyformsAlias = resolver(allSelectors().stream()
                .filter(s -> !s.alias().equals("cubism.editor-model.parameter-controllable.keyforms"))
                .toList());
        assertWithheld(decodeChildren(
                        registry,
                        withoutKeyformsAlias,
                        new GroupEntry(
                                "MorphAdd missing keyforms alias",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new MorphTargetAddEntry(meshB, morphB, true))))
                .get(0));

        final VerifiedMemberResolver withoutMorphTargetSetAlias = resolver(allSelectors().stream()
                .filter(s -> !s.alias().equals("cubism.editor-model.parameter-controllable.morph-target-set"))
                .toList());
        assertWithheld(decodeChildren(
                        registry,
                        withoutMorphTargetSetAlias,
                        new GroupEntry(
                                "MorphAdd missing morph-target-set alias",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new MorphTargetAddEntry(meshB, morphB, true))))
                .get(0));

        final ArtMeshDouble nullKeyformsMesh = new ArtMeshDouble("MeshNullKF", "MeshNullKF");
        nullKeyformsMesh.setKeyforms(null);
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "MorphAdd null keyforms container",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new MorphTargetAddEntry(nullKeyformsMesh, morphB, true))))
                .get(0));

        final ArtMeshDouble nullMorphSetMesh = new ArtMeshDouble("MeshNullMS", "MeshNullMS");
        nullMorphSetMesh.setKeyformMorphTargetSet(null);
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "MorphAdd null morphTargetSet container",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new MorphTargetAddEntry(nullMorphSetMesh, morphB, true))))
                .get(0));

        // 4. Cross-object isolation: earlier SimpleUndo/ListUndo on meshA stays FULL before MorphAdd on meshB.
        final HistoryEntryDetail distinctSimple = decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "SimpleUndo(meshA.morphTargetSet) + MorphAdd(meshB)",
                                List.of(
                                        new SimpleEntry(
                                                "Update morphTargetSet",
                                                meshA.getKeyformMorphTargetSet(),
                                                undoMorphSetA,
                                                null),
                                        new MorphTargetAddEntry(meshB, morphB, true))))
                .get(0);
        assertEquals(HistoryAction.DetailLevel.FULL, distinctSimple.detailLevel());
        assertTrue(distinctSimple.degradationCode().isEmpty());

        final HistoryEntryDetail distinctList = decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "ListUndo(meshA.keyforms) + MorphAdd(meshB)",
                                List.of(
                                        new ListEntry(
                                                "Update keyforms", meshA.getKeyforms(), List.of(beforeKeyformA), null),
                                        new MorphTargetAddEntry(meshB, morphB, true))))
                .get(0);
        assertEquals(HistoryAction.DetailLevel.FULL, distinctList.detailLevel());
        assertTrue(distinctList.degradationCode().isEmpty());
    }

    @Test
    void paramCtrlElementRoutesPreserveUnrelatedWithholdSameTargetAndFailClosedOnMissingAliasOrNull() {
        final VerifiedMemberResolver fullResolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtMeshDouble meshA = new ArtMeshDouble("MeshA", "AfterA");
        final ArtMeshDouble ownerB = new ArtMeshDouble("OwnerB", "OwnerB");
        final ArtMeshDouble listB = new ArtMeshDouble("ListB", "ListB");
        final ArtMeshDouble elemB = new ArtMeshDouble("elem-b", "ElemB");

        // 1. Unrelated earlier PropertyUndo stays FULL before MARKER & POINT entries.
        final GroupEntry unrelatedGroup = new GroupEntry(
                "Unrelated ParamCtrlElement siblings",
                List.of(
                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                        new ParamCtrlMarkerEntry(ownerB, listB, elemB, true),
                        new ParamCtrlPointEntry(ownerB, listB, elemB, false)));
        final HistoryEntryDetail unrelatedFirst =
                decodeChildren(registry, fullResolver, unrelatedGroup).get(0);
        assertEquals(HistoryAction.DetailLevel.FULL, unrelatedFirst.detailLevel());
        assertTrue(unrelatedFirst.degradationCode().isEmpty());

        // 2. Conflict on owner, list, or element -> earlier PropertyUndo withheld.
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "ParamCtrl owner conflict",
                                List.of(
                                        propertyUndo("Rename ownerB", ownerB, "OldOwner"),
                                        new ParamCtrlMarkerEntry(ownerB, listB, elemB, true))))
                .get(0));
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "ParamCtrl element conflict",
                                List.of(
                                        propertyUndo("Rename elemB", elemB, "OldElem"),
                                        new ParamCtrlPointEntry(ownerB, listB, elemB, true))))
                .get(0));

        // 3. Fail-closed on missing optional alias or null field.
        final VerifiedMemberResolver withoutOwnerAlias = resolver(allSelectors().stream()
                .filter(s -> !s.alias().equals("cubism.editor-history.semantic.param-ctrl-element.owner"))
                .toList());
        assertWithheld(decodeChildren(
                        registry,
                        withoutOwnerAlias,
                        new GroupEntry(
                                "ParamCtrl missing owner alias",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new ParamCtrlMarkerEntry(ownerB, listB, elemB, true))))
                .get(0));
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "ParamCtrl null list",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new ParamCtrlPointEntry(ownerB, null, elemB, true))))
                .get(0));
    }

    @Test
    void brushAndExtensionRoutesPreserveUnrelatedProtectOriginalShapeAndFailClosedOnMissingAliasOrNull() {
        final VerifiedMemberResolver fullResolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtMeshDouble meshA = new ArtMeshDouble("MeshA", "AfterA");
        final ArtMeshDouble brushSetting = new ArtMeshDouble("BrushSetting", "BrushSetting");
        final BrushDouble brush = new BrushDouble("brush-1", "PenBrush");
        final OriginalShapeBackupDouble undoBackup =
                new OriginalShapeBackupDouble(true, false, CreationMethodDouble.DEFORMER_CREATED, new float[] {0f, 1f});
        final OriginalShapeBackupDouble liveBackup =
                new OriginalShapeBackupDouble(true, true, CreationMethodDouble.MANUAL, new float[] {0f, 1f, 2f, 3f});
        final WarpSourceDouble warpA =
                new WarpSourceDouble("WarpA", "WarpA", List.of(new OriginalShapeExtensionDouble(liveBackup)));
        final WarpSourceDouble warpB =
                new WarpSourceDouble("WarpB", "WarpB", List.of(new OriginalShapeExtensionDouble(liveBackup)));
        final ExtensionDouble ext = new ExtensionDouble("ext-9");

        // 1. Unrelated earlier PropertyUndo on meshA stays FULL before brush & extension entries.
        final GroupEntry unrelatedGroup = new GroupEntry(
                "Unrelated Brush + Extension siblings",
                List.of(
                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                        new BrushAddRemoveEntry(brushSetting, brush, true),
                        new EditorExtensionAddRemoveEntry(warpB, ext, true)));
        final HistoryEntryDetail unrelatedFirst =
                decodeChildren(registry, fullResolver, unrelatedGroup).get(0);
        assertEquals(HistoryAction.DetailLevel.FULL, unrelatedFirst.detailLevel());
        assertTrue(unrelatedFirst.degradationCode().isEmpty());

        // 2. Same-target conflict on brushSetting & cross-scope ORIGINAL_SHAPE conflict on warpA.
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "Brush setting conflict",
                                List.of(
                                        propertyUndo("Rename setting", brushSetting, "OldSetting"),
                                        new BrushAddRemoveEntry(brushSetting, brush, false))))
                .get(0));
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "DeformerOriginalShape + EditorExtension same warp",
                                List.of(
                                        new DeformerOriginalShapeEntry(warpA, undoBackup, null),
                                        new EditorExtensionAddRemoveEntry(warpA, ext, false))))
                .get(0));

        // 3. Distinct warp extension leaves DeformerOriginalShapeUndo FULL.
        final HistoryEntryDetail distinctShape = decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "DeformerOriginalShape + EditorExtension distinct warp",
                                List.of(
                                        new DeformerOriginalShapeEntry(warpA, undoBackup, null),
                                        new EditorExtensionAddRemoveEntry(warpB, ext, true))))
                .get(0);
        assertEquals(HistoryAction.DetailLevel.FULL, distinctShape.detailLevel());
        assertTrue(distinctShape.degradationCode().isEmpty());

        // 4. Fail-closed on missing optional alias or null owner/setting.
        final VerifiedMemberResolver withoutBrushSettingAlias = resolver(allSelectors().stream()
                .filter(s -> !s.alias().equals("cubism.editor-history.semantic.art-path-brush-add-remove.setting"))
                .toList());
        assertWithheld(decodeChildren(
                        registry,
                        withoutBrushSettingAlias,
                        new GroupEntry(
                                "Brush missing setting alias",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new BrushAddRemoveEntry(brushSetting, brush, true))))
                .get(0));
        final VerifiedMemberResolver withoutExtOwnerAlias = resolver(allSelectors().stream()
                .filter(s -> !s.alias().equals("cubism.editor-history.semantic.editor-extension-add-remove.owner"))
                .toList());
        assertWithheld(decodeChildren(
                        registry,
                        withoutExtOwnerAlias,
                        new GroupEntry(
                                "Extension missing owner alias",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new EditorExtensionAddRemoveEntry(warpB, ext, true))))
                .get(0));
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "Extension null owner",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new EditorExtensionAddRemoveEntry(null, ext, true))))
                .get(0));
    }

    @Test
    void textureAtlasUpdateUsesOrthogonalScopeAndFailsClosedOnMissingAliasOrNullModelSource() {
        final VerifiedMemberResolver fullResolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final TextureAtlasDouble atlasBefore = new TextureAtlasDouble("atlas-1", "Atlas1", 0f);
        final TextureAtlasDouble atlasAfter = new TextureAtlasDouble("atlas-1", "Atlas1Updated", 1f);
        final TextureAtlasDouble atlasOther = new TextureAtlasDouble("atlas-2", "Atlas2", 0f);
        final List<TextureAtlasDouble> atlases = new ArrayList<>(List.of(atlasAfter));
        final TextureManagerDouble textureManager = new TextureManagerDouble(atlases);
        final ArtMeshDouble model = new ArtMeshDouble("ModelFinal", "ModelFinal", textureManager);
        final TextureManagerDouble otherTextureManager = new TextureManagerDouble(new ArrayList<>(List.of(atlasOther)));
        final ArtMeshDouble otherModel = new ArtMeshDouble("ModelOther", "ModelOther", otherTextureManager);
        final ArtMeshDouble meshA = new ArtMeshDouble("MeshA", "AfterA");

        // 1. Orthogonal TEXTURE_ATLAS scope does not conflict with DEFAULT PropertyUndo on model or meshA.
        final GroupEntry orthogonalGroup = new GroupEntry(
                "DEFAULT model/mesh edits + TEXTURE_ATLAS update",
                List.of(
                        propertyUndo("Rename model", model, "ModelBefore"),
                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                        new AtlasUpdateEntry(model, List.of("a1"), List.of("a1", "a2"))));
        final List<HistoryEntryDetail> orthogonalChildren = decodeChildren(registry, fullResolver, orthogonalGroup);
        assertEquals(HistoryAction.DetailLevel.FULL, orthogonalChildren.get(0).detailLevel());
        assertTrue(orthogonalChildren.get(0).degradationCode().isEmpty());
        assertEquals(HistoryAction.DetailLevel.FULL, orthogonalChildren.get(1).detailLevel());
        assertTrue(orthogonalChildren.get(1).degradationCode().isEmpty());

        // 2. UndoAddOrRemove_TextureAtlas on modelSource aligns on TargetScope.TEXTURE_ATLAS with AtlasUpdateEntry.
        final TextureAtlasAddRemoveUndo addRemoveSameModel = new TextureAtlasAddRemoveUndo(model, atlasAfter, true, 0);
        try (NativeHistoryDecodeContext sameModelContext = new NativeHistoryDecodeContext(fullResolver, true)) {
            final GroupEntry addRemoveSameModelGroup = new GroupEntry(
                    "UndoAddOrRemove_TextureAtlas + AtlasUpdate same model",
                    List.of(addRemoveSameModel, new AtlasUpdateEntry(model, List.of("a1"), List.of("a1", "a2"))));
            final NativeHistoryDecodeResult result = registry.decode(
                    addRemoveSameModelGroup, addRemoveSameModelGroup.presentationName(), sameModelContext, 0);
            assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome(), result.diagnosticId());
            assertFalse(sameModelContext.mayReadLiveTarget(addRemoveSameModel));
        }
        final TextureAtlasAddRemoveUndo addRemoveDistinctModel =
                new TextureAtlasAddRemoveUndo(model, atlasAfter, true, 0);
        try (NativeHistoryDecodeContext distinctModelContext = new NativeHistoryDecodeContext(fullResolver, true)) {
            final GroupEntry addRemoveDistinctModelGroup = new GroupEntry(
                    "UndoAddOrRemove_TextureAtlas + AtlasUpdate distinct model",
                    List.of(
                            addRemoveDistinctModel,
                            new AtlasUpdateEntry(otherModel, List.of("a1"), List.of("a1", "a2"))));
            final NativeHistoryDecodeResult result = registry.decode(
                    addRemoveDistinctModelGroup,
                    addRemoveDistinctModelGroup.presentationName(),
                    distinctModelContext,
                    0);
            assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome(), result.diagnosticId());
            assertTrue(distinctModelContext.mayReadLiveTarget(addRemoveDistinctModel));
        }

        // 3. SimpleUndo targeting CTextureManager is withheld before AtlasUpdateEntry on the same modelSource,
        // while staying FULL before an AtlasUpdateEntry on a distinct modelSource.
        final TextureManagerDouble beforeTextureManager = new TextureManagerDouble(List.of(atlasBefore));
        final GroupEntry simpleManagerConflictGroup = new GroupEntry(
                "SimpleUndo(CTextureManager) + AtlasUpdate same model",
                List.of(
                        new SimpleEntry("Edit texture manager", textureManager, beforeTextureManager, null),
                        new AtlasUpdateEntry(model, List.of("a1"), List.of("a1", "a2"))));
        assertWithheld(decodeChildren(registry, fullResolver, simpleManagerConflictGroup)
                .get(0));

        final GroupEntry simpleManagerDistinctGroup = new GroupEntry(
                "SimpleUndo(CTextureManager) + AtlasUpdate distinct model",
                List.of(
                        new SimpleEntry("Edit texture manager", textureManager, beforeTextureManager, null),
                        new AtlasUpdateEntry(otherModel, List.of("a1"), List.of("a1", "a2"))));
        final HistoryEntryDetail simpleManagerDistinct = decodeChildren(
                        registry, fullResolver, simpleManagerDistinctGroup)
                .get(0);
        assertEquals(HistoryAction.DetailLevel.FULL, simpleManagerDistinct.detailLevel());
        assertTrue(simpleManagerDistinct.degradationCode().isEmpty());

        // 4. ListUndo targeting textureAtlases is withheld before AtlasUpdateEntry on the same modelSource,
        // while staying FULL before an AtlasUpdateEntry on a distinct modelSource.
        final GroupEntry listAtlasesConflictGroup = new GroupEntry(
                "ListUndo(textureAtlases) + AtlasUpdate same model",
                List.of(
                        new ListEntry("Edit texture atlases", atlases, List.of(atlasBefore), null),
                        new AtlasUpdateEntry(model, List.of("a1"), List.of("a1", "a2"))));
        assertWithheld(
                decodeChildren(registry, fullResolver, listAtlasesConflictGroup).get(0));

        final GroupEntry listAtlasesDistinctGroup = new GroupEntry(
                "ListUndo(textureAtlases) + AtlasUpdate distinct model",
                List.of(
                        new ListEntry("Edit texture atlases", atlases, List.of(atlasBefore), null),
                        new AtlasUpdateEntry(otherModel, List.of("a1"), List.of("a1", "a2"))));
        final HistoryEntryDetail listAtlasesDistinct =
                decodeChildren(registry, fullResolver, listAtlasesDistinctGroup).get(0);
        assertEquals(HistoryAction.DetailLevel.FULL, listAtlasesDistinct.detailLevel());
        assertTrue(listAtlasesDistinct.degradationCode().isEmpty());

        // 5. Fail-closed when optional model-source, texture-manager, or texture-atlases alias is missing
        // or returns null.
        for (final String missingAlias : List.of(
                "cubism.editor-history.semantic.atlas-update.model-source",
                "cubism.editor-model.model-source.texture-manager",
                "cubism.editor-model.texture-manager.texture-atlases")) {
            final VerifiedMemberResolver withoutAlias = resolver(allSelectors().stream()
                    .filter(s -> !s.alias().equals(missingAlias))
                    .toList());
            assertWithheld(decodeChildren(
                            registry,
                            withoutAlias,
                            new GroupEntry(
                                    "AtlasUpdate missing " + missingAlias,
                                    List.of(
                                            propertyUndo("Rename meshA", meshA, "BeforeA"),
                                            new AtlasUpdateEntry(model, List.of("a1"), List.of("a1", "a2")))))
                    .get(0));
        }
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "AtlasUpdate null modelSource",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new AtlasUpdateEntry(null, List.of("a1"), List.of("a1", "a2")))))
                .get(0));
        final ArtMeshDouble modelNullManager = new ArtMeshDouble("ModelNullMgr", "ModelNullMgr", null);
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "AtlasUpdate null textureManager",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new AtlasUpdateEntry(modelNullManager, List.of("a1"), List.of("a1", "a2")))))
                .get(0));
        final ArtMeshDouble modelNullAtlases =
                new ArtMeshDouble("ModelNullAtlases", "ModelNullAtlases", new TextureManagerDouble(null));
        assertWithheld(decodeChildren(
                        registry,
                        fullResolver,
                        new GroupEntry(
                                "AtlasUpdate null textureAtlases",
                                List.of(
                                        propertyUndo("Rename meshA", meshA, "BeforeA"),
                                        new AtlasUpdateEntry(modelNullAtlases, List.of("a1"), List.of("a1", "a2")))))
                .get(0));
    }

    @Test
    void unrecognizedPolymorphicAddOrRemoveSubclassStillActsAsConservativeUnknownBarrier() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtMeshDouble model = new ArtMeshDouble("ModelMain", "ModelMain");
        final ArtMeshDouble meshA = new ArtMeshDouble("MeshA", "AfterA");

        final GroupEntry polymorphicGroup = new GroupEntry(
                "PropertyUndo + unrecognized AddOrRemove subclass",
                List.of(propertyUndo("Rename meshA", meshA, "BeforeA"), new UnrecognizedAddRemoveUndo(model, true, 0)));
        final List<HistoryEntryDetail> children = decodeChildren(registry, resolver, polymorphicGroup);
        assertWithheld(children.get(0));
    }

    private static List<HistoryEntryDetail> decodeChildren(
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final GroupEntry group) {
        final NativeHistoryDecodeResult result = registry.decode(resolver, group, group.presentationName(), true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome(), result.diagnosticId());
        return result.detail().orElseThrow().group().orElseThrow().children();
    }

    private static void assertWithheld(final HistoryEntryDetail detail) {
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), detail.degradationCode());
    }

    private static PropertyEntry propertyUndo(final String name, final NamedHost target, final String prevValue) {
        final KMutableProperty1<NamedHost, String> prop = new TestKotlinMutableProperty<>("name", NamedHost::getName);
        return new PropertyEntry(name, target, prop, prevValue);
    }

    private static VerifiedMemberResolver resolver(final List<StaticSelector> selectors) {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                ExactRouteGroupUndoWriterScanRegressionTest.class.getClassLoader());
    }

    private static StaticSelector field(
            final String alias, final Class<?> owner, final String name, final Class<?> type) {
        return StaticSelector.field(alias, internal(owner), name, "L" + internal(type) + ";", 0);
    }

    private static List<StaticSelector> allSelectors() {
        final List<StaticSelector> s = new ArrayList<>();
        // Entry + Group
        s.add(method(
                "cubism.editor-history.entry.presentation-name",
                BaseUndo.class,
                "presentationName",
                "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector("cubism.editor-history.semantic.group.class", internal(GroupEntry.class)));
        s.add(method("cubism.editor-history.semantic.group.edits", GroupEntry.class, "edits", "()Ljava/util/List;"));
        s.add(method("cubism.editor-history.semantic.group.count", GroupEntry.class, "count", "()I"));

        // PropertyUndo
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.property.class", internal(PropertyEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.property.name",
                PropertyEntry.class,
                "presentationName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-history.semantic.property.object",
                PropertyEntry.class,
                "getObject",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.property.property",
                PropertyEntry.class,
                "getProperty",
                desc(KMutableProperty1.class)));
        s.add(method(
                "cubism.editor-history.semantic.property.previous",
                PropertyEntry.class,
                "getPrevValue",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.property.post",
                PropertyEntry.class,
                "getPostValue",
                "()Ljava/lang/Object;"));
        s.add(method("cubism.editor-history.semantic.property.can-redo", PropertyEntry.class, "canRedo", "()Z"));

        // Shared model projection / IDs / GUIDs
        s.add(StaticSelector.classSelector("cubism.editor-model.art-mesh-source.class", internal(ArtMeshDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.art-path-source.class", internal(UnusedSourceDouble.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(WarpSourceDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.rotation-source.class", internal(UnusedSourceDouble.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(PartDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.glue-source.class", internal(UnusedSourceDouble.class)));
        s.add(method("cubism.editor-model.id.value", IdDouble.class, "getValue", "()Ljava/lang/String;"));
        s.add(method("cubism.editor-model.part-id.value", IdDouble.class, "getValue", "()Ljava/lang/String;"));
        s.add(method("cubism.editor-model.guid.value", GuidDouble.class, "getValue", "()Ljava/lang/String;"));
        s.add(method("cubism.editor-model.part-source.id", PartDouble.class, "getId", desc(IdDouble.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                ControllableDouble.class,
                "getId",
                desc(IdDouble.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                ControllableDouble.class,
                "getLocalName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.extensions",
                WarpSourceDouble.class,
                "getExtensions",
                "()Ljava/util/List;"));

        // DeformerOriginalShapeUndo
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.deformer-original-shape.class",
                internal(DeformerOriginalShapeEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.deformer",
                DeformerOriginalShapeEntry.class,
                "getTargetDeformerSource",
                desc(WarpSourceDouble.class)));
        s.add(field(
                "cubism.editor-history.semantic.deformer-original-shape.undo-backup",
                DeformerOriginalShapeEntry.class,
                "undoBackup",
                OriginalShapeBackupDouble.class));
        s.add(field(
                "cubism.editor-history.semantic.deformer-original-shape.redo-backup",
                DeformerOriginalShapeEntry.class,
                "redoBackup",
                OriginalShapeBackupDouble.class));
        s.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.backup-positions",
                OriginalShapeBackupDouble.class,
                "getPositions",
                "()[F"));
        s.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.backup-auto-refresh",
                OriginalShapeBackupDouble.class,
                "isAutoRefresh",
                "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.backup-creation-method",
                OriginalShapeBackupDouble.class,
                "getCreationMethod",
                desc(CreationMethodDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.backup-available",
                OriginalShapeBackupDouble.class,
                "isAvailable",
                "()Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.deformer-original-shape.extension-class",
                internal(OriginalShapeExtensionDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.extension-original-shape",
                OriginalShapeExtensionDouble.class,
                "getOriginalShape",
                desc(OriginalShapeBackupDouble.class)));

        // AddOrRemove base + selected exact subclasses
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.class", internal(BaseAddRemoveUndo.class)));
        s.add(method("cubism.editor-history.semantic.add-remove.is-add", BaseAddRemoveUndo.class, "isAdd", "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.index", BaseAddRemoveUndo.class, "getInsertIndex", "()I"));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.owner",
                BaseAddRemoveUndo.class,
                "getTarget",
                "()Ljava/lang/Object;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.drawable.class", internal(DrawableAddRemoveUndo.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.drawable.item",
                DrawableAddRemoveUndo.class,
                "getItem",
                desc(ArtMeshDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.raw-image-wrapper.class",
                internal(RawImageWrapperAddRemoveUndo.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.raw-image-wrapper.item",
                RawImageWrapperAddRemoveUndo.class,
                "getItem",
                desc(LayeredImageWrapperDouble.class)));
        s.add(method(
                "cubism.editor-model.layered-image-wrapper.image",
                LayeredImageWrapperDouble.class,
                "getImage",
                desc(ArtMeshDouble.class)));
        s.add(method("cubism.editor-model.layered-image.guid", ArtMeshDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method("cubism.editor-model.layered-image.name", ArtMeshDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.marker-attr.class",
                internal(MarkerAttrAddRemoveUndo.class)));
        s.add(field(
                "cubism.editor-history.semantic.add-remove.marker-attr.item",
                MarkerAttrAddRemoveUndo.class,
                "item",
                ArtMeshDouble.class));
        s.add(method("cubism.editor-model.attr.guid", ArtMeshDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method("cubism.editor-model.attr.name", ArtMeshDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.extension.class",
                internal(ModelExtensionAddRemoveUndo.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.extension.item",
                ModelExtensionAddRemoveUndo.class,
                "getItem",
                desc(ExtensionDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.extension.guid",
                ExtensionDouble.class,
                "getGuid",
                desc(GuidDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.auto-deformer-ignore.class",
                internal(AutoDeformerIgnoreAddRemoveUndo.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.auto-deformer-node.class",
                internal(AutoDeformerNodeAddRemoveUndo.class)));

        // PartMembership (both variants)
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.part-membership.class", internal(PartMembershipEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.part-membership.part",
                PartMembershipEntry.class,
                "getPart",
                desc(PartDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.part-membership.child",
                PartMembershipEntry.class,
                "getChild",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.part-membership.index", PartMembershipEntry.class, "getIndex", "()I"));
        s.add(method(
                "cubism.editor-history.semantic.part-membership.is-add", PartMembershipEntry.class, "isAdd", "()Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.part-membership.handler.class",
                internal(PartMembershipHandlerEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.part-membership.handler.part",
                PartMembershipHandlerEntry.class,
                "getPart",
                desc(PartDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.part-membership.handler.child",
                PartMembershipHandlerEntry.class,
                "getChild",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.part-membership.handler.index",
                PartMembershipHandlerEntry.class,
                "getIndex",
                "()I"));
        s.add(method(
                "cubism.editor-history.semantic.part-membership.handler.is-add",
                PartMembershipHandlerEntry.class,
                "isAdd",
                "()Z"));

        // MorphTarget (all 3 routes) + container getters + SimpleUndo/ListUndo
        s.add(method(
                "cubism.editor-model.parameter-controllable.keyforms",
                ControllableDouble.class,
                "getKeyforms",
                "()Ljava/util/List;"));
        s.add(method(
                "cubism.editor-model.parameter-controllable.morph-target-set",
                ControllableDouble.class,
                "getKeyformMorphTargetSet",
                desc(MorphTargetSetDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.morph-target-set.class", internal(MorphTargetSetDouble.class)));
        s.add(method(
                "cubism.editor-model.morph-target-set.owner",
                MorphTargetSetDouble.class,
                "getOwner",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.morph-target-set.morph-targets",
                MorphTargetSetDouble.class,
                "getMorphTargets",
                "()Ljava/util/List;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.morph-target.class", internal(MorphTargetDouble.class)));
        s.add(StaticSelector.classSelector("cubism.editor-history.semantic.simple.class", internal(SimpleEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.simple.target",
                SimpleEntry.class,
                "getTargetData",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.simple.undo",
                SimpleEntry.class,
                "getUndoData",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.simple.redo",
                SimpleEntry.class,
                "getRedoData",
                "()Ljava/lang/Object;"));
        s.add(StaticSelector.classSelector("cubism.editor-history.semantic.list.class", internal(ListEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.list.target", ListEntry.class, "getTargetData", "()Ljava/util/List;"));
        s.add(method("cubism.editor-history.semantic.list.undo", ListEntry.class, "getUndoData", "()Ljava/util/List;"));
        s.add(method("cubism.editor-history.semantic.list.redo", ListEntry.class, "getRedoData", "()Ljava/util/List;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.guides-setting.class", internal(GuideSettingDouble.class)));
        s.add(method(
                "cubism.editor-model.guides-setting.guides-modeling",
                GuideSettingDouble.class,
                "getGuidesModeling",
                "()Ljava/util/List;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.guide-modeling.class", internal(GuideItemDouble.class)));
        s.add(method(
                "cubism.editor-model.guide-modeling.guid", GuideItemDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method("cubism.editor-model.guide-modeling.position", GuideItemDouble.class, "getPosition", "()F"));
        s.add(method(
                "cubism.editor-model.guide-modeling.memo", GuideItemDouble.class, "getMemo", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.morph-target-add.class", internal(MorphTargetAddEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-add.obj",
                MorphTargetAddEntry.class,
                "getObj",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-add.morph-target",
                MorphTargetAddEntry.class,
                "getMorphTarget",
                desc(MorphTargetDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-add.is-add", MorphTargetAddEntry.class, "isAdd", "()Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.morph-target-param.class", internal(MorphTargetParamEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-param.morph-target",
                MorphTargetParamEntry.class,
                "getMorphTarget",
                desc(MorphTargetDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-param.old-parameter-guid",
                MorphTargetParamEntry.class,
                "getOldParameterGuid",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-param.new-parameter-guid",
                MorphTargetParamEntry.class,
                "getNewParameterGuid",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-param.old-value",
                MorphTargetParamEntry.class,
                "getUndoData",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-param.new-value",
                MorphTargetParamEntry.class,
                "getRedoData",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.morph-target.owner", MorphTargetDouble.class, "getOwner", "()Ljava/lang/Object;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.morph-target-base-param.class",
                internal(MorphTargetBaseParamEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-base-param.map",
                MorphTargetBaseParamEntry.class,
                "getMap",
                desc(ArtMeshDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-base-param.old-entries",
                MorphTargetBaseParamEntry.class,
                "getOldEntries",
                "()Ljava/util/Map;"));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-base-param.new-entries",
                MorphTargetBaseParamEntry.class,
                "getNewEntries",
                "()Ljava/util/Map;"));

        // ParamCtrlElement (MARKER & POINT)
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.param-ctrl-marker.class", internal(ParamCtrlMarkerEntry.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.param-ctrl-point.class", internal(ParamCtrlPointEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.param-ctrl-element.is-add",
                BaseParamCtrlElementEntry.class,
                "isAdd",
                "()Z"));
        s.add(field(
                "cubism.editor-history.semantic.param-ctrl-element.owner",
                BaseParamCtrlElementEntry.class,
                "ownerOption",
                Object.class));
        s.add(field(
                "cubism.editor-history.semantic.param-ctrl-element.list",
                BaseParamCtrlElementEntry.class,
                "list",
                Object.class));
        s.add(field(
                "cubism.editor-history.semantic.param-ctrl-element.element",
                BaseParamCtrlElementEntry.class,
                "element",
                ArtMeshDouble.class));
        s.add(method(
                "cubism.editor-history.semantic.param-ctrl-element.element-guid",
                ArtMeshDouble.class,
                "getGuid",
                desc(GuidDouble.class)));

        // Brush & Extension
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.art-path-brush-add-remove.class", internal(BrushAddRemoveEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-add-remove.setting",
                BrushAddRemoveEntry.class,
                "getSetting",
                desc(ArtMeshDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-add-remove.brush",
                BrushAddRemoveEntry.class,
                "getBrush",
                desc(BrushDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-add-remove.is-add",
                BrushAddRemoveEntry.class,
                "isAdd",
                "()Z"));
        s.add(method("cubism.editor-model.art-path-brush.guid", BrushDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method("cubism.editor-model.art-path-brush.name", BrushDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.editor-extension-add-remove.class",
                internal(EditorExtensionAddRemoveEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.editor-extension-add-remove.owner",
                EditorExtensionAddRemoveEntry.class,
                "getOwner",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.editor-extension-add-remove.extension",
                EditorExtensionAddRemoveEntry.class,
                "getExtension",
                desc(ExtensionDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.editor-extension-add-remove.is-add",
                EditorExtensionAddRemoveEntry.class,
                "isAdd",
                "()Z"));

        // TextureAtlasUpdate, UndoAddOrRemove_TextureAtlas, SimpleUndo, ListUndo
        s.add(StaticSelector.classSelector("cubism.editor-history.semantic.simple.class", internal(SimpleEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.simple.target",
                SimpleEntry.class,
                "getTargetData",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.simple.undo",
                SimpleEntry.class,
                "getUndoData",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.simple.redo",
                SimpleEntry.class,
                "getRedoData",
                "()Ljava/lang/Object;"));
        s.add(StaticSelector.classSelector("cubism.editor-history.semantic.list.class", internal(ListEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.list.target", ListEntry.class, "getTargetList", "()Ljava/util/List;"));
        s.add(method("cubism.editor-history.semantic.list.undo", ListEntry.class, "getUndoList", "()Ljava/util/List;"));
        s.add(method("cubism.editor-history.semantic.list.redo", ListEntry.class, "getRedoList", "()Ljava/util/List;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.texture-atlas.class",
                internal(TextureAtlasAddRemoveUndo.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.texture-atlas.item",
                TextureAtlasAddRemoveUndo.class,
                "getItem",
                desc(TextureAtlasDouble.class)));
        s.add(method(
                "cubism.editor-model.texture-atlas.name", TextureAtlasDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.guides-setting.class", internal(TextureManagerDouble.class)));
        s.add(method(
                "cubism.editor-model.guides-setting.guides-modeling",
                TextureManagerDouble.class,
                "getTextureAtlases",
                "()Ljava/util/List;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.guide-modeling.class", internal(TextureAtlasDouble.class)));
        s.add(method(
                "cubism.editor-model.guide-modeling.guid",
                TextureAtlasDouble.class,
                "getGuid",
                desc(GuidDouble.class)));
        s.add(method("cubism.editor-model.guide-modeling.position", TextureAtlasDouble.class, "getPosition", "()F"));
        s.add(method(
                "cubism.editor-model.guide-modeling.memo",
                TextureAtlasDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.model-source.texture-manager",
                ArtMeshDouble.class,
                "getTextureManager",
                desc(TextureManagerDouble.class)));
        s.add(method(
                "cubism.editor-model.texture-manager.texture-atlases",
                TextureManagerDouble.class,
                "getTextureAtlases",
                "()Ljava/util/List;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.atlas-update.class", internal(AtlasUpdateEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.atlas-update.model-source",
                AtlasUpdateEntry.class,
                "getModelSource",
                desc(ArtMeshDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.atlas-update.before",
                AtlasUpdateEntry.class,
                "getBefore",
                "()Ljava/util/List;"));
        s.add(method(
                "cubism.editor-history.semantic.atlas-update.after",
                AtlasUpdateEntry.class,
                "getAfter",
                "()Ljava/util/List;"));
        return s;
    }

    public interface NamedHost {
        String getName();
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

    public static final class PropertyEntry extends BaseUndo {
        private final Object object;
        private final KMutableProperty1<?, ?> property;
        private final Object prevValue;

        PropertyEntry(
                final String name,
                final Object object,
                final KMutableProperty1<?, ?> property,
                final Object prevValue) {
            super(name);
            this.object = object;
            this.property = property;
            this.prevValue = prevValue;
        }

        public Object getObject() {
            return object;
        }

        public KMutableProperty1<?, ?> getProperty() {
            return property;
        }

        public Object getPrevValue() {
            return prevValue;
        }

        public Object getPostValue() {
            return null;
        }

        public boolean canRedo() {
            return false;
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

    public abstract static class ControllableDouble implements NamedHost {
        private final IdDouble id;
        private final String localName;
        private List<Object> keyforms;
        private MorphTargetSetDouble keyformMorphTargetSet;

        ControllableDouble(final String id, final String localName) {
            this.id = new IdDouble(id);
            this.localName = localName;
            this.keyforms = new ArrayList<>();
            this.keyformMorphTargetSet = new MorphTargetSetDouble(this, new ArrayList<>());
        }

        public IdDouble getId() {
            return id;
        }

        public String getLocalName() {
            return localName;
        }

        public List<Object> getKeyforms() {
            return keyforms;
        }

        public MorphTargetSetDouble getKeyformMorphTargetSet() {
            return keyformMorphTargetSet;
        }

        void setKeyforms(final List<Object> keyforms) {
            this.keyforms = keyforms;
        }

        void setKeyformMorphTargetSet(final MorphTargetSetDouble keyformMorphTargetSet) {
            this.keyformMorphTargetSet = keyformMorphTargetSet;
        }

        @Override
        public String getName() {
            return localName;
        }
    }

    public static class ArtMeshDouble extends ControllableDouble {
        private final GuidDouble guid;
        private final TextureManagerDouble textureManager;

        ArtMeshDouble(final String id, final String localName) {
            this(id, localName, null);
        }

        ArtMeshDouble(final String id, final String localName, final TextureManagerDouble textureManager) {
            super(id, localName);
            this.guid = new GuidDouble(id);
            this.textureManager = textureManager;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public TextureManagerDouble getTextureManager() {
            return textureManager;
        }

        @Override
        public String getName() {
            return getLocalName();
        }
    }

    public static final class UnusedSourceDouble extends ControllableDouble {
        UnusedSourceDouble(final String id, final String localName) {
            super(id, localName);
        }
    }

    public static final class WarpSourceDouble extends ControllableDouble {
        private final List<Object> extensions;

        WarpSourceDouble(final String id, final String localName, final List<Object> extensions) {
            super(id, localName);
            this.extensions = extensions;
        }

        public List<Object> getExtensions() {
            return extensions;
        }
    }

    public static final class PartDouble extends ControllableDouble {
        PartDouble(final String id, final String name) {
            super(id, name);
        }

        @Override
        public IdDouble getId() {
            return super.getId();
        }
    }

    public static final class LayeredImageWrapperDouble {
        private final ArtMeshDouble image;

        LayeredImageWrapperDouble(final ArtMeshDouble image) {
            this.image = image;
        }

        public ArtMeshDouble getImage() {
            return image;
        }
    }

    public static final class ExtensionDouble {
        private final GuidDouble guid;

        ExtensionDouble(final String guid) {
            this.guid = new GuidDouble(guid);
        }

        public GuidDouble getGuid() {
            return guid;
        }
    }

    public static final class BrushDouble extends ArtMeshDouble {
        BrushDouble(final String guid, final String name) {
            super(guid, name);
        }
    }

    public static final class MorphTargetDouble extends ArtMeshDouble {
        private final Object owner;

        MorphTargetDouble(final Object owner, final String name) {
            super("morph-" + name, name);
            this.owner = owner;
        }

        public Object getOwner() {
            return owner;
        }
    }

    public static final class MorphTargetSetDouble {
        private final Object owner;
        private final List<Object> morphTargets;

        MorphTargetSetDouble(final Object owner, final List<Object> morphTargets) {
            this.owner = owner;
            this.morphTargets = morphTargets;
        }

        public Object getOwner() {
            return owner;
        }

        public List<Object> getMorphTargets() {
            return morphTargets;
        }
    }

    public static final class SimpleEntry extends BaseUndo {
        private final Object target;
        private final Object undoData;
        private final Object redoData;

        SimpleEntry(final String name, final Object target, final Object undoData, final Object redoData) {
            super(name);
            this.target = target;
            this.undoData = undoData;
            this.redoData = redoData;
        }

        public Object getTargetData() {
            return target;
        }

        public Object getUndoData() {
            return undoData;
        }

        public Object getRedoData() {
            return redoData;
        }
    }

    public static final class ListEntry extends BaseUndo {
        private final List<Object> target;
        private final List<Object> undoData;
        private final List<Object> redoData;

        ListEntry(
                final String name,
                final List<Object> target,
                final List<Object> undoData,
                final List<Object> redoData) {
            super(name);
            this.target = target;
            this.undoData = undoData;
            this.redoData = redoData;
        }

        public List<Object> getTargetData() {
            return target;
        }

        public List<Object> getUndoData() {
            return undoData;
        }

        public List<Object> getRedoData() {
            return redoData;
        }
    }

    public static final class GuideSettingDouble {
        private final List<Object> guides;

        GuideSettingDouble(final List<Object> guides) {
            this.guides = guides;
        }

        public List<Object> getGuidesModeling() {
            return guides;
        }
    }

    public static final class GuideItemDouble {
        private final GuidDouble guid;
        private final float position;
        private final String memo;

        GuideItemDouble(final String guid, final float position, final String memo) {
            this.guid = new GuidDouble(guid);
            this.position = position;
            this.memo = memo;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public float getPosition() {
            return position;
        }

        public String getMemo() {
            return memo;
        }
    }

    public enum CreationMethodDouble {
        DEFORMER_CREATED,
        MANUAL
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

    public static final class OriginalShapeExtensionDouble {
        private final OriginalShapeBackupDouble originalShape;

        OriginalShapeExtensionDouble(final OriginalShapeBackupDouble originalShape) {
            this.originalShape = originalShape;
        }

        public OriginalShapeBackupDouble getOriginalShape() {
            return originalShape;
        }
    }

    public static final class DeformerOriginalShapeEntry extends BaseUndo {
        private final WarpSourceDouble deformer;
        public final OriginalShapeBackupDouble undoBackup;
        public final OriginalShapeBackupDouble redoBackup;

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

    public abstract static class BaseAddRemoveUndo extends BaseUndo {
        private final Object target;
        private final boolean add;
        private final int insertIndex;

        BaseAddRemoveUndo(final String name, final Object target, final boolean add, final int insertIndex) {
            super(name);
            this.target = target;
            this.add = add;
            this.insertIndex = insertIndex;
        }

        public Object getTarget() {
            return target;
        }

        public boolean isAdd() {
            return add;
        }

        public int getInsertIndex() {
            return insertIndex;
        }
    }

    public static final class DrawableAddRemoveUndo extends BaseAddRemoveUndo {
        private final ArtMeshDouble item;

        DrawableAddRemoveUndo(final Object target, final ArtMeshDouble item, final boolean add, final int idx) {
            super("AddOrRemoveDrawable", target, add, idx);
            this.item = item;
        }

        public ArtMeshDouble getItem() {
            return item;
        }
    }

    public static final class RawImageWrapperAddRemoveUndo extends BaseAddRemoveUndo {
        private final LayeredImageWrapperDouble item;

        RawImageWrapperAddRemoveUndo(
                final Object target, final LayeredImageWrapperDouble item, final boolean add, final int idx) {
            super("AddOrRemoveRawImageWrapper", target, add, idx);
            this.item = item;
        }

        public LayeredImageWrapperDouble getItem() {
            return item;
        }
    }

    public static final class MarkerAttrAddRemoveUndo extends BaseAddRemoveUndo {
        public final ArtMeshDouble item;

        MarkerAttrAddRemoveUndo(final Object target, final ArtMeshDouble item, final boolean add, final int idx) {
            super("AddOrRemoveMarkerAttr", target, add, idx);
            this.item = item;
        }
    }

    public static final class ModelExtensionAddRemoveUndo extends BaseAddRemoveUndo {
        private final ExtensionDouble item;

        ModelExtensionAddRemoveUndo(final Object target, final ExtensionDouble item, final boolean add, final int idx) {
            super("AddOrRemoveModelExtension", target, add, idx);
            this.item = item;
        }

        public ExtensionDouble getItem() {
            return item;
        }
    }

    public static final class AutoDeformerIgnoreAddRemoveUndo extends BaseAddRemoveUndo {
        AutoDeformerIgnoreAddRemoveUndo(final Object target, final boolean add, final int idx) {
            super("AddOrRemoveAutoDeformerIgnore", target, add, idx);
        }
    }

    public static final class AutoDeformerNodeAddRemoveUndo extends BaseAddRemoveUndo {
        AutoDeformerNodeAddRemoveUndo(final Object target, final boolean add, final int idx) {
            super("AddOrRemoveAutoDeformerNode", target, add, idx);
        }
    }

    public static final class UnrecognizedAddRemoveUndo extends BaseAddRemoveUndo {
        UnrecognizedAddRemoveUndo(final Object target, final boolean add, final int idx) {
            super("UnrecognizedAddOrRemove", target, add, idx);
        }
    }

    public static final class PartMembershipEntry extends BaseUndo {
        private final PartDouble part;
        private final Object child;
        private final int index;
        private final boolean add;

        PartMembershipEntry(final PartDouble part, final Object child, final int index, final boolean add) {
            super("AddOrRemovePartChild");
            this.part = part;
            this.child = child;
            this.index = index;
            this.add = add;
        }

        public PartDouble getPart() {
            return part;
        }

        public Object getChild() {
            return child;
        }

        public int getIndex() {
            return index;
        }

        public boolean isAdd() {
            return add;
        }
    }

    public static final class PartMembershipHandlerEntry extends BaseUndo {
        private final PartDouble part;
        private final Object child;
        private final int index;
        private final boolean add;

        PartMembershipHandlerEntry(final PartDouble part, final Object child, final int index, final boolean add) {
            super("HandlerAddOrRemovePartChild");
            this.part = part;
            this.child = child;
            this.index = index;
            this.add = add;
        }

        public PartDouble getPart() {
            return part;
        }

        public Object getChild() {
            return child;
        }

        public int getIndex() {
            return index;
        }

        public boolean isAdd() {
            return add;
        }
    }

    public static final class MorphTargetAddEntry extends BaseUndo {
        private final Object obj;
        private final MorphTargetDouble morphTarget;
        private final boolean add;

        MorphTargetAddEntry(final Object obj, final MorphTargetDouble morphTarget, final boolean add) {
            super("AddMorphTargetUndoRedo");
            this.obj = obj;
            this.morphTarget = morphTarget;
            this.add = add;
        }

        public Object getObj() {
            return obj;
        }

        public MorphTargetDouble getMorphTarget() {
            return morphTarget;
        }

        public boolean isAdd() {
            return add;
        }
    }

    public static final class MorphTargetParamEntry extends BaseUndo {
        private final MorphTargetDouble morphTarget;
        private final Object undoData;
        private final Object redoData;

        MorphTargetParamEntry(final MorphTargetDouble morphTarget, final Object undoData, final Object redoData) {
            super("ChangeMorphTargetParameterUndoRedo");
            this.morphTarget = morphTarget;
            this.undoData = undoData;
            this.redoData = redoData;
        }

        public MorphTargetDouble getMorphTarget() {
            return morphTarget;
        }

        public Object getOldParameterGuid() {
            return null;
        }

        public Object getNewParameterGuid() {
            return null;
        }

        public Object getUndoData() {
            return undoData;
        }

        public Object getRedoData() {
            return redoData;
        }
    }

    public static final class MorphTargetBaseParamEntry extends BaseUndo {
        private final ArtMeshDouble map;
        private final java.util.Map<String, Float> oldEntries;
        private final java.util.Map<String, Float> newEntries;

        MorphTargetBaseParamEntry(
                final ArtMeshDouble map, final String paramId, final Float before, final Float after) {
            super("ChangeEditBaseParameterUndo");
            this.map = map;
            this.oldEntries = java.util.Map.of(paramId, before);
            this.newEntries = java.util.Map.of(paramId, after);
        }

        public ArtMeshDouble getMap() {
            return map;
        }

        public java.util.Map<String, Float> getOldEntries() {
            return oldEntries;
        }

        public java.util.Map<String, Float> getNewEntries() {
            return newEntries;
        }
    }

    public abstract static class BaseParamCtrlElementEntry extends BaseUndo {
        public final Object ownerOption;
        public final Object list;
        public final ArtMeshDouble element;
        private final boolean add;

        BaseParamCtrlElementEntry(
                final String name,
                final Object ownerOption,
                final Object list,
                final ArtMeshDouble element,
                final boolean add) {
            super(name);
            this.ownerOption = ownerOption;
            this.list = list;
            this.element = element;
            this.add = add;
        }

        public boolean isAdd() {
            return add;
        }
    }

    public static final class ParamCtrlMarkerEntry extends BaseParamCtrlElementEntry {
        ParamCtrlMarkerEntry(final Object owner, final Object list, final ArtMeshDouble element, final boolean add) {
            super("ParamCtrlMarker", owner, list, element, add);
        }
    }

    public static final class ParamCtrlPointEntry extends BaseParamCtrlElementEntry {
        ParamCtrlPointEntry(final Object owner, final Object list, final ArtMeshDouble element, final boolean add) {
            super("ParamCtrlPoint", owner, list, element, add);
        }
    }

    public static final class BrushAddRemoveEntry extends BaseUndo {
        private final ArtMeshDouble setting;
        private final BrushDouble brush;
        private final boolean add;

        BrushAddRemoveEntry(final ArtMeshDouble setting, final BrushDouble brush, final boolean add) {
            super("AddOrRemoveBrush");
            this.setting = setting;
            this.brush = brush;
            this.add = add;
        }

        public ArtMeshDouble getSetting() {
            return setting;
        }

        public BrushDouble getBrush() {
            return brush;
        }

        public boolean isAdd() {
            return add;
        }
    }

    public static final class EditorExtensionAddRemoveEntry extends BaseUndo {
        private final Object owner;
        private final ExtensionDouble extension;
        private final boolean add;

        EditorExtensionAddRemoveEntry(final Object owner, final ExtensionDouble extension, final boolean add) {
            super("AddOrRemoveExtension");
            this.owner = owner;
            this.extension = extension;
            this.add = add;
        }

        public Object getOwner() {
            return owner;
        }

        public ExtensionDouble getExtension() {
            return extension;
        }

        public boolean isAdd() {
            return add;
        }
    }

    public static final class TextureManagerDouble {
        private final List<TextureAtlasDouble> textureAtlases;

        TextureManagerDouble(final List<TextureAtlasDouble> textureAtlases) {
            this.textureAtlases = textureAtlases;
        }

        public List<TextureAtlasDouble> getTextureAtlases() {
            return textureAtlases;
        }
    }

    public static final class TextureAtlasDouble {
        private final GuidDouble guid;
        private final String name;
        private final float position;

        TextureAtlasDouble(final String guid, final String name, final float position) {
            this.guid = new GuidDouble(guid);
            this.name = name;
            this.position = position;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public float getPosition() {
            return position;
        }
    }

    public static final class TextureAtlasAddRemoveUndo extends BaseAddRemoveUndo {
        private final TextureAtlasDouble item;

        TextureAtlasAddRemoveUndo(
                final Object target, final TextureAtlasDouble item, final boolean add, final int idx) {
            super("AddOrRemoveTextureAtlas", target, add, idx);
            this.item = item;
        }

        public TextureAtlasDouble getItem() {
            return item;
        }
    }

    public static final class SimpleEntry extends BaseUndo {
        private final Object targetData;
        private final Object undoData;
        private final Object redoData;

        SimpleEntry(final String name, final Object targetData, final Object undoData, final Object redoData) {
            super(name);
            this.targetData = targetData;
            this.undoData = undoData;
            this.redoData = redoData;
        }

        public Object getTargetData() {
            return targetData;
        }

        public Object getUndoData() {
            return undoData;
        }

        public Object getRedoData() {
            return redoData;
        }
    }

    public static final class ListEntry extends BaseUndo {
        private final List<?> targetList;
        private final List<?> undoList;
        private final List<?> redoList;

        ListEntry(final String name, final List<?> targetList, final List<?> undoList, final List<?> redoList) {
            super(name);
            this.targetList = targetList;
            this.undoList = undoList;
            this.redoList = redoList;
        }

        public List<?> getTargetList() {
            return targetList;
        }

        public List<?> getUndoList() {
            return undoList;
        }

        public List<?> getRedoList() {
            return redoList;
        }
    }

    public static final class AtlasUpdateEntry extends BaseUndo {
        private final ArtMeshDouble modelSource;
        private final List<String> before;
        private final List<String> after;

        AtlasUpdateEntry(final ArtMeshDouble modelSource, final List<String> before, final List<String> after) {
            super("Undo_atlasUpdate");
            this.modelSource = modelSource;
            this.before = before;
            this.after = after;
        }

        public ArtMeshDouble getModelSource() {
            return modelSource;
        }

        public List<String> getBefore() {
            return before;
        }

        public List<String> getAfter() {
            return after;
        }
    }

    private static final class TestKotlinMutableProperty<T, V> implements KMutableProperty1<T, V> {
        private final String name;
        private final java.util.function.Function<T, V> reader;

        TestKotlinMutableProperty(final String name, final java.util.function.Function<T, V> reader) {
            this.name = name;
            this.reader = reader;
        }

        @Override
        public V get(final T receiver) {
            return reader.apply(receiver);
        }

        @Override
        public V invoke(final T receiver) {
            return reader.apply(receiver);
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public void set(final T receiver, final V value) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object getDelegate(final T receiver) {
            return null;
        }

        @Override
        public KProperty1.Getter<T, V> getGetter() {
            throw new UnsupportedOperationException();
        }

        @Override
        public KMutableProperty1.Setter<T, V> getSetter() {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isLateinit() {
            return false;
        }

        @Override
        public boolean isConst() {
            return false;
        }

        @Override
        public List<java.lang.annotation.Annotation> getAnnotations() {
            return List.of();
        }

        @Override
        public List<KParameter> getParameters() {
            return List.of();
        }

        @Override
        public KType getReturnType() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<KTypeParameter> getTypeParameters() {
            return List.of();
        }

        @Override
        public KVisibility getVisibility() {
            return KVisibility.PUBLIC;
        }

        @Override
        public boolean isFinal() {
            return true;
        }

        @Override
        public boolean isOpen() {
            return false;
        }

        @Override
        public boolean isAbstract() {
            return false;
        }

        @Override
        public boolean isSuspend() {
            return false;
        }

        @Override
        public V call(final Object... args) {
            throw new UnsupportedOperationException();
        }

        @Override
        public V callBy(final java.util.Map<KParameter, ?> args) {
            throw new UnsupportedOperationException();
        }
    }
}
