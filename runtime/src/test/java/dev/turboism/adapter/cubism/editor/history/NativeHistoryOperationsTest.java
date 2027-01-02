package dev.turboism.adapter.cubism.editor.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryRelationChange;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Verifies the native-entry to semantic-operation mapping stays structural and conservative. */
class NativeHistoryOperationsTest {

    @Test
    void aParentMoveUsesTheDraggedRotationDeformerInsteadOfItsChildGeometry() {
        final var parent = new HistoryTarget("ROTATION_DEFORMER", Optional.of("rotation-1"), Optional.of("Halos"));
        final var child = new HistoryTarget("WARP_DEFORMER", Optional.of("warp-1"), Optional.of("Halos"));
        final var pointEdit = new HistoryEntryDetail(
                "Host edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(child),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("controlPointPositions"),
                        Optional.empty(),
                        Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.of("history.form-scope-unresolved"));

        final var moved = CanvasMoveGesture.project(parent, false, pointEdit.summary(), pointEdit);

        assertEquals(List.of(parent), moved.targets());
        assertEquals(HistoryChange.Operation.MOVE, moved.changes().get(0).operation());
        assertEquals(
                Optional.of("rotation-1"),
                NativeHistoryOperations.resolve(moved).subjectId());
    }

    @Test
    void aJoinRelationProvesTheHierarchyParentOperationForItsChild() {
        final NativeHistoryOperations.Resolution resolution =
                NativeHistoryOperations.resolve(relation(HistoryRelationChange.Kind.PART_MEMBERSHIP, "ART_MESH", true));

        assertEquals(CubismOperation.SET_HIERARCHY_PARENT, resolution.operation());
        assertEquals(Optional.of("mesh-1"), resolution.subjectId());
    }

    @Test
    void aLeaveRelationProvesTheDetachOperation() {
        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(
                relation(HistoryRelationChange.Kind.PART_MEMBERSHIP, "WARP_DEFORMER", false));

        assertEquals(CubismOperation.DETACH_HIERARCHY_PARENT, resolution.operation());
        assertEquals(Optional.of("mesh-1"), resolution.subjectId());
    }

    @Test
    void aDeformerParentChangeMapsThroughTheSameStructure() {
        assertEquals(
                CubismOperation.SET_HIERARCHY_PARENT,
                NativeHistoryOperations.resolve(
                                relation(HistoryRelationChange.Kind.DEFORMER_PARENT, "ROTATION_DEFORMER", true))
                        .operation());
    }

    @Test
    void aPartChildIsAlsoTheSubjectOfItsHierarchyChange() {
        // The moved object is the subject whatever its admitted type is: a Part drag moves a Part,
        // and dropping the subject would leave the event pointing at nothing.
        final NativeHistoryOperations.Resolution resolution =
                NativeHistoryOperations.resolve(relation(HistoryRelationChange.Kind.PART_MEMBERSHIP, "PART", true));

        assertEquals(CubismOperation.SET_HIERARCHY_PARENT, resolution.operation());
        assertEquals(Optional.of("mesh-1"), resolution.subjectId());
    }

    @Test
    void anEntryWithoutAProvenRelationFallsBackToTheGenericEditorCommand() {
        final HistoryEntryDetail plain = new HistoryEntryDetail(
                "Rename part",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.empty(),
                        Optional.of("name"),
                        Optional.empty(),
                        Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.of("history.detail.unsupported"));

        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(plain).operation());
        assertTrue(NativeHistoryOperations.resolve(plain).subjectId().isEmpty());
    }

    @Test
    void artMeshOpacityDrawOrderAndColorChannelsResolveToDistinctOperations() {
        final NativeHistoryOperations.Resolution opacity = NativeHistoryOperations.resolve(appearance("opacity"));
        assertEquals(CubismOperation.SET_DRAWABLE_OPACITY, opacity.operation());
        assertEquals(Optional.of("mesh-1"), opacity.subjectId());

        final NativeHistoryOperations.Resolution drawOrder = NativeHistoryOperations.resolve(appearance("drawOrder"));
        assertEquals(CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDER, drawOrder.operation());
        assertEquals(Optional.of("mesh-1"), drawOrder.subjectId());

        for (final String colorProperty : List.of("multiplyColor", "screenColor")) {
            final NativeHistoryOperations.Resolution color = NativeHistoryOperations.resolve(appearance(colorProperty));
            assertEquals(CubismOperation.SET_DRAWABLE_COLOR, color.operation(), colorProperty);
            assertEquals(Optional.of("mesh-1"), color.subjectId(), colorProperty);
        }
    }

    @Test
    void aValueChangeOutsideMappedOperationsStaysGeneric() {
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(appearance("unadmittedProperty"))
                        .operation());
    }

    @Test
    void aVertexPositionsChangeProvesKeyformPositionsAndNeverProvesAMove() {
        final NativeHistoryOperations.Resolution resolution =
                NativeHistoryOperations.resolve(appearance("vertexPositions"));

        assertEquals(CubismOperation.SET_DRAWABLE_KEYFORM_POSITIONS, resolution.operation());
        assertEquals(Optional.of("mesh-1"), resolution.subjectId());
    }

    @Test
    void singleTargetAdmittedPropertiesResolveToTypedOperationsWithSubjectId() {
        assertTyped("ART_MESH", "mesh-1", "visible", CubismOperation.SET_DRAWABLE_VISIBLE);
        assertTyped("ART_MESH", "mesh-1", "locked", CubismOperation.SET_DRAWABLE_LOCKED);
        assertTyped("ART_MESH", "mesh-1", "meshTopology", CubismOperation.REPLACE_DRAWABLE_GEOMETRY);

        assertTyped("WARP_DEFORMER", "warp-1", "opacity", CubismOperation.SET_DEFORMER_OPACITY);
        assertTyped("WARP_DEFORMER", "warp-1", "visible", CubismOperation.SET_DEFORMER_VISIBLE);
        assertTyped("WARP_DEFORMER", "warp-1", "locked", CubismOperation.SET_DEFORMER_LOCKED);
        assertTyped("WARP_DEFORMER", "warp-1", "controlPointPositions", CubismOperation.REPLACE_WARP_DEFORMER_GRID);
        assertTyped("WARP_DEFORMER", "warp-1", "col", CubismOperation.REPLACE_WARP_DEFORMER_GRID);
        assertTyped("WARP_DEFORMER", "warp-1", "row", CubismOperation.REPLACE_WARP_DEFORMER_GRID);

        assertTyped("ROTATION_DEFORMER", "rot-1", "opacity", CubismOperation.SET_DEFORMER_OPACITY);
        assertTyped("ROTATION_DEFORMER", "rot-1", "visible", CubismOperation.SET_DEFORMER_VISIBLE);
        assertTyped("ROTATION_DEFORMER", "rot-1", "locked", CubismOperation.SET_DEFORMER_LOCKED);
        assertTyped("ROTATION_DEFORMER", "rot-1", "angle", CubismOperation.SET_ROTATION_DEFORMER_BASE_ANGLE);
        assertTyped("ROTATION_DEFORMER", "rot-1", "origin", CubismOperation.REPLACE_ROTATION_DEFORMER_FORM);
        assertTyped("ROTATION_DEFORMER", "rot-1", "scale", CubismOperation.REPLACE_ROTATION_DEFORMER_FORM);
        assertTyped("ROTATION_DEFORMER", "rot-1", "reflectX", CubismOperation.REPLACE_ROTATION_DEFORMER_FORM);
        assertTyped("ROTATION_DEFORMER", "rot-1", "reflectY", CubismOperation.REPLACE_ROTATION_DEFORMER_FORM);

        assertTyped("PART", "PartA", "name", CubismOperation.SET_PART_NAME);
        assertTyped("PART", "PartA", "opacity", CubismOperation.SET_PART_OPACITY);

        assertTyped("PARAMETER", "ParamAngleX", "value", CubismOperation.SET_PARAMETER_VALUE);
        assertTyped("PARAMETER_GROUP", "ParamGroup1", "labelColor", CubismOperation.SET_PARAMETER_GROUP_LABEL_COLOR);

        final HistoryEntryDetail selection = new HistoryEntryDetail(
                "Select",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("DOCUMENT", Optional.empty(), Optional.empty())),
                List.of(change("selection")),
                Optional.empty(),
                Optional.empty());
        final NativeHistoryOperations.Resolution selectionRes = NativeHistoryOperations.resolve(selection);
        assertEquals(CubismOperation.CHANGE_SELECTION, selectionRes.operation());
        assertTrue(selectionRes.subjectId().isEmpty());
    }

    @Test
    void uniformGroupsResolveTypedOperationsAndRotationFormPromotionWithSubjectId() {
        final HistoryEntryDetail groupedOpacity =
                group(leaf("ART_MESH", "mesh-1", "opacity"), leaf("ART_MESH", "mesh-1", "opacity"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.SET_DRAWABLE_OPACITY, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(groupedOpacity));

        final HistoryEntryDetail groupedWarpGrid =
                group(leaf("WARP_DEFORMER", "warp-1", "col"), leaf("WARP_DEFORMER", "warp-1", "row"));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.REPLACE_WARP_DEFORMER_GRID, Optional.of("warp-1")),
                NativeHistoryOperations.resolve(groupedWarpGrid));

        final HistoryEntryDetail groupedRotationForm =
                group(leaf("ROTATION_DEFORMER", "rot-1", "angle"), leaf("ROTATION_DEFORMER", "rot-1", "scale"));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.REPLACE_ROTATION_DEFORMER_FORM, Optional.of("rot-1")),
                NativeHistoryOperations.resolve(groupedRotationForm));

        final HistoryEntryDetail mixedOpacityAndDrawOrder =
                group(leaf("ART_MESH", "mesh-1", "opacity"), leaf("ART_MESH", "mesh-1", "drawOrder"));
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(mixedOpacityAndDrawOrder).operation());
    }

    @Test
    void newlyCoveredBasicDataPropertiesResolveToExpectedOperationsAndCombineWithinFamily() {
        // Activated dormant operations: REPLACE_CLIP_MASKS and UPDATE_PART_COMPOSITING
        assertTyped("ART_MESH", "mesh-1", "clippingMasks", CubismOperation.REPLACE_CLIP_MASKS);
        assertTyped("ALIAS", "alias-1", "clippingMasks", CubismOperation.REPLACE_CLIP_MASKS);
        assertTyped("PART", "part-1", "enableDrawOrderGroup", CubismOperation.UPDATE_PART_COMPOSITING);
        assertTyped("PART", "part-1", "useOffscreen", CubismOperation.UPDATE_PART_COMPOSITING);
        assertTyped("PART", "part-1", "clippingMasks", CubismOperation.UPDATE_PART_COMPOSITING);
        assertTyped("PART", "part-1", "invertClippingMask", CubismOperation.UPDATE_PART_COMPOSITING);
        assertTyped("PART", "part-1", "colorComposition", CubismOperation.UPDATE_PART_COMPOSITING);
        assertTyped("PART", "part-1", "alphaComposition", CubismOperation.UPDATE_PART_COMPOSITING);

        // Newly mapped properties across all affected payload families
        assertTyped("PART", "part-1", "id", CubismOperation.UPDATE_PART_PROPERTIES);
        assertTyped("PART", "part-1", "defaultOrder", CubismOperation.UPDATE_PART_PROPERTIES);
        assertTyped("PART", "part-1", "sketch", CubismOperation.UPDATE_PART_PROPERTIES);
        assertTyped("PART", "part-1", "partsEditColor", CubismOperation.UPDATE_PART_PROPERTIES);
        assertTyped("ART_MESH", "mesh-1", "colorComposition", CubismOperation.UPDATE_DRAWABLE_PROPERTIES);
        assertTyped("ART_MESH", "mesh-1", "alphaComposition", CubismOperation.UPDATE_DRAWABLE_PROPERTIES);
        assertTyped("ART_MESH", "mesh-1", "userData", CubismOperation.UPDATE_DRAWABLE_PROPERTIES);
        assertTyped("ART_MESH", "mesh-1", "targetDeformer", CubismOperation.SET_HIERARCHY_PARENT);
        assertTyped("ART_MESH", "mesh-1", "lockedInHierarchy", CubismOperation.SET_DRAWABLE_LOCKED);
        assertTyped("GLUE", "glue-1", "bindVertexUids", CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertTyped("GLUE", "glue-1", "weights", CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertTyped("GLUE", "glue-1", "editing", CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertTyped("GLUE", "glue-1", "tabPosOnCanvas", CubismOperation.UPDATE_GLUE_PROPERTIES);
        assertTyped("ROTATION_DEFORMER", "rot-1", "id", CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertTyped("ROTATION_DEFORMER", "rot-1", "baseAngle", CubismOperation.SET_ROTATION_DEFORMER_BASE_ANGLE);
        assertTyped("ROTATION_DEFORMER", "rot-1", "useBoneUi", CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertTyped("ROTATION_DEFORMER", "rot-1", "handleLengthOnCanvas", CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertTyped("ROTATION_DEFORMER", "rot-1", "circleRadiusOnCanvas", CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertTyped("WARP_DEFORMER", "warp-1", "id", CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertTyped("WARP_DEFORMER", "warp-1", "quadTransform", CubismOperation.UPDATE_DEFORMER_PROPERTIES);
        assertTyped("SCENE", "scene-1", "canvas", CubismOperation.UPDATE_ANIMATION_SCENE);
        assertTyped("SCENE", "scene-1", "marker", CubismOperation.UPDATE_ANIMATION_SCENE);
        assertTyped("SCENE", "scene-1", "onionSkinMarker", CubismOperation.UPDATE_ANIMATION_SCENE);
        assertTyped("SCENE", "scene-1", "movieInfo", CubismOperation.UPDATE_ANIMATION_SCENE);
        assertTyped("SCENE", "scene-1", "loopMotionEditAssist", CubismOperation.UPDATE_ANIMATION_SCENE);
        assertTyped("TRACK", "track-1", "userData", CubismOperation.UPDATE_ANIMATION_TRACK);
        assertTyped("TRACK", "track-1", "startFrame", CubismOperation.UPDATE_ANIMATION_TRACK);
        assertTyped("ART_PATH_BRUSH", "brush-1", "id", CubismOperation.UPDATE_ART_PATH_BRUSH);
        assertTyped("ART_PATH_BRUSH", "brush-1", "textureUvData", CubismOperation.UPDATE_ART_PATH_BRUSH);
        assertTyped("ART_PATH_BRUSH", "brush-1", "fixWidthData", CubismOperation.UPDATE_ART_PATH_BRUSH);
        assertTyped("ART_PATH_BRUSH", "brush-1", "spriteData", CubismOperation.UPDATE_ART_PATH_BRUSH);
        assertTyped("ART_PATH_BRUSH", "brush-1", "textureInput", CubismOperation.UPDATE_ART_PATH_BRUSH);

        // Same-family multi-field merges
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_PART_PROPERTIES, Optional.of("part-1")),
                NativeHistoryOperations.resolve(
                        group(leaf("PART", "part-1", "useOffscreen"), leaf("PART", "part-1", "defaultOrder"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DEFORMER_PROPERTIES, Optional.of("rot-1")),
                NativeHistoryOperations.resolve(group(
                        leaf("ROTATION_DEFORMER", "rot-1", "baseAngle"),
                        leaf("ROTATION_DEFORMER", "rot-1", "useBoneUi"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(
                        group(leaf("ART_MESH", "mesh-1", "clippingMasks"), leaf("ART_MESH", "mesh-1", "culling"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_ALIAS_PROPERTIES, Optional.of("alias-1")),
                NativeHistoryOperations.resolve(
                        group(leaf("ALIAS", "alias-1", "clippingMasks"), leaf("ALIAS", "alias-1", "useOffscreen"))));

        // Cross-class mixes remain conservative EXECUTE_EDITOR_COMMAND
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(
                                group(leaf("PART", "part-1", "useOffscreen"), leaf("ART_MESH", "mesh-1", "culling")))
                        .operation());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(group(
                                leaf("ART_MESH", "mesh-1", "clippingMasks"),
                                leaf("WARP_DEFORMER", "warp-1", "quadTransform")))
                        .operation());
    }

    @Test
    void targetDeformerMapsToSetHierarchyParentAndMergesOnlyWithinSameSingleTargetAndSubject() {
        // All 7 target types map standalone targetDeformer writes to SET_HIERARCHY_PARENT
        assertTyped("ART_MESH", "mesh-1", "targetDeformer", CubismOperation.SET_HIERARCHY_PARENT);
        assertTyped("ART_PATH", "path-1", "targetDeformer", CubismOperation.SET_HIERARCHY_PARENT);
        assertTyped("ALIAS", "alias-1", "targetDeformer", CubismOperation.SET_HIERARCHY_PARENT);
        assertTyped("PART", "part-1", "targetDeformer", CubismOperation.SET_HIERARCHY_PARENT);
        assertTyped("GLUE", "glue-1", "targetDeformer", CubismOperation.SET_HIERARCHY_PARENT);
        assertTyped("WARP_DEFORMER", "warp-1", "targetDeformer", CubismOperation.SET_HIERARCHY_PARENT);
        assertTyped("ROTATION_DEFORMER", "rot-1", "targetDeformer", CubismOperation.SET_HIERARCHY_PARENT);

        // Clearing targetDeformer (moving to root) via BasicDataUndo resolves to DETACH_HIERARCHY_PARENT
        // for both normalized Optional.empty() and legacy Optional.of("")
        final HistoryEntryDetail clearedTargetDeformerEmpty = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("mesh-1"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("targetDeformer"),
                        Optional.of("warp-1"),
                        Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.of("history.after-value-unavailable"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.DETACH_HIERARCHY_PARENT, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(clearedTargetDeformerEmpty));

        final HistoryEntryDetail clearedTargetDeformerLegacyBlank = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("mesh-1"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("targetDeformer"),
                        Optional.of("warp-1"),
                        Optional.of(""),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.DETACH_HIERARCHY_PARENT, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(clearedTargetDeformerLegacyBlank));

        // Attaching from root, reparenting, or missing prior value stays SET_HIERARCHY_PARENT
        final HistoryEntryDetail attachedFromRoot = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("mesh-1"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("targetDeformer"),
                        Optional.empty(),
                        Optional.of("warp-1"),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.of("history.before-value-unavailable"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.SET_HIERARCHY_PARENT, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(attachedFromRoot));

        final HistoryEntryDetail reparented = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("mesh-1"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("targetDeformer"),
                        Optional.of("warp-1"),
                        Optional.of("warp-2"),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.SET_HIERARCHY_PARENT, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(reparented));

        final HistoryEntryDetail missingBefore = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("mesh-1"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("targetDeformer"),
                        Optional.empty(),
                        Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.of("history.after-value-unavailable"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.SET_HIERARCHY_PARENT, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(missingBefore));

        // Single-target DETACH_HIERARCHY_PARENT folds identically to SET_HIERARCHY_PARENT
        final HistoryEntryDetail detachWithPropertyLeaf = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("mesh-1"))),
                List.of(
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("targetDeformer"),
                                Optional.of("warp-1"),
                                Optional.empty(),
                                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())),
                        change("culling")),
                Optional.empty(),
                Optional.of("history.after-value-unavailable"));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(detachWithPropertyLeaf));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(
                        group(clearedTargetDeformerLegacyBlank, leaf("ART_MESH", "mesh-1", "culling"))));
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(
                                group(clearedTargetDeformerLegacyBlank, leaf("ART_MESH", "mesh-2", "culling")))
                        .operation());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(group(
                                clearedTargetDeformerLegacyBlank,
                                leaf("ART_MESH", "mesh-1", "culling"),
                                leaf("ART_MESH", "mesh-2", "culling")))
                        .operation());

        // Single-target BasicDataUndo leaf combining targetDeformer + ordinary property update folds cleanly
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(multiChangeLeaf("ART_MESH", "mesh-1", "targetDeformer", "culling")));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("path-1")),
                NativeHistoryOperations.resolve(multiChangeLeaf("ART_PATH", "path-1", "targetDeformer", "labelColor")));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_ALIAS_PROPERTIES, Optional.of("alias-1")),
                NativeHistoryOperations.resolve(multiChangeLeaf("ALIAS", "alias-1", "targetDeformer", "id")));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_PART_PROPERTIES, Optional.of("part-1")),
                NativeHistoryOperations.resolve(multiChangeLeaf("PART", "part-1", "targetDeformer", "defaultOrder")));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_GLUE_PROPERTIES, Optional.of("glue-1")),
                NativeHistoryOperations.resolve(multiChangeLeaf("GLUE", "glue-1", "targetDeformer", "weights")));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DEFORMER_PROPERTIES, Optional.of("warp-1")),
                NativeHistoryOperations.resolve(
                        multiChangeLeaf("WARP_DEFORMER", "warp-1", "targetDeformer", "quadTransform")));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DEFORMER_PROPERTIES, Optional.of("rot-1")),
                NativeHistoryOperations.resolve(
                        multiChangeLeaf("ROTATION_DEFORMER", "rot-1", "targetDeformer", "useBoneUi")));

        // Same-subject, same-target-type GroupUndo folds to the matching UPDATE_*_PROPERTIES
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(
                        group(leaf("ART_MESH", "mesh-1", "targetDeformer"), leaf("ART_MESH", "mesh-1", "culling"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_PART_PROPERTIES, Optional.of("part-1")),
                NativeHistoryOperations.resolve(
                        group(leaf("PART", "part-1", "defaultOrder"), leaf("PART", "part-1", "targetDeformer"))));

        // Cross-class mixed GroupUndo stays conservative EXECUTE_EDITOR_COMMAND
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(
                                group(leaf("PART", "part-1", "targetDeformer"), leaf("ART_MESH", "mesh-1", "culling")))
                        .operation());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(group(
                                leaf("WARP_DEFORMER", "warp-1", "targetDeformer"),
                                leaf("ART_MESH", "mesh-1", "culling")))
                        .operation());

        // Cross-subject mixed GroupUndo (including 3-leaf groups) stays conservative EXECUTE_EDITOR_COMMAND
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(group(
                                leaf("ART_MESH", "mesh-1", "targetDeformer"), leaf("ART_MESH", "mesh-2", "culling")))
                        .operation());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(group(
                                leaf("ART_MESH", "mesh-1", "targetDeformer"),
                                leaf("ART_MESH", "mesh-1", "culling"),
                                leaf("ART_MESH", "mesh-2", "culling")))
                        .operation());

        // Generic EDITOR_OBJECT.labelColor falls back conservatively to EXECUTE_EDITOR_COMMAND
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.EXECUTE_EDITOR_COMMAND, Optional.empty()),
                NativeHistoryOperations.resolve(leaf("EDITOR_OBJECT", "editor-object", "labelColor")));
    }

    private static HistoryEntryDetail multiChangeLeaf(
            final String targetType, final String targetId, final String firstProperty, final String secondProperty) {
        return new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of(targetId))),
                List.of(change(firstProperty), change(secondProperty)),
                Optional.empty(),
                Optional.empty());
    }

    @Test
    void artPathBindingCompositeGroupsPreservePointBindingsAndRejectMixedDrawableEdits() {
        final HistoryEntryDetail addAndSet = group(
                addRemoveLeaf("ART_PATH_BINDING", "ArtMesh1", HistoryChange.Operation.ADD),
                leaf("ART_PATH_BINDING", "ArtMesh1", "artPathBinding"));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_ART_PATH_POINT_BINDINGS, Optional.of("ArtMesh1")),
                NativeHistoryOperations.resolve(addAndSet));

        final HistoryEntryDetail removeAndSet = group(
                addRemoveLeaf("ART_PATH_BINDING", "ArtMesh1", HistoryChange.Operation.REMOVE),
                leaf("ART_PATH_BINDING", "ArtMesh1", "artPathBinding"));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_ART_PATH_POINT_BINDINGS, Optional.of("ArtMesh1")),
                NativeHistoryOperations.resolve(removeAndSet));

        final HistoryEntryDetail mixedWithDrawableProperties = group(
                addRemoveLeaf("ART_PATH_BINDING", "ArtMesh1", HistoryChange.Operation.ADD),
                leaf("ART_MESH", "ArtMesh1", "colorComposition"));
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(mixedWithDrawableProperties).operation());
    }

    private static void assertTyped(
            final String targetType,
            final String targetId,
            final String property,
            final CubismOperation expectedOperation) {
        final NativeHistoryOperations.Resolution resolution =
                NativeHistoryOperations.resolve(leaf(targetType, targetId, property));
        assertEquals(expectedOperation, resolution.operation(), targetType + "." + property);
        assertEquals(Optional.of(targetId), resolution.subjectId(), targetType + "." + property);
    }

    private static HistoryEntryDetail leaf(final String targetType, final String targetId, final String property) {
        return new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of(targetId))),
                List.of(change(property)),
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryEntryDetail group(final HistoryEntryDetail... children) {
        return new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), children.length, List.of(children), false)),
                Optional.empty());
    }

    @Test
    void aDetailMixingAppearanceWithAnotherChangeStaysGeneric() {
        // multiplyColor + name both belong to DRAWABLE_PROPERTIES and fold to UPDATE_DRAWABLE_PROPERTIES.
        final HistoryEntryDetail sameFamily = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target()),
                List.of(change("multiplyColor"), change("name")),
                Optional.empty(),
                Optional.of("history.detail.unsupported"));

        assertEquals(
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                NativeHistoryOperations.resolve(sameFamily).operation());

        // Mixing appearance with an unrelated geometry change describes more than one fact, so no single
        // operation is proven.
        final HistoryEntryDetail mixed = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target()),
                List.of(change("multiplyColor"), change("vertexPositions")),
                Optional.empty(),
                Optional.of("history.detail.unsupported"));

        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(mixed).operation());
    }

    @Test
    void aProvenMoveOnAnArtMeshIsTheMoveDrawableOperation() {
        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(move("ART_MESH"));

        assertEquals(CubismOperation.MOVE_DRAWABLE, resolution.operation());
        assertEquals(Optional.of("mesh-1"), resolution.subjectId());
    }

    @Test
    void aProvenMoveOnADeformerIsTheMoveDeformerOperation() {
        for (final String type : List.of("WARP_DEFORMER", "ROTATION_DEFORMER")) {
            final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(move(type));

            assertEquals(CubismOperation.MOVE_DEFORMER, resolution.operation(), type);
            assertEquals(Optional.of("mesh-1"), resolution.subjectId(), type);
        }
    }

    @Test
    void aHoistedMoveGroupResolvesThroughItsHoistedSubject() {
        // The decoder hoists a uniform per-keyform drag to a subject + single MOVE change while the
        // bounded children stay attached; classification reads the hoisted fact directly.
        final HistoryEntryDetail hoisted = new HistoryEntryDetail(
                "Move",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("WARP_DEFORMER", Optional.of("warp-1"), Optional.of("A"))),
                List.of(moveChange()),
                Optional.of(new HistoryGroup(
                        Optional.empty(),
                        2,
                        List.of(move("WARP_DEFORMER", "warp-1"), move("WARP_DEFORMER", "warp-1")),
                        false)),
                Optional.empty());

        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(hoisted);

        assertEquals(CubismOperation.MOVE_DEFORMER, resolution.operation());
        assertEquals(Optional.of("warp-1"), resolution.subjectId());
    }

    @Test
    void aGroupOfUniformMoveLeavesIsAMoveEvenWithoutHoisting() {
        final HistoryEntryDetail grouped = new HistoryEntryDetail(
                "Move",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(
                        Optional.empty(),
                        2,
                        List.of(move("WARP_DEFORMER", "warp-1"), move("WARP_DEFORMER", "warp-1")),
                        false)),
                Optional.empty());

        assertEquals(
                CubismOperation.MOVE_DEFORMER,
                NativeHistoryOperations.resolve(grouped).operation());
    }

    @Test
    void aGroupMixingMoveWithAnotherEditStaysGeneric() {
        final HistoryEntryDetail grouped = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(
                        Optional.empty(),
                        2,
                        List.of(move("WARP_DEFORMER", "warp-1"), appearance("multiplyColor")),
                        false)),
                Optional.empty());

        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(grouped).operation(),
                "a mixed group describes more than one fact");
    }

    @Test
    void anUndecodedEntryFallsBackToTheGenericEditorCommand() {
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(null).operation());
    }

    private static HistoryChange moveChange() {
        return new HistoryChange(
                HistoryChange.Operation.MOVE,
                Optional.of(0),
                Optional.of("translation"),
                Optional.empty(),
                Optional.of("(2.0,-1.0)"),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
    }

    private static HistoryEntryDetail move(final String targetType) {
        return move(targetType, "mesh-1");
    }

    private static HistoryEntryDetail move(final String targetType, final String targetId) {
        return new HistoryEntryDetail(
                "Move",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of("Subject"))),
                List.of(moveChange()),
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryTarget target() {
        return new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("BodyMesh"));
    }

    private static HistoryChange change(final String property) {
        return new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of("#000000"),
                Optional.of("#FFFFFF"),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
    }

    @Test
    void aGroupWhoseChildrenAllProveOneAppearanceChangeIsAColourChange() {
        // The host commits a multiply-colour edit as GroupUndo[GroupUndo[29 x SimpleUndo]], one
        // entry per keyform. The facts live on the children, so a mapping that only reads the
        // top-level change list can never classify it.
        final HistoryEntryDetail grouped = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(
                        Optional.empty(), 2, List.of(appearance("multiplyColor"), appearance("multiplyColor")), false)),
                Optional.empty());

        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(grouped);

        assertEquals(CubismOperation.SET_DRAWABLE_COLOR, resolution.operation());
        assertEquals(Optional.of("mesh-1"), resolution.subjectId());
    }

    @Test
    void theHostTwoLevelGroupOfPerKeyformAppearanceChangesIsAColourChange() {
        // Exactly what the native palette commits for a multiply-colour edit on 5.3.02:
        // GroupUndo[ GroupUndo[ 29 x SimpleUndo(CArtMeshForm) ] ]. The outer group holds one child
        // and the facts are two levels down, so both the walk and the "one subject" rule have to
        // look through the wrapper.
        final List<HistoryEntryDetail> keyforms = new java.util.ArrayList<>();
        for (int index = 0; index < 29; index++) {
            keyforms.add(appearance("multiplyColor"));
        }
        final HistoryEntryDetail colour = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(
                        Optional.empty(),
                        1,
                        List.of(new HistoryEntryDetail(
                                "Edit",
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(),
                                List.of(),
                                Optional.of(new HistoryGroup(Optional.empty(), 29, keyforms, false)),
                                Optional.empty())),
                        false)),
                Optional.empty());

        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(colour);

        assertEquals(CubismOperation.SET_DRAWABLE_COLOR, resolution.operation());
        assertEquals(Optional.of("mesh-1"), resolution.subjectId());
    }

    @Test
    void aGroupWithOneGeometryChildIsNotAColourChange() {
        final HistoryEntryDetail geometry = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(target()),
                List.of(change("vertexPositions")),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail grouped = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(
                        new HistoryGroup(Optional.empty(), 2, List.of(appearance("multiplyColor"), geometry), false)),
                Optional.empty());

        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(grouped).operation(),
                "a mixed group describes more than one fact");
    }

    private static HistoryEntryDetail appearance(final String property) {
        return new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(target()),
                List.of(change(property)),
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryEntryDetail relation(
            final HistoryRelationChange.Kind kind, final String childType, final boolean join) {
        final HistoryRelationChange.Endpoint target = new HistoryRelationChange.Endpoint(
                HistoryRelationChange.State.TARGET,
                Optional.of(new HistoryTarget("PART", Optional.of("PartA"), Optional.of("PartA"))));
        final HistoryRelationChange.Endpoint unknown =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.UNKNOWN, Optional.empty());
        // A one-sided relation is never FULL: the SDK requires both endpoints to be known.
        return new HistoryEntryDetail(
                "Add Part",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(childType, Optional.of("mesh-1"), Optional.of("BodyMesh"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                        Optional.of(
                                new HistoryRelationChange(kind, join ? unknown : target, join ? target : unknown)))),
                Optional.empty(),
                Optional.of("history.relation.other-side-unknown"));
    }

    @Test
    void artPathPropertyAndGeometryChangesResolveToTypedArtPathOperations() {
        final var cases = java.util.Map.of(
                "name", CubismOperation.SET_ART_PATH_NAME,
                "id", CubismOperation.SET_ART_PATH_ID,
                "visible", CubismOperation.SET_ART_PATH_VISIBLE,
                "locked", CubismOperation.SET_ART_PATH_LOCKED,
                "opacity", CubismOperation.SET_ART_PATH_OPACITY,
                "drawOrder", CubismOperation.SET_ART_PATH_DRAW_ORDER,
                "brushGuid", CubismOperation.SET_ART_PATH_BRUSH_GUID,
                "curveType", CubismOperation.SET_ART_PATH_CURVE_TYPE,
                "controlPointPositions", CubismOperation.SET_ART_PATH_CONTROL_POINTS);
        for (var entry : cases.entrySet()) {
            final HistoryEntryDetail detail = new HistoryEntryDetail(
                    "Edit ArtPath",
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(new HistoryTarget("ART_PATH", Optional.of("ArtPath1"), Optional.of("Hair Line"))),
                    List.of(change(entry.getKey())),
                    Optional.empty(),
                    Optional.empty());
            final NativeHistoryOperations.Resolution resolved = NativeHistoryOperations.resolve(detail);
            assertEquals(entry.getValue(), resolved.operation(), "property " + entry.getKey());
            assertEquals(Optional.of("ArtPath1"), resolved.subjectId(), "property " + entry.getKey());
        }
    }

    @Test
    void semanticHistoryOperationCatalogAdmitsArtPathObjectAndFormDescriptors() {
        for (String property : List.of("opacity", "drawOrder", "controlPointPositions")) {
            final var descriptor =
                    dev.turboism.adapter.cubism.editor.history.decoder.SemanticHistoryOperationCatalog.descriptor(
                            "ART_PATH", property);
            assertTrue(descriptor.isPresent(), "form descriptor missing for ART_PATH." + property);
            assertTrue(descriptor.orElseThrow().formScoped(), "ART_PATH." + property + " must be form-scoped");
        }
        for (String property : List.of("name", "id", "visible", "locked", "brushGuid", "curveType", "keyforms")) {
            final var descriptor =
                    dev.turboism.adapter.cubism.editor.history.decoder.SemanticHistoryOperationCatalog.descriptor(
                            "ART_PATH", property);
            assertTrue(descriptor.isPresent(), "object descriptor missing for ART_PATH." + property);
        }
    }

    @Test
    void addAndRemoveEntriesFromAllDecodersResolveToTypedOperations() {
        assertAddRemove(
                "ART_PATH",
                Optional.of("ArtPath1"),
                Optional.empty(),
                CubismOperation.CREATE_ART_PATH,
                CubismOperation.DELETE_ART_PATH);
        assertAddRemove(
                "DRAWABLE",
                Optional.of("Drawable1"),
                Optional.empty(),
                CubismOperation.MANAGE_DRAWABLES,
                CubismOperation.MANAGE_DRAWABLES);
        assertAddRemove(
                "ART_MESH",
                Optional.of("Mesh1"),
                Optional.empty(),
                CubismOperation.MANAGE_DRAWABLES,
                CubismOperation.MANAGE_DRAWABLES);
        assertAddRemove(
                "ART_PATH_BRUSH",
                Optional.of("Brush1"),
                Optional.empty(),
                CubismOperation.CREATE_ART_PATH_BRUSH,
                CubismOperation.DELETE_ART_PATH_BRUSH);
        assertAddRemove(
                "ALIAS",
                Optional.of("Alias1"),
                Optional.empty(),
                CubismOperation.MANAGE_ALIASES,
                CubismOperation.MANAGE_ALIASES);
        assertAddRemove(
                "DEFORMER",
                Optional.of("Def1"),
                Optional.empty(),
                CubismOperation.MANAGE_DEFORMERS,
                CubismOperation.MANAGE_DEFORMERS);
        assertAddRemove(
                "WARP_DEFORMER",
                Optional.of("Warp1"),
                Optional.empty(),
                CubismOperation.MANAGE_DEFORMERS,
                CubismOperation.MANAGE_DEFORMERS);
        assertAddRemove(
                "ROTATION_DEFORMER",
                Optional.of("Rot1"),
                Optional.empty(),
                CubismOperation.MANAGE_DEFORMERS,
                CubismOperation.MANAGE_DEFORMERS);
        assertAddRemove(
                "AUTO_DEFORMER_NODE",
                Optional.empty(),
                Optional.empty(),
                CubismOperation.MANAGE_DEFORMERS,
                CubismOperation.MANAGE_DEFORMERS);
        assertAddRemove(
                "AUTO_DEFORMER_IGNORE_NODE",
                Optional.empty(),
                Optional.empty(),
                CubismOperation.MANAGE_DEFORMERS,
                CubismOperation.MANAGE_DEFORMERS);
        assertAddRemove(
                "PART",
                Optional.of("Part1"),
                Optional.empty(),
                CubismOperation.MANAGE_PARTS,
                CubismOperation.MANAGE_PARTS);
        assertAddRemove(
                "GLUE",
                Optional.of("Glue1"),
                Optional.empty(),
                CubismOperation.MANAGE_GLUES,
                CubismOperation.MANAGE_GLUES);
        assertAddRemove(
                "PARAMETER",
                Optional.of("Param1"),
                Optional.empty(),
                CubismOperation.MANAGE_PARAMETERS,
                CubismOperation.MANAGE_PARAMETERS);
        assertAddRemove(
                "PARAMETER_GROUP",
                Optional.of("Group1"),
                Optional.empty(),
                CubismOperation.MANAGE_PARAMETER_GROUPS,
                CubismOperation.MANAGE_PARAMETER_GROUPS);
        assertAddRemove(
                "PARAM_CTRL_GROUP",
                Optional.empty(),
                Optional.empty(),
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS);
        assertAddRemove(
                "PARAM_CTRL_MARKER",
                Optional.empty(),
                Optional.empty(),
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS);
        assertAddRemove(
                "PARAM_CTRL_POINT",
                Optional.empty(),
                Optional.empty(),
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS);
        assertAddRemove(
                "TEXTURE_ATLAS",
                Optional.of("Atlas1"),
                Optional.empty(),
                CubismOperation.UPDATE_MODEL_TEXTURES,
                CubismOperation.UPDATE_MODEL_TEXTURES);
        assertAddRemove(
                "MODEL_IMAGE",
                Optional.of("Img1"),
                Optional.empty(),
                CubismOperation.REGISTER_MODEL_IMAGE,
                CubismOperation.UPDATE_MODEL_TEXTURES);
        assertAddRemove(
                "MODEL_IMAGE_GROUP",
                Optional.of("ImgGroup1"),
                Optional.empty(),
                CubismOperation.UPDATE_MODEL_TEXTURES,
                CubismOperation.UPDATE_MODEL_TEXTURES);
        assertAddRemove(
                "RAW_IMAGE",
                Optional.of("RawImg1"),
                Optional.empty(),
                CubismOperation.UPDATE_MODEL_TEXTURES,
                CubismOperation.UPDATE_MODEL_TEXTURES);
        assertAddRemove(
                "RAW_IMAGE_WRAPPER",
                Optional.empty(),
                Optional.empty(),
                CubismOperation.UPDATE_MODEL_TEXTURES,
                CubismOperation.UPDATE_MODEL_TEXTURES);
        assertAddRemove(
                "MODEL_IMAGE_INPUT",
                Optional.of("ImgInput1"),
                Optional.empty(),
                CubismOperation.BIND_MODEL_IMAGE,
                CubismOperation.UPDATE_MODEL_TEXTURES);
        assertAddRemove(
                "LAYER_INPUT",
                Optional.of("LayerInput1"),
                Optional.empty(),
                CubismOperation.UPDATE_MODEL_TEXTURES,
                CubismOperation.UPDATE_MODEL_TEXTURES);
        assertAddRemove(
                "CHILD_LAYER",
                Optional.of("ChildLayer1"),
                Optional.empty(),
                CubismOperation.UPDATE_MODEL_TEXTURES,
                CubismOperation.UPDATE_MODEL_TEXTURES);
        assertAddRemove(
                "ATLAS_ITEM",
                Optional.of("2"),
                Optional.of("atlasIndex"),
                CubismOperation.UPDATE_MODEL_TEXTURES,
                CubismOperation.UPDATE_MODEL_TEXTURES);
        assertAddRemove(
                "MORPH_TARGET",
                Optional.empty(),
                Optional.empty(),
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING);
        assertAddRemove(
                "BLEND_SHAPE_BINDING",
                Optional.of("BlendBinding1"),
                Optional.empty(),
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING);
        assertAddRemove(
                "ANIMATION_TRACK",
                Optional.of("Track1"),
                Optional.empty(),
                CubismOperation.UPDATE_ANIMATION_TRACK,
                CubismOperation.UPDATE_ANIMATION_TRACK);
        assertAddRemove(
                "MOVIE_TRACK",
                Optional.of("MovieTrack1"),
                Optional.of("trackIndex"),
                CubismOperation.UPDATE_ANIMATION_TRACK,
                CubismOperation.UPDATE_ANIMATION_TRACK);
        assertAddRemove(
                "STEP_FRAME",
                Optional.of("Step1"),
                Optional.empty(),
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE);
        assertAddRemove(
                "MARKER_ATTR",
                Optional.empty(),
                Optional.empty(),
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE);
        assertAddRemove(
                "EXTENSION",
                Optional.of("Ext1"),
                Optional.empty(),
                CubismOperation.UPDATE_MODEL_SETTINGS,
                CubismOperation.UPDATE_MODEL_SETTINGS);
    }

    @Test
    void targetlessPolymorphicAddOrRemoveStaysGeneric() {
        for (final HistoryChange.Operation op : List.of(HistoryChange.Operation.ADD, HistoryChange.Operation.REMOVE)) {
            final HistoryEntryDetail polymorphic = new HistoryEntryDetail(
                    "Add/Remove",
                    HistoryAction.DetailLevel.PARTIAL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(),
                    List.of(new HistoryChange(
                            op,
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                    Optional.empty(),
                    Optional.of("history.detail.add-remove-polymorphic-fallback"));
            final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(polymorphic);
            assertEquals(CubismOperation.EXECUTE_EDITOR_COMMAND, resolution.operation(), op.name());
            assertTrue(resolution.subjectId().isEmpty(), op.name());
        }
    }

    @Test
    void multiTargetHomogeneousGroupsPreserveOperationWithEmptySubject() {
        final HistoryEntryDetail multiMeshMove = group(move("ART_MESH", "mesh-1"), move("ART_MESH", "mesh-2"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.MOVE_DRAWABLE, Optional.empty()),
                NativeHistoryOperations.resolve(multiMeshMove));

        final HistoryEntryDetail multiPartVisibility =
                group(leaf("PART", "part-1", "visible"), leaf("PART", "part-2", "visible"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_PART_PROPERTIES, Optional.empty()),
                NativeHistoryOperations.resolve(multiPartVisibility));

        final HistoryEntryDetail multiDeformerColor = group(
                leaf("WARP_DEFORMER", "warp-1", "multiplyColor"), leaf("ROTATION_DEFORMER", "rot-1", "screenColor"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_DEFORMER_PROPERTIES, Optional.empty()),
                NativeHistoryOperations.resolve(multiDeformerColor));

        final HistoryEntryDetail multiRotationFormPromotion =
                group(leaf("ROTATION_DEFORMER", "rot-1", "angle"), leaf("ROTATION_DEFORMER", "rot-2", "scale"));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.REPLACE_ROTATION_DEFORMER_FORM, Optional.empty()),
                NativeHistoryOperations.resolve(multiRotationFormPromotion));

        final HistoryEntryDetail mixedMultiTarget =
                group(move("ART_MESH", "mesh-1"), leaf("PART", "part-1", "visible"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.EXECUTE_EDITOR_COMMAND, Optional.empty()),
                NativeHistoryOperations.resolve(mixedMultiTarget));

        final HistoryEntryDetail truncatedMultiTarget = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(
                        Optional.empty(), 3, List.of(move("ART_MESH", "mesh-1"), move("ART_MESH", "mesh-2")), true)),
                Optional.of("history.group.truncated"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.EXECUTE_EDITOR_COMMAND, Optional.empty()),
                NativeHistoryOperations.resolve(truncatedMultiTarget));
    }

    @Test
    void artPathLineAlignmentResolvesToDedicatedOperation() {
        assertTyped("ART_PATH", "ArtPath1", "lineAlignment", CubismOperation.SET_ART_PATH_LINE_ALIGNMENT);
    }

    @Test
    void artPathDivNumResolvesToDedicatedOperation() {
        assertTyped("ART_PATH", "ArtPath1", "divNum", CubismOperation.SET_ART_PATH_DIV_NUM);
    }

    @Test
    void textureInputGroupRebindPromotesOnlyForSingleRemoveAndAddPair() {
        final HistoryEntryDetail removeInput =
                addRemoveLeaf("MODEL_IMAGE_INPUT", "ImgOld", HistoryChange.Operation.REMOVE);
        final HistoryEntryDetail addInput = addRemoveLeaf("MODEL_IMAGE_INPUT", "ImgNew", HistoryChange.Operation.ADD);
        final HistoryEntryDetail addSameInput =
                addRemoveLeaf("MODEL_IMAGE_INPUT", "ImgOld", HistoryChange.Operation.ADD);

        // REMOVE + ADD in either order promotes to REBIND_ARTMESH_TEXTURE_INPUT
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT, Optional.empty()),
                NativeHistoryOperations.resolve(group(removeInput, addInput)));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT, Optional.empty()),
                NativeHistoryOperations.resolve(group(addInput, removeInput)));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT, Optional.of("ImgOld")),
                NativeHistoryOperations.resolve(group(removeInput, addSameInput)));

        // Multiple MODEL_IMAGE_INPUT edits do not falsely promote to a single rebind
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.EXECUTE_EDITOR_COMMAND, Optional.empty()),
                NativeHistoryOperations.resolve(group(removeInput, addInput, addSameInput)));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.EXECUTE_EDITOR_COMMAND, Optional.empty()),
                NativeHistoryOperations.resolve(group(
                        removeInput,
                        addRemoveLeaf("MODEL_IMAGE_INPUT", "ImgOld2", HistoryChange.Operation.REMOVE),
                        addInput)));

        // Single-change SET textureInputBinding on MODEL_IMAGE_INPUT also resolves directly
        assertTyped(
                "MODEL_IMAGE_INPUT", "ImgInput1", "textureInputBinding", CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT);

        // Cross-target texture updates combined with MODEL_IMAGE_INPUT ADD stay generic
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.EXECUTE_EDITOR_COMMAND, Optional.empty()),
                NativeHistoryOperations.resolve(
                        group(addRemoveLeaf("TEXTURE_ATLAS", "Atlas1", HistoryChange.Operation.ADD), addInput)));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.EXECUTE_EDITOR_COMMAND, Optional.empty()),
                NativeHistoryOperations.resolve(
                        group(addRemoveLeaf("MODEL_IMAGE", "ImgOld", HistoryChange.Operation.REMOVE), addInput)));
    }

    @Test
    void keyformsCountTransitionsClassifyParameterBindingOperationsWithSafeFallback() {
        for (final String targetType :
                List.of("ART_MESH", "ART_PATH", "WARP_DEFORMER", "ROTATION_DEFORMER", "PART", "GLUE")) {
            assertKeyforms(targetType, Optional.of("0"), Optional.of("3"), CubismOperation.BIND_PARAMETER);
            assertKeyforms(targetType, Optional.of("3"), Optional.of("0"), CubismOperation.UNBIND_PARAMETER);
            assertKeyforms(
                    targetType, Optional.of("2"), Optional.of("3"), CubismOperation.CREATE_PARAMETER_BINDING_POINT);
            assertKeyforms(
                    targetType, Optional.of("3"), Optional.of("1"), CubismOperation.DELETE_PARAMETER_BINDING_POINT);
            assertKeyforms(
                    targetType, Optional.of("3"), Optional.of("3"), CubismOperation.MOVE_PARAMETER_BINDING_POINT);

            // Missing, non-integer, negative, or 0->0 snapshots safely fall back to BIND_PARAMETER
            assertKeyforms(targetType, Optional.empty(), Optional.of("3"), CubismOperation.BIND_PARAMETER);
            assertKeyforms(targetType, Optional.of("3"), Optional.empty(), CubismOperation.BIND_PARAMETER);
            assertKeyforms(targetType, Optional.empty(), Optional.empty(), CubismOperation.BIND_PARAMETER);
            assertKeyforms(targetType, Optional.of("before"), Optional.of("after"), CubismOperation.BIND_PARAMETER);
            assertKeyforms(targetType, Optional.of("-1"), Optional.of("2"), CubismOperation.BIND_PARAMETER);
            assertKeyforms(targetType, Optional.of("0"), Optional.of("0"), CubismOperation.BIND_PARAMETER);
        }
    }

    private static void assertKeyforms(
            final String targetType,
            final Optional<String> before,
            final Optional<String> after,
            final CubismOperation expected) {
        final boolean full = before.isPresent() && after.isPresent();
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Edit keyforms",
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of("obj-1"), Optional.of("Obj 1"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("keyforms"),
                        before,
                        after,
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                full ? Optional.empty() : Optional.of("history.detail.post-state-unavailable"));
        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
        assertEquals(
                expected,
                resolution.operation(),
                targetType + ".keyforms(" + before.orElse("<empty>") + "->" + after.orElse("<empty>") + ")");
        assertEquals(Optional.of("obj-1"), resolution.subjectId());
    }

    @Test
    void parameterCombinedTransitionsAndExtendedParameterPropertiesResolveExpectedOperations() {
        assertCombined("ParamAngleX", Optional.of("false"), Optional.of("true"), CubismOperation.COMBINE_PARAMETER);
        assertCombined("ParamAngleX", Optional.of("true"), Optional.of("false"), CubismOperation.UNCOMBINE_PARAMETER);
        final String boolTrue = HistoryVocabulary.encodeBoolean(true);
        final String boolFalse = HistoryVocabulary.encodeBoolean(false);
        assertCombined("ParamAngleX", Optional.of(boolFalse), Optional.of(boolTrue), CubismOperation.COMBINE_PARAMETER);
        assertCombined(
                "ParamAngleX", Optional.of(boolTrue), Optional.of(boolFalse), CubismOperation.UNCOMBINE_PARAMETER);
        assertCombined(
                "ParamAngleX",
                Optional.of(boolFalse),
                Optional.of(boolFalse),
                CubismOperation.UPDATE_PARAMETER_DEFINITION);
        assertCombined(
                "ParamAngleX",
                Optional.of(boolTrue),
                Optional.of(boolTrue),
                CubismOperation.UPDATE_PARAMETER_DEFINITION);
        assertCombined(
                "ParamAngleX", Optional.empty(), Optional.of(boolTrue), CubismOperation.UPDATE_PARAMETER_DEFINITION);
        assertCombined(
                "ParamAngleX", Optional.of(boolFalse), Optional.empty(), CubismOperation.UPDATE_PARAMETER_DEFINITION);

        // Missing, malformed, or unchanged snapshots fall back to UPDATE_PARAMETER_DEFINITION
        assertCombined(
                "ParamAngleX", Optional.empty(), Optional.of("true"), CubismOperation.UPDATE_PARAMETER_DEFINITION);
        assertCombined(
                "ParamAngleX", Optional.of("false"), Optional.empty(), CubismOperation.UPDATE_PARAMETER_DEFINITION);
        assertCombined("ParamAngleX", Optional.empty(), Optional.empty(), CubismOperation.UPDATE_PARAMETER_DEFINITION);
        assertCombined(
                "ParamAngleX", Optional.of("false"), Optional.of("false"), CubismOperation.UPDATE_PARAMETER_DEFINITION);
        assertCombined(
                "ParamAngleX", Optional.of("true"), Optional.of("true"), CubismOperation.UPDATE_PARAMETER_DEFINITION);
        assertCombined(
                "ParamAngleX",
                Optional.of("before"),
                Optional.of("after"),
                CubismOperation.UPDATE_PARAMETER_DEFINITION);
        assertCombined(
                "ParamAngleX", Optional.of("yes"), Optional.of("no"), CubismOperation.UPDATE_PARAMETER_DEFINITION);

        // Group merging for uniform COMBINE_PARAMETER / UNCOMBINE_PARAMETER leaves
        final HistoryEntryDetail combineSameTarget =
                group(combinedLeaf("ParamAngleX", "false", "true"), combinedLeaf("ParamAngleX", "false", "true"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.COMBINE_PARAMETER, Optional.of("ParamAngleX")),
                NativeHistoryOperations.resolve(combineSameTarget));

        final HistoryEntryDetail combineMultiTarget =
                group(combinedLeaf("ParamAngleX", "false", "true"), combinedLeaf("ParamAngleY", "false", "true"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.COMBINE_PARAMETER, Optional.empty()),
                NativeHistoryOperations.resolve(combineMultiTarget));

        final HistoryEntryDetail uncombineMultiTarget =
                group(combinedLeaf("ParamAngleX", "true", "false"), combinedLeaf("ParamAngleY", "true", "false"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UNCOMBINE_PARAMETER, Optional.empty()),
                NativeHistoryOperations.resolve(uncombineMultiTarget));

        final HistoryEntryDetail mixedCombineAndUncombine =
                group(combinedLeaf("ParamAngleX", "false", "true"), combinedLeaf("ParamAngleY", "true", "false"));
        assertEquals(
                CubismOperation.UPDATE_PARAMETER_DEFINITION,
                NativeHistoryOperations.resolve(mixedCombineAndUncombine).operation());

        final HistoryEntryDetail tokenCombineMultiTarget = group(
                combinedLeaf("ParamAngleX", boolFalse, boolTrue), combinedLeaf("ParamAngleY", boolFalse, boolTrue));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.COMBINE_PARAMETER, Optional.empty()),
                NativeHistoryOperations.resolve(tokenCombineMultiTarget));

        final HistoryEntryDetail tokenUncombineMultiTarget = group(
                combinedLeaf("ParamAngleX", boolTrue, boolFalse), combinedLeaf("ParamAngleY", boolTrue, boolFalse));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UNCOMBINE_PARAMETER, Optional.empty()),
                NativeHistoryOperations.resolve(tokenUncombineMultiTarget));

        // Extended PARAMETER and PARAMETER_GROUP properties
        assertTyped("PARAMETER", "ParamAngleX", "id", CubismOperation.UPDATE_PARAMETER_DEFINITION);
        assertTyped("PARAMETER", "ParamAngleX", "description", CubismOperation.SET_PARAMETER_DESCRIPTION);
        assertTyped("PARAMETER", "ParamAngleX", "decimalPlaces", CubismOperation.SET_PARAMETER_DECIMAL_PLACES);
        assertTyped("PARAMETER", "ParamAngleX", "snapEpsilon", CubismOperation.UPDATE_PARAMETER_DEFINITION);
        assertTyped("PARAMETER", "ParamAngleX", "parentGroupGuid", CubismOperation.MANAGE_PARAMETER_GROUPS);

        assertTyped("PARAMETER_GROUP", "ParamGroup1", "id", CubismOperation.MANAGE_PARAMETER_GROUPS);
        assertTyped("PARAMETER_GROUP", "ParamGroup1", "description", CubismOperation.SET_PARAMETER_GROUP_DESCRIPTION);
        assertTyped("PARAMETER_GROUP", "ParamGroup1", "parentGroupGuid", CubismOperation.MANAGE_PARAMETER_GROUPS);
        assertTyped("PARAMETER_GROUP", "ParamGroup1", "childGuids", CubismOperation.MANAGE_PARAMETER_GROUPS);
        assertTyped("PARAMETER_GROUP", "ParamGroup1", "folderIsOpened", CubismOperation.MANAGE_PARAMETER_GROUPS);
    }

    @Test
    void allTenSpecializedOperationsResolveAccuratelyAndPromoteSymmetrically() {
        // 1. Single-step resolution for all 10 specialized CubismOperations
        assertTyped("PARAMETER", "ParamAngleX", "description", CubismOperation.SET_PARAMETER_DESCRIPTION);
        assertTyped("PARAMETER", "ParamAngleX", "decimalPlaces", CubismOperation.SET_PARAMETER_DECIMAL_PLACES);
        assertTyped("PARAMETER_GROUP", "ParamGroup1", "description", CubismOperation.SET_PARAMETER_GROUP_DESCRIPTION);
        assertTyped("DEFORM_PATH", "dp-1", "controller", CubismOperation.UPDATE_DEFORM_PATH);
        assertAddRemove(
                "DEFORM_PATH",
                Optional.of("dp-1"),
                Optional.empty(),
                CubismOperation.CREATE_DEFORM_PATH,
                CubismOperation.DELETE_DEFORM_PATH);
        assertTyped(
                "ANIMATION_SCENE", "scene-1", "parameterBookmark", CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS);
        assertTyped("ANIMATION_SCENE", "scene-1", "scene", CubismOperation.UPDATE_ANIMATION_SCENE);
        assertAddRemove(
                "DRAWABLE_MORPH_TARGET",
                Optional.of("ArtMesh1"),
                Optional.empty(),
                CubismOperation.CREATE_DRAWABLE_MORPH_KEYFORM,
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING);
        assertAddRemove(
                "WARP_MORPH_TARGET",
                Optional.of("Warp1"),
                Optional.empty(),
                CubismOperation.CREATE_WARP_MORPH_KEYFORM,
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING);
        assertAddRemove(
                "ROTATION_MORPH_TARGET",
                Optional.of("Rot1"),
                Optional.empty(),
                CubismOperation.CREATE_ROTATION_MORPH_KEYFORM,
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING);

        // 2. Single-leaf multi-change snapshot promotions (parameter & parameter group)
        final HistoryEntryDetail paramMultiChange = new HistoryEntryDetail(
                "Edit parameter",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.of("Angle X"))),
                List.of(change("description"), change("decimalPlaces")),
                Optional.empty(),
                Optional.empty());
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_PARAMETER_DEFINITION, Optional.of("ParamAngleX")),
                NativeHistoryOperations.resolve(paramMultiChange));

        final HistoryEntryDetail paramDescAndMin = new HistoryEntryDetail(
                "Edit parameter",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.of("Angle X"))),
                List.of(change("minValue"), change("description")),
                Optional.empty(),
                Optional.empty());
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_PARAMETER_DEFINITION, Optional.of("ParamAngleX")),
                NativeHistoryOperations.resolve(paramDescAndMin));

        final HistoryEntryDetail paramGroupMultiChange = new HistoryEntryDetail(
                "Edit parameter group",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PARAMETER_GROUP", Optional.of("Group1"), Optional.of("Face"))),
                List.of(change("description"), change("name")),
                Optional.empty(),
                Optional.empty());
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.MANAGE_PARAMETER_GROUPS, Optional.of("Group1")),
                NativeHistoryOperations.resolve(paramGroupMultiChange));

        // 3. GroupUndo symmetric promotions across all 5 families
        // 3a. Parameter family
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_PARAMETER_DEFINITION, Optional.of("ParamAngleX")),
                NativeHistoryOperations.resolve(group(
                        leaf("PARAMETER", "ParamAngleX", "decimalPlaces"),
                        combinedLeaf("ParamAngleX", "false", "true"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_PARAMETER_DEFINITION, Optional.of("ParamAngleX")),
                NativeHistoryOperations.resolve(group(
                        combinedLeaf("ParamAngleX", "true", "false"), leaf("PARAMETER", "ParamAngleX", "minValue"))));

        // 3b. Parameter group family
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.MANAGE_PARAMETER_GROUPS, Optional.of("Group1")),
                NativeHistoryOperations.resolve(group(
                        leaf("PARAMETER_GROUP", "Group1", "description"), leaf("PARAMETER_GROUP", "Group1", "id"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.MANAGE_PARAMETER_GROUPS, Optional.of("Group1")),
                NativeHistoryOperations.resolve(group(
                        leaf("PARAMETER_GROUP", "Group1", "name"), leaf("PARAMETER_GROUP", "Group1", "description"))));

        // 3c. Deform path family (within family -> UPDATE_DEFORM_PATH; with UPDATE_DEFORMER_PROPERTIES -> parent)
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_DEFORM_PATH, Optional.of("dp-1")),
                NativeHistoryOperations.resolve(group(
                        addRemoveLeaf("DEFORM_PATH", "dp-1", HistoryChange.Operation.ADD),
                        leaf("DEFORM_PATH", "dp-1", "controller"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_DEFORM_PATH, Optional.of("dp-1")),
                NativeHistoryOperations.resolve(group(
                        addRemoveLeaf("DEFORM_PATH", "dp-1", HistoryChange.Operation.ADD),
                        addRemoveLeaf("DEFORM_PATH", "dp-1", HistoryChange.Operation.REMOVE))));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_DEFORMER_PROPERTIES, Optional.empty()),
                NativeHistoryOperations.resolve(
                        group(leaf("DEFORM_PATH", "dp-1", "controller"), leaf("WARP_DEFORMER", "warp-1", "name"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_DEFORMER_PROPERTIES, Optional.empty()),
                NativeHistoryOperations.resolve(group(
                        leaf("WARP_DEFORMER", "warp-1", "name"),
                        addRemoveLeaf("DEFORM_PATH", "dp-1", HistoryChange.Operation.REMOVE))));

        // 3d. Animation parameter bookmark + UPDATE_ANIMATION_SCENE -> UPDATE_ANIMATION_SCENE
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_ANIMATION_SCENE, Optional.of("scene-1")),
                NativeHistoryOperations.resolve(group(
                        leaf("ANIMATION_SCENE", "scene-1", "parameterBookmark"),
                        leaf("ANIMATION_SCENE", "scene-1", "scene"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_ANIMATION_SCENE, Optional.of("scene-1")),
                NativeHistoryOperations.resolve(group(
                        leaf("ANIMATION_SCENE", "scene-1", "scene"),
                        leaf("ANIMATION_SCENE", "scene-1", "parameterBookmark"))));

        // 3d-bis. Animation parameter bookmark family + UPDATE_ANIMATION_TRACK & copy/track combos
        assertAddRemove(
                "ANIMATION_PARAMETER_BOOKMARK",
                Optional.of("track-1:BookmarkA"),
                Optional.empty(),
                CubismOperation.CREATE_ANIMATION_PARAMETER_BOOKMARK,
                CubismOperation.DELETE_ANIMATION_PARAMETER_BOOKMARK);
        assertTyped(
                "ANIMATION_PARAMETER_BOOKMARK",
                "track-1:BookmarkA",
                "bookmarkTitle",
                CubismOperation.RENAME_ANIMATION_PARAMETER_BOOKMARK);
        assertTyped(
                "ANIMATION_PARAMETER_BOOKMARK",
                "track-1:BookmarkA",
                "bookmarkParameters",
                CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_PARAMETERS);
        assertTyped(
                "ANIMATION_PARAMETER_BOOKMARK",
                "track-1:BookmarkA",
                "bookmarkPosition",
                CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_POSITION);
        assertTyped(
                "ANIMATION_PARAMETER_BOOKMARK",
                "track-1:BookmarkA",
                "bookmarkOrder",
                CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK);
        assertTyped(
                "ANIMATION_PARAMETER_BOOKMARK",
                "track-1:BookmarkA",
                "bookmarkCopy",
                CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS);
        assertTyped(
                "ANIMATION_PARAMETER_BOOKMARK_TRACK",
                "track-1",
                "bookmarkTrackOrder",
                CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK_TRACK);

        // Every bookmark op combined with UPDATE_ANIMATION_TRACK (from trackSource in GroupUndo) -> bookmark op
        assertEquals(
                CubismOperation.CREATE_ANIMATION_PARAMETER_BOOKMARK,
                NativeHistoryOperations.resolve(group(
                                addRemoveLeaf(
                                        "ANIMATION_PARAMETER_BOOKMARK", "track-1:Bm1", HistoryChange.Operation.ADD),
                                leaf("ANIMATION_TRACK", "track-1", "track")))
                        .operation());
        assertEquals(
                CubismOperation.DELETE_ANIMATION_PARAMETER_BOOKMARK,
                NativeHistoryOperations.resolve(group(
                                leaf("ANIMATION_TRACK", "track-1", "track"),
                                addRemoveLeaf(
                                        "ANIMATION_PARAMETER_BOOKMARK", "track-1:Bm1", HistoryChange.Operation.REMOVE)))
                        .operation());
        assertEquals(
                CubismOperation.RENAME_ANIMATION_PARAMETER_BOOKMARK,
                NativeHistoryOperations.resolve(group(
                                leaf("ANIMATION_PARAMETER_BOOKMARK", "track-1:Bm1", "bookmarkTitle"),
                                leaf("ANIMATION_TRACK", "track-1", "track")))
                        .operation());
        assertEquals(
                CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_PARAMETERS,
                NativeHistoryOperations.resolve(group(
                                leaf("ANIMATION_PARAMETER_BOOKMARK", "track-1:Bm1", "bookmarkParameters"),
                                leaf("ANIMATION_TRACK", "track-1", "track")))
                        .operation());
        assertEquals(
                CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_POSITION,
                NativeHistoryOperations.resolve(group(
                                leaf("ANIMATION_PARAMETER_BOOKMARK", "track-1:Bm1", "bookmarkPosition"),
                                leaf("ANIMATION_TRACK", "track-1", "track")))
                        .operation());
        assertEquals(
                CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK,
                NativeHistoryOperations.resolve(group(
                                leaf("ANIMATION_PARAMETER_BOOKMARK", "track-1:Bm1", "bookmarkOrder"),
                                leaf("ANIMATION_TRACK", "track-1", "track")))
                        .operation());
        assertEquals(
                CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK_TRACK,
                NativeHistoryOperations.resolve(group(
                                leaf("ANIMATION_PARAMETER_BOOKMARK_TRACK", "track-1", "bookmarkTrackOrder"),
                                leaf("ANIMATION_TRACK", "track-1", "track")))
                        .operation());
        assertEquals(
                CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS,
                NativeHistoryOperations.resolve(group(
                                leaf("ANIMATION_PARAMETER_BOOKMARK", "track-1:Bm1", "bookmarkCopy"),
                                leaf("ANIMATION_TRACK", "track-1", "track")))
                        .operation());
        // Copy combinations: COPY + CREATE -> COPY, COPY + UPDATE_PARAMETERS -> COPY, MOVE_TRACK + CREATE -> COPY
        assertEquals(
                CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS,
                NativeHistoryOperations.resolve(group(
                                leaf("ANIMATION_PARAMETER_BOOKMARK", "track-1:Bm1", "bookmarkCopy"),
                                addRemoveLeaf(
                                        "ANIMATION_PARAMETER_BOOKMARK", "track-1:Bm2", HistoryChange.Operation.ADD)))
                        .operation());
        assertEquals(
                CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS,
                NativeHistoryOperations.resolve(group(
                                leaf("ANIMATION_PARAMETER_BOOKMARK", "track-1:Bm1", "bookmarkCopy"),
                                leaf("ANIMATION_PARAMETER_BOOKMARK", "track-1:Bm2", "bookmarkParameters")))
                        .operation());
        // Track + bookmark combinations: MOVE_TRACK + CREATE -> CREATE, MOVE_TRACK + DELETE -> DELETE, MOVE_TRACK +
        // COPY -> COPY
        assertEquals(
                CubismOperation.CREATE_ANIMATION_PARAMETER_BOOKMARK,
                NativeHistoryOperations.resolve(group(
                                leaf("ANIMATION_PARAMETER_BOOKMARK_TRACK", "track-1", "bookmarkTrackOrder"),
                                addRemoveLeaf(
                                        "ANIMATION_PARAMETER_BOOKMARK", "track-1:Bm1", HistoryChange.Operation.ADD)))
                        .operation());
        assertEquals(
                CubismOperation.DELETE_ANIMATION_PARAMETER_BOOKMARK,
                NativeHistoryOperations.resolve(group(
                                leaf("ANIMATION_PARAMETER_BOOKMARK_TRACK", "track-1", "bookmarkTrackOrder"),
                                addRemoveLeaf(
                                        "ANIMATION_PARAMETER_BOOKMARK", "track-1:Bm1", HistoryChange.Operation.REMOVE)))
                        .operation());
        assertEquals(
                CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS,
                NativeHistoryOperations.resolve(group(
                                leaf("ANIMATION_PARAMETER_BOOKMARK_TRACK", "track-1", "bookmarkTrackOrder"),
                                leaf("ANIMATION_PARAMETER_BOOKMARK", "track-1:Bm1", "bookmarkCopy")))
                        .operation());

        // 3e. Morph keyform creation family -> UPDATE_BLEND_SHAPE_BINDING
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_BLEND_SHAPE_BINDING, Optional.empty()),
                NativeHistoryOperations.resolve(group(
                        addRemoveLeaf("DRAWABLE_MORPH_TARGET", "ArtMesh1", HistoryChange.Operation.ADD),
                        addRemoveLeaf("WARP_MORPH_TARGET", "Warp1", HistoryChange.Operation.ADD))));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_BLEND_SHAPE_BINDING, Optional.of("Rot1")),
                NativeHistoryOperations.resolve(group(
                        addRemoveLeaf("ROTATION_MORPH_TARGET", "Rot1", HistoryChange.Operation.ADD),
                        addRemoveLeaf("ROTATION_MORPH_TARGET", "Rot1", HistoryChange.Operation.REMOVE))));

        // Cross-family unrelated operations still stay conservative EXECUTE_EDITOR_COMMAND
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(group(
                                leaf("PARAMETER", "ParamAngleX", "description"),
                                leaf("DEFORM_PATH", "dp-1", "controller")))
                        .operation());
    }

    @Test
    void classifiesMorphKeyformPropertyEditsAndGroupCreationsWithContextAwareness() {
        final HistoryEditContext morphCtx = new HistoryEditContext(
                HistoryEditContext.Kind.MORPH_KEYFORM,
                Optional.of("morph-1"),
                List.of(new dev.turboism.sdk.cubism.history.HistoryParameterCoordinate(
                        new HistoryTarget("PARAMETER", Optional.of("ParamBlend"), Optional.of("Blend")), "1.0")));
        final HistoryEditContext defaultCtx =
                new HistoryEditContext(HistoryEditContext.Kind.DEFAULT_FORM, Optional.of("default-1"), List.of());

        // ART_MESH vertexPositions & drawOrder under MORPH_KEYFORM vs DEFAULT_FORM
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.SET_DRAWABLE_MORPH_KEYFORM_POSITIONS, Optional.of("ArtMesh1")),
                NativeHistoryOperations.resolve(
                        scopedPropertyLeaf("ART_MESH", "ArtMesh1", "vertexPositions", morphCtx)));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.SET_DRAWABLE_MORPH_KEYFORM_DRAW_ORDER, Optional.of("ArtMesh1")),
                NativeHistoryOperations.resolve(scopedPropertyLeaf("ART_MESH", "ArtMesh1", "drawOrder", morphCtx)));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.SET_DRAWABLE_KEYFORM_POSITIONS, Optional.of("ArtMesh1")),
                NativeHistoryOperations.resolve(
                        scopedPropertyLeaf("ART_MESH", "ArtMesh1", "vertexPositions", defaultCtx)));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDER, Optional.of("ArtMesh1")),
                NativeHistoryOperations.resolve(scopedPropertyLeaf("ART_MESH", "ArtMesh1", "drawOrder", defaultCtx)));

        // GroupUndo[ListUndo(formList ADD), targetSet.createUndo] preserves single-subject creation
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.CREATE_DRAWABLE_MORPH_KEYFORM, Optional.of("ArtMesh1")),
                NativeHistoryOperations.resolve(group(
                        morphAddLeaf("ART_MESH", "ArtMesh1", Optional.empty(), morphCtx),
                        addRemoveLeaf("DRAWABLE_MORPH_TARGET", "ArtMesh1", HistoryChange.Operation.ADD))));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.CREATE_DRAWABLE_MORPH_KEYFORM, Optional.of("ArtMesh1")),
                NativeHistoryOperations.resolve(group(
                        morphAddLeaf("ART_MESH", "ArtMesh1", Optional.empty(), morphCtx),
                        leaf("MORPH_TARGET", "ArtMesh1", "baseParameterMap"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM, Optional.of("Warp1")),
                NativeHistoryOperations.resolve(group(
                        morphAddLeaf(
                                "WARP_DEFORMER",
                                "Warp1",
                                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                        "OPACITY_VALUE", "0.5")),
                                morphCtx),
                        addRemoveLeaf("WARP_MORPH_TARGET", "Warp1", HistoryChange.Operation.ADD))));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM, Optional.of("Rot1")),
                NativeHistoryOperations.resolve(group(
                        morphAddLeaf(
                                "ROTATION_DEFORMER",
                                "Rot1",
                                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                        "OPACITY_VALUE", "0.4")),
                                morphCtx),
                        addRemoveLeaf("ROTATION_MORPH_TARGET", "Rot1", HistoryChange.Operation.ADD))));

        // Combined morph keyform edits across MORPH_KEYFORM_FAMILY collapse to UPDATE_BLEND_SHAPE_BINDING
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_BLEND_SHAPE_BINDING, Optional.of("ArtMesh1")),
                NativeHistoryOperations.resolve(group(
                        scopedPropertyLeaf("ART_MESH", "ArtMesh1", "vertexPositions", morphCtx),
                        scopedPropertyLeaf("ART_MESH", "ArtMesh1", "drawOrder", morphCtx))));
    }

    @Test
    void keyformGridEditsClassifyBindUnbindCreateDeleteAndMoveBindingPointsAccurately() {
        // Unbound object (keyforms=1, keyformBindings=0) -> bound to 1 param with 3 keyforms => BIND_PARAMETER
        assertKeyformGrid(
                "ART_MESH",
                "mesh-1",
                Optional.of("1"),
                Optional.of("3"),
                Optional.of("0"),
                Optional.of("1"),
                CubismOperation.BIND_PARAMETER);

        // Bound to 1 param with 3 keyforms -> unbound (keyforms=1, keyformBindings=0) => UNBIND_PARAMETER
        assertKeyformGrid(
                "ART_MESH",
                "mesh-1",
                Optional.of("3"),
                Optional.of("1"),
                Optional.of("1"),
                Optional.of("0"),
                CubismOperation.UNBIND_PARAMETER);

        // Multi-parameter bind (1 -> 2 bindings, e.g. 3 -> 9 keyforms) => BIND_PARAMETER
        assertKeyformGrid(
                "WARP_DEFORMER",
                "warp-1",
                Optional.of("3"),
                Optional.of("9"),
                Optional.of("1"),
                Optional.of("2"),
                CubismOperation.BIND_PARAMETER);

        // Multi-parameter unbind (2 -> 1 bindings, e.g. 9 -> 3 keyforms) => UNBIND_PARAMETER
        assertKeyformGrid(
                "ROTATION_DEFORMER",
                "rot-1",
                Optional.of("9"),
                Optional.of("3"),
                Optional.of("2"),
                Optional.of("1"),
                CubismOperation.UNBIND_PARAMETER);

        // Same binding count (1 -> 1), keyforms 2 -> 3 => CREATE_PARAMETER_BINDING_POINT
        assertKeyformGrid(
                "ART_PATH",
                "path-1",
                Optional.of("2"),
                Optional.of("3"),
                Optional.of("1"),
                Optional.of("1"),
                CubismOperation.CREATE_PARAMETER_BINDING_POINT);

        // Same binding count (1 -> 1), keyforms 3 -> 2 => DELETE_PARAMETER_BINDING_POINT
        assertKeyformGrid(
                "PART",
                "part-1",
                Optional.of("3"),
                Optional.of("2"),
                Optional.of("1"),
                Optional.of("1"),
                CubismOperation.DELETE_PARAMETER_BINDING_POINT);

        // Same binding count (1 -> 1), keyforms 3 -> 3 => MOVE_PARAMETER_BINDING_POINT
        assertKeyformGrid(
                "GLUE",
                "glue-1",
                Optional.of("3"),
                Optional.of("3"),
                Optional.of("1"),
                Optional.of("1"),
                CubismOperation.MOVE_PARAMETER_BINDING_POINT);

        // Degraded post-state unavailable (after omitted) => conservative BIND_PARAMETER fallback
        assertKeyformGrid(
                "ART_MESH",
                "mesh-1",
                Optional.of("1"),
                Optional.empty(),
                Optional.of("0"),
                Optional.empty(),
                CubismOperation.BIND_PARAMETER);

        // Standalone keyformBindings property change
        assertTyped("ART_MESH", "mesh-1", "keyformBindings", CubismOperation.BIND_PARAMETER);
    }

    private static void assertKeyformGrid(
            final String targetType,
            final String targetId,
            final Optional<String> kfBefore,
            final Optional<String> kfAfter,
            final Optional<String> bindBefore,
            final Optional<String> bindAfter,
            final CubismOperation expected) {
        final boolean full = kfAfter.isPresent() && bindAfter.isPresent();
        final HistoryEditContext objectCtx =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Edit keyform grid",
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of(targetId))),
                List.of(
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("keyforms"),
                                kfBefore,
                                kfAfter,
                                objectCtx),
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("keyformBindings"),
                                bindBefore,
                                bindAfter,
                                objectCtx)),
                Optional.empty(),
                full ? Optional.empty() : Optional.of("history.detail.post-state-unavailable"));
        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
        assertEquals(expected, resolution.operation());
        assertEquals(Optional.of(targetId), resolution.subjectId());
    }

    private static HistoryEntryDetail scopedPropertyLeaf(
            final String targetType, final String targetId, final String property, final HistoryEditContext context) {
        return new HistoryEntryDetail(
                "Edit " + property,
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of(targetId))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.of("1"),
                        Optional.of("2"),
                        context)),
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryEntryDetail morphAddLeaf(
            final String targetType,
            final String targetId,
            final Optional<String> after,
            final HistoryEditContext context) {
        return new HistoryEntryDetail(
                "Add morph keyform",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of(targetId))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.ADD,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        after,
                        context)),
                Optional.empty(),
                Optional.empty());
    }

    private static void assertCombined(
            final String paramId,
            final Optional<String> before,
            final Optional<String> after,
            final CubismOperation expected) {
        final boolean full = before.isPresent() && after.isPresent();
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Toggle combined",
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PARAMETER", Optional.of(paramId), Optional.of(paramId))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("combined"),
                        before,
                        after,
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                full ? Optional.empty() : Optional.of("history.detail.post-state-unavailable"));
        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
        assertEquals(
                expected,
                resolution.operation(),
                "PARAMETER.combined(" + before.orElse("<empty>") + "->" + after.orElse("<empty>") + ")");
        assertEquals(Optional.of(paramId), resolution.subjectId());
    }

    @Test
    void newlyRegisteredNativeChannelsAndSameLeafMergeRulesResolveWithoutGenericFallback() {
        // 1. All 5 newly registered single-property channels resolve directly
        assertTyped("ART_MESH", "mesh-1", "selection", CubismOperation.CHANGE_SELECTION);
        assertTyped("ART_MESH", "mesh-1", "vertexSelection", CubismOperation.CHANGE_SELECTION);
        assertTyped("ART_MESH", "mesh-1", "uvs", CubismOperation.REPLACE_DRAWABLE_GEOMETRY);
        assertTyped("TRACK", "track-1", "formEditEffect", CubismOperation.UPDATE_ANIMATION_ATTRIBUTE);
        assertTyped("PARAMETER", "ParamAngleX", "paramType", CubismOperation.UPDATE_PARAMETER_DEFINITION);

        // 2. Same-leaf topology + uvs + culling merges to REPLACE_DRAWABLE_GEOMETRY in any order
        final HistoryEntryDetail topologyCombinedLeaf = new HistoryEntryDetail(
                "Edit Mesh Topology",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("Face"))),
                List.of(change("meshTopology"), change("uvs"), change("culling")),
                Optional.empty(),
                Optional.empty());
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.REPLACE_DRAWABLE_GEOMETRY, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(topologyCombinedLeaf));

        final HistoryEntryDetail cullingFirstLeaf = new HistoryEntryDetail(
                "Edit Mesh Topology",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("Face"))),
                List.of(change("culling"), change("uvs"), change("meshTopology")),
                Optional.empty(),
                Optional.empty());
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.REPLACE_DRAWABLE_GEOMETRY, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(cullingFirstLeaf));

        // Same-subject group combining REPLACE_DRAWABLE_GEOMETRY + UPDATE_DRAWABLE_PROPERTIES (both orders)
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.REPLACE_DRAWABLE_GEOMETRY, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(
                        group(leaf("ART_MESH", "mesh-1", "meshTopology"), leaf("ART_MESH", "mesh-1", "culling"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.REPLACE_DRAWABLE_GEOMETRY, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(
                        group(leaf("ART_MESH", "mesh-1", "culling"), leaf("ART_MESH", "mesh-1", "uvs"))));

        // 3. Same-leaf and same-subject group combining UPDATE_ANIMATION_ATTRIBUTE + UPDATE_ANIMATION_TRACK (both
        // orders)
        final HistoryEntryDetail trackAttrAndTrackLeaf = new HistoryEntryDetail(
                "Edit Track Form",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("TRACK", Optional.of("track-1"), Optional.of("ModelTrack"))),
                List.of(change("formAnimation"), change("formEditEffect"), change("name")),
                Optional.empty(),
                Optional.empty());
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_ANIMATION_ATTRIBUTE, Optional.of("track-1")),
                NativeHistoryOperations.resolve(trackAttrAndTrackLeaf));

        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_ANIMATION_ATTRIBUTE, Optional.of("track-1")),
                NativeHistoryOperations.resolve(
                        group(leaf("TRACK", "track-1", "formEditEffect"), leaf("TRACK", "track-1", "duration"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_ANIMATION_ATTRIBUTE, Optional.of("track-1")),
                NativeHistoryOperations.resolve(
                        group(leaf("TRACK", "track-1", "duration"), leaf("TRACK", "track-1", "formEditEffect"))));

        // 4. Same-leaf paramType + other parameter definition properties merges to UPDATE_PARAMETER_DEFINITION
        final HistoryEntryDetail paramCombinedLeaf = new HistoryEntryDetail(
                "Edit Parameter",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.of("Angle X"))),
                List.of(change("paramType"), change("name"), change("defaultValue")),
                Optional.empty(),
                Optional.empty());
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_PARAMETER_DEFINITION, Optional.of("ParamAngleX")),
                NativeHistoryOperations.resolve(paramCombinedLeaf));

        // 5. Conservative guardrails: unrelated operations still stay EXECUTE_EDITOR_COMMAND
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(
                                group(leaf("ART_MESH", "mesh-1", "uvs"), leaf("ART_MESH", "mesh-1", "opacity")))
                        .operation());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(
                                group(leaf("TRACK", "track-1", "formEditEffect"), leaf("SCENE", "scene-1", "name")))
                        .operation());
    }

    @Test
    void externalizedArtPathPartAndArtMeshPropertyCombinationsFoldCleanlyAndPreserveBoundaries() {
        // 1. All 18 SET_ART_PATH_* operations fold pairwise and with UPDATE_DRAWABLE_PROPERTIES
        final List<String> artPathProperties = List.of(
                "opacity",
                "drawOrder",
                "multiplyColor",
                "screenColor",
                "controlPointPositions",
                "name",
                "id",
                "visible",
                "locked",
                "divNum",
                "curveType",
                "lineAlignment",
                "brushGuid",
                "closed",
                "colorComposition",
                "userData",
                "clippingMasks",
                "invertClippingMask");
        for (int i = 0; i < artPathProperties.size(); i++) {
            final String first = artPathProperties.get(i);
            final String second = artPathProperties.get((i + 1) % artPathProperties.size());
            assertEquals(
                    new NativeHistoryOperations.Resolution(
                            CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("path-1")),
                    NativeHistoryOperations.resolve(multiChangeLeaf("ART_PATH", "path-1", first, second)),
                    "ART_PATH leaf pair: " + first + " + " + second);
            assertEquals(
                    new NativeHistoryOperations.Resolution(
                            CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("path-1")),
                    NativeHistoryOperations.resolve(
                            group(leaf("ART_PATH", "path-1", first), leaf("ART_PATH", "path-1", second))),
                    "ART_PATH group pair: " + first + " + " + second);
            assertEquals(
                    new NativeHistoryOperations.Resolution(
                            CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("path-1")),
                    NativeHistoryOperations.resolve(
                            group(leaf("ART_PATH", "path-1", first), leaf("ART_PATH", "path-1", "labelColor"))),
                    "ART_PATH + UPDATE_DRAWABLE_PROPERTIES: " + first);
        }

        // 2. PART: SET_PART_NAME combines with UPDATE_PART_PROPERTIES and UPDATE_PART_COMPOSITING
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_PART_PROPERTIES, Optional.of("part-1")),
                NativeHistoryOperations.resolve(multiChangeLeaf("PART", "part-1", "name", "defaultOrder")));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_PART_PROPERTIES, Optional.of("part-1")),
                NativeHistoryOperations.resolve(
                        group(leaf("PART", "part-1", "name"), leaf("PART", "part-1", "useOffscreen"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_PART_PROPERTIES, Optional.of("part-1")),
                NativeHistoryOperations.resolve(
                        group(leaf("PART", "part-1", "colorComposition"), leaf("PART", "part-1", "name"))));

        // 3. ART_MESH: SET_DRAWABLE_VISIBLE and SET_DRAWABLE_LOCKED combine with UPDATE_DRAWABLE_PROPERTIES
        // and REPLACE_CLIP_MASKS
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(multiChangeLeaf("ART_MESH", "mesh-1", "visible", "culling")));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(multiChangeLeaf("ART_MESH", "mesh-1", "locked", "culling")));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(
                        group(leaf("ART_MESH", "mesh-1", "visible"), leaf("ART_MESH", "mesh-1", "locked"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(
                        group(leaf("ART_MESH", "mesh-1", "visible"), leaf("ART_MESH", "mesh-1", "clippingMasks"))));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("mesh-1")),
                NativeHistoryOperations.resolve(
                        group(leaf("ART_MESH", "mesh-1", "locked"), leaf("ART_MESH", "mesh-1", "clippingMasks"))));

        // 4. Negative boundaries: illegal cross-type or non-property combinations stay EXECUTE_EDITOR_COMMAND
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(
                                group(leaf("ART_PATH", "path-1", "visible"), leaf("ART_MESH", "mesh-1", "visible")))
                        .operation());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(
                                group(leaf("ART_PATH", "path-1", "name"), leaf("PART", "part-1", "name")))
                        .operation());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(
                                group(leaf("ART_MESH", "mesh-1", "visible"), leaf("PART", "part-1", "name")))
                        .operation());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(
                                group(leaf("ART_PATH", "path-1", "opacity"), leaf("ART_PATH", "path-1", "keyforms")))
                        .operation());
        final HistoryEntryDetail artPathMoveLeaf = new HistoryEntryDetail(
                "Move",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_PATH", Optional.of("path-1"), Optional.of("path-1"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.MOVE,
                        Optional.of(0),
                        Optional.of("translation"),
                        Optional.empty(),
                        Optional.of("1,2"),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(group(leaf("ART_PATH", "path-1", "opacity"), artPathMoveLeaf))
                        .operation());
    }

    private static HistoryEntryDetail combinedLeaf(final String paramId, final String before, final String after) {
        return new HistoryEntryDetail(
                "Toggle combined",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("PARAMETER", Optional.of(paramId), Optional.of(paramId))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("combined"),
                        Optional.of(before),
                        Optional.of(after),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryEntryDetail addRemoveLeaf(
            final String targetType, final String targetId, final HistoryChange.Operation op) {
        return new HistoryEntryDetail(
                op == HistoryChange.Operation.ADD ? "Add" : "Remove",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of(targetId))),
                List.of(new HistoryChange(
                        op,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
    }

    private static void assertAddRemove(
            final String targetType,
            final Optional<String> targetId,
            final Optional<String> property,
            final CubismOperation expectedAdd,
            final CubismOperation expectedRemove) {
        for (final boolean isAdd : List.of(true, false)) {
            final HistoryChange.Operation op = isAdd ? HistoryChange.Operation.ADD : HistoryChange.Operation.REMOVE;
            final HistoryEntryDetail detail = new HistoryEntryDetail(
                    isAdd ? "Add" : "Remove",
                    targetId.isPresent() ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(new HistoryTarget(targetType, targetId, targetId)),
                    List.of(new HistoryChange(
                            op,
                            Optional.of(0),
                            property,
                            Optional.empty(),
                            Optional.empty(),
                            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                    Optional.empty(),
                    targetId.isPresent() ? Optional.empty() : Optional.of("history.detail.native-target-unavailable"));
            final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
            assertEquals(isAdd ? expectedAdd : expectedRemove, resolution.operation(), targetType + ":" + op);
            assertEquals(targetId, resolution.subjectId(), targetType + ":" + op);
        }
    }
}
