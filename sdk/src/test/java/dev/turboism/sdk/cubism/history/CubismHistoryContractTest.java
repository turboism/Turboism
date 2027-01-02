package dev.turboism.sdk.cubism.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CubismHistoryContractTest {

    @Test
    void snapshotDefensivelyCopiesEntriesAndModelsCursorPartition() {
        final ArrayList<HistoryEntry> entries =
                new ArrayList<>(List.of(new HistoryEntry(0, "First", true), new HistoryEntry(1, "Second", true)));
        final HistorySnapshot snapshot =
                new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 4, 7, 1, entries, true, true);

        entries.clear();

        assertEquals(2, snapshot.entries().size());
        assertThrows(
                UnsupportedOperationException.class, () -> snapshot.entries().clear());
    }

    @Test
    void historyEntriesExposeOptionalStructuredActionDetails() {
        final HistoryEntry nativeEntry = new HistoryEntry(0, "Native edit", true);
        final HistoryEntry turboismEntry = new HistoryEntry(
                1,
                "Turboism: Set Parameter Value",
                true,
                java.util.Optional.of(new HistoryAction(
                        HistoryAction.Kind.SET_PARAMETER_VALUE,
                        "PARAMETER",
                        "ParamAngleX",
                        "value",
                        java.util.Optional.of("0.0"),
                        java.util.Optional.of("-19.8"),
                        HistoryAction.DetailLevel.FULL)));

        assertEquals(HistoryAction.DetailLevel.LABEL_ONLY, nativeEntry.detailLevel());
        assertEquals(HistoryAction.DetailLevel.FULL, turboismEntry.detailLevel());
        assertEquals("ParamAngleX", turboismEntry.action().orElseThrow().targetId());
        assertEquals("-19.8", turboismEntry.action().orElseThrow().after().orElseThrow());
    }

    @Test
    void historyEntriesCarryValidatedStableIdsAndOptionalTransactionIds() {
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Adjust eye glues",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("history-entry-1")),
                Optional.of("transaction-1"));

        assertEquals("history-entry-1", entry.entryId().orElseThrow().value());
        assertEquals("transaction-1", entry.transactionId().orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> new HistoryEntryId(" "));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryEntry(
                        0,
                        "Invalid",
                        true,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("transaction-without-entry")));
    }

    @Test
    void rejectsInvalidCursorAndNonContiguousIndexes() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistorySnapshot(
                        HistorySnapshot.Availability.AVAILABLE,
                        0,
                        0,
                        2,
                        List.of(new HistoryEntry(0, "Only", true)),
                        false,
                        false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistorySnapshot(
                        HistorySnapshot.Availability.AVAILABLE,
                        0,
                        0,
                        0,
                        List.of(new HistoryEntry(1, "Wrong", true)),
                        false,
                        true));
    }

    @Test
    void undoAndRedoBridgeBindingSnapshotsToLegacyThreeArgumentProviders() {
        final HistorySnapshot expected = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                4,
                7,
                3,
                List.of(
                        new HistoryEntry(0, "First", true),
                        new HistoryEntry(1, "Second", true),
                        new HistoryEntry(2, "Third", true),
                        new HistoryEntry(3, "Fourth", true),
                        new HistoryEntry(4, "Fifth", true)),
                true,
                true,
                "document",
                "manager");
        final ArrayList<String> moves = new ArrayList<>();
        final CubismHistory history = new CubismHistory() {
            @Override
            public HistorySnapshot snapshot() {
                return expected;
            }

            @Override
            public HistoryMoveResult moveTo(
                    final long expectedGeneration, final long expectedRevision, final int position) {
                moves.add(expectedGeneration + ":" + expectedRevision + ":" + position);
                return new HistoryMoveResult(HistoryMoveResult.Outcome.MOVED, expected, java.util.Optional.empty());
            }
        };

        assertEquals(HistoryMoveResult.Outcome.MOVED, history.undo(2).outcome());
        assertEquals(HistoryMoveResult.Outcome.MOVED, history.redo(4).outcome());
        assertEquals(List.of("4:7:1", "4:7:5"), moves);
    }

    @Test
    void unavailableProviderFailsClosed() {
        final CubismHistory history = CubismHistory.unavailable();

        assertEquals(
                HistorySnapshot.Availability.UNAVAILABLE, history.snapshot().availability());
        assertEquals(
                HistoryMoveResult.Outcome.UNAVAILABLE, history.moveTo(0, 0, 0).outcome());
        assertEquals(
                "history.provider.unavailable",
                history.moveTo(0, 0, 0).diagnosticId().orElseThrow());
    }

    @Test
    void semanticHistoryDetailsAreImmutableAndPreserveTrustedFacts() {
        final ArrayList<HistoryTarget> targets = new ArrayList<>(
                List.of(new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.of("Angle X"))));
        final ArrayList<HistoryChange> changes =
                new ArrayList<>(List.of(HistoryChange.set(0, "value", "0.0", "-19.8")));
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Set Angle X",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.turboism("runtime", "cubism.parameter.set"),
                targets,
                changes,
                Optional.empty(),
                Optional.empty());
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Turboism: Set Parameter Value",
                true,
                Optional.of(new HistoryAction(
                        HistoryAction.Kind.SET_PARAMETER_VALUE,
                        "PARAMETER",
                        "ParamAngleX",
                        "value",
                        Optional.of("0.0"),
                        Optional.of("-19.8"),
                        HistoryAction.DetailLevel.FULL)),
                Optional.of(new HistoryEntryId("entry-1")),
                Optional.of("transaction-1"),
                detail);

        targets.clear();
        changes.clear();

        assertEquals(1, entry.detail().targets().size());
        assertEquals("PARAMETER", entry.detail().targets().get(0).type());
        assertEquals("ParamAngleX", entry.detail().targets().get(0).id().orElseThrow());
        assertEquals(1, entry.detail().changes().size());
        assertEquals(HistoryOrigin.Kind.TURBOISM, entry.detail().origin().kind());
        assertEquals(HistoryAction.DetailLevel.FULL, entry.detailLevel());
        assertThrows(
                UnsupportedOperationException.class,
                () -> entry.detail().targets().clear());
    }

    @Test
    void semanticHistoryDetailsRejectClaimsThatAreNotInternallyConsistent() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryOrigin(
                        HistoryOrigin.Kind.HOST_UNATTRIBUTED, Optional.of("guessed-plugin"), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryEntryDetail(
                        "Invalid label-only detail",
                        HistoryAction.DetailLevel.LABEL_ONLY,
                        HistoryOrigin.hostUnattributed(),
                        List.of(new HistoryTarget("PART", Optional.of("PartArm"), Optional.empty())),
                        List.of(),
                        Optional.empty(),
                        Optional.of("history.detail.invalid")));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryEntryDetail(
                        "Invalid full detail",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.empty())),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("value"),
                                Optional.of("0.0"),
                                Optional.empty())),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryEntryDetail(
                        "Invalid partial detail",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(new HistoryTarget("PART", Optional.of("PartArm"), Optional.empty())),
                        List.of(),
                        Optional.empty(),
                        Optional.empty()));
    }

    @Test
    void groupedHistoryDetailsExposeObservedCountsAndTruncation() {
        final HistoryEntryDetail child = HistoryEntryDetail.labelOnly(
                "Unknown child", HistoryOrigin.hostUnattributed(), "history.detail.class-unsupported");
        final HistoryEntryDetail grouped = new HistoryEntryDetail(
                "Grouped edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.of("group-1"), 3, List.of(child), true)),
                Optional.of("history.detail.node-limit"));

        assertEquals(1, grouped.group().orElseThrow().children().size());
        assertEquals(3, grouped.group().orElseThrow().observedChildCount());
        assertEquals("group-1", grouped.group().orElseThrow().groupId().orElseThrow());
        assertEquals(true, grouped.group().orElseThrow().truncated());
    }

    @Test
    void changeContextsDistinguishDefaultFormsAndCompleteKeyforms() {
        final HistoryTarget angleX = new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.of("Angle X"));
        final HistoryTarget angleY = new HistoryTarget("PARAMETER", Optional.of("ParamAngleY"), Optional.of("Angle Y"));
        final ArrayList<HistoryParameterCoordinate> coordinates = new ArrayList<>(
                List.of(new HistoryParameterCoordinate(angleX, "30"), new HistoryParameterCoordinate(angleY, "-10")));
        final HistoryEditContext keyform =
                new HistoryEditContext(HistoryEditContext.Kind.KEYFORM, Optional.of("form-1"), coordinates);
        final HistoryEditContext defaultForm =
                new HistoryEditContext(HistoryEditContext.Kind.DEFAULT_FORM, Optional.of("default-form"), List.of());

        coordinates.clear();

        assertEquals(2, keyform.coordinates().size());
        assertEquals(
                "ParamAngleX", keyform.coordinates().get(0).parameter().id().orElseThrow());
        assertEquals("30", keyform.coordinates().get(0).value());
        assertEquals(HistoryEditContext.Kind.DEFAULT_FORM, defaultForm.kind());
        assertThrows(
                UnsupportedOperationException.class, () -> keyform.coordinates().clear());
    }

    @Test
    void changeContextsRejectInvalidCoordinatesAndScopeCombinations() {
        final HistoryTarget artMesh =
                new HistoryTarget("ART_MESH", Optional.of("ArtMesh1"), Optional.of("Face shadow"));
        final HistoryTarget parameter =
                new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.of("Angle X"));

        assertThrows(IllegalArgumentException.class, () -> new HistoryParameterCoordinate(artMesh, "30"));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryEditContext(
                        HistoryEditContext.Kind.DEFAULT_FORM,
                        Optional.empty(),
                        List.of(new HistoryParameterCoordinate(parameter, "30"))));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryEditContext(
                        HistoryEditContext.Kind.OBJECT, Optional.of("form-not-valid-here"), List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryEditContext(
                        HistoryEditContext.Kind.KEYFORM,
                        Optional.empty(),
                        List.of(
                                new HistoryParameterCoordinate(parameter, "30"),
                                new HistoryParameterCoordinate(parameter, "-30"))));
    }

    @Test
    void fullDetailsRequireKnownContextAndKeyformCoordinates() {
        final HistoryTarget artMesh =
                new HistoryTarget("ART_MESH", Optional.of("ArtMesh1"), Optional.of("Face shadow"));
        final HistoryChange unknownContext = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("multiplyColor"),
                Optional.of("#ffffff"),
                Optional.of("#66ccff"));
        final HistoryChange emptyKeyform = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("multiplyColor"),
                Optional.of("#ffffff"),
                Optional.of("#66ccff"),
                new HistoryEditContext(HistoryEditContext.Kind.KEYFORM, Optional.of("form-1"), List.of()));

        assertEquals(HistoryEditContext.Kind.UNKNOWN, unknownContext.context().kind());
        assertThrows(IllegalArgumentException.class, () -> fullDetail(artMesh, unknownContext));
        assertThrows(IllegalArgumentException.class, () -> fullDetail(artMesh, emptyKeyform));
    }

    @Test
    void relationEndpointsRequireImmutableTargetIdsAndRejectInvalidStatePayloads() {
        final HistoryTarget target = new HistoryTarget("PART", Optional.of("PartA"), Optional.of("Part A"));
        final HistoryRelationChange.Endpoint captured =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(target));
        final HistoryRelationChange.Endpoint root =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.ROOT, Optional.empty());
        final HistoryRelationChange.Endpoint unknown =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.UNKNOWN, Optional.empty());

        assertEquals(target, captured.target().orElseThrow());
        assertEquals(HistoryRelationChange.State.ROOT, root.state());
        assertEquals(HistoryRelationChange.State.UNKNOWN, unknown.state());
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryRelationChange.Endpoint(
                        HistoryRelationChange.State.TARGET,
                        Optional.of(new HistoryTarget("PART", Optional.empty(), Optional.of("Part")))));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryRelationChange.Endpoint(HistoryRelationChange.State.ROOT, Optional.of(target)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryRelationChange.Endpoint(HistoryRelationChange.State.UNKNOWN, Optional.of(target)));
    }

    @Test
    void relationFullAndPartialValidationPreservesDirectIdentityRules() {
        final HistoryTarget child = new HistoryTarget("ART_MESH", Optional.of("ArtMesh1"), Optional.of("Face"));
        final HistoryTarget beforeParent = new HistoryTarget("PART", Optional.of("PartA"), Optional.of("Part A"));
        final HistoryTarget afterParent = new HistoryTarget("PART", Optional.of("PartB"), Optional.of("Part B"));
        final HistoryRelationChange relation = new HistoryRelationChange(
                HistoryRelationChange.Kind.PART_MEMBERSHIP,
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(beforeParent)),
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(afterParent)));
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                Optional.of(relation));

        assertEquals(HistoryAction.DetailLevel.FULL, fullDetail(child, change).detailLevel());

        final HistoryTarget artPathChild =
                new HistoryTarget("ART_PATH", Optional.of("ArtPath1"), Optional.of("Outline"));
        assertEquals(
                HistoryAction.DetailLevel.FULL, fullDetail(artPathChild, change).detailLevel());
        final HistoryRelationChange deformerRelation = new HistoryRelationChange(
                HistoryRelationChange.Kind.DEFORMER_PARENT,
                new HistoryRelationChange.Endpoint(
                        HistoryRelationChange.State.TARGET,
                        Optional.of(new HistoryTarget("WARP_DEFORMER", Optional.of("WarpA"), Optional.of("Warp A")))),
                new HistoryRelationChange.Endpoint(
                        HistoryRelationChange.State.TARGET,
                        Optional.of(new HistoryTarget("WARP_DEFORMER", Optional.of("WarpB"), Optional.of("Warp B")))));
        final HistoryChange deformerChange = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                Optional.of(deformerRelation));
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                fullDetail(artPathChild, deformerChange).detailLevel());

        final HistoryTarget glueChild = new HistoryTarget("GLUE", Optional.of("Glue1"), Optional.of("Eye Glue"));
        final HistoryTarget aliasChild = new HistoryTarget("ALIAS", Optional.of("Alias1"), Optional.of("Hair Alias"));
        assertEquals(
                HistoryAction.DetailLevel.FULL, fullDetail(glueChild, change).detailLevel());
        assertEquals(
                HistoryAction.DetailLevel.FULL, fullDetail(aliasChild, change).detailLevel());
        assertThrows(IllegalArgumentException.class, () -> fullDetail(glueChild, deformerChange));
        assertThrows(IllegalArgumentException.class, () -> fullDetail(aliasChild, deformerChange));

        assertEquals(
                Set.of("PART", "ART_MESH", "ART_PATH", "WARP_DEFORMER", "ROTATION_DEFORMER", "GLUE", "ALIAS"),
                HistoryRelationChange.Kind.PART_MEMBERSHIP.legalChildTypes());
        assertEquals(Set.of("PART"), HistoryRelationChange.Kind.PART_MEMBERSHIP.legalParentTypes());
        assertEquals(
                Set.of("ART_MESH", "ART_PATH", "WARP_DEFORMER", "ROTATION_DEFORMER"),
                HistoryRelationChange.Kind.DEFORMER_PARENT.legalChildTypes());
        assertEquals(
                Set.of("WARP_DEFORMER", "ROTATION_DEFORMER"),
                HistoryRelationChange.Kind.DEFORMER_PARENT.legalParentTypes());
        assertTrue(HistoryRelationChange.Kind.PART_MEMBERSHIP.isLegalRelation("GLUE", "PART"));
        assertTrue(HistoryRelationChange.Kind.PART_MEMBERSHIP.isLegalRelation("ALIAS", "PART"));
        assertTrue(HistoryRelationChange.Kind.DEFORMER_PARENT.isLegalRelation("ART_PATH", "WARP_DEFORMER"));
        assertTrue(HistoryRelationChange.Kind.DEFORMER_PARENT.isLegalRelation("ART_PATH", "ROTATION_DEFORMER"));
        assertFalse(HistoryRelationChange.Kind.DEFORMER_PARENT.isLegalRelation("GLUE", "WARP_DEFORMER"));
        assertFalse(HistoryRelationChange.Kind.DEFORMER_PARENT.isLegalRelation("ALIAS", "ROTATION_DEFORMER"));
        assertFalse(HistoryRelationChange.Kind.PART_MEMBERSHIP.isLegalParentType("ART_PATH"));
        assertFalse(HistoryRelationChange.Kind.PART_MEMBERSHIP.isLegalParentType("GLUE"));
        assertFalse(HistoryRelationChange.Kind.PART_MEMBERSHIP.isLegalParentType("ALIAS"));
        assertFalse(HistoryRelationChange.Kind.DEFORMER_PARENT.isLegalParentType("ART_PATH"));
        assertFalse(HistoryRelationChange.Kind.PART_MEMBERSHIP.isLegalChildType(null));
        assertFalse(HistoryRelationChange.Kind.PART_MEMBERSHIP.isLegalParentType(null));
        assertTrue(HistoryRelationChange.Kind.isSupportedTargetType("GLUE"));
        assertTrue(HistoryRelationChange.Kind.isSupportedTargetType("ALIAS"));
        assertTrue(HistoryRelationChange.Kind.isSupportedTargetType("ART_PATH"));
        assertFalse(HistoryRelationChange.Kind.isSupportedTargetType("PARAMETER"));
        assertFalse(HistoryRelationChange.Kind.isSupportedTargetType(null));

        final HistoryRelationChange noOp = new HistoryRelationChange(
                HistoryRelationChange.Kind.PART_MEMBERSHIP,
                relation.before(),
                new HistoryRelationChange.Endpoint(
                        HistoryRelationChange.State.TARGET,
                        Optional.of(new HistoryTarget("PART", Optional.of("PartA"), Optional.of("Renamed Part A")))));
        assertThrows(
                IllegalArgumentException.class,
                () -> fullDetail(
                        child,
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                                Optional.of(noOp))));

        final HistoryRelationChange unknownAfter = new HistoryRelationChange(
                HistoryRelationChange.Kind.PART_MEMBERSHIP,
                relation.before(),
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.UNKNOWN, Optional.empty()));
        final HistoryChange partialChange = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                Optional.of(unknownAfter));
        final HistoryEntryDetail partial = new HistoryEntryDetail(
                "Unknown relation",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(child),
                List.of(partialChange),
                Optional.empty(),
                Optional.of("history.capture.after-unavailable"));
        assertEquals(HistoryAction.DetailLevel.PARTIAL, partial.detailLevel());
        assertThrows(IllegalArgumentException.class, () -> fullDetail(child, partialChange));

        final HistoryRelationChange invalidParent = new HistoryRelationChange(
                HistoryRelationChange.Kind.DEFORMER_PARENT, relation.before(), relation.after());
        assertThrows(
                IllegalArgumentException.class,
                () -> fullDetail(
                        child,
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                                Optional.of(invalidParent))));
    }

    @Test
    void relationFullRejectsSelfParentByTypeAndIdButAllowsCrossTypeSameId() {
        final HistoryTarget childPart = new HistoryTarget("PART", Optional.of("A"), Optional.of("Child A"));
        final HistoryTarget selfBefore = new HistoryTarget("PART", Optional.of("A"), Optional.of("Old parent label"));
        final HistoryTarget selfAfter = new HistoryTarget("PART", Optional.of("A"), Optional.of("New parent label"));
        final HistoryTarget otherParent = new HistoryTarget("PART", Optional.of("B"), Optional.of("Other parent"));

        assertThrows(
                IllegalArgumentException.class,
                () -> fullDetail(
                        childPart,
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                                Optional.of(new HistoryRelationChange(
                                        HistoryRelationChange.Kind.PART_MEMBERSHIP,
                                        new HistoryRelationChange.Endpoint(
                                                HistoryRelationChange.State.TARGET, Optional.of(selfBefore)),
                                        new HistoryRelationChange.Endpoint(
                                                HistoryRelationChange.State.TARGET, Optional.of(otherParent)))))));
        assertThrows(
                IllegalArgumentException.class,
                () -> fullDetail(
                        childPart,
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                                Optional.of(new HistoryRelationChange(
                                        HistoryRelationChange.Kind.PART_MEMBERSHIP,
                                        new HistoryRelationChange.Endpoint(
                                                HistoryRelationChange.State.TARGET, Optional.of(otherParent)),
                                        new HistoryRelationChange.Endpoint(
                                                HistoryRelationChange.State.TARGET, Optional.of(selfAfter)))))));

        final HistoryTarget childMesh = new HistoryTarget("ART_MESH", Optional.of("A"), Optional.of("Mesh A"));
        final HistoryTarget sameIdPart = new HistoryTarget("PART", Optional.of("A"), Optional.of("Part A"));
        final HistoryChange crossTypeChange = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                Optional.of(new HistoryRelationChange(
                        HistoryRelationChange.Kind.PART_MEMBERSHIP,
                        new HistoryRelationChange.Endpoint(HistoryRelationChange.State.ROOT, Optional.empty()),
                        new HistoryRelationChange.Endpoint(
                                HistoryRelationChange.State.TARGET, Optional.of(sameIdPart)))));

        assertEquals(
                HistoryAction.DetailLevel.FULL,
                fullDetail(childMesh, crossTypeChange).detailLevel());
    }

    @Test
    void relationValidationAllowsDeformerParentFamily() {
        final HistoryTarget child = new HistoryTarget("WARP_DEFORMER", Optional.of("Warp1"), Optional.of("Warp"));
        final HistoryRelationChange relation = new HistoryRelationChange(
                HistoryRelationChange.Kind.DEFORMER_PARENT,
                new HistoryRelationChange.Endpoint(
                        HistoryRelationChange.State.TARGET,
                        Optional.of(new HistoryTarget(
                                "WARP_DEFORMER", Optional.of("WarpParent"), Optional.of("Warp Parent")))),
                new HistoryRelationChange.Endpoint(
                        HistoryRelationChange.State.TARGET,
                        Optional.of(new HistoryTarget(
                                "ROTATION_DEFORMER", Optional.of("RotationParent"), Optional.of("Rotation Parent")))));
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                Optional.of(relation));

        assertEquals(HistoryAction.DetailLevel.FULL, fullDetail(child, change).detailLevel());
    }

    @Test
    void relationChangesRejectScalarDuplicatesAndNonObjectShapes() {
        final HistoryRelationChange relation = new HistoryRelationChange(
                HistoryRelationChange.Kind.PART_MEMBERSHIP,
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.ROOT, Optional.empty()),
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.UNKNOWN, Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryChange(
                        HistoryChange.Operation.ADD,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                        Optional.of(relation)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("parent"),
                        Optional.empty(),
                        Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                        Optional.of(relation)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.UNKNOWN, Optional.empty(), List.of()),
                        Optional.of(relation)));
    }

    @Test
    void morphKeyformContextAcceptsFormIdAndCoordinatesAndRejectsDuplicateParameters() {
        final HistoryParameterCoordinate coordinate = new HistoryParameterCoordinate(
                new HistoryTarget("PARAMETER", Optional.of("ParamBlendSmile"), Optional.of("Blend Smile")), "1.0");
        final HistoryEditContext context = new HistoryEditContext(
                HistoryEditContext.Kind.MORPH_KEYFORM, Optional.of("morph-form-1"), List.of(coordinate));
        assertEquals(HistoryEditContext.Kind.MORPH_KEYFORM, context.kind());
        assertEquals(Optional.of("morph-form-1"), context.formId());
        assertEquals(List.of(coordinate), context.coordinates());

        assertThrows(
                IllegalArgumentException.class,
                () -> new HistoryEditContext(
                        HistoryEditContext.Kind.MORPH_KEYFORM,
                        Optional.of("morph-form-1"),
                        List.of(
                                coordinate,
                                new HistoryParameterCoordinate(
                                        new HistoryTarget(
                                                "PARAMETER",
                                                Optional.of("ParamBlendSmile"),
                                                Optional.of("Blend Smile")),
                                        "0.5"))));

        final HistoryTarget meshTarget = new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("Mesh 1"));
        assertThrows(
                IllegalArgumentException.class,
                () -> fullDetail(
                        meshTarget,
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("opacity"),
                                Optional.of("1.0"),
                                Optional.of("0.5"),
                                new HistoryEditContext(
                                        HistoryEditContext.Kind.MORPH_KEYFORM,
                                        Optional.of("morph-form-1"),
                                        List.of()))));
    }

    private static HistoryEntryDetail fullDetail(final HistoryTarget target, final HistoryChange change) {
        return new HistoryEntryDetail(
                "Semantic change",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                Optional.empty());
    }
}
