package dev.turboism.adapter.cubism.edit;

import static dev.turboism.adapter.cubism.edit.EditSessionTestFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.edit.DeformerOps;
import dev.turboism.sdk.cubism.edit.EditAlphaBlend;
import dev.turboism.sdk.cubism.edit.EditArtMeshData;
import dev.turboism.sdk.cubism.edit.EditArtPathData;
import dev.turboism.sdk.cubism.edit.EditColorBlend;
import dev.turboism.sdk.cubism.edit.EditDeformerAttachMode;
import dev.turboism.sdk.cubism.edit.EditGlueData;
import dev.turboism.sdk.cubism.edit.EditLabelColor;
import dev.turboism.sdk.cubism.edit.EditLabelColorType;
import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.edit.EditObjectNode;
import dev.turboism.sdk.cubism.edit.EditObjectSnapshot;
import dev.turboism.sdk.cubism.edit.EditParameterGroupNode;
import dev.turboism.sdk.cubism.edit.EditParameterKeyCondition;
import dev.turboism.sdk.cubism.edit.EditParameterNode;
import dev.turboism.sdk.cubism.edit.EditPartData;
import dev.turboism.sdk.cubism.edit.EditRotationDeformerData;
import dev.turboism.sdk.cubism.edit.EditSession;
import dev.turboism.sdk.cubism.edit.EditSessionCloseOutcome;
import dev.turboism.sdk.cubism.edit.EditSessionCloseResult;
import dev.turboism.sdk.cubism.edit.EditSessionException;
import dev.turboism.sdk.cubism.edit.EditSessionState;
import dev.turboism.sdk.cubism.edit.EditUnavailableException;
import dev.turboism.sdk.cubism.edit.EditWarpDeformerData;
import dev.turboism.sdk.cubism.edit.ParameterKeyOps;
import dev.turboism.sdk.cubism.edit.ParameterStructureOps;
import dev.turboism.sdk.cubism.edit.PartObjectOps;
import dev.turboism.sdk.cubism.edit.SelectionOps;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Fake-host contract tests for the T3 routed operation families. The scripted {@link
 * FakeOpsAccess} stands in for the verified member surface: every operation must pass its
 * capability gate before a member runs, writes must register undo on the session edit token
 * and finish with the refresh envelope, and unverifiable fields/rows must fail closed before
 * any host member is reached.
 */
final class SessionOpsContractTest {

    // ------------------------------------------------------------------
    // parameter-key family
    // ------------------------------------------------------------------

    @Test
    void addParameterKeyCapturesUndoMutatesAndRefreshes() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.parameterKeys()
                .addParameterKey(new ParameterKeyOps.AddParameterKey(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"), new ParameterId("AngleZ"), 0.5)));

        final List<FakeOpsAccess.Call> addKey = fixture.access.callsOf("cubism.editor-model.keyform-grid.add-key");
        assertEquals(1, addKey.size());
        assertEquals(0.5f, addKey.get(0).arguments().get(0));
        assertEquals(fixture.paramSource.guid, addKey.get(0).arguments().get(1));
        assertEquals(List.of("AddParameterKey"), fixture.host.opsDispatchLabels());
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void moveParameterKeyAcrossExistingKeyPreservesKeyformShapes() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final KeyformGrid grid = (KeyformGrid) fixture.mesh.grid;
        final KeyformBinding binding = new KeyformBinding(fixture.paramSource.guid, 0.0f, 0.5f, 1.0f);
        grid.bindings.add(binding);
        final EditSession session = fixture.open();

        assertTrue(session.parameterKeys()
                .moveParameterKey(new ParameterKeyOps.MoveParameterKey(
                        Optional.of(new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1")),
                        Optional.of(new ParameterId("AngleZ")),
                        0.0,
                        2.0,
                        false,
                        false)));

        final List<FakeOpsAccess.Call> calls =
                fixture.access.callsOf("cubism.editor-model.keyform-grid.rearrange-keys");
        assertEquals(1, calls.size());
        assertEquals(List.of(0.0f, 0.5f, 1.0f), calls.get(0).arguments().get(1));
        assertEquals(List.of(2.0f, 0.5f, 1.0f), calls.get(0).arguments().get(2));
        assertEquals(List.of(0.5f, 1.0f, 2.0f), binding.keys);
        assertEquals("shape@0.0", binding.keyShapes.get(2.0f));
        assertEquals("shape@0.5", binding.keyShapes.get(0.5f));
        assertEquals("shape@1.0", binding.keyShapes.get(1.0f));

        assertTrue(session.parameterKeys()
                .moveParameterKey(new ParameterKeyOps.MoveParameterKey(
                        Optional.of(new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1")),
                        Optional.of(new ParameterId("AngleZ")),
                        2.0,
                        -1.0,
                        false,
                        false)));

        final List<FakeOpsAccess.Call> callsAfterReverse =
                fixture.access.callsOf("cubism.editor-model.keyform-grid.rearrange-keys");
        assertEquals(2, callsAfterReverse.size());
        assertEquals(
                List.of(0.5f, 1.0f, 2.0f), callsAfterReverse.get(1).arguments().get(1));
        assertEquals(
                List.of(0.5f, 1.0f, -1.0f), callsAfterReverse.get(1).arguments().get(2));
        assertEquals(List.of(-1.0f, 0.5f, 1.0f), binding.keys);
        assertEquals("shape@0.0", binding.keyShapes.get(-1.0f));
        assertEquals("shape@0.5", binding.keyShapes.get(0.5f));
        assertEquals("shape@1.0", binding.keyShapes.get(1.0f));
    }

    @Test
    void blendShapeParameterKeysSupportAddReadQueryMoveAndDeleteWithCleanup() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final ParamSource morph = fixture.addMorphParameter("ParamBlend", "pg-morph");
        final EditSession session = fixture.open();
        final ModelObjectReference meshRef = new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1");
        final ParameterId morphId = new ParameterId("ParamBlend");

        assertTrue(session.parameterKeys().addParameterKey(new ParameterKeyOps.AddParameterKey(meshRef, morphId, 0.0)));
        assertTrue(session.parameterKeys().addParameterKey(new ParameterKeyOps.AddParameterKey(meshRef, morphId, 1.0)));
        assertFalse(
                session.parameterKeys().addParameterKey(new ParameterKeyOps.AddParameterKey(meshRef, morphId, 1.0)),
                "duplicate BlendShape key must return false");
        assertFalse(
                fixture.access.called("cubism.editor-model.keyform-grid.add-key"),
                "BlendShape add must route to KeyFormMorphTargetSet, not KeyformGridSource");
        assertEquals(2, fixture.mesh.morphTargetSet.targets.size());
        assertEquals(2, fixture.mesh.keyforms.size());
        final HostGuid originalZeroFormGuid = fixture.mesh.morphTargetSet.targets.get(0).keyformGuid;

        final List<ParameterKeyOps.ParameterKeyValues> keys =
                session.parameterKeys().parameterKeys(new ParameterKeyOps.GetParameterKeys(meshRef));
        assertEquals(1, keys.size());
        assertEquals(morphId, keys.get(0).parameter());
        assertEquals(List.of(0.0, 1.0), keys.get(0).keyValues());

        final List<ModelObjectId> matching = session.parameterKeys()
                .objectsByParameterKeys(new ParameterKeyOps.GetObjectsByParameterKeys(morphId, 1.0));
        assertEquals(List.of(new ModelObjectId("mesh1")), matching);

        assertTrue(session.parameterKeys()
                .moveParameterKey(new ParameterKeyOps.MoveParameterKey(
                        Optional.of(meshRef), Optional.of(morphId), 0.0, 0.5, false, false)));
        assertEquals(
                originalZeroFormGuid,
                fixture.mesh.morphTargetSet.targets.stream()
                        .filter(t -> Math.abs(t.keyValue - 0.5f) < 1.0e-4f)
                        .findFirst()
                        .orElseThrow()
                        .keyformGuid,
                "moving a BlendShape key must preserve its backing keyform GUID");

        assertTrue(session.parameterKeys()
                .moveParameterKey(new ParameterKeyOps.MoveParameterKey(
                        Optional.of(meshRef), Optional.of(morphId), 0.5, 1.0, false, true)));
        assertEquals(1, fixture.mesh.morphTargetSet.targets.size());
        assertEquals(1, fixture.mesh.keyforms.size(), "overwritten BlendShape keyform must be removed");
        assertEquals(originalZeroFormGuid, fixture.mesh.morphTargetSet.targets.get(0).keyformGuid);

        assertTrue(session.parameterKeys()
                .deleteParameterKey(new ParameterKeyOps.DeleteParameterKey(
                        Optional.of(meshRef), Optional.of(morphId), Optional.of(1.0), true)));
        assertTrue(fixture.mesh.morphTargetSet.targets.isEmpty());
        assertTrue(fixture.mesh.keyforms.isEmpty(), "deleted BlendShape keyform must be removed");
        assertEquals(
                List.of(morph.guid),
                fixture.mesh.morphTargetSet.constraintSet.removedParameters,
                "deleting the last BlendShape key must clean up weight constraints");
    }

    @Test
    void blendShapeParameterKeysFailClosedWhenUnsupportedOrUnauthorized() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.addMorphParameter("ParamBlend", "pg-morph");
        final EditSession session = fixture.open();
        final ParameterId morphId = new ParameterId("ParamBlend");

        assertThrows(
                EditUnavailableException.class,
                () -> session.parameterKeys()
                        .addParameterKey(new ParameterKeyOps.AddParameterKey(
                                new ModelObjectReference(ModelObjectKind.PART, "root-part"), morphId, 0.5)),
                "targets without KeyFormMorphTargetSet must fail closed");

        fixture.access.denyAlias("cubism.editor-model.morph-authoring-utils.create-key");
        assertThrows(
                EditUnavailableException.class,
                () -> session.parameterKeys()
                        .addParameterKey(new ParameterKeyOps.AddParameterKey(
                                new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"), morphId, 0.5)));
        assertFalse(fixture.access.called("cubism.editor-model.morph-authoring-utils.create-key"));
        assertFalse(fixture.access.called("cubism.editor-model.undo.add"));

        fixture.access.denyAlias("cubism.editor-model.morph-target-set.morph-targets");
        assertThrows(
                EditUnavailableException.class,
                () -> session.parameterKeys()
                        .parameterKeys(new ParameterKeyOps.GetParameterKeys(
                                new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"))));
        assertThrows(
                EditUnavailableException.class,
                () -> session.parameterKeys()
                        .objectsByParameterKeys(new ParameterKeyOps.GetObjectsByParameterKeys(morphId, 0.5)));
    }

    @Test
    void parameterKeyMutationsSyncExtendedInterpolationBeforeAfterAndOnUndoReplay() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final FakeExtendedInterpolationExt ext = new FakeExtendedInterpolationExt();
        fixture.mesh.extensions = List.of(ext);
        final EditSession session = fixture.open();
        final ModelObjectReference meshRef = new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1");
        final ParameterId paramId = new ParameterId("AngleZ");

        assertTrue(session.parameterKeys().addParameterKey(new ParameterKeyOps.AddParameterKey(meshRef, paramId, 0.0)));
        assertTrue(fixture.access.indexOf("cubism.editor-model.simple-undo.create")
                < fixture.access.indexOf("cubism.editor-model.keyform-grid.add-key"));
        assertTrue(fixture.access.indexOf("cubism.editor-model.keyform-grid.add-key")
                < fixture.access.indexOf("cubism.editor-model.extended-interpolation.setup-forms"));
        assertEquals(1, ext.setupCalls);
        assertEquals(1, ext.updateCalls);

        assertTrue(session.parameterKeys().addParameterKey(new ParameterKeyOps.AddParameterKey(meshRef, paramId, 1.0)));
        assertTrue(session.parameterKeys()
                .moveParameterKey(new ParameterKeyOps.MoveParameterKey(
                        Optional.of(meshRef), Optional.of(paramId), 0.0, 0.5, false, false)));
        assertTrue(session.parameterKeys()
                .deleteParameterKey(new ParameterKeyOps.DeleteParameterKey(
                        Optional.of(meshRef), Optional.of(paramId), Optional.of(1.0), true)));

        assertEquals(4, ext.setupCalls);
        assertEquals(4, ext.updateCalls);
        assertEquals(
                1,
                fixture.access.undoReplayListeners.size(),
                "undo listener should be registered once per source per session");

        fixture.access.replayUndoListeners();
        assertEquals(5, ext.setupCalls);
        assertEquals(5, ext.updateCalls);
    }

    // ------------------------------------------------------------------
    // parameter-structure family
    // ------------------------------------------------------------------

    @Test
    void parameterStructureReadsTheGroupTree() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        final EditParameterGroupNode root = session.parameterStructure().parameterStructure();

        assertEquals(new ParameterGroupId("root-group"), root.id());
        assertEquals("Root", root.name());
        assertEquals(2, root.children().size());
        final EditParameterNode leaf = (EditParameterNode) root.children().get(1);
        assertEquals(new ParameterId("AngleZ"), leaf.id());
        assertEquals("Angle Z", leaf.name());
        assertEquals(List.of("GetParameterStructure"), fixture.host.opsDispatchLabels());
    }

    @Test
    void addParameterConstructsAndAttachesUnderTheRootGroup() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.parameterStructure()
                .addParameter(new ParameterStructureOps.AddParameter(
                        Optional.of("Mouth"),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        false)));

        assertTrue(fixture.access.constructed("cubism.editor-model.parameter-source.create"));
        assertEquals(
                1,
                fixture.access
                        .callsOf("cubism.editor-model.parameter-group-handler.add-parameter-child")
                        .size());
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void editParameterSnapshotsThenAppliesDirectSettersInsideTheSessionBracket() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.parameterStructure()
                .editParameter(new ParameterStructureOps.EditParameter(
                        new ParameterId("AngleZ"),
                        Optional.empty(),
                        Optional.of("Renamed"),
                        Optional.of(0.1),
                        Optional.of(0.2),
                        Optional.of(5.0),
                        Optional.of(true))));

        // The write snapshots the source into a session-owned SimpleUndo before mutating —
        // the property-editor path that opened its own history entry is never reached.
        assertTrue(fixture.access.constructed("cubism.editor-model.simple-undo.create"));
        assertTrue(fixture.access.indexOf("cubism.editor-model.simple-undo.create")
                < fixture.access.indexOf("cubism.editor-model.parameter-source.set-name"));
        assertTrue(fixture.access.called("cubism.editor-model.parameter-source.set-minimum"));
        assertTrue(fixture.access.called("cubism.editor-model.parameter-source.set-maximum"));
        assertTrue(fixture.access.called("cubism.editor-model.parameter-source.set-default"));
        assertTrue(fixture.access.called("cubism.editor-model.parameter-source.set-repeat"));
        assertFalse(fixture.access.called("cubism.editor-model.parameter-property-editor.update-definition"));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void editParameterNewIdValidatesThenRenamesThroughTheVerifiedSetter() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.parameterStructure()
                .editParameter(new ParameterStructureOps.EditParameter(
                        new ParameterId("AngleZ"),
                        Optional.of(new ParameterId("AngleZ2")),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));

        assertTrue(fixture.access.called("cubism.editor-model.parameter-validator.valid-id"));
        assertTrue(fixture.access.indexOf("cubism.editor-model.parameter-validator.valid-id")
                < fixture.access.indexOf("cubism.editor-model.parameter-source.set-id"));
        assertTrue(fixture.access.called("cubism.editor-model.parameter-source.set-id"));
        assertTrue(fixture.access.constructed("cubism.editor-model.parameter-id.create"));
    }

    @Test
    void editParameterWithNoFieldsSkipsTheUndoCapture() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.parameterStructure()
                .editParameter(new ParameterStructureOps.EditParameter(
                        new ParameterId("AngleZ"),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));

        assertFalse(fixture.access.constructed("cubism.editor-model.simple-undo.create"));
        assertFalse(fixture.access.called("cubism.editor-model.undo.add"));
    }

    // ------------------------------------------------------------------
    // selection family
    // ------------------------------------------------------------------

    @Test
    void selectedObjectsTranslatesGuidsToIdsAndSkipsStaleEntries() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.selectionGuids = List.of(fixture.mesh.guid, new HostGuid("stale"));
        final EditSession session = fixture.open();

        assertEquals(List.of(new ModelObjectId("mesh1")), session.selection().selectedObjects());
        assertEquals(List.of("GetSelectedObjects"), fixture.host.opsDispatchLabels());
    }

    @Test
    void addSelectedObjectsWritesTheUnionInHostOrder() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.selectionGuids = List.of(fixture.other.guid);
        final EditSession session = fixture.open();

        assertTrue(session.selection()
                .addSelectedObjects(new SelectionOps.AddSelectedObjects(
                        List.of(new ModelObjectId("mesh1"), new ModelObjectId("other")))));

        final List<FakeOpsAccess.Call> writes =
                fixture.access.callsOf("cubism.editor-model.update-manager.set-selection");
        assertEquals(1, writes.size());
        assertEquals(
                List.of(fixture.mesh.guid, fixture.other.guid),
                writes.get(0).arguments().get(1));
        assertEquals(Boolean.FALSE, writes.get(0).arguments().get(2));
        assertEquals(Boolean.TRUE, writes.get(0).arguments().get(3));
    }

    @Test
    void clearSelectedObjectsWritesAnEmptySelection() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.selection().clearSelectedObjects());

        final List<FakeOpsAccess.Call> writes =
                fixture.access.callsOf("cubism.editor-model.update-manager.set-selection");
        assertEquals(1, writes.size());
        assertEquals(List.of(), writes.get(0).arguments().get(1));
    }

    // ------------------------------------------------------------------
    // part/object family
    // ------------------------------------------------------------------

    @Test
    void partStructureReadsTheRootTree() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        final EditObjectNode root = session.partObjects().partStructure();

        assertEquals("root-part", root.id().value());
        assertEquals(EditObjectKind.PART, root.kind());
        assertEquals(1, root.children().size());
        assertEquals(EditObjectKind.ART_MESH, root.children().get(0).kind());
        assertEquals("mesh1", root.children().get(0).id().value());
    }

    @Test
    void deleteObjectClearsSelectionRemovesAndRefreshes() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.partObjects()
                .deleteObject(
                        new PartObjectOps.DeleteObject(new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"))));

        final List<FakeOpsAccess.Call> removed =
                fixture.access.callsOf("cubism.editor-model.model-handler.remove-objects");
        assertEquals(1, removed.size());
        assertEquals(List.of(fixture.mesh), removed.get(0).arguments().get(0));
        assertEquals(Boolean.FALSE, removed.get(0).arguments().get(2));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void deleteObjectWithReflectMotionOnChildrenPassesTrueToHost() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.partObjects()
                .deleteObject(new PartObjectOps.DeleteObject(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"), true)));

        final List<FakeOpsAccess.Call> removed =
                fixture.access.callsOf("cubism.editor-model.model-handler.remove-objects");
        assertEquals(1, removed.size());
        assertEquals(List.of(fixture.mesh), removed.get(0).arguments().get(0));
        assertEquals(Boolean.TRUE, removed.get(0).arguments().get(2));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @ParameterizedTest
    @ValueSource(strings = {"deleteObject", "getObject"})
    void artPathReferencesAreRejectedBeforeTheHostMemberRuns(final String operation) throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.objects.add(fixture.artPath);
        final EditSession session = fixture.open();
        final ModelObjectReference artPath = new ModelObjectReference(ModelObjectKind.ART_MESH, "path1");

        // The kind check inside requireObjectSource refuses a mismatched reference before
        // the operation can touch a member.
        assertThrows(
                IllegalArgumentException.class,
                () -> {
                    switch (operation) {
                        case "deleteObject" ->
                            session.partObjects().deleteObject(new PartObjectOps.DeleteObject(artPath));
                        case "getObject" ->
                            session.partObjects().object(new PartObjectOps.GetObject(artPath, List.of()));
                        default -> throw new IllegalArgumentException(operation);
                    }
                },
                operation);
        assertFalse(
                fixture.access.called("cubism.editor-model.model-handler.remove-objects"),
                "a mismatched art path reference must never reach a host removal member");
    }

    @Test
    void artPathGetObjectReturnsTypedEditArtPathData() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.objects.add(fixture.artPath);
        final EditSession session = fixture.open();
        final ModelObjectReference ref = new ModelObjectReference(ModelObjectKind.ART_PATH, "path1");

        final EditObjectSnapshot snapshot = session.partObjects().object(new PartObjectOps.GetObject(ref, List.of()));

        assertEquals(EditObjectKind.ART_PATH, snapshot.data().kind());
        final EditArtPathData data = (EditArtPathData) snapshot.data();
        assertEquals("ArtPathName", data.name());
        assertEquals(Optional.of(new PartId("sub-part")), data.parentId());
        assertEquals(Optional.of(new DeformerId("warp1")), data.parentDeformerId());
        assertEquals(75.0, data.opacity(), 1e-6);
        assertEquals(420, data.drawOrder());
        assertEquals(Optional.of("brush-guid-1"), data.brushGuid());
        assertEquals(Optional.of("CUBIC_BEZIER"), data.curveType());
        assertEquals(Optional.of(dev.turboism.sdk.cubism.model.ArtPathLineAlignment.CENTER), data.lineAlignment());
        assertEquals(Optional.of(20), data.divNum());
        assertEquals(3, data.controlPointCount());
    }

    @Test
    void artPathDeleteObjectRemovesWithUndoAndRefresh() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.objects.add(fixture.artPath);
        final EditSession session = fixture.open();
        final ModelObjectReference ref = new ModelObjectReference(ModelObjectKind.ART_PATH, "path1");

        assertTrue(session.partObjects().deleteObject(new PartObjectOps.DeleteObject(ref)));

        final List<FakeOpsAccess.Call> removed =
                fixture.access.callsOf("cubism.editor-model.model-handler.remove-objects");
        assertEquals(1, removed.size());
        assertEquals(List.of(fixture.artPath), removed.get(0).arguments().get(0));
        assertEquals(Boolean.FALSE, removed.get(0).arguments().get(2));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void artPathGetObjectFailsClosedWhenArtPathAliasesAreUnverified() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.objects.add(fixture.artPath);
        fixture.access.deniedAliases.add("cubism.editor-model.art-path-form.positions");
        final EditSession session = fixture.open();
        final ModelObjectReference ref = new ModelObjectReference(ModelObjectKind.ART_PATH, "path1");

        assertThrows(
                EditUnavailableException.class,
                () -> session.partObjects().object(new PartObjectOps.GetObject(ref, List.of())));
    }

    @Test
    void editPartAppliesGroupedAndAll53RenderingFieldsWithUndo() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.partObjects()
                .editPart(new PartObjectOps.EditPart(
                        new PartId("sub-part"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(new PartId("root-part")),
                        Optional.of(Boolean.TRUE),
                        Optional.empty(),
                        Optional.of(Boolean.TRUE),
                        Optional.of(List.of(new ModelObjectId("mesh1"))),
                        Optional.of(Boolean.TRUE),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("#FF0000"),
                        Optional.of("#00FF00"),
                        Optional.of(EditColorBlend.ADD),
                        Optional.of(EditAlphaBlend.ATOP),
                        Optional.empty())));

        assertTrue(fixture.subPart.enableDrawOrderGroup);
        assertTrue(fixture.subPart.offscreen);
        assertTrue(fixture.subPart.reverseMask);
        assertEquals(List.of(fixture.mesh.guid), fixture.subPart.clipGuids);
        assertEquals(COLOR_BLEND_VALUES[EditColorBlend.ADD.ordinal()], fixture.subPart.colorBlend);
        assertEquals(ALPHA_BLEND_VALUES[EditAlphaBlend.ATOP.ordinal()], fixture.subPart.alphaBlend);
        assertTrue(fixture.access.called("cubism.editor-model.part-source.set-enable-draw-order-group"));
        assertTrue(fixture.access.called("cubism.editor-model.part-source.set-use-offscreen"));
        assertTrue(fixture.access.called("cubism.editor-model.part-source.set-invert-clipping-mask"));
        assertTrue(fixture.access.called("cubism.editor-model.part-source.set-color-composition"));
        assertTrue(fixture.access.called("cubism.editor-model.part-source.set-alpha-composition"));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void editPartDrawOrderAndOpacityRoundTripWithout100xDriftOrDefaultOrderWrite() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.partObjects()
                .editPart(new PartObjectOps.EditPart(
                        new PartId("sub-part"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(520),
                        Optional.of(50.0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));

        assertEquals(520, ((PartForm) fixture.subPart.form).drawOrder);
        assertEquals(0.5, ((PartForm) fixture.subPart.form).opacity, 1e-6);
        assertEquals(0, fixture.subPart.defaultOrder);
        assertTrue(fixture.access.called("cubism.editor-model.part-form.set-draw-order"));
        assertFalse(fixture.access.called("cubism.editor-model.part-source.set-default-order"));
        assertTrue(fixture.access.called("cubism.editor-model.part-form.set-opacity"));

        final EditPartData readBack = assertInstanceOf(
                EditPartData.class,
                session.partObjects()
                        .object(new PartObjectOps.GetObject(
                                new ModelObjectReference(ModelObjectKind.PART, "sub-part"), List.of()))
                        .data());
        assertEquals(520, readBack.drawOrder());
        assertEquals(50.0, readBack.opacity(), 1e-4);

        // Second write using the read-back percent value must NOT cause 100x drift.
        assertTrue(session.partObjects()
                .editPart(new PartObjectOps.EditPart(
                        new PartId("sub-part"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(readBack.drawOrder()),
                        Optional.of(readBack.opacity()),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        assertEquals(520, ((PartForm) fixture.subPart.form).drawOrder);
        assertEquals(0.5, ((PartForm) fixture.subPart.form).opacity, 1e-6);
    }

    @Test
    void editPartDrawOrderOnlySucceedsOnCubism52WhileOpacityFailsClosed() throws EditSessionException {
        final Fixture fixture = new Fixture();
        // Simulate Cubism 5.2.03 where 5.3-only aliases (including part-form.set-opacity) are absent,
        // while part-form.set-draw-order is available on all 5.0.00-5.3.05 releases.
        fixture.access.denyAlias("cubism.editor-model.part-form.set-opacity");
        fixture.access.denyAlias("cubism.editor-model.part-source.set-use-offscreen");
        final EditSession session = fixture.open();

        assertTrue(session.partObjects()
                .editPart(new PartObjectOps.EditPart(
                        new PartId("sub-part"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(480),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        assertEquals(480, ((PartForm) fixture.subPart.form).drawOrder);
        assertTrue(fixture.access.called("cubism.editor-model.part-form.set-draw-order"));
        assertFalse(fixture.access.called("cubism.editor-model.part-source.set-default-order"));

        assertThrows(
                EditUnavailableException.class,
                () -> session.partObjects()
                        .editPart(new PartObjectOps.EditPart(
                                new PartId("sub-part"),
                                List.of(),
                                false,
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.of(50.0),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty())));
    }

    @Test
    void editArtMeshWarpAndRotationDeformerRoundTripPercentagesWithout100xDrift() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.partObjects()
                .editArtMesh(new PartObjectOps.EditArtMesh(
                        new ArtMeshId("mesh1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(321),
                        Optional.of(65.0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        assertEquals(321, ((DrawableForm) fixture.mesh.form).drawOrder);
        assertEquals(0.65, ((DrawableForm) fixture.mesh.form).opacity, 1e-6);

        final EditArtMeshData meshRead = assertInstanceOf(
                EditArtMeshData.class,
                session.partObjects()
                        .object(new PartObjectOps.GetObject(
                                new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"), List.of()))
                        .data());
        assertEquals(321, meshRead.drawOrder());
        assertEquals(65.0, meshRead.opacity(), 1e-4);

        assertTrue(session.deformers()
                .editWarpDeformer(new DeformerOps.EditWarpDeformer(
                        new DeformerId("warp1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(40.0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        assertEquals(0.40, ((WarpForm) fixture.warp.form).opacity, 1e-6);

        final EditWarpDeformerData warpRead = assertInstanceOf(
                EditWarpDeformerData.class,
                session.partObjects()
                        .object(new PartObjectOps.GetObject(
                                new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "warp1"), List.of()))
                        .data());
        assertEquals(40.0, warpRead.opacity(), 1e-4);

        assertTrue(session.deformers()
                .editRotationDeformer(new DeformerOps.EditRotationDeformer(
                        new DeformerId("rot1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(15.0),
                        Optional.empty(),
                        Optional.of(150.0),
                        Optional.of(25.0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        assertEquals(0.25, ((RotForm) fixture.rot.form).opacity, 1e-6);
        assertEquals(1.5, ((RotForm) fixture.rot.form).scale, 1e-6);

        final EditRotationDeformerData rotRead = assertInstanceOf(
                EditRotationDeformerData.class,
                session.partObjects()
                        .object(new PartObjectOps.GetObject(
                                new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "rot1"), List.of()))
                        .data());
        assertEquals(25.0, rotRead.opacity(), 1e-4);
        assertEquals(150.0, rotRead.scale(), 1e-4);

        // Second round-trip using read-back values must remain stable.
        assertTrue(session.deformers()
                .editRotationDeformer(new DeformerOps.EditRotationDeformer(
                        new DeformerId("rot1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(rotRead.scale()),
                        Optional.of(rotRead.opacity()),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        assertEquals(0.25, ((RotForm) fixture.rot.form).opacity, 1e-6);
        assertEquals(1.5, ((RotForm) fixture.rot.form).scale, 1e-6);
    }

    @Test
    void outOfRangeDrawOrderOpacityAndScaleFailFastBeforeHostWriteEnvelope() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new PartObjectOps.EditPart(
                        new PartId("sub-part"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(-1),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PartObjectOps.EditPart(
                        new PartId("sub-part"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(1001),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PartObjectOps.EditArtMesh(
                        new ArtMeshId("mesh1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(100.1),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new DeformerOps.EditWarpDeformer(
                        new DeformerId("warp1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(-0.1),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new DeformerOps.EditRotationDeformer(
                        new DeformerId("rot1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(0.0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new DeformerOps.EditRotationDeformer(
                        new DeformerId("rot1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(10000.1),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"offscreen", "clippingIds", "reverseMask", "multiplyColor", "screenColor", "colorBlend"})
    void editPart53OnlyFieldsFailClosedOnCubism52(final String field) throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.denyAlias("cubism.editor-model.part-source.set-use-offscreen");
        final EditSession session = fixture.open();

        assertThrows(
                EditUnavailableException.class,
                () -> session.partObjects()
                        .editPart(new PartObjectOps.EditPart(
                                new PartId("root-part"),
                                List.of(),
                                false,
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                "offscreen".equals(field) ? Optional.of(Boolean.TRUE) : Optional.empty(),
                                "clippingIds".equals(field)
                                        ? Optional.of(List.of(new ModelObjectId("other")))
                                        : Optional.empty(),
                                "reverseMask".equals(field) ? Optional.of(Boolean.TRUE) : Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                "multiplyColor".equals(field) ? Optional.of("#FF0000") : Optional.empty(),
                                "screenColor".equals(field) ? Optional.of("#00FF00") : Optional.empty(),
                                "colorBlend".equals(field) ? Optional.of(EditColorBlend.ADD) : Optional.empty(),
                                Optional.empty(),
                                Optional.empty())));
        assertFalse(fixture.access.called("cubism.editor-model.undo.add"));
    }

    @Test
    void editPartRejectsCyclicReparenting() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertThrows(
                IllegalArgumentException.class,
                () -> session.partObjects()
                        .editPart(new PartObjectOps.EditPart(
                                new PartId("root-part"),
                                List.of(),
                                false,
                                Optional.empty(),
                                Optional.empty(),
                                Optional.of(new PartId("sub-part")),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty())));
    }

    @Test
    void editPartNameRunsTheWriteEnvelope() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(
                session.partObjects().editPart(editPart(Optional.empty(), Optional.of("Renamed"), Optional.empty())));

        final List<FakeOpsAccess.Call> renames =
                fixture.access.callsOf("cubism.editor-model.part-source.set-local-name");
        assertEquals(1, renames.size());
        assertEquals("Renamed", renames.get(0).arguments().get(0));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void editArtMeshAppliesColorBlendAndParentIdWithUndo() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.partObjects()
                .editArtMesh(editArtMesh(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(new PartId("root-part")),
                        Optional.of(EditColorBlend.MULTIPLY),
                        Optional.empty(),
                        Optional.empty())));

        assertEquals(COLOR_BLEND_VALUES[EditColorBlend.MULTIPLY.ordinal()], fixture.mesh.colorBlend);
        assertEquals(fixture.rootPart, fixture.mesh.parent);
        assertTrue(fixture.access.called("cubism.editor-model.art-mesh-source.set-color-composition"));
        assertTrue(fixture.access.called("cubism.editor-model.part-handler.add-part-child"));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void editGlueAppliesNewIdIntensityAndParentIdWithUndo() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.partObjects()
                .editGlue(editGlue(
                        Optional.of(new GlueId("glue2")),
                        Optional.empty(),
                        Optional.of(new PartId("root-part")),
                        Optional.of(0.9))));

        assertEquals("glue2", fixture.glue.id.value());
        assertEquals(0.9f, ((GlueForm) fixture.glue.form).intensity, 1.0e-5f);
        assertEquals(fixture.rootPart, fixture.glue.parent);
        assertTrue(fixture.access.called("cubism.editor-model.glue-source.set-id"));
        assertTrue(fixture.access.called("cubism.editor-model.glue-form.set-intensity"));
        assertTrue(fixture.access.called("cubism.editor-model.part-handler.add-part-child"));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void moveObjectReparentsUnderTargetPartWithUndo() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.partObjects()
                .moveObjectOnPartsPalette(new PartObjectOps.MoveObjectOnPartsPalette(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"),
                        Optional.of(new PartId("root-part")),
                        Optional.empty(),
                        Optional.of(0))));

        assertEquals(fixture.rootPart, fixture.mesh.parent);
        assertTrue(fixture.access.called("cubism.editor-model.part-handler.add-part-child"));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void moveObjectWithEmptyParentReparentsToRootPartAndSupportsLosslessUndo() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.rootPart.children.clear();
        fixture.rootPart.children.add(fixture.other);
        fixture.rootPart.children.add(fixture.subPart);
        fixture.other.parent = fixture.rootPart;
        fixture.subPart.children.clear();
        fixture.subPart.children.add(fixture.mesh);
        fixture.mesh.parent = fixture.subPart;
        final EditSession session = fixture.open();

        assertTrue(session.partObjects()
                .moveObjectOnPartsPalette(new PartObjectOps.MoveObjectOnPartsPalette(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));

        assertEquals(fixture.rootPart, fixture.mesh.parent);
        assertEquals(List.of(fixture.other, fixture.subPart, fixture.mesh), fixture.rootPart.children);
        assertFalse(fixture.subPart.children.contains(fixture.mesh));
        assertTrue(fixture.access.called("cubism.editor-model.model-source.root-part"));
        assertTrue(fixture.access.called("cubism.editor-model.part-handler.add-part-child"));
        assertFalse(fixture.access.called("cubism.editor-model.model-handler.add-source-undo"));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);

        fixture.access.undoAll();
        assertEquals(fixture.subPart, fixture.mesh.parent);
        assertEquals(List.of(fixture.mesh), fixture.subPart.children);
        assertEquals(List.of(fixture.other, fixture.subPart), fixture.rootPart.children);
        assertTrue(fixture.access.objects.contains(fixture.mesh));
    }

    @Test
    void moveObjectWithEmptyParentHonorsInsertIndexAndDirectRootInsertBefore() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.rootPart.children.clear();
        fixture.rootPart.children.add(fixture.other);
        fixture.rootPart.children.add(fixture.subPart);
        fixture.other.parent = fixture.rootPart;
        fixture.subPart.children.clear();
        fixture.subPart.children.add(fixture.mesh);
        fixture.subPart.children.add(fixture.artPath);
        fixture.subPart.children.add(fixture.warp);
        fixture.subPart.children.add(fixture.glue);
        fixture.mesh.parent = fixture.subPart;
        fixture.artPath.parent = fixture.subPart;
        fixture.warp.parent = fixture.subPart;
        fixture.glue.parent = fixture.subPart;
        fixture.access.objects.add(fixture.artPath);
        fixture.access.objects.add(fixture.glue);
        final EditSession session = fixture.open();

        assertTrue(session.partObjects()
                .moveObjectOnPartsPalette(new PartObjectOps.MoveObjectOnPartsPalette(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(0))));
        assertEquals(List.of(fixture.mesh, fixture.other, fixture.subPart), fixture.rootPart.children);

        assertTrue(session.partObjects()
                .moveObjectOnPartsPalette(new PartObjectOps.MoveObjectOnPartsPalette(
                        new ModelObjectReference(ModelObjectKind.ART_PATH, "path1"),
                        Optional.empty(),
                        Optional.of(new ModelObjectId("other")),
                        Optional.empty())));
        assertEquals(List.of(fixture.mesh, fixture.artPath, fixture.other, fixture.subPart), fixture.rootPart.children);

        assertTrue(session.partObjects()
                .moveObjectOnPartsPalette(new PartObjectOps.MoveObjectOnPartsPalette(
                        new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "warp1"),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        assertEquals(fixture.rootPart, fixture.warp.parent);

        assertTrue(session.partObjects()
                .moveObjectOnPartsPalette(new PartObjectOps.MoveObjectOnPartsPalette(
                        new ModelObjectReference(ModelObjectKind.GLUE, "glue1"),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        assertEquals(fixture.rootPart, fixture.glue.parent);

        assertTrue(session.partObjects()
                .moveObjectOnPartsPalette(new PartObjectOps.MoveObjectOnPartsPalette(
                        new ModelObjectReference(ModelObjectKind.PART, "sub-part"),
                        Optional.empty(),
                        Optional.of(new ModelObjectId("mesh1")),
                        Optional.empty())));
        assertEquals(fixture.rootPart, fixture.subPart.parent);
        assertEquals(fixture.subPart, fixture.rootPart.children.get(0));

        assertFalse(fixture.access.called("cubism.editor-model.model-handler.add-source-undo"));
    }

    @Test
    void moveObjectWithEmptyParentRejectsInsertBeforeOutsideRootChildrenAndRootSelfMove() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.rootPart.children.clear();
        fixture.rootPart.children.add(fixture.subPart);
        fixture.subPart.children.clear();
        fixture.subPart.children.add(fixture.other);
        fixture.subPart.children.add(fixture.mesh);
        fixture.other.parent = fixture.subPart;
        fixture.mesh.parent = fixture.subPart;
        final EditSession session = fixture.open();

        assertThrows(
                java.util.NoSuchElementException.class,
                () -> session.partObjects()
                        .moveObjectOnPartsPalette(new PartObjectOps.MoveObjectOnPartsPalette(
                                new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"),
                                Optional.empty(),
                                Optional.of(new ModelObjectId("other")),
                                Optional.empty())));
        assertEquals(fixture.subPart, fixture.mesh.parent);
        assertFalse(fixture.access.called("cubism.editor-model.part-handler.add-part-child"));

        assertThrows(
                IllegalArgumentException.class,
                () -> session.partObjects()
                        .moveObjectOnPartsPalette(new PartObjectOps.MoveObjectOnPartsPalette(
                                new ModelObjectReference(ModelObjectKind.PART, "root-part"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty())));
        assertFalse(fixture.access.called("cubism.editor-model.part-handler.add-part-child"));
        assertFalse(fixture.access.called("cubism.editor-model.undo.add"));
        assertFalse(fixture.access.called("cubism.editor-model.model-handler.add-source-undo"));
    }

    @Test
    void moveObjectWithEmptyParentFailsClosedWhenRootPartIsUnavailable() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.on("cubism.editor-model.model-source.root-part", (t, a) -> null);
        final EditSession session = fixture.open();

        final IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> session.partObjects()
                        .moveObjectOnPartsPalette(new PartObjectOps.MoveObjectOnPartsPalette(
                                new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty())));
        assertEquals("Editor root part is unavailable.", ex.getMessage());
        assertFalse(fixture.access.called("cubism.editor-model.part-handler.add-part-child"));
        assertFalse(fixture.access.called("cubism.editor-model.model-handler.add-source-undo"));
    }

    @Test
    void addSourceUndoFixtureModelsDuplicateGuidNoOpAndDestructiveUndo() {
        final Fixture fixture = new Fixture();
        fixture.subPart.children.clear();
        fixture.subPart.children.add(fixture.mesh);
        fixture.mesh.parent = fixture.subPart;
        final int initialCount = fixture.access.objects.size();

        final Object returnedUndo = fixture.access.invoke(
                "cubism.editor-model.model-handler.add-source-undo",
                fixture.access.modelHandler,
                fixture.mesh,
                Integer.valueOf(0));
        fixture.access.invoke("cubism.editor-model.undo.add", fixture.host.editToken, returnedUndo);

        assertEquals(initialCount, fixture.access.objects.size());
        assertEquals(fixture.subPart, fixture.mesh.parent);
        assertTrue(fixture.subPart.children.contains(fixture.mesh));

        fixture.access.undoAll();
        assertFalse(fixture.access.objects.contains(fixture.mesh));
        assertTrue(fixture.subPart.children.contains(fixture.mesh));
    }

    @Test
    void addPartSeedsAnInitialKeyformAndRegistersUndoOnTheSessionToken() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.partObjects()
                .addPart(new PartObjectOps.AddPart(
                        Optional.of("Probe Part"), Optional.empty(), Optional.empty(), List.of(), false)));

        // The official AddPart sequence seeds a CPartForm bound through a fresh CFormGuid
        // and a KeyformGridSource primed by setInitialKeyform — the first instance update
        // must find the initial keyform instead of dereferencing an empty binding table.
        assertTrue(fixture.access.constructed("cubism.editor-model.part-form.create"));
        assertTrue(fixture.access.constructed("cubism.editor-model.form-guid.create"));
        assertTrue(fixture.access.called("cubism.editor-model.form.set-guid"));
        assertTrue(fixture.access.called("cubism.editor-model.part-source.keyforms"));
        assertTrue(fixture.access.called("cubism.editor-model.c-array-list.add"));
        assertTrue(fixture.access.constructed("cubism.editor-model.keyform-grid-source.create"));
        assertTrue(fixture.access.called("cubism.editor-model.keyform-grid-source.set-initial-keyform"));
        assertTrue(fixture.access.called("cubism.editor-model.parameter-controllable-source.set-keyform-grid-source"));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    // ------------------------------------------------------------------
    // session bracket invariants (T7)
    // ------------------------------------------------------------------

    @Test
    void sessionOperationsNeverCommitHistoryWhileTheSessionIsOpen() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();
        final HistorySnapshot before = fixture.host.snapshot();

        session.parameterStructure()
                .editParameter(new ParameterStructureOps.EditParameter(
                        new ParameterId("AngleZ"),
                        Optional.empty(),
                        Optional.of("Renamed"),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        session.parameterKeys()
                .addParameterKey(new ParameterKeyOps.AddParameterKey(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"), new ParameterId("AngleZ"), 0.5));
        session.partObjects()
                .addPart(new PartObjectOps.AddPart(
                        Optional.of("Probe Part"), Optional.empty(), Optional.empty(), List.of(), false));

        // Official session semantics: EditEnd commits exactly one entry — while the
        // session is open the history position and entry list stay untouched, because no
        // session operation opens or closes a native edit bracket of its own.
        assertEquals(before, fixture.host.snapshot());
        assertEquals(0, fixture.host.position);
        assertTrue(fixture.host.entries.isEmpty());
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
    }

    @Test
    void commitLandsExactlyOneHistoryEntry() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();
        session.partObjects()
                .addPart(new PartObjectOps.AddPart(
                        Optional.of("Probe Part"), Optional.empty(), Optional.empty(), List.of(), false));

        final EditSessionCloseResult result = session.close();

        assertEquals(EditSessionCloseOutcome.COMMITTED, result.outcome());
        assertEquals(EditSessionState.CLOSED, session.state());
        assertEquals(1, fixture.host.entries.size());
        assertEquals(1, fixture.host.position);
    }

    @Test
    void cancelRestoresHistoryWhenTheSessionGroupStaysCurrent() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.host.revertVerified = true;
        final EditSession session = fixture.open();
        final HistorySnapshot before = fixture.host.snapshot();
        session.partObjects()
                .addPart(new PartObjectOps.AddPart(
                        Optional.of("Probe Part"), Optional.empty(), Optional.empty(), List.of(), false));

        final EditSessionCloseResult result = session.cancel();

        // Official path: the session group commits (endEdit(false)) and revert() pops it —
        // net effect is the exact pre-session snapshot.
        assertEquals(EditSessionCloseOutcome.CANCELLED, result.outcome());
        assertEquals(EditSessionState.CANCELLED, session.state());
        assertEquals(before, fixture.host.snapshot());
        assertEquals(0, fixture.host.position);
        assertTrue(fixture.host.entries.isEmpty());
        assertEquals(List.of("revert"), fixture.host.revertedLabels);
    }

    @Test
    void cancelReconcilesACommittedForeignGroupThroughRevert() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.host.revertVerified = true;
        final EditSession session = fixture.open();
        final HistorySnapshot before = fixture.host.snapshot();
        session.partObjects()
                .addPart(new PartObjectOps.AddPart(
                        Optional.of("Probe Part"), Optional.empty(), Optional.empty(), List.of(), false));
        // A host-side edit displaced the session's group and committed its own entry —
        // the deferred palette edit pattern observed on the real host.
        fixture.host.displaceSessionGroup(true);

        final EditSessionCloseResult result = session.cancel();

        assertEquals(EditSessionCloseOutcome.CANCELLED, result.outcome());
        assertEquals(EditSessionState.CANCELLED, session.state());
        assertEquals(before, fixture.host.snapshot());
        assertEquals(0, fixture.host.position);
        assertTrue(fixture.host.entries.isEmpty());
        assertEquals(List.of("revert"), fixture.host.revertedLabels);
    }

    @Test
    void cancelReconcilesAnOpenForeignGroupAndCommittedTail() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.host.revertVerified = true;
        final EditSession session = fixture.open();
        final HistorySnapshot before = fixture.host.snapshot();
        // A foreign edit displaced the session group, committed its entry, then a second
        // host edit is still holding the bracket open at cancel time.
        fixture.host.displaceSessionGroup(true);
        fixture.host.displaceSessionGroup(false);

        final EditSessionCloseResult result = session.cancel();

        assertEquals(EditSessionCloseOutcome.CANCELLED, result.outcome());
        assertEquals(before, fixture.host.snapshot());
        assertEquals(0, fixture.host.position);
        assertTrue(fixture.host.entries.isEmpty());
        assertEquals(List.of("revert"), fixture.host.revertedLabels);
    }

    @Test
    void cancelWithoutVerifiedRevertMovesTheCursorWithUndoRedoTo() throws EditSessionException {
        final Fixture fixture = new Fixture();
        // revert unverified → the compensating strategy reconciles the committed tail at
        // the cursor (undoRedoTo); entries cannot be dropped, so the exact-snapshot check
        // reports the residual entry as a typed recovery failure.
        final EditSession session = fixture.open();
        session.partObjects()
                .addPart(new PartObjectOps.AddPart(
                        Optional.of("Probe Part"), Optional.empty(), Optional.empty(), List.of(), false));
        fixture.host.displaceSessionGroup(true);

        final EditSessionCloseResult result = session.cancel();

        assertEquals(EditSessionCloseOutcome.FAILED, result.outcome());
        assertEquals(List.of(0), fixture.host.cursorMoves);
        assertEquals(0, fixture.host.position);
        assertEquals(EditSessionState.CANCELLED, session.state());
    }

    @Test
    void closeOnADisplacedSessionReconcilesAndReportsFailure() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.host.revertVerified = true;
        final EditSession session = fixture.open();
        final HistorySnapshot before = fixture.host.snapshot();
        session.partObjects()
                .addPart(new PartObjectOps.AddPart(
                        Optional.of("Probe Part"), Optional.empty(), Optional.empty(), List.of(), false));
        fixture.host.displaceSessionGroup(true);

        final EditSessionCloseResult result = session.close();

        // Committing would push the foreign group — the session restores the pre-session
        // snapshot and reports failure instead.
        assertEquals(EditSessionCloseOutcome.FAILED, result.outcome());
        assertEquals(before, fixture.host.snapshot());
        assertEquals(0, fixture.host.position);
        assertTrue(fixture.host.entries.isEmpty());
    }

    // ------------------------------------------------------------------
    // deformer family
    // ------------------------------------------------------------------

    @Test
    void deformerStructureBuildsTheParentChildTree() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        final EditObjectNode root = session.deformers().deformerStructure();

        assertEquals(1, root.children().size());
        final EditObjectNode warp = root.children().get(0);
        assertEquals("warp1", warp.id().value());
        assertEquals(EditObjectKind.WARP_DEFORMER, warp.kind());
        assertEquals(1, warp.children().size());
        assertEquals("rot1", warp.children().get(0).id().value());
        assertEquals(EditObjectKind.ROTATION_DEFORMER, warp.children().get(0).kind());
    }

    @Test
    void addWarpDeformerAppliesBezierDivisionsAndRejectsUnverifiedBoundsFlags() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.deformers()
                .addWarpDeformer(addWarp(Optional.of(3), Optional.of(4), Optional.empty(), Optional.empty())));

        assertTrue(fixture.access.called("cubism.editor-model.warp-bezier-extension.set-bezier-col"));
        assertTrue(fixture.access.called("cubism.editor-model.warp-bezier-extension.set-bezier-row"));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);

        assertThrows(
                EditUnavailableException.class,
                () -> session.deformers()
                        .addWarpDeformer(addWarp(
                                Optional.empty(), Optional.empty(), Optional.of(Boolean.TRUE), Optional.empty())));
        assertThrows(
                EditUnavailableException.class,
                () -> session.deformers()
                        .addWarpDeformer(addWarp(
                                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(Boolean.TRUE))));
    }

    @Test
    void addWarpDeformerAttachesDefaultBezierExtensionsAndSupportsSubsequentEdit() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.deformers()
                .addWarpDeformer(new DeformerOps.AddWarpDeformer(
                        Optional.of("CreatedWarp"),
                        Optional.of(new DeformerId("warp-created")),
                        Optional.of(new PartId("sub-part")),
                        List.of(),
                        EditDeformerAttachMode.AS_CHILD,
                        Optional.of(6),
                        Optional.of(3),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));

        final WarpSource created = fixture.access.deformers.stream()
                .filter(WarpSource.class::isInstance)
                .map(WarpSource.class::cast)
                .filter(w -> "warp-created".equals(w.id.value()))
                .findFirst()
                .orElseThrow();
        assertEquals(2, created.extensions.size());
        final BezierExt level2 = (BezierExt) created.extensions.get(0);
        final BezierExt level3 = (BezierExt) created.extensions.get(1);
        assertEquals(2, level2.editLevel);
        assertEquals(3, level2.col);
        assertEquals(2, level2.row);
        assertEquals(3, level3.editLevel);
        assertEquals(1, level3.col);
        assertEquals(1, level3.row);

        assertTrue(session.deformers()
                .editWarpDeformer(new DeformerOps.EditWarpDeformer(
                        new DeformerId("warp-created"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(5),
                        Optional.of(6),
                        Optional.empty())));
        assertEquals(5, level2.col);
        assertEquals(6, level2.row);
    }

    @Test
    void editWarpDeformerCapturesSimpleUndoOnBezierExtensionForUndoAndRedo() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();
        final BezierExt level2 = (BezierExt) fixture.warp.extensions.get(1);
        assertEquals(4, level2.col);
        assertEquals(5, level2.row);

        assertTrue(session.deformers()
                .editWarpDeformer(new DeformerOps.EditWarpDeformer(
                        new DeformerId("warp1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(6),
                        Optional.of(7),
                        Optional.empty())));

        assertEquals(6, level2.col);
        assertEquals(7, level2.row);
        final int simpleUndoIndex = fixture.access.indexOf("cubism.editor-model.simple-undo.create");
        final int setColIndex = fixture.access.indexOf("cubism.editor-model.warp-bezier-extension.set-bezier-col");
        assertTrue(simpleUndoIndex >= 0 && simpleUndoIndex < setColIndex);
        assertTrue(fixture.access.callsOf("cubism.editor-model.simple-undo.create").stream()
                .anyMatch(
                        call -> call.arguments().size() > 1 && call.arguments().get(1) == level2));

        fixture.access.undoAll();
        assertEquals(4, level2.col);
        assertEquals(5, level2.row);

        fixture.access.redoAll();
        assertEquals(6, level2.col);
        assertEquals(7, level2.row);
    }

    @Test
    void addDeformersAlwaysAttachToPartTreeAndPassTrueToChangeTargetDeformer() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        // AS_PARENT with target in subPart -> mounts in subPart and reparents target with Boolean.TRUE.
        assertTrue(session.deformers()
                .addWarpDeformer(new DeformerOps.AddWarpDeformer(
                        Optional.of("AsParent"),
                        Optional.of(new DeformerId("warp-as-parent")),
                        Optional.empty(),
                        List.of(new ModelObjectId("mesh1")),
                        EditDeformerAttachMode.AS_PARENT,
                        Optional.of(2),
                        Optional.of(2),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        final WarpSource asParent = fixture.access.deformers.stream()
                .filter(WarpSource.class::isInstance)
                .map(WarpSource.class::cast)
                .filter(w -> "warp-as-parent".equals(w.id.value()))
                .findFirst()
                .orElseThrow();
        assertEquals(fixture.subPart, asParent.parent);
        assertTrue(fixture.subPart.children.contains(asParent));
        final List<FakeOpsAccess.Call> changeCalls = fixture.access.callsOf(
                "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid");
        assertEquals(1, changeCalls.size());
        assertEquals(Boolean.TRUE, changeCalls.get(0).arguments().get(2));

        // AS_CHILD with target that has a parent deformer (rot1 -> warp1) and no part parent -> mounts in rootPart.
        assertTrue(session.deformers()
                .addWarpDeformer(new DeformerOps.AddWarpDeformer(
                        Optional.of("AsChild"),
                        Optional.of(new DeformerId("warp-as-child")),
                        Optional.empty(),
                        List.of(new ModelObjectId("rot1")),
                        EditDeformerAttachMode.AS_CHILD,
                        Optional.of(2),
                        Optional.of(2),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        final WarpSource asChild = fixture.access.deformers.stream()
                .filter(WarpSource.class::isInstance)
                .map(WarpSource.class::cast)
                .filter(w -> "warp-as-child".equals(w.id.value()))
                .findFirst()
                .orElseThrow();
        assertEquals(fixture.rootPart, asChild.parent);
        assertEquals(fixture.warp, asChild.targetDeformer);

        // Empty targetObjectIds and null parentId -> mounts in rootPart for both warp and rotation deformers.
        assertTrue(session.deformers()
                .addWarpDeformer(new DeformerOps.AddWarpDeformer(
                        Optional.of("NoTargets"),
                        Optional.of(new DeformerId("warp-no-targets")),
                        Optional.empty(),
                        List.of(),
                        EditDeformerAttachMode.AS_PARENT,
                        Optional.of(2),
                        Optional.of(2),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        final WarpSource noTargetsWarp = fixture.access.deformers.stream()
                .filter(WarpSource.class::isInstance)
                .map(WarpSource.class::cast)
                .filter(w -> "warp-no-targets".equals(w.id.value()))
                .findFirst()
                .orElseThrow();
        assertEquals(fixture.rootPart, noTargetsWarp.parent);

        assertTrue(session.deformers()
                .addRotationDeformer(new DeformerOps.AddRotationDeformer(
                        Optional.of("RotNoTargets"),
                        Optional.of(new DeformerId("rot-no-targets")),
                        Optional.empty(),
                        List.of(),
                        EditDeformerAttachMode.AS_CHILD)));
        final RotSource noTargetsRot = fixture.access.deformers.stream()
                .filter(RotSource.class::isInstance)
                .map(RotSource.class::cast)
                .filter(r -> "rot-no-targets".equals(r.id.value()))
                .findFirst()
                .orElseThrow();
        assertEquals(fixture.rootPart, noTargetsRot.parent);
    }

    @Test
    void addWarpDeformerAsParentWrapsTargetUnionBoundsAndFallsBackToUnitGrid() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.mesh.positions = new float[] {100f, 200f, 150f, 250f};
        ((WarpForm) fixture.warp.form).positions = new float[] {10f, 20f, 50f, 20f, 10f, 60f, 50f, 60f};
        ((RotForm) fixture.rot.form).originX = 200.0;
        ((RotForm) fixture.rot.form).originY = 300.0;
        final EditSession session = fixture.open();

        assertTrue(session.deformers()
                .addWarpDeformer(new DeformerOps.AddWarpDeformer(
                        Optional.of("BoundsWarp"),
                        Optional.of(new DeformerId("warp-bounds")),
                        Optional.empty(),
                        List.of(new ModelObjectId("mesh1"), new ModelObjectId("warp1"), new ModelObjectId("rot1")),
                        EditDeformerAttachMode.AS_PARENT,
                        Optional.of(2),
                        Optional.of(2),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        final WarpSource bounded = fixture.access.deformers.stream()
                .filter(WarpSource.class::isInstance)
                .map(WarpSource.class::cast)
                .filter(w -> "warp-bounds".equals(w.id.value()))
                .findFirst()
                .orElseThrow();
        final float[] boundedPos = ((WarpForm) bounded.keyforms.get(0)).positions;
        assertEquals(18, boundedPos.length);
        assertEquals(10f, boundedPos[0], 1.0e-4f);
        assertEquals(20f, boundedPos[1], 1.0e-4f);
        assertEquals(200f, boundedPos[16], 1.0e-4f);
        assertEquals(300f, boundedPos[17], 1.0e-4f);

        // Target with empty geometry falls back to [0..1] x [0..1].
        assertTrue(session.deformers()
                .addWarpDeformer(new DeformerOps.AddWarpDeformer(
                        Optional.of("UnitFallback"),
                        Optional.of(new DeformerId("warp-unit-fallback")),
                        Optional.empty(),
                        List.of(new ModelObjectId("other")),
                        EditDeformerAttachMode.AS_PARENT,
                        Optional.of(1),
                        Optional.of(1),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        final WarpSource fallback = fixture.access.deformers.stream()
                .filter(WarpSource.class::isInstance)
                .map(WarpSource.class::cast)
                .filter(w -> "warp-unit-fallback".equals(w.id.value()))
                .findFirst()
                .orElseThrow();
        final float[] unitPos = ((WarpForm) fallback.keyforms.get(0)).positions;
        assertEquals(0f, unitPos[0], 1.0e-4f);
        assertEquals(0f, unitPos[1], 1.0e-4f);
        assertEquals(1f, unitPos[6], 1.0e-4f);
        assertEquals(1f, unitPos[7], 1.0e-4f);
    }

    @Test
    void addWarpDeformerAsParentOnRotationDeformerWrapsDescendantBoundsAndFallsBackWhenChildless()
            throws EditSessionException {
        final Fixture fixture = new Fixture();
        // rot1 (origin 200, 150) -> childRot (origin 210, 160) -> mesh1 ([100, 200]..[350, 420]).
        ((RotForm) fixture.rot.form).originX = 200.0;
        ((RotForm) fixture.rot.form).originY = 150.0;
        final RotSource childRot = new RotSource("rot-child", "g-rot-child");
        childRot.form = new RotForm();
        ((RotForm) childRot.form).originX = 210.0;
        ((RotForm) childRot.form).originY = 160.0;
        childRot.targetDeformer = fixture.rot;
        fixture.access.deformers.add(childRot);
        fixture.access.objects.add(childRot);
        fixture.access.deformerInstances.add(new RotInstance(childRot));
        fixture.mesh.positions = new float[] {100f, 200f, 350f, 420f};
        fixture.mesh.targetDeformer = childRot;

        // Also add a childless RotationDeformer at (50, 75) to verify origin +/- 0.5 fallback.
        final RotSource leafRot = new RotSource("rot-leaf", "g-rot-leaf");
        leafRot.form = new RotForm();
        ((RotForm) leafRot.form).originX = 50.0;
        ((RotForm) leafRot.form).originY = 75.0;
        fixture.access.deformers.add(leafRot);
        fixture.access.objects.add(leafRot);
        fixture.access.deformerInstances.add(new RotInstance(leafRot));

        final EditSession session = fixture.open();

        // Only rot1 is listed in targetObjectIds; mesh1 is an unlisted descendant.
        assertTrue(session.deformers()
                .addWarpDeformer(new DeformerOps.AddWarpDeformer(
                        Optional.of("RotParentWarp"),
                        Optional.of(new DeformerId("warp-rot-parent")),
                        Optional.empty(),
                        List.of(new ModelObjectId("rot1")),
                        EditDeformerAttachMode.AS_PARENT,
                        Optional.of(1),
                        Optional.of(1),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        final WarpSource rotParent = fixture.access.deformers.stream()
                .filter(WarpSource.class::isInstance)
                .map(WarpSource.class::cast)
                .filter(w -> "warp-rot-parent".equals(w.id.value()))
                .findFirst()
                .orElseThrow();
        final float[] rotParentPos = ((WarpForm) rotParent.keyforms.get(0)).positions;
        assertEquals(8, rotParentPos.length);
        // Union of rot1 origin (200, 150), childRot origin (210, 160), and mesh1 ([100, 200]..[350, 420]):
        assertEquals(100f, rotParentPos[0], 1.0e-4f);
        assertEquals(150f, rotParentPos[1], 1.0e-4f);
        assertEquals(350f, rotParentPos[6], 1.0e-4f);
        assertEquals(420f, rotParentPos[7], 1.0e-4f);

        // Childless RotationDeformer still expands degenerate origin (50, 75) by +/- 0.5.
        assertTrue(session.deformers()
                .addWarpDeformer(new DeformerOps.AddWarpDeformer(
                        Optional.of("LeafRotParentWarp"),
                        Optional.of(new DeformerId("warp-leaf-rot-parent")),
                        Optional.empty(),
                        List.of(new ModelObjectId("rot-leaf")),
                        EditDeformerAttachMode.AS_PARENT,
                        Optional.of(1),
                        Optional.of(1),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        final WarpSource leafParent = fixture.access.deformers.stream()
                .filter(WarpSource.class::isInstance)
                .map(WarpSource.class::cast)
                .filter(w -> "warp-leaf-rot-parent".equals(w.id.value()))
                .findFirst()
                .orElseThrow();
        final float[] leafPos = ((WarpForm) leafParent.keyforms.get(0)).positions;
        assertEquals(49.5f, leafPos[0], 1.0e-4f);
        assertEquals(74.5f, leafPos[1], 1.0e-4f);
        assertEquals(50.5f, leafPos[6], 1.0e-4f);
        assertEquals(75.5f, leafPos[7], 1.0e-4f);
    }

    @Test
    void editDeformerAndEditArtMeshPassUpdateInstancesOnUndoTrueToChangeTargetDeformer() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.deformers()
                .editWarpDeformer(new DeformerOps.EditWarpDeformer(
                        new DeformerId("warp1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(new DeformerId("rot1")),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));

        assertTrue(session.partObjects()
                .editArtMesh(new PartObjectOps.EditArtMesh(
                        new ArtMeshId("mesh1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(new DeformerId("warp1")),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));

        final List<FakeOpsAccess.Call> calls = fixture.access.callsOf(
                "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid");
        assertEquals(2, calls.size());
        for (final FakeOpsAccess.Call call : calls) {
            assertEquals(Boolean.TRUE, call.arguments().get(2));
        }
    }

    private enum FakeCubism52ColorComposition {
        NORMAL,
        ADD,
        MULTIPLY
    }

    @Test
    void colorBlendMappingResolvesCubism52EnumsByNameAndFailsClosedOn53OnlyModes() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.onStatic(
                "cubism.editor-model.color-composition.values", a -> FakeCubism52ColorComposition.values());
        fixture.mesh.colorBlend = FakeCubism52ColorComposition.MULTIPLY;
        final EditSession session = fixture.open();

        final EditObjectSnapshot read = session.partObjects()
                .object(new PartObjectOps.GetObject(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"), List.of()));
        assertEquals(
                EditColorBlend.MULTIPLY,
                ((EditArtMeshData) read.data()).colorBlend(),
                "Cubism 5.2 MULTIPLY must not decode by 5.3 ordinal as ADD_GLOW");

        assertTrue(session.partObjects()
                .editArtMesh(new PartObjectOps.EditArtMesh(
                        new ArtMeshId("mesh1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(EditColorBlend.ADD_5_2),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
        assertEquals(FakeCubism52ColorComposition.ADD, fixture.mesh.colorBlend);

        assertThrows(
                EditUnavailableException.class,
                () -> session.partObjects()
                        .editArtMesh(new PartObjectOps.EditArtMesh(
                                new ArtMeshId("mesh1"),
                                List.of(),
                                false,
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.of(EditColorBlend.ADD_GLOW),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty())),
                "Cubism 5.3-only ADD_GLOW must fail closed on 5.2 rather than writing MULTIPLY");
        assertEquals(FakeCubism52ColorComposition.ADD, fixture.mesh.colorBlend);
    }

    @Test
    void editWarpDeformerAppliesBezierDivisionsParentIdAndConditions() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.param.value = 0.0f;
        final EditSession session = fixture.open();

        assertTrue(session.deformers()
                .editWarpDeformer(new DeformerOps.EditWarpDeformer(
                        new DeformerId("warp1"),
                        List.of(condition()),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(new PartId("root-part")),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(6),
                        Optional.of(7),
                        Optional.empty())));

        final BezierExt level2 = (BezierExt) fixture.warp.extensions.get(1);
        assertEquals(6, level2.col);
        assertEquals(7, level2.row);
        assertEquals(fixture.rootPart, fixture.warp.parent);
        assertEquals(0.0f, fixture.access.param.value, 1.0e-5f);
        assertEquals(
                2,
                fixture.access
                        .callsOf("cubism.editor-model.parameter-operation.set-value")
                        .size());
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void editRotationDeformerNameRunsTheWriteEnvelope() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.deformers()
                .editRotationDeformer(editRotation(List.of(), Optional.of("Renamed"), Optional.empty())));

        final List<FakeOpsAccess.Call> renames =
                fixture.access.callsOf("cubism.editor-model.parameter-controllable-source.set-local-name");
        assertEquals(1, renames.size());
        assertEquals("Renamed", renames.get(0).arguments().get(0));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void editRotationDeformerSupportsConditionsAndParentId() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.param.value = 0.25f;
        final EditSession session = fixture.open();

        assertTrue(session.deformers()
                .editRotationDeformer(new DeformerOps.EditRotationDeformer(
                        new DeformerId("rot1"),
                        List.of(condition()),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(new PartId("root-part")),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));

        assertEquals(fixture.rootPart, fixture.rot.parent);
        assertEquals(0.25f, fixture.access.param.value, 1.0e-5f);
        assertEquals(
                2,
                fixture.access
                        .callsOf("cubism.editor-model.parameter-operation.set-value")
                        .size());
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    // ------------------------------------------------------------------
    // newly wired structural, keyform, and parameter operations
    // ------------------------------------------------------------------

    @Test
    void addParameterWithoutNameGeneratesFreeId() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.parameterStructure()
                .addParameter(new ParameterStructureOps.AddParameter(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        false)));

        assertTrue(fixture.access.called("cubism.editor-model.model-handler.create-free-id-default"));
        assertTrue(fixture.access.constructed("cubism.editor-model.parameter-source.create"));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void editParameterGroupNewIdCallsVerifiedSetterWithUndo() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.parameterStructure()
                .editParameterGroup(new ParameterStructureOps.EditParameterGroup(
                        new ParameterGroupId("group-a"),
                        Optional.of(new ParameterGroupId("group-b")),
                        Optional.empty(),
                        Optional.empty())));

        assertEquals("group-b", fixture.childGroup.id.value());
        assertTrue(fixture.access.called("cubism.editor-model.parameter-group.set-id"));
        assertTrue(fixture.access.constructed("cubism.editor-model.simple-undo.create"));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void moveParameterGroupReordersUnderRootGroupWithUndo() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.parameterStructure()
                .moveParameterGroup(new ParameterStructureOps.MoveParameterGroup(new ParameterGroupId("group-a"), 1)));

        assertTrue(fixture.access.called("cubism.editor-model.parameter-group.guid"));
        assertTrue(fixture.access.called("cubism.editor-model.parameter-group.remove"));
        assertTrue(fixture.access.called("cubism.editor-model.parameter-group-handler.add-group-child"));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void moveParameterKeyForceOverwriteRemovesCollidingKeyBeforeRearrange() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final KeyformGrid grid = (KeyformGrid) fixture.mesh.grid;
        grid.bindings.add(new KeyformBinding(fixture.paramSource.guid, 0.0f, 0.5f, 1.0f));
        final EditSession session = fixture.open();

        assertTrue(session.parameterKeys()
                .moveParameterKey(new ParameterKeyOps.MoveParameterKey(
                        Optional.of(new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1")),
                        Optional.of(new ParameterId("AngleZ")),
                        0.0,
                        0.5,
                        false,
                        true)));

        assertTrue(fixture.access.called("cubism.editor-model.keyform-grid.remove-key"));
        assertTrue(fixture.access.called("cubism.editor-model.keyform-grid.rearrange-keys"));
        assertTrue(fixture.access.indexOf("cubism.editor-model.keyform-grid.remove-key")
                < fixture.access.indexOf("cubism.editor-model.keyform-grid.rearrange-keys"));
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void addPartWithIdsAndNestedReparentsChildrenAndParent() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.partObjects()
                .addPart(new PartObjectOps.AddPart(
                        Optional.of("Grouped Part"),
                        Optional.empty(),
                        Optional.of(5),
                        List.of(new ModelObjectId("mesh1")),
                        true)));

        assertTrue(fixture.access
                        .callsOf("cubism.editor-model.part-handler.add-part-child")
                        .size()
                >= 2);
        assertTrue(fixture.access.called("cubism.editor-model.undo.add"));
        assertRefreshRan(fixture.access);
    }

    @Test
    void getObjectWithKeyformConditionsRestoresParameterWithoutMarkingDirty() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.param.value = 0.25f;
        final EditSession session = fixture.open();

        final EditObjectSnapshot snapshot = session.partObjects()
                .object(new PartObjectOps.GetObject(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"), List.of(condition())));

        assertEquals(new ModelObjectId("mesh1"), snapshot.object());
        assertEquals(0.25f, fixture.access.param.value, 1.0e-5f);
        assertEquals(
                2,
                fixture.access
                        .callsOf("cubism.editor-model.parameter-operation.set-value")
                        .size());
        assertFalse(fixture.access.called("cubism.editor-model.modeling-document.mark-dirty"));
        assertFalse(fixture.access.called("cubism.editor-model.undo.add"));
    }

    @Test
    void exactMatchConditionValidatesKeyPresenceOnGrid() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final KeyformGrid grid = (KeyformGrid) fixture.mesh.grid;
        grid.bindings.add(new KeyformBinding(fixture.paramSource.guid, 0.0f, 1.0f));
        final EditSession session = fixture.open();

        // Key 0.5 is not on the grid -> exactMatch=true must throw IllegalArgumentException.
        assertThrows(
                IllegalArgumentException.class,
                () -> session.partObjects()
                        .editArtMesh(new PartObjectOps.EditArtMesh(
                                new ArtMeshId("mesh1"),
                                List.of(condition()),
                                true,
                                Optional.empty(),
                                Optional.of("x"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty())));

        // Key 1.0 IS on the grid -> exactMatch=true succeeds.
        assertTrue(session.partObjects()
                .editArtMesh(new PartObjectOps.EditArtMesh(
                        new ArtMeshId("mesh1"),
                        List.of(EditParameterKeyCondition.of(new ParameterId("AngleZ"), 1.0)),
                        true,
                        Optional.empty(),
                        Optional.of("x"),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())));
    }

    // ------------------------------------------------------------------
    // capability gate fail-closed checks (one per family + keyform gate)
    // ------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({
        "denied, parameterKeys",
        "denied, parameterStructure",
        "denied, selection",
        "denied, partStructure",
        "denied, deformerStructure",
        "conditioned, getObject",
        "conditioned, editPart",
        "conditioned, editArtMesh",
        "conditioned, editGlue",
        "conditioned, editRotationDeformer"
    })
    void capabilityGateFailsClosedBeforeAnyMember(final String gate, final String scenario)
            throws EditSessionException {
        final Fixture fixture = new Fixture();
        switch (gate) {
            case "denied" -> fixture.access.denyAll();
            case "conditioned" -> fixture.access.denyAlias("cubism.editor-model.parameter-operation.set-value");
            default -> throw new IllegalArgumentException(gate);
        }
        final EditSession session = fixture.open();

        assertThrows(EditUnavailableException.class, () -> gatedRequest(session, scenario), scenario);
        if ("denied".equals(gate)) {
            // The capability gate is the only surface touched: no member ever ran.
            assertEquals(List.of(), fixture.access.memberCalls(), scenario);
        } else {
            assertFalse(fixture.access.called("cubism.editor-model.parameter-operation.set-value"), scenario);
            assertFalse(fixture.access.called("cubism.editor-model.undo.add"), scenario);
        }
    }

    private static void gatedRequest(final EditSession session, final String scenario) throws EditSessionException {
        switch (scenario) {
            case "parameterKeys" ->
                session.parameterKeys()
                        .parameterKeys(new ParameterKeyOps.GetParameterKeys(
                                new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1")));
            case "parameterStructure" -> session.parameterStructure().parameterStructure();
            case "selection" -> session.selection().selectedObjects();
            case "partStructure" -> session.partObjects().partStructure();
            case "deformerStructure" -> session.deformers().deformerStructure();
            case "getObject" ->
                session.partObjects()
                        .object(new PartObjectOps.GetObject(
                                new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"), List.of(condition())));
            case "editPart" -> session.partObjects().editPart(editPartConditioned());
            case "editArtMesh" -> session.partObjects().editArtMesh(editArtMeshConditioned());
            case "editGlue" -> session.partObjects().editGlue(editGlueConditioned());
            case "editRotationDeformer" ->
                session.deformers()
                        .editRotationDeformer(editRotation(List.of(condition()), Optional.empty(), Optional.empty()));
            default -> throw new IllegalArgumentException(scenario);
        }
    }

    // ------------------------------------------------------------------
    // GetObject per-kind payload reads (official 1.1.0 data blocks)
    // ------------------------------------------------------------------

    @Test
    void getObjectReadsTheOfficialWarpDeformerBlock() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        final EditObjectSnapshot snapshot = session.partObjects()
                .object(new PartObjectOps.GetObject(
                        new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "warp1"), List.of()));

        assertEquals(new ModelObjectId("warp1"), snapshot.object());
        final EditWarpDeformerData data = (EditWarpDeformerData) snapshot.data();
        assertEquals(EditObjectKind.WARP_DEFORMER, data.kind());
        assertEquals("WarpName", data.name());
        assertEquals(Optional.of(new PartId("sub-part")), data.parentId());
        assertEquals(Optional.empty(), data.parentDeformerId());
        assertEquals(25.0, data.opacity());
        assertEquals(Optional.of("#0A0B0C"), data.multiplyColor());
        assertEquals(Optional.of("#0D0E0F"), data.screenColor());
        assertEquals(2, data.warpDivH());
        assertEquals(3, data.warpDivV());
        // The level-2 bezier extension wins; the level-3 sibling is ignored.
        assertEquals(Optional.of(4), data.bezierDivH());
        assertEquals(Optional.of(5), data.bezierDivV());
        assertEquals(EditLabelColorType.UNDEFINED, data.labelColor().type());
        assertEquals(new Point2(10.0f, 20.0f), data.rectangle().topLeft());
        assertEquals(new Point2(10.0f, 60.0f), data.rectangle().bottomLeft());
        assertEquals(new Point2(50.0f, 20.0f), data.rectangle().topRight());
        assertEquals(new Point2(50.0f, 60.0f), data.rectangle().bottomRight());
        assertEquals(List.of("GetObject"), fixture.host.opsDispatchLabels());
    }

    @Test
    void getObjectReadsTheOfficialRotationDeformerBlock() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        final EditObjectSnapshot snapshot = session.partObjects()
                .object(new PartObjectOps.GetObject(
                        new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "rot1"), List.of()));

        assertEquals(new ModelObjectId("rot1"), snapshot.object());
        final EditRotationDeformerData data = (EditRotationDeformerData) snapshot.data();
        assertEquals(EditObjectKind.ROTATION_DEFORMER, data.kind());
        assertEquals("RotName", data.name());
        assertEquals(Optional.empty(), data.parentId());
        assertEquals(Optional.of(new DeformerId("warp1")), data.parentDeformerId());
        assertEquals(45.0, data.angle());
        assertEquals(10.0, data.baseAngle());
        assertEquals(150.0, data.scale());
        assertEquals(75.0, data.opacity());
        assertEquals(Optional.of("#222222"), data.multiplyColor());
        assertEquals(Optional.of("#333333"), data.screenColor());
        assertEquals(new Point2(3.0f, 4.0f), data.position());
    }

    @Test
    void getObjectReadsTheOfficialArtMeshBlock() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        final EditObjectSnapshot snapshot = session.partObjects()
                .object(new PartObjectOps.GetObject(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"), List.of()));

        assertEquals(new ModelObjectId("mesh1"), snapshot.object());
        final EditArtMeshData data = (EditArtMeshData) snapshot.data();
        assertEquals(EditObjectKind.ART_MESH, data.kind());
        // ArtMesh Name is the local name; the other kinds read name-or-id.
        assertEquals("MeshName", data.name());
        assertEquals(Optional.of(new PartId("sub-part")), data.parentId());
        assertEquals(Optional.of(new DeformerId("warp1")), data.parentDeformerId());
        assertEquals(List.of(new ModelObjectId("other")), data.clippingIds());
        assertTrue(data.reverseMask());
        assertEquals(3, data.drawOrder());
        assertEquals(80.0, data.opacity());
        assertEquals(Optional.of("#102030"), data.multiplyColor());
        assertEquals(Optional.of("#405060"), data.screenColor());
        assertEquals(EditColorBlend.ADD, data.colorBlend());
        assertEquals(EditAlphaBlend.OUT, data.alphaBlend());
        assertTrue(data.culling());
        assertEquals(4, data.vertexCount());
        assertTrue(fixture.access.called("cubism.editor-model.parameter-controllable-source.local-name"));
        assertFalse(fixture.access.called("cubism.editor-model.parameter-controllable-source.name-or-id-string"));
    }

    @Test
    void getObjectReadsTheOfficialPartBlock() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        final EditObjectSnapshot snapshot = session.partObjects()
                .object(new PartObjectOps.GetObject(
                        new ModelObjectReference(ModelObjectKind.PART, "root-part"), List.of()));

        assertEquals(new ModelObjectId("root-part"), snapshot.object());
        final EditPartData data = (EditPartData) snapshot.data();
        assertEquals(EditObjectKind.PART, data.kind());
        assertEquals("RootPartName", data.name());
        // The root part has no parent: %Root normalizes to empty.
        assertEquals(Optional.empty(), data.parentId());
        assertTrue(data.grouped());
        assertTrue(data.guidImage());
        assertFalse(data.offscreen());
        assertEquals(List.of(new ModelObjectId("other")), data.clippingIds());
        assertTrue(data.reverseMask());
        assertEquals(7, data.drawOrder());
        assertEquals(50.0, data.opacity());
        assertEquals(Optional.of("#AABBCC"), data.multiplyColor());
        assertEquals(Optional.of("#112233"), data.screenColor());
        assertEquals(EditColorBlend.MULTIPLY, data.colorBlend());
        assertEquals(EditAlphaBlend.ATOP, data.alphaBlend());
    }

    @Test
    void getObjectClampsOutOfRangeHostFormValuesInsteadOfThrowing() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.objects.add(fixture.artPath);
        final PartForm rootPartForm = (PartForm) fixture.rootPart.form;
        rootPartForm.drawOrder = -10;
        rootPartForm.opacity = 1.25f;
        final DrawableForm meshForm = (DrawableForm) fixture.mesh.form;
        meshForm.drawOrder = 1500;
        meshForm.opacity = -0.2f;
        final ArtPathForm artPathForm = (ArtPathForm) fixture.artPath.form;
        artPathForm.drawOrder = 1001;
        artPathForm.opacity = 1.5f;
        final WarpForm warpForm = (WarpForm) fixture.warp.form;
        warpForm.opacity = -0.5f;
        final RotForm rotForm = (RotForm) fixture.rot.form;
        rotForm.scale = 200.0f;
        rotForm.opacity = 2.0f;
        final EditSession session = fixture.open();

        final EditPartData part = (EditPartData) session.partObjects()
                .object(new PartObjectOps.GetObject(
                        new ModelObjectReference(ModelObjectKind.PART, "root-part"), List.of()))
                .data();
        assertEquals(0, part.drawOrder());
        assertEquals(100.0, part.opacity());

        final EditArtMeshData mesh = (EditArtMeshData) session.partObjects()
                .object(new PartObjectOps.GetObject(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"), List.of()))
                .data();
        assertEquals(1000, mesh.drawOrder());
        assertEquals(0.0, mesh.opacity());

        final EditArtPathData artPath = (EditArtPathData) session.partObjects()
                .object(new PartObjectOps.GetObject(
                        new ModelObjectReference(ModelObjectKind.ART_PATH, "path1"), List.of()))
                .data();
        assertEquals(1000, artPath.drawOrder());
        assertEquals(100.0, artPath.opacity());

        final EditWarpDeformerData warp = (EditWarpDeformerData) session.partObjects()
                .object(new PartObjectOps.GetObject(
                        new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "warp1"), List.of()))
                .data();
        assertEquals(0.0, warp.opacity());

        final EditRotationDeformerData rot = (EditRotationDeformerData) session.partObjects()
                .object(new PartObjectOps.GetObject(
                        new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "rot1"), List.of()))
                .data();
        assertEquals(10000.0, rot.scale());
        assertEquals(100.0, rot.opacity());
    }

    @Test
    void getObjectNormalizesTheSyntheticRootParent() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        final EditObjectSnapshot snapshot = session.partObjects()
                .object(new PartObjectOps.GetObject(
                        new ModelObjectReference(ModelObjectKind.PART, "sub-part"), List.of()));

        // subPart's parent IS the root part — %Root serializes as empty.
        assertEquals(Optional.empty(), ((EditPartData) snapshot.data()).parentId());
    }

    @Test
    void getObjectReadsTheOfficialGlueBlock() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        // ModelObjectKind cannot name a glue — the declared kind is not consulted on
        // the glue route; the id resolves through the glue enumeration alone.
        final EditObjectSnapshot snapshot = session.partObjects()
                .object(new PartObjectOps.GetObject(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "glue1"), List.of()));

        assertEquals(new ModelObjectId("glue1"), snapshot.object());
        final EditGlueData data = (EditGlueData) snapshot.data();
        assertEquals(EditObjectKind.GLUE, data.kind());
        assertEquals("GlueName", data.name());
        assertEquals(Optional.of(new PartId("sub-part")), data.parentId());
        assertEquals(0.65, data.intensity(), 1.0e-6);
        assertEquals(EditLabelColorType.UNDEFINED, data.labelColor().type());
        assertTrue(fixture.access.called("cubism.editor-model.model-source.all-glues"));
        assertTrue(fixture.access.called("cubism.editor-model.model.get-object"));
        assertTrue(fixture.access.called("cubism.editor-model.glue.current-keyform"));
        assertEquals(List.of("GetObject"), fixture.host.opsDispatchLabels());
    }

    @Test
    void getObjectGlueFailsClosedWithoutTheGlueMembers() throws EditSessionException {
        final Fixture fixture = new Fixture();
        // A record missing the glue form read keeps the glue kind locked while the
        // shared read surface stays open.
        fixture.access.denyAlias("cubism.editor-model.glue-form.intensity");
        final EditSession session = fixture.open();

        assertThrows(
                EditUnavailableException.class,
                () -> session.partObjects()
                        .object(new PartObjectOps.GetObject(
                                new ModelObjectReference(ModelObjectKind.ART_MESH, "glue1"), List.of())));
        assertEquals(
                EditObjectKind.WARP_DEFORMER,
                session.partObjects()
                        .object(new PartObjectOps.GetObject(
                                new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "warp1"), List.of()))
                        .data()
                        .kind());
    }

    @Test
    void getObjectFailsClosedWithoutTheVerifiedSurface() throws EditSessionException {
        final Fixture fixture = new Fixture();
        // Simulates the 5.2.03 record: the part/art-mesh extended readers are absent,
        // so only the warp/rotation payloads may leave the capability gate.
        fixture.access.denyAlias("cubism.editor-model.part-source.use-offscreen");
        fixture.access.denyAlias("cubism.editor-model.art-mesh-source.alpha-composition");
        final EditSession session = fixture.open();

        assertThrows(
                EditUnavailableException.class,
                () -> session.partObjects()
                        .object(new PartObjectOps.GetObject(
                                new ModelObjectReference(ModelObjectKind.PART, "root-part"), List.of())));
        assertThrows(
                EditUnavailableException.class,
                () -> session.partObjects()
                        .object(new PartObjectOps.GetObject(
                                new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1"), List.of())));
        // Warp, rotation, and glue stay open — their readers never touch the denied
        // members. The glue route needs no extended part/art-mesh reader.
        assertEquals(
                EditObjectKind.WARP_DEFORMER,
                session.partObjects()
                        .object(new PartObjectOps.GetObject(
                                new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "warp1"), List.of()))
                        .data()
                        .kind());
        assertEquals(
                EditObjectKind.ROTATION_DEFORMER,
                session.partObjects()
                        .object(new PartObjectOps.GetObject(
                                new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "rot1"), List.of()))
                        .data()
                        .kind());
        assertEquals(
                EditObjectKind.GLUE,
                session.partObjects()
                        .object(new PartObjectOps.GetObject(
                                new ModelObjectReference(ModelObjectKind.ART_MESH, "glue1"), List.of()))
                        .data()
                        .kind());
    }

    @Test
    void getObjectFailsClosedWhenTheCapabilityIsDenied() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.deny(
                dev.turboism.mapping.verification.selector.EditorEditPartObjectSelectorContract
                        .GET_OBJECT_CAPABILITY_ID);
        final EditSession session = fixture.open();

        assertThrows(
                EditUnavailableException.class,
                () -> session.partObjects()
                        .object(new PartObjectOps.GetObject(
                                new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "warp1"), List.of())));
        assertEquals(List.of(), fixture.access.memberCalls());
    }

    // ------------------------------------------------------------------
    // shared EditSessionOpsAccess default helpers
    // ------------------------------------------------------------------

    @Test
    void writeFloatColorParsesSixAndEightDigitHexAndRejectsInvalidInput() {
        final Fixture fixture = new Fixture();
        final FloatColor color = new FloatColor("#000000");

        fixture.access.writeFloatColor(color, "#336699");
        assertEquals(0x33 / 255.0f, color.r, 1.0e-6f);
        assertEquals(0x66 / 255.0f, color.g, 1.0e-6f);
        assertEquals(0x99 / 255.0f, color.b, 1.0e-6f);
        assertEquals(1.0f, color.a, 1.0e-6f);

        fixture.access.writeFloatColor(color, "FF8040");
        assertEquals(1.0f, color.r, 1.0e-6f);
        assertEquals(0x80 / 255.0f, color.g, 1.0e-6f);
        assertEquals(0x40 / 255.0f, color.b, 1.0e-6f);
        assertEquals(1.0f, color.a, 1.0e-6f);

        fixture.access.writeFloatColor(color, "#11223380");
        assertEquals(0x11 / 255.0f, color.r, 1.0e-6f);
        assertEquals(0x22 / 255.0f, color.g, 1.0e-6f);
        assertEquals(0x33 / 255.0f, color.b, 1.0e-6f);
        assertEquals(0x80 / 255.0f, color.a, 1.0e-6f);

        final IllegalArgumentException invalid =
                assertThrows(IllegalArgumentException.class, () -> fixture.access.writeFloatColor(color, "#ZZZZZZ"));
        assertEquals("color must be #RRGGBB or #RRGGBBAA", invalid.getMessage());
        final IllegalArgumentException wrongLength =
                assertThrows(IllegalArgumentException.class, () -> fixture.access.writeFloatColor(color, "#12345"));
        assertEquals("color must be #RRGGBB or #RRGGBBAA", wrongLength.getMessage());
    }

    @Test
    void nextObjectIdNormalizesNamesAppendsNumericSuffixAndReportsKindOnExhaustion() {
        final Fixture fixture = new Fixture();

        assertEquals(
                "PartFace_Left_",
                fixture.access.nextObjectId(List.of(), Object::toString, "Part", "Face Left!", "Part"));
        assertEquals(
                "PartFace_Left__2",
                fixture.access.nextObjectId(List.of("PartFace_Left_"), Object::toString, "Part", "Face Left!", "Part"));
        assertEquals(
                "D_Hair_3",
                fixture.access.nextObjectId(List.of("D_Hair", "D_Hair_2"), Object::toString, "D_", "Hair", "deformer"));

        final Iterable<Object> exhausted = () -> new java.util.Iterator<>() {
            private int next = 1;

            @Override
            public boolean hasNext() {
                return next < 1_000_000;
            }

            @Override
            public Object next() {
                final int current = next++;
                return current == 1 ? "BaseName" : "BaseName_" + current;
            }
        };
        final IllegalStateException deformerExhausted = assertThrows(
                IllegalStateException.class,
                () -> fixture.access.nextObjectId(exhausted, Object::toString, "Base", "Name", "deformer"));
        assertEquals("Could not allocate a unique Cubism deformer ID.", deformerExhausted.getMessage());

        final IllegalStateException partExhausted = assertThrows(
                IllegalStateException.class,
                () -> fixture.access.nextObjectId(exhausted, Object::toString, "Base", "Name", "Part"));
        assertEquals("Could not allocate a unique Cubism Part ID.", partExhausted.getMessage());
    }

    @Test
    void verifyModelInvokesStaticModelSourceVerifyWithExpectedArguments() {
        final Fixture fixture = new Fixture();

        fixture.access.verifyModel();

        final List<FakeOpsAccess.Call> calls = fixture.access.callsOf("cubism.editor-model.model-source.verify");
        assertEquals(1, calls.size());
        assertEquals(
                java.util.Arrays.asList(fixture.access.modelSource(), Boolean.TRUE, null, Integer.valueOf(2), null),
                calls.get(0).arguments());
    }

    // ------------------------------------------------------------------
    // request builders
    // ------------------------------------------------------------------

    private static EditParameterKeyCondition condition() {
        return new EditParameterKeyCondition(Optional.of(new ParameterId("AngleZ")), Optional.of(0.5));
    }

    private static PartObjectOps.EditPart editPart(
            final Optional<PartId> newId, final Optional<String> name, final Optional<EditLabelColor> labelColor) {
        return new PartObjectOps.EditPart(
                new PartId("root-part"),
                List.of(),
                false,
                newId,
                name,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                labelColor);
    }

    private static PartObjectOps.EditPart editPartConditioned() {
        return new PartObjectOps.EditPart(
                new PartId("root-part"),
                List.of(condition()),
                false,
                Optional.empty(),
                Optional.of("x"),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    private static PartObjectOps.EditArtMesh editArtMesh(
            final Optional<String> name,
            final Optional<EditLabelColor> labelColor,
            final Optional<PartId> parentId,
            final Optional<dev.turboism.sdk.cubism.edit.EditColorBlend> colorBlend,
            final Optional<dev.turboism.sdk.cubism.edit.EditAlphaBlend> alphaBlend,
            final Optional<Boolean> culling) {
        return new PartObjectOps.EditArtMesh(
                new ArtMeshId("mesh1"),
                List.of(),
                false,
                Optional.empty(),
                name,
                parentId,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                colorBlend,
                alphaBlend,
                culling,
                labelColor);
    }

    private static PartObjectOps.EditArtMesh editArtMeshConditioned() {
        return new PartObjectOps.EditArtMesh(
                new ArtMeshId("mesh1"),
                List.of(condition()),
                false,
                Optional.empty(),
                Optional.of("x"),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    private static PartObjectOps.EditGlue editGlue(
            final Optional<GlueId> newId,
            final Optional<String> name,
            final Optional<PartId> parentId,
            final Optional<Double> intensity) {
        return new PartObjectOps.EditGlue(
                new GlueId("glue1"), List.of(), false, newId, name, parentId, intensity, Optional.empty());
    }

    private static PartObjectOps.EditGlue editGlueConditioned() {
        return new PartObjectOps.EditGlue(
                new GlueId("glue1"),
                List.of(condition()),
                false,
                Optional.empty(),
                Optional.of("x"),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    private static DeformerOps.AddWarpDeformer addWarp(
            final Optional<Integer> bezierDivH,
            final Optional<Integer> bezierDivV,
            final Optional<Boolean> considerChildKeyforms,
            final Optional<Boolean> snapCenter) {
        return new DeformerOps.AddWarpDeformer(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(),
                dev.turboism.sdk.cubism.edit.EditDeformerAttachMode.AS_PARENT,
                Optional.empty(),
                Optional.empty(),
                bezierDivH,
                bezierDivV,
                considerChildKeyforms,
                snapCenter);
    }

    private static DeformerOps.EditWarpDeformer editWarp(
            final List<EditParameterKeyCondition> conditions,
            final Optional<Integer> bezierDivH,
            final Optional<Integer> bezierDivV) {
        return new DeformerOps.EditWarpDeformer(
                new DeformerId("warp1"),
                conditions,
                false,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                bezierDivH,
                bezierDivV,
                Optional.empty());
    }

    private static DeformerOps.EditRotationDeformer editRotation(
            final List<EditParameterKeyCondition> conditions,
            final Optional<String> name,
            final Optional<EditLabelColor> labelColor) {
        return new DeformerOps.EditRotationDeformer(
                new DeformerId("rot1"),
                conditions,
                false,
                Optional.empty(),
                name,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                labelColor);
    }

    private static void assertRefreshRan(final FakeOpsAccess access) {
        assertTrue(access.called("cubism.editor-model.model-source.update-instances"));
        assertTrue(access.called("cubism.editor-model.modeling-document.mark-dirty"));
        // Palette/canvas refreshes post deferred UI callbacks that can displace the
        // session's undo group — they run once at session end, never mid-operation.
        assertFalse(access.called("cubism.editor-model.complete-pack.repaint-canvas"));
        assertFalse(access.called("cubism.editor-model.complete-pack.update-parameter"));
        assertFalse(access.called("cubism.editor-model.complete-pack.update-part-palette"));
        assertFalse(access.called("cubism.editor-model.complete-pack.update-deformer-palette"));
    }

    // ------------------------------------------------------------------
    // fixture
    // ------------------------------------------------------------------

}
