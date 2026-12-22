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
import dev.turboism.sdk.cubism.history.HistoryParameterCoordinate;
import dev.turboism.sdk.cubism.history.HistoryRelationChange;
import dev.turboism.sdk.cubism.history.HistoryTarget;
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
    void colorOpacityAndDrawOrderChannelsResolveToDistinctOperations() {
        for (final String property : List.of("multiplyColor", "screenColor")) {
            final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(appearance(property));
            assertEquals(
                    CubismOperation.SET_DRAWABLE_COLOR,
                    resolution.operation(),
                    property + " is a drawable color channel");
            assertEquals(Optional.of("mesh-1"), resolution.subjectId(), property);
        }

        final NativeHistoryOperations.Resolution opacity = NativeHistoryOperations.resolve(appearance("opacity"));
        assertEquals(CubismOperation.SET_DRAWABLE_OPACITY, opacity.operation());
        assertEquals(Optional.of("mesh-1"), opacity.subjectId());

        final NativeHistoryOperations.Resolution drawOrder = NativeHistoryOperations.resolve(appearance("drawOrder"));
        assertEquals(CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDER, drawOrder.operation());
        assertEquals(Optional.of("mesh-1"), drawOrder.subjectId());
    }

    @Test
    void aValueChangeOutsideTheCatalogedChannelsStaysGeneric() {
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(appearance("name")).operation());
    }

    @Test
    void aVertexPositionsChangeClassifiesAsDrawableKeyformPositionsAndNeverAsMove() {
        final NativeHistoryOperations.Resolution resolution =
                NativeHistoryOperations.resolve(appearance("vertexPositions"));

        assertEquals(CubismOperation.SET_DRAWABLE_KEYFORM_POSITIONS, resolution.operation());
        assertEquals(Optional.of("mesh-1"), resolution.subjectId());
    }

    @Test
    void catalogedObjectFormParameterAndDocumentChannelsResolveSemantically() {
        assertEquals(
                CubismOperation.SET_DRAWABLE_VISIBLE,
                NativeHistoryOperations.resolve(
                                singleChange("ART_MESH", "mesh-1", "visible", HistoryEditContext.Kind.OBJECT))
                        .operation());
        assertEquals(
                CubismOperation.SET_DRAWABLE_LOCKED,
                NativeHistoryOperations.resolve(
                                singleChange("ART_MESH", "mesh-1", "locked", HistoryEditContext.Kind.OBJECT))
                        .operation());
        assertEquals(
                CubismOperation.REPLACE_DRAWABLE_GEOMETRY,
                NativeHistoryOperations.resolve(
                                singleChange("ART_MESH", "mesh-1", "meshTopology", HistoryEditContext.Kind.OBJECT))
                        .operation());
        assertEquals(
                CubismOperation.SET_DEFORMER_OPACITY,
                NativeHistoryOperations.resolve(
                                singleChange("WARP_DEFORMER", "warp-1", "opacity", HistoryEditContext.Kind.KEYFORM))
                        .operation());
        assertEquals(
                CubismOperation.SET_DEFORMER_VISIBLE,
                NativeHistoryOperations.resolve(
                                singleChange("WARP_DEFORMER", "warp-1", "visible", HistoryEditContext.Kind.OBJECT))
                        .operation());
        assertEquals(
                CubismOperation.SET_DEFORMER_LOCKED,
                NativeHistoryOperations.resolve(
                                singleChange("ROTATION_DEFORMER", "rot-1", "locked", HistoryEditContext.Kind.OBJECT))
                        .operation());
        assertEquals(
                CubismOperation.REPLACE_WARP_DEFORMER_GRID,
                NativeHistoryOperations.resolve(singleChange(
                                "WARP_DEFORMER",
                                "warp-1",
                                "controlPointPositions",
                                HistoryEditContext.Kind.DEFAULT_FORM))
                        .operation());
        assertEquals(
                CubismOperation.SET_WARP_KEYFORM_POSITIONS_BATCH,
                NativeHistoryOperations.resolve(singleChange(
                                "WARP_DEFORMER", "warp-1", "controlPointPositions", HistoryEditContext.Kind.KEYFORM))
                        .operation());
        assertEquals(
                CubismOperation.REPLACE_ROTATION_DEFORMER_FORM,
                NativeHistoryOperations.resolve(
                                singleChange("ROTATION_DEFORMER", "rot-1", "angle", HistoryEditContext.Kind.KEYFORM))
                        .operation());
        assertEquals(
                CubismOperation.SET_PART_NAME,
                NativeHistoryOperations.resolve(singleChange("PART", "part-1", "name", HistoryEditContext.Kind.OBJECT))
                        .operation());
        assertEquals(
                CubismOperation.SET_PART_OPACITY,
                NativeHistoryOperations.resolve(
                                singleChange("PART", "part-1", "opacity", HistoryEditContext.Kind.KEYFORM))
                        .operation());
        assertEquals(
                CubismOperation.SET_PARAMETER_VALUE,
                NativeHistoryOperations.resolve(
                                singleChange("PARAMETER", "ParamAngleX", "value", HistoryEditContext.Kind.OBJECT))
                        .operation());
        assertEquals(
                CubismOperation.CHANGE_SELECTION,
                NativeHistoryOperations.resolve(
                                singleChange("DOCUMENT", "doc-1", "selection", HistoryEditContext.Kind.DOCUMENT))
                        .operation());
    }

    @Test
    void groupedKeyformPositionAndFormLeavesResolveToBatchOperations() {
        final HistoryEntryDetail meshBatch = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(
                        Optional.empty(),
                        2,
                        List.of(
                                singleChange("ART_MESH", "mesh-1", "vertexPositions", HistoryEditContext.Kind.KEYFORM),
                                singleChange("ART_MESH", "mesh-1", "vertexPositions", HistoryEditContext.Kind.KEYFORM)),
                        false)),
                Optional.empty());
        assertEquals(
                CubismOperation.SET_DRAWABLE_KEYFORM_POSITIONS_BATCH,
                NativeHistoryOperations.resolve(meshBatch).operation());
        assertEquals(
                Optional.of("mesh-1"),
                NativeHistoryOperations.resolve(meshBatch).subjectId());

        final HistoryEntryDetail warpBatch = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(
                        Optional.empty(),
                        2,
                        List.of(
                                singleChange(
                                        "WARP_DEFORMER",
                                        "warp-1",
                                        "controlPointPositions",
                                        HistoryEditContext.Kind.KEYFORM),
                                singleChange(
                                        "WARP_DEFORMER",
                                        "warp-1",
                                        "controlPointPositions",
                                        HistoryEditContext.Kind.KEYFORM)),
                        false)),
                Optional.empty());
        assertEquals(
                CubismOperation.SET_WARP_KEYFORM_POSITIONS_BATCH,
                NativeHistoryOperations.resolve(warpBatch).operation());
    }

    private static HistoryEntryDetail singleChange(
            final String targetType, final String targetId, final String property, final HistoryEditContext.Kind kind) {
        final List<HistoryParameterCoordinate> coordinates = kind == HistoryEditContext.Kind.KEYFORM
                ? List.of(new HistoryParameterCoordinate(
                        new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.of("Angle X")), "0.0"))
                : List.of();
        return new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of(targetId))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.of("before"),
                        Optional.of("after"),
                        new HistoryEditContext(kind, Optional.empty(), coordinates))),
                Optional.empty(),
                Optional.empty());
    }

    @Test
    void aDetailMixingAppearanceWithAnotherChangeStaysGeneric() {
        // A mixed entry describes more than one fact, so no single operation is proven.
        final HistoryEntryDetail mixed = new HistoryEntryDetail(
                "Edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target()),
                List.of(change("multiplyColor"), change("name")),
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
}
