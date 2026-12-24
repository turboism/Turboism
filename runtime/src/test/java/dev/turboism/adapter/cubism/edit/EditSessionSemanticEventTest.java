package dev.turboism.adapter.cubism.edit;

import static dev.turboism.adapter.cubism.edit.EditSessionTestFixtures.DOCUMENT;
import static dev.turboism.adapter.cubism.edit.EditSessionTestFixtures.Fixture;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.EditorHistoryMetadataRegistry;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.sdk.cubism.edit.DeformerOps;
import dev.turboism.sdk.cubism.edit.EditSession;
import dev.turboism.sdk.cubism.edit.EditSessionCloseOutcome;
import dev.turboism.sdk.cubism.edit.EditSessionCloseResult;
import dev.turboism.sdk.cubism.edit.EditSessionException;
import dev.turboism.sdk.cubism.edit.EditSessionOptions;
import dev.turboism.sdk.cubism.edit.ParameterKeyOps;
import dev.turboism.sdk.cubism.edit.ParameterStructureOps;
import dev.turboism.sdk.cubism.edit.PartObjectOps;
import dev.turboism.sdk.cubism.edit.SelectionOps;
import dev.turboism.sdk.cubism.event.CubismOperation;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Verifies commit-buffered semantic event emission and native undo-group provenance claiming
 * across {@link EditSession} lifecycles and all mutating routed operation families.
 */
final class EditSessionSemanticEventTest {

    private record PublishedEvent(CubismOperation operation, Optional<String> subjectId, Optional<String> label) {}

    @Test
    void buffersSemanticEventsAcrossAllMutatingFamiliesAndFlushesInOrderOnlyOnCommit() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final List<PublishedEvent> published = new ArrayList<>();
        fixture.manager.bindCommitPublisher(
                (operation, subjectId, label) -> published.add(new PublishedEvent(operation, subjectId, label)));

        final EditSession session = fixture.open();

        // 1. ParameterKeyOps
        final ModelObjectReference meshRef = new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1");
        session.parameterKeys()
                .addParameterKey(new ParameterKeyOps.AddParameterKey(meshRef, new ParameterId("AngleZ"), 0.5));
        session.parameterKeys()
                .deleteParameterKey(new ParameterKeyOps.DeleteParameterKey(
                        Optional.of(meshRef), Optional.of(new ParameterId("AngleZ")), Optional.of(0.5), true));
        session.parameterKeys()
                .addParameterKey(new ParameterKeyOps.AddParameterKey(meshRef, new ParameterId("AngleZ"), 0.5));
        session.parameterKeys()
                .moveParameterKey(new ParameterKeyOps.MoveParameterKey(
                        Optional.of(meshRef), Optional.of(new ParameterId("AngleZ")), 0.5, 1.0, false, false));

        // 2. ParameterStructureOps
        session.parameterStructure()
                .addParameter(new ParameterStructureOps.AddParameter(
                        Optional.of("New Param"),
                        Optional.of(new ParameterId("ParamNew")),
                        Optional.of(new ParameterGroupId("root-group")),
                        Optional.of(-1.0),
                        Optional.of(0.0),
                        Optional.of(1.0),
                        false));
        session.parameterStructure()
                .editParameter(new ParameterStructureOps.EditParameter(
                        new ParameterId("AngleZ"),
                        Optional.empty(),
                        Optional.of("Angle Z Edited"),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        session.parameterStructure()
                .moveParameterGroup(new ParameterStructureOps.MoveParameterGroup(new ParameterGroupId("group-a"), 0));
        session.parameterStructure()
                .editParameterGroup(new ParameterStructureOps.EditParameterGroup(
                        new ParameterGroupId("group-a"),
                        Optional.empty(),
                        Optional.of("Group A Renamed"),
                        Optional.empty()));

        // 3. SelectionOps
        session.selection()
                .addSelectedObjects(new SelectionOps.AddSelectedObjects(List.of(new ModelObjectId("mesh1"))));
        session.selection().clearSelectedObjects();

        // 4. PartObjectOps
        session.partObjects()
                .addPart(new PartObjectOps.AddPart(
                        Optional.of("New Part"),
                        Optional.of(new PartId("part-new")),
                        Optional.empty(),
                        List.of(),
                        false));
        session.partObjects()
                .editPart(new PartObjectOps.EditPart(
                        new PartId("sub-part"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.of("SubPart Renamed"),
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
                        Optional.empty()));
        session.partObjects()
                .editArtMesh(new PartObjectOps.EditArtMesh(
                        new ArtMeshId("mesh1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.of("Mesh Renamed"),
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
                        Optional.empty()));
        session.partObjects()
                .editGlue(new PartObjectOps.EditGlue(
                        new GlueId("glue1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.of("Glue Renamed"),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        session.partObjects()
                .moveObjectOnPartsPalette(new PartObjectOps.MoveObjectOnPartsPalette(
                        meshRef, Optional.of(new PartId("root-part")), Optional.empty(), Optional.of(0)));

        // 5. DeformerOps
        session.deformers()
                .editRotationDeformer(new DeformerOps.EditRotationDeformer(
                        new DeformerId("rot1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.of("Rot Renamed"),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        session.deformers()
                .editWarpDeformer(new DeformerOps.EditWarpDeformer(
                        new DeformerId("warp1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.of("Warp Renamed"),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));

        // While the session is open, ZERO semantic events may be emitted.
        assertTrue(published.isEmpty(), "mutations must remain buffered until session commit");

        session.close();

        // After commit, all recorded events are flushed in exact execution order.
        final List<CubismOperation> ops =
                published.stream().map(PublishedEvent::operation).toList();
        assertEquals(
                List.of(
                        CubismOperation.CREATE_PARAMETER_BINDING_POINT,
                        CubismOperation.DELETE_PARAMETER_BINDING_POINT,
                        CubismOperation.CREATE_PARAMETER_BINDING_POINT,
                        CubismOperation.MOVE_PARAMETER_BINDING_POINT,
                        CubismOperation.MANAGE_PARAMETERS,
                        CubismOperation.UPDATE_PARAMETER_DEFINITION,
                        CubismOperation.MANAGE_PARAMETER_GROUPS,
                        CubismOperation.RENAME_PARAMETER_GROUP,
                        CubismOperation.CHANGE_SELECTION,
                        CubismOperation.CHANGE_SELECTION,
                        CubismOperation.MANAGE_PARTS,
                        CubismOperation.UPDATE_PART_PROPERTIES,
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                        CubismOperation.UPDATE_GLUE_PROPERTIES,
                        CubismOperation.SET_HIERARCHY_PARENT,
                        CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                        CubismOperation.UPDATE_DEFORMER_PROPERTIES),
                ops);

        assertEquals(Optional.of("mesh1"), published.get(0).subjectId());
        assertEquals(Optional.of("AngleZ"), published.get(5).subjectId());
        assertEquals(Optional.of("group-a"), published.get(7).subjectId());
        assertEquals(Optional.of("mesh1"), published.get(8).subjectId());
        assertEquals(Optional.empty(), published.get(9).subjectId());
        assertEquals(Optional.of("sub-part"), published.get(11).subjectId());
        assertEquals(Optional.of("mesh1"), published.get(12).subjectId());
        assertEquals(Optional.of("glue1"), published.get(13).subjectId());
        assertEquals(Optional.of("mesh1"), published.get(14).subjectId());
        assertEquals(Optional.of("rot1"), published.get(15).subjectId());
        assertEquals(Optional.of("warp1"), published.get(16).subjectId());
    }

    @Test
    void deleteObjectRecordsKindSpecificOperationOnCommit() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.access.objects.add(fixture.artPath);
        fixture.access.objects.add(fixture.glue);
        fixture.access.objects.add(fixture.rot);
        fixture.access.objects.add(fixture.subPart);
        final List<PublishedEvent> published = new ArrayList<>();
        fixture.manager.bindCommitPublisher(
                (operation, subjectId, label) -> published.add(new PublishedEvent(operation, subjectId, label)));

        final EditSession session = fixture.open();
        session.partObjects()
                .deleteObject(
                        new PartObjectOps.DeleteObject(new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh1")));
        session.partObjects()
                .deleteObject(
                        new PartObjectOps.DeleteObject(new ModelObjectReference(ModelObjectKind.ART_PATH, "path1")));
        session.partObjects()
                .deleteObject(new PartObjectOps.DeleteObject(new ModelObjectReference(ModelObjectKind.GLUE, "glue1")));
        session.partObjects()
                .deleteObject(new PartObjectOps.DeleteObject(
                        new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "rot1")));
        session.partObjects()
                .deleteObject(
                        new PartObjectOps.DeleteObject(new ModelObjectReference(ModelObjectKind.PART, "sub-part")));
        assertTrue(published.isEmpty());

        session.close();

        assertEquals(
                List.of(
                        CubismOperation.MANAGE_DRAWABLES,
                        CubismOperation.DELETE_ART_PATH,
                        CubismOperation.MANAGE_GLUES,
                        CubismOperation.MANAGE_DEFORMERS,
                        CubismOperation.MANAGE_PARTS),
                published.stream().map(PublishedEvent::operation).toList());
        assertEquals(
                List.of(
                        Optional.of("mesh1"),
                        Optional.of("path1"),
                        Optional.of("glue1"),
                        Optional.of("rot1"),
                        Optional.of("sub-part")),
                published.stream().map(PublishedEvent::subjectId).toList());
    }

    @Test
    void cancelDiscardsBufferedEventsAndDoesNotClaimProvenance() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final List<PublishedEvent> published = new ArrayList<>();
        fixture.manager.bindCommitPublisher(
                (operation, subjectId, label) -> published.add(new PublishedEvent(operation, subjectId, label)));

        final EditSession session = fixture.open();
        session.selection().clearSelectedObjects();
        session.cancel();

        assertTrue(published.isEmpty(), "cancelled session must emit zero semantic events");
        assertFalse(
                EditorHistoryMetadataRegistry.claimsProvenance(fixture.host.editToken),
                "cancelled session must not claim provenance on its discarded edit token");
    }

    @Test
    void displacedSessionDiscardsBufferedEvents() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final List<PublishedEvent> published = new ArrayList<>();
        fixture.manager.bindCommitPublisher(
                (operation, subjectId, label) -> published.add(new PublishedEvent(operation, subjectId, label)));

        final EditSession session = fixture.open();
        session.selection().clearSelectedObjects();
        fixture.host.displaceSessionGroup(true);
        session.close();

        assertTrue(published.isEmpty(), "displaced session must discard buffered events");
    }

    @Test
    void readOnlyOperationsEmitZeroEventsOnCommit() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final List<PublishedEvent> published = new ArrayList<>();
        fixture.manager.bindCommitPublisher(
                (operation, subjectId, label) -> published.add(new PublishedEvent(operation, subjectId, label)));

        final EditSession session = fixture.open();
        session.selection().selectedObjects();
        session.parameterStructure().parameterStructure();
        session.partObjects().partStructure();
        session.deformers().deformerStructure();
        session.close();

        assertTrue(published.isEmpty(), "read-only session must emit zero semantic events");
    }

    @Test
    void claimsProvenanceBeforeHostEndEditAndSuppressesFailedEndEditFlush() throws EditSessionException {
        final Fixture base = new Fixture();
        final AtomicBoolean provenanceClaimedDuringEndEdit = new AtomicBoolean(false);
        final AtomicBoolean failEndEdit = new AtomicBoolean(false);
        final AtomicReference<Object> committedToken = new AtomicReference<>();

        final EditorEditSessionHost spyHost = new EditorEditSessionHost() {
            @Override
            public Optional<EditorAuthoringTransactionCoordinator.Binding> currentBinding(final String pluginId) {
                return base.host.currentBinding(pluginId);
            }

            @Override
            public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding expected) {
                return base.host.isCurrent(expected);
            }

            @Override
            public boolean admits(final EditorAuthoringTransactionCoordinator.Binding expected) {
                return base.host.admits(expected);
            }

            @Override
            public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding expected) {
                return base.host.history(expected);
            }

            @Override
            public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding expected, final String label) {
                final Object token = new Object();
                committedToken.set(token);
                return token;
            }

            @Override
            public void endEdit(
                    final EditorAuthoringTransactionCoordinator.Binding expected,
                    final Object edit,
                    final boolean cancel) {
                if (!cancel) {
                    provenanceClaimedDuringEndEdit.set(EditorHistoryMetadataRegistry.claimsProvenance(edit));
                }
                if (failEndEdit.get()) {
                    throw new IllegalStateException("simulated endEdit failure");
                }
            }

            @Override
            public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding expected, final Object edit) {
                base.host.undoEditGroup(expected, edit);
            }

            @Override
            public Object currentEditGroup(final EditorAuthoringTransactionCoordinator.Binding expected) {
                return committedToken.get();
            }

            @Override
            public void undoGroup(final EditorAuthoringTransactionCoordinator.Binding expected, final Object group) {
                base.host.undoGroup(expected, group);
            }

            @Override
            public void undoRedoTo(
                    final EditorAuthoringTransactionCoordinator.Binding expected, final int targetPosition) {
                base.host.undoRedoTo(expected, targetPosition);
            }

            @Override
            public boolean undoRevertVerified(final EditorAuthoringTransactionCoordinator.Binding expected) {
                return base.host.undoRevertVerified(expected);
            }

            @Override
            public void revert(final EditorAuthoringTransactionCoordinator.Binding expected) {
                base.host.revert(expected);
            }

            @Override
            public Optional<Object> mainWindow(final EditorAuthoringTransactionCoordinator.Binding expected) {
                return base.host.mainWindow(expected);
            }

            @Override
            public void refreshAfterSession(final EditorAuthoringTransactionCoordinator.Binding expected) {
                base.host.refreshAfterSession(expected);
            }

            @Override
            public <T> T dispatch(final String label, final HostTask<T> task) throws EditSessionException {
                return base.host.dispatch(label, task);
            }

            @Override
            public EditSessionOpsAccess opsAccess(final EditorAuthoringTransactionCoordinator.Binding expected)
                    throws EditSessionException {
                return base.host.opsAccess(expected);
            }

            @Override
            public String diagnosticId(final String code, final Throwable failure) {
                return base.host.diagnosticId(code, failure);
            }
        };

        final RuntimeEditSessionManager manager = new RuntimeEditSessionManager(
                spyHost,
                new AtomicBoolean(),
                context -> new EditSessionUiLock() {
                    @Override
                    public void engage(final boolean silent) {}

                    @Override
                    public void log(final String message) {}

                    @Override
                    public void progress(final double value) {}

                    @Override
                    public void disengage() {}
                },
                EditSessionRecoveries.PREFER_REVERT_WHEN_VERIFIED);

        final List<PublishedEvent> published = new ArrayList<>();
        manager.bindCommitPublisher(
                (operation, subjectId, label) -> published.add(new PublishedEvent(operation, subjectId, label)));

        // 1. Successful commit claims provenance BEFORE host.endEdit executes.
        final EditSession okSession = manager.open(base.host.binding, DOCUMENT, EditSessionOptions.defaults());
        okSession.selection().clearSelectedObjects();
        okSession.close();

        assertTrue(
                provenanceClaimedDuringEndEdit.get(),
                "EditorHistoryMetadataRegistry must claim provenance before host.endEdit runs");
        assertTrue(EditorHistoryMetadataRegistry.claimsProvenance(committedToken.get()));
        assertEquals(1, published.size());
        assertEquals(CubismOperation.CHANGE_SELECTION, published.get(0).operation());

        // 2. Failed endEdit discards buffered events and does not flush them.
        published.clear();
        failEndEdit.set(true);
        final EditSession failingSession = manager.open(base.host.binding, DOCUMENT, EditSessionOptions.defaults());
        failingSession.selection().clearSelectedObjects();
        final EditSessionCloseResult failedClose = failingSession.close();
        assertEquals(EditSessionCloseOutcome.FAILED, failedClose.outcome());
        assertTrue(published.isEmpty(), "failed endEdit must not flush buffered semantic events");
    }
}
