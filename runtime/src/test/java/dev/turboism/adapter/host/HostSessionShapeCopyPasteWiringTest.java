package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.HostVerificationEvidence;
import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.mapping.verification.ShapeCopyPasteVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeBlendPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeConstraintPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopyPasteResult;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopySnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMappedPastePair;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMappedPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.Status;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PluginPermission;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * End-to-end production wiring test proving that {@link HostSession}, {@link HostConnectionBinding},
 * {@link DynamicShapeCopyPasteService}, {@link RuntimeHostAdapterAccess}, and
 * {@link CubismFacadeImpl#shapeCopyPaste()} compose a live {@link ShapeCopyPasteService} without
 * substituting a fake facade, register real undo items through
 * {@link HostShapeCopyPasteModelingSessionAccess}, enforce the non-empty undo commit gate, and fail
 * closed when detached into safe mode.
 */
final class HostSessionShapeCopyPasteWiringTest {

    private static final int PUBLIC = Modifier.PUBLIC;
    private static final int PUBLIC_STATIC = Modifier.PUBLIC | Modifier.STATIC;

    @Test
    void hostSessionBindsLiveShapeCopyPasteServiceThroughCubismFacadeImplAndFailsClosedOnDetach() {
        FakeUtil.instance = new FakeUtil();
        FakeApp.instance = new FakeApp();
        FakeApp.currentDoc = new FakeDoc();
        FakeApp.currentModelSource = new FakeModelSource();
        FakeApp.currentCompletePack = new FakeCompletePack();
        FakeApp.currentEditMode = new FakeEditMode();
        FakeApp.currentModel =
                new FakeModel(Map.of("mesh1", new FakeArtMesh("guid-mesh1", List.of("p1", "p2"), new float[] {0.5f})));

        final VerifiedMemberResolver editorModelResolver = editorModelResolver();
        final VerifiedMemberResolver shapeCopyPasteResolver = shapeCopyPasteResolver();
        final VerifiedMemberResolver topMenuResolver = topMenuResolver();

        final HostVerificationEvidence.Slice dummySlice = new HostVerificationEvidence.Slice(
                Path.of("record.json"),
                Path.of("host.jar"),
                HostSessionShapeCopyPasteWiringTest.class.getClassLoader());
        final HostInstanceDescriptor descriptor =
                new HostInstanceDescriptor("session-shape", HostVerificationEvidence.projectOnly(dummySlice));

        final AtomicReference<Optional<HostInstanceDescriptor>> currentDescriptor =
                new AtomicReference<>(Optional.of(descriptor));

        final HostAdapterConnector connector = ignored -> new HostAdapterConnection() {
            @Override
            public RuntimeHostAdapters adapters() {
                return RuntimeHostAdapters.safeMode();
            }

            @Override
            public VerifiedMemberResolver editorModelResolver() {
                return editorModelResolver;
            }

            @Override
            public Optional<VerifiedMemberResolver> topMenuResolver() {
                return Optional.of(topMenuResolver);
            }

            @Override
            public Optional<VerifiedMemberResolver> shapeCopyPasteResolver() {
                return Optional.of(shapeCopyPasteResolver);
            }

            @Override
            public void close() {}
        };

        try (HostSession session = new HostSession(currentDescriptor::get, connector)) {
            assertEquals(HostSession.State.ACTIVE, session.refresh());

            final RuntimeHostAdapterAccess access = session.adapterAccess();
            final CubismFacadeImpl facade = CubismFacadeImpl.builder(presentHostSnapshotSource(), fullPermissionsGate())
                    .shapeCopyPaste(access.shapeCopyPaste())
                    .build();

            final ShapeCopyPasteService service = facade.shapeCopyPaste();
            final ShapeCopySnapshot copied = service.copyShapes(List.of("mesh1"));

            assertFalse(copied.sessionId().isBlank());
            assertEquals("5.3.05", copied.cubismVersion());
            assertEquals(1, copied.entries().size());
            assertEquals(2, copied.entries().get(0).vertexCount());
            assertEquals(1, copied.entries().get(0).pointWeightCount());

            // Live blend paste must construct cache entries, register keyform undo into GroupUndo,
            // close the edit group, and mark the document dirty.
            final ShapeCopyPasteResult pasted =
                    service.blendPaste(new ShapeBlendPasteRequest(copied.sessionId(), List.of("mesh1"), 0.75f, true));
            assertEquals(Status.EXECUTED, pasted.status());
            assertEquals(1, FakeUtil.instance.applyMapCalls);
            assertEquals(1, FakeUtil.instance.lastCacheEntries.size());
            assertEquals(1, FakeApp.currentEditMode.undoManager.history.size());
            assertEquals(
                    1,
                    FakeApp.currentEditMode.undoManager.history.get(0).undoables.size());
            assertEquals(1, FakeApp.currentDoc.dirtyCount);
            assertEquals(1, FakeApp.currentModelSource.updateInstancesCount);
            assertEquals(1, FakeApp.currentCompletePack.updateInspectorCount);
            assertEquals(0, FakeApp.currentCompletePack.lastInspectorDelayMs);

            // Undo and Redo must trigger the registered event-driven listener and refresh host state.
            FakeApp.currentEditMode.undoManager.undo();
            assertEquals(2, FakeApp.currentModelSource.updateInstancesCount);
            assertEquals(2, FakeApp.currentCompletePack.updateInspectorCount);
            assertEquals(0, FakeApp.currentCompletePack.lastInspectorDelayMs);

            FakeApp.currentEditMode.undoManager.redo();
            assertEquals(3, FakeApp.currentModelSource.updateInstancesCount);
            assertEquals(3, FakeApp.currentCompletePack.updateInspectorCount);
            assertEquals(0, FakeApp.currentCompletePack.lastInspectorDelayMs);

            // Narrowing permissions to read-only must keep reads working while denying writes,
            // and narrowing to empty must deny reads as well without mutating the parent facade.
            final CubismFacadeImpl readOnlyFacade =
                    facade.narrowPermissions(List.of(grant(CubismFacadeImpl.MODEL_READ_PERMISSION)));
            final ShapeCopyPasteService readOnlyService = readOnlyFacade.shapeCopyPaste();
            final ShapeCopySnapshot readOnlyCopied = readOnlyService.copyShapes(List.of("mesh1"));
            assertEquals(1, readOnlyCopied.entries().size());
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlyService.blendPaste(
                            new ShapeBlendPasteRequest(readOnlyCopied.sessionId(), List.of("mesh1"), 1.0f, false)));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlyService.mappedPaste(new ShapeMappedPasteRequest(
                            readOnlyCopied.sessionId(),
                            List.of(new ShapeMappedPastePair("mesh1", "mesh1")),
                            1.0f,
                            false)));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlyService.constraintPaste(
                            new ShapeConstraintPasteRequest("mesh1", List.of("mesh1"), false)));
            assertThrows(CubismPermissionException.class, () -> readOnlyService.updatePasteBlendSettings(false, 0.5f));

            final CubismFacadeImpl emptyFacade = facade.narrowPermissions(List.of());
            assertThrows(
                    CubismPermissionException.class,
                    () -> emptyFacade.shapeCopyPaste().copyShapes(List.of("mesh1")));

            // Detaching the host session must deactivate the dynamic service and fail closed.
            currentDescriptor.set(Optional.empty());
            assertEquals(HostSession.State.SAFE_MODE, session.refresh());

            assertThrows(
                    IllegalStateException.class, () -> facade.shapeCopyPaste().copyShapes(List.of("mesh1")));
        }
    }

    @Test
    void modelingSessionAccessRejectsEmptyUndoTransactionWithoutMarkingDirty() {
        FakeApp.instance = new FakeApp();
        FakeApp.currentDoc = new FakeDoc();
        FakeApp.currentModelSource = new FakeModelSource();
        FakeApp.currentCompletePack = new FakeCompletePack();
        FakeApp.currentEditMode = new FakeEditMode();
        FakeApp.currentModel = new FakeModel(Map.of());

        final HostShapeCopyPasteModelingSessionAccess sessionAccess =
                new HostShapeCopyPasteModelingSessionAccess(editorModelResolver(), topMenuResolver(), null, "5.3.05");

        assertThrows(
                IllegalStateException.class,
                () -> sessionAccess.runInUndoGroup("Empty Edit", undoRegistrar -> {
                    // Intentionally register zero undoables.
                }));
        assertEquals(0, FakeApp.currentDoc.dirtyCount, "empty undo transaction must not mark document dirty");
        assertEquals(0, FakeApp.currentModelSource.updateInstancesCount, "empty undo must not refresh instances");
        assertEquals(0, FakeApp.currentCompletePack.updateInspectorCount, "empty undo must not refresh inspector");
        assertEquals(1, FakeApp.currentEditMode.endEditCount, "rollback must close active edit");
        assertEquals(0, FakeApp.currentEditMode.undoManager.pos(), "undo position must remain at pre-edit position");
    }

    @Test
    void modelingSessionAccessRollsBackRegisteredUndoablesOnCallbackFailure() {
        FakeApp.instance = new FakeApp();
        FakeApp.currentDoc = new FakeDoc();
        FakeApp.currentModelSource = new FakeModelSource();
        FakeApp.currentCompletePack = new FakeCompletePack();
        FakeApp.currentEditMode = new FakeEditMode();
        FakeApp.currentModel = new FakeModel(Map.of());

        final HostShapeCopyPasteModelingSessionAccess sessionAccess =
                new HostShapeCopyPasteModelingSessionAccess(editorModelResolver(), topMenuResolver(), null, "5.3.05");
        final AtomicBoolean restored = new AtomicBoolean(false);

        assertThrows(
                IllegalStateException.class,
                () -> sessionAccess.runInUndoGroup("Failing Edit", undoRegistrar -> {
                    undoRegistrar.register(new FakeUndoable("undo-item", () -> restored.set(true)));
                    throw new IllegalStateException("simulated mid-transaction failure");
                }));
        assertEquals(0, FakeApp.currentDoc.dirtyCount, "failed transaction must not mark document dirty");
        assertEquals(1, FakeApp.currentEditMode.endEditCount);
        assertEquals(1, FakeApp.currentEditMode.undoManager.undoCount);
        assertTrue(restored.get(), "rollback must undo registered undoables");
        assertEquals(
                1,
                FakeApp.currentModelSource.updateInstancesCount,
                "rollback undo must trigger event-driven host instance refresh");
        assertEquals(
                1,
                FakeApp.currentCompletePack.updateInspectorCount,
                "rollback undo must trigger event-driven inspector refresh");
    }

    @Test
    void modelingSessionAccessRefreshesInstancesAndInspectorOnCommitUndoAndRedo() {
        FakeApp.instance = new FakeApp();
        FakeApp.currentDoc = new FakeDoc();
        FakeApp.currentModelSource = new FakeModelSource();
        FakeApp.currentCompletePack = new FakeCompletePack();
        FakeApp.currentEditMode = new FakeEditMode();
        FakeApp.currentModel = new FakeModel(Map.of());

        final HostShapeCopyPasteModelingSessionAccess sessionAccess =
                new HostShapeCopyPasteModelingSessionAccess(editorModelResolver(), topMenuResolver(), null, "5.3.05");
        final AtomicBoolean state = new AtomicBoolean(false);

        sessionAccess.runInUndoGroup("Constraint Paste", undoRegistrar -> {
            undoRegistrar.register(new FakeUndoable("constraint-undo", () -> state.set(false), () -> state.set(true)));
            state.set(true);
        });

        assertTrue(state.get());
        assertEquals(1, FakeApp.currentDoc.dirtyCount);
        assertEquals(1, FakeApp.currentModelSource.updateInstancesCount);
        assertEquals(1, FakeApp.currentCompletePack.updateInspectorCount);
        assertEquals(0, FakeApp.currentCompletePack.lastInspectorDelayMs);

        FakeApp.currentEditMode.undoManager.undo();
        assertFalse(state.get());
        assertEquals(2, FakeApp.currentModelSource.updateInstancesCount);
        assertEquals(2, FakeApp.currentCompletePack.updateInspectorCount);

        FakeApp.currentEditMode.undoManager.redo();
        assertTrue(state.get());
        assertEquals(3, FakeApp.currentModelSource.updateInstancesCount);
        assertEquals(3, FakeApp.currentCompletePack.updateInspectorCount);
    }

    @Test
    void modelingSessionAccessFailsClosedWhenHostRejectsUndoRefreshListener() {
        FakeApp.instance = new FakeApp();
        FakeApp.currentDoc = new FakeDoc();
        FakeApp.currentModelSource = new FakeModelSource();
        FakeApp.currentCompletePack = new FakeCompletePack();
        FakeApp.currentEditMode = new FakeEditMode();
        FakeApp.currentEditMode.rejectUndoListener = true;
        FakeApp.currentModel = new FakeModel(Map.of());

        final HostShapeCopyPasteModelingSessionAccess sessionAccess =
                new HostShapeCopyPasteModelingSessionAccess(editorModelResolver(), topMenuResolver(), null, "5.3.05");
        final AtomicBoolean bodyRan = new AtomicBoolean(false);

        assertThrows(
                IllegalStateException.class,
                () -> sessionAccess.runInUndoGroup("Rejected Listener", undoRegistrar -> bodyRan.set(true)));
        assertFalse(bodyRan.get(), "body must not execute when undo listener registration is rejected");
        assertEquals(0, FakeApp.currentDoc.dirtyCount);
        assertEquals(1, FakeApp.currentEditMode.endEditCount);
    }

    @Test
    void modelingSessionAccessRejectsFormAnimationViewAcrossAllModelingEntryPoints() {
        FakeApp.instance = new FakeApp();
        FakeApp.currentDoc = new FakeDoc();
        FakeApp.currentModelSource = new FakeModelSource();
        FakeApp.currentCompletePack = new FakeCompletePack();
        FakeApp.currentEditMode = new FakeEditMode();
        FakeApp.currentModel = new FakeModel(Map.of());
        FakeApp.formAnimationView = true;
        try {
            final HostShapeCopyPasteModelingSessionAccess sessionAccess = new HostShapeCopyPasteModelingSessionAccess(
                    editorModelResolver(), topMenuResolver(), null, "5.3.05");
            final AtomicBoolean bodyRan = new AtomicBoolean(false);

            assertThrows(IllegalStateException.class, sessionAccess::isCanvasEditing);
            assertThrows(IllegalStateException.class, () -> sessionAccess.findHostObject("mesh1"));
            assertThrows(
                    IllegalStateException.class,
                    () -> sessionAccess.runInUndoGroup("FormAnim Edit", undoRegistrar -> bodyRan.set(true)));

            assertFalse(bodyRan.get(), "runInUndoGroup body must not execute in FormAnimationView");
            assertEquals(0, FakeApp.currentDoc.dirtyCount, "FormAnimationView must not mark document dirty");
            assertEquals(0, FakeApp.currentEditMode.endEditCount, "FormAnimationView must not enter edit transaction");
            assertEquals(0, FakeApp.currentEditMode.undoManager.pos(), "FormAnimationView must not touch undo stack");
        } finally {
            FakeApp.formAnimationView = false;
        }
    }

    private static HostSnapshotSource presentHostSnapshotSource() {
        return new HostSnapshotSource() {
            @Override
            public boolean isHostPresent() {
                return true;
            }

            @Override
            public Optional<HostProject> activeProject() {
                return Optional.empty();
            }

            @Override
            public Optional<HostDocument> activeDocument() {
                return Optional.empty();
            }

            @Override
            public Optional<HostModel> activeModel() {
                return Optional.empty();
            }

            @Override
            public HostSelection selection() {
                return HostSelection.empty();
            }

            @Override
            public long invalidationToken() {
                return 1L;
            }
        };
    }

    private static CubismPermissionGate fullPermissionsGate() {
        final List<PluginPermission> grants = List.of(
                grant(CubismFacadeImpl.MODEL_READ_PERMISSION),
                grant(CubismFacadeImpl.MODEL_WRITE_PERMISSION),
                grant(CubismFacadeImpl.EDIT_PERMISSION));
        return new CubismPermissionGate("test.plugin", grants, ignored -> {}, Clock.systemUTC());
    }

    private static PluginPermission grant(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "test";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }

    private static VerifiedMemberResolver topMenuResolver() {
        final String app = internal(FakeApp.class);
        final String view = internal(FakeViewContext.class);
        final String doc = internal(FakeDoc.class);
        final String modelSource = internal(FakeModelSource.class);
        final String edit = internal(FakeEditMode.class);
        final String canvas = internal(FakeCanvas.class);
        final String model = internal(FakeModel.class);
        final String groupUndo = internal(FakeGroupUndo.class);
        final String undoable = internal(FakeUndoable.class);
        final String undoManager = internal(FakeUndoManager.class);
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-ui.top-menu",
                Set.of("cubism.editor-ui.top-menu"),
                List.of(
                        StaticSelector.staticMethod(
                                "cubism.ui-top-menu.app-controller.instance",
                                app,
                                "instance",
                                "()L" + app + ";",
                                PUBLIC_STATIC),
                        StaticSelector.method(
                                "cubism.editor-command.canvas.current-view-context",
                                app,
                                "currentViewContext",
                                "()L" + view + ";",
                                PUBLIC),
                        StaticSelector.classSelector("cubism.editor-command.canvas.modeling-view", view),
                        StaticSelector.classSelector(
                                "cubism.editor-command.canvas.form-animation-view",
                                internal(FakeFormAnimationViewContext.class)),
                        StaticSelector.method(
                                "cubism.editor-command.canvas.modeling-doc",
                                view,
                                "modelingDoc",
                                "()L" + doc + ";",
                                PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-command.canvas.edit-mode", view, "editMode", "()L" + edit + ";", PUBLIC),
                        StaticSelector.classSelector("cubism.editor-command.canvas.edit-mode-main", edit),
                        StaticSelector.method(
                                "cubism.editor-command.canvas.model-source",
                                doc,
                                "modelSource",
                                "()L" + modelSource + ";",
                                PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-command.canvas.canvas", view, "canvas", "()L" + canvas + ";", PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-command.canvas.is-editing", edit, "isEditing", "()Z", PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-command.canvas.begin-edit",
                                edit,
                                "beginEdit",
                                "(Ljava/lang/String;)L" + groupUndo + ";",
                                PUBLIC),
                        StaticSelector.staticMethod(
                                "cubism.editor-command.canvas.end-edit-default",
                                edit,
                                "endEditDefault",
                                "(L" + edit + ";ZLjava/lang/Object;ILjava/lang/Object;)V",
                                PUBLIC_STATIC),
                        StaticSelector.method(
                                "cubism.editor-command.canvas.group-add",
                                groupUndo,
                                "plusAssign",
                                "(L" + undoable + ";)V",
                                PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-command.canvas.undo-manager",
                                edit,
                                "undoManager",
                                "()L" + undoManager + ";",
                                PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-command.canvas.undo-pos", undoManager, "pos", "()I", PUBLIC),
                        StaticSelector.method("cubism.editor-command.canvas.undo", undoManager, "undo", "()V", PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-command.canvas.mark-dirty", doc, "markDirty", "()V", PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-command.canvas.model", canvas, "model", "()L" + model + ";", PUBLIC)),
                HostSessionShapeCopyPasteWiringTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver editorModelResolver() {
        final String app = internal(FakeApp.class);
        final String completePack = internal(FakeCompletePack.class);
        final String modelSource = internal(FakeModelSource.class);
        final String controllableSource = internal(FakeControllableSource.class);
        final String model = internal(FakeModel.class);
        final String controllable = internal(FakeControllable.class);
        final String groupUndo = internal(FakeGroupUndo.class);
        final String undoListener = internal(FakeUndoListener.class);
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor.model",
                Set.of("cubism.editor-model.read"),
                List.of(
                        StaticSelector.method(
                                "cubism.editor-model.model-source.get-object",
                                modelSource,
                                "getObject",
                                "(Ljava/lang/String;)L" + controllableSource + ";",
                                PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-model.model-source.update-instances",
                                modelSource,
                                "updateModelInstances",
                                "()V",
                                PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-model.parameter-controllable-source.id",
                                controllableSource,
                                "id",
                                "()Ljava/lang/String;",
                                PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-model.model.get-object",
                                model,
                                "getObject",
                                "(Ljava/lang/String;)L" + controllable + ";",
                                PUBLIC),
                        StaticSelector.staticMethod(
                                "cubism.editor-model.app-controller.instance",
                                app,
                                "instance",
                                "()L" + app + ";",
                                PUBLIC_STATIC),
                        StaticSelector.method(
                                "cubism.editor-model.app-controller.complete-pack",
                                app,
                                "getCompletePack",
                                "()L" + completePack + ";",
                                PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-model.complete-pack.update-inspector",
                                completePack,
                                "updateInspector",
                                "(I)V",
                                PUBLIC),
                        StaticSelector.classSelector("cubism.editor-model.undo-listener.class", undoListener),
                        StaticSelector.method(
                                "cubism.editor-model.undo.add-listener",
                                groupUndo,
                                "addUndoRedoListener",
                                "(L" + undoListener + ";)Z",
                                PUBLIC)),
                HostSessionShapeCopyPasteWiringTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver shapeCopyPasteResolver() {
        final String util = internal(FakeUtil.class);
        final String controllable = internal(FakeControllable.class);
        final String controllableSource = internal(FakeControllableSource.class);
        final String controllableHandler = internal(FakeControllableHandler.class);
        final String copyHelper = internal(FakeCopyHelper.class);
        final String cacheEntry = internal(FakeCacheEntry.class);
        final String form = internal(FakeForm.class);
        final String copyData = internal(FakeCopyData.class);
        final String artMesh = internal(FakeArtMesh.class);
        final String undoable = internal(FakeUndoable.class);
        final String unused = internal(FakeUnused.class);
        return TestVerifiedResolvers.create(
                "5.3.05",
                ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_3,
                Set.of("cubism.shape.copy-paste"),
                List.of(
                        StaticSelector.field(
                                "shape.copypaste.util.instance", util, "instance", "L" + util + ";", PUBLIC_STATIC),
                        StaticSelector.method(
                                "shape.copypaste.util.copy-one",
                                util,
                                "copyOne",
                                "(L" + controllable + ";)L" + copyData + ";",
                                PUBLIC),
                        StaticSelector.method(
                                "shape.copypaste.controllable.get-calculated-form",
                                controllable,
                                "getCalculatedForm",
                                "()L" + form + ";",
                                PUBLIC),
                        StaticSelector.method(
                                "shape.copypaste.controllable.get-guid",
                                controllable,
                                "getGuid",
                                "()Ljava/lang/String;",
                                PUBLIC),
                        StaticSelector.method(
                                "shape.copypaste.controllable.get-current-keyform",
                                controllable,
                                "getCurrentKeyform",
                                "()L" + form + ";",
                                PUBLIC),
                        StaticSelector.method(
                                "shape.copypaste.controllable.get-interpolated-form",
                                controllable,
                                "getInterpolatedForm",
                                "()L" + form + ";",
                                PUBLIC),
                        StaticSelector.method(
                                "shape.copypaste.controllable.get-source",
                                controllable,
                                "getSource",
                                "()L" + controllableSource + ";",
                                PUBLIC),
                        StaticSelector.method(
                                "shape.copypaste.controllable-source.get-handler",
                                controllableSource,
                                "getHandler",
                                "()L" + controllableHandler + ";",
                                PUBLIC),
                        StaticSelector.method(
                                "shape.copypaste.controllable-handler.create-undo-keyform-edit",
                                controllableHandler,
                                "createUndo_forKeyformEdit",
                                "(Ljava/lang/String;)L" + undoable + ";",
                                PUBLIC),
                        StaticSelector.staticMethod(
                                "shape.copypaste.copyable.copy-default",
                                copyHelper,
                                "copyDefault",
                                "(Ljava/lang/Object;Ljava/lang/Object;ILjava/lang/Object;)Ljava/lang/Object;",
                                PUBLIC_STATIC),
                        StaticSelector.method(
                                "shape.copypaste.form.get-all-point-ref",
                                form,
                                "getAllPointRef",
                                "()Ljava/util/List;",
                                PUBLIC),
                        StaticSelector.method(
                                "shape.copypaste.copy-data.weight-list", copyData, "weightList", "()[F", PUBLIC),
                        StaticSelector.method(
                                "shape.copypaste.v52.apply-map",
                                util,
                                "applyMap",
                                "(Ljava/util/Map;FLjava/util/List;Z)V",
                                PUBLIC),
                        StaticSelector.constructor(
                                "shape.copypaste.v52.cache-entry.ctor",
                                cacheEntry,
                                "(Ljava/lang/String;L" + form + ";L" + form + ";L" + form + ";)V",
                                PUBLIC),
                        StaticSelector.classSelector("shape.copypaste.type.art-mesh", artMesh),
                        StaticSelector.classSelector("shape.copypaste.type.art-path", unused),
                        StaticSelector.classSelector("shape.copypaste.type.warp-deformer", unused),
                        StaticSelector.classSelector("shape.copypaste.type.rotation-deformer", unused)),
                HostSessionShapeCopyPasteWiringTest.class.getClassLoader());
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    public static final class FakeApp {
        public static FakeApp instance;
        static FakeModel currentModel;
        static FakeDoc currentDoc;
        static FakeModelSource currentModelSource;
        static FakeCompletePack currentCompletePack;
        static FakeEditMode currentEditMode;
        static boolean formAnimationView;

        public static FakeApp instance() {
            return instance;
        }

        public FakeViewContext currentViewContext() {
            return formAnimationView ? new FakeFormAnimationViewContext() : new FakeViewContext();
        }

        public FakeCompletePack getCompletePack() {
            return currentCompletePack;
        }
    }

    public static final class FakeCompletePack {
        int updateInspectorCount;
        int lastInspectorDelayMs = -1;

        public void updateInspector(final int delayMs) {
            updateInspectorCount++;
            lastInspectorDelayMs = delayMs;
        }
    }

    public static class FakeViewContext {
        public FakeDoc modelingDoc() {
            return FakeApp.currentDoc;
        }

        public FakeEditMode editMode() {
            return FakeApp.currentEditMode;
        }

        public FakeCanvas canvas() {
            return new FakeCanvas();
        }
    }

    public static final class FakeFormAnimationViewContext extends FakeViewContext {}

    public static final class FakeDoc {
        int dirtyCount;

        public FakeModelSource modelSource() {
            return FakeApp.currentModelSource != null ? FakeApp.currentModelSource : new FakeModelSource();
        }

        public void markDirty() {
            dirtyCount++;
        }
    }

    public static final class FakeModelSource {
        int updateInstancesCount;

        public FakeControllableSource getObject(final String id) {
            return FakeApp.currentModel != null && FakeApp.currentModel.getObject(id) != null
                    ? new FakeControllableSource(id)
                    : null;
        }

        public void updateModelInstances() {
            updateInstancesCount++;
        }
    }

    public static final class FakeControllableHandler {
        public FakeUndoable createUndo_forKeyformEdit(final String label) {
            return new FakeUndoable(label, () -> {});
        }
    }

    public static final class FakeControllableSource {
        private final String id;
        private final FakeControllableHandler handler = new FakeControllableHandler();

        FakeControllableSource(final String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public FakeControllableHandler getHandler() {
            return handler;
        }
    }

    public static final class FakeCanvas {
        public FakeModel model() {
            return FakeApp.currentModel;
        }
    }

    @FunctionalInterface
    public interface FakeUndoListener {
        void onUndoRedo(Object event);
    }

    public static final class FakeUndoable {
        final String label;
        private final Runnable undoAction;
        private final Runnable redoAction;

        FakeUndoable(final String label, final Runnable undoAction) {
            this(label, undoAction, () -> {});
        }

        FakeUndoable(final String label, final Runnable undoAction, final Runnable redoAction) {
            this.label = label;
            this.undoAction = undoAction;
            this.redoAction = redoAction;
        }

        void undo() {
            undoAction.run();
        }

        void redo() {
            redoAction.run();
        }
    }

    public static final class FakeGroupUndo {
        final String label;
        final List<FakeUndoable> undoables = new ArrayList<>();
        final List<FakeUndoListener> listeners = new ArrayList<>();
        boolean rejectListener;

        FakeGroupUndo(final String label) {
            this.label = label;
        }

        public void plusAssign(final FakeUndoable undoable) {
            undoables.add(undoable);
        }

        public boolean addUndoRedoListener(final FakeUndoListener listener) {
            if (rejectListener) {
                return false;
            }
            listeners.add(listener);
            return true;
        }

        void undoAll() {
            for (int i = undoables.size() - 1; i >= 0; i--) {
                undoables.get(i).undo();
            }
            for (final FakeUndoListener listener : listeners) {
                listener.onUndoRedo("undo");
            }
        }

        void redoAll() {
            for (final FakeUndoable undoable : undoables) {
                undoable.redo();
            }
            for (final FakeUndoListener listener : listeners) {
                listener.onUndoRedo("redo");
            }
        }
    }

    public static final class FakeUndoManager {
        final List<FakeGroupUndo> history = new ArrayList<>();
        final List<FakeGroupUndo> redoStack = new ArrayList<>();
        int undoCount;
        int redoCount;

        public int pos() {
            return history.size();
        }

        public void undo() {
            undoCount++;
            if (!history.isEmpty()) {
                final FakeGroupUndo undone = history.remove(history.size() - 1);
                undone.undoAll();
                redoStack.add(undone);
            }
        }

        public void redo() {
            redoCount++;
            if (!redoStack.isEmpty()) {
                final FakeGroupUndo redone = redoStack.remove(redoStack.size() - 1);
                redone.redoAll();
                history.add(redone);
            }
        }
    }

    public static final class FakeEditMode {
        final FakeUndoManager undoManager = new FakeUndoManager();
        FakeGroupUndo activeGroup;
        int endEditCount;
        boolean rejectUndoListener;

        public boolean isEditing() {
            return activeGroup != null;
        }

        public FakeGroupUndo beginEdit(final String label) {
            activeGroup = new FakeGroupUndo(label);
            activeGroup.rejectListener = rejectUndoListener;
            return activeGroup;
        }

        public static void endEditDefault(
                final FakeEditMode self,
                final boolean cancelled,
                final Object unused1,
                final int flags,
                final Object unused2) {
            self.endEditCount++;
            if (self.activeGroup != null && !self.activeGroup.undoables.isEmpty()) {
                self.undoManager.history.add(self.activeGroup);
            }
            self.activeGroup = null;
        }

        public FakeUndoManager undoManager() {
            return undoManager;
        }
    }

    public static final class FakeModel {
        private final Map<String, FakeControllable> objects;

        FakeModel(final Map<String, FakeControllable> objects) {
            this.objects = objects;
        }

        public FakeControllable getObject(final String id) {
            return objects.get(id);
        }
    }

    public static class FakeControllable {
        final String guid;
        final FakeForm form;
        final float[] weights;
        final FakeControllableSource source;

        FakeControllable(final String guid, final List<String> points, final float[] weights) {
            this.guid = guid;
            this.form = new FakeForm(points);
            this.weights = weights;
            this.source = new FakeControllableSource(guid);
        }

        public FakeForm getCalculatedForm() {
            return form;
        }

        public String getGuid() {
            return guid;
        }

        public FakeForm getCurrentKeyform() {
            return form;
        }

        public FakeForm getInterpolatedForm() {
            return form;
        }

        public FakeControllableSource getSource() {
            return source;
        }
    }

    public static final class FakeArtMesh extends FakeControllable {
        FakeArtMesh(final String guid, final List<String> points, final float[] weights) {
            super(guid, points, weights);
        }
    }

    public static final class FakeUnused {}

    public static final class FakeCopyHelper {
        public static Object copyDefault(
                final Object copyable, final Object context, final int flags, final Object unused) {
            final FakeForm form = (FakeForm) copyable;
            return new FakeForm(new ArrayList<>(form.points));
        }
    }

    public static final class FakeCacheEntry {
        final String guid;
        final FakeForm currentKeyform;
        final FakeForm currentKeyformClone;
        final FakeForm interpolatedFormClone;

        public FakeCacheEntry(
                final String guid,
                final FakeForm currentKeyform,
                final FakeForm currentKeyformClone,
                final FakeForm interpolatedFormClone) {
            this.guid = guid;
            this.currentKeyform = currentKeyform;
            this.currentKeyformClone = currentKeyformClone;
            this.interpolatedFormClone = interpolatedFormClone;
        }
    }

    public static final class FakeForm {
        final List<String> points;

        FakeForm(final List<String> points) {
            this.points = List.copyOf(points);
        }

        public List<String> getAllPointRef() {
            return points;
        }
    }

    public static final class FakeCopyData {
        private final float[] weights;

        FakeCopyData(final float[] weights) {
            this.weights = weights;
        }

        public float[] weightList() {
            return weights;
        }
    }

    public static final class FakeUtil {
        public static FakeUtil instance;
        int applyMapCalls;
        List<?> lastCacheEntries = List.of();

        public FakeCopyData copyOne(final FakeControllable target) {
            return new FakeCopyData(target.weights);
        }

        public void applyMap(
                final Map<?, ?> map, final float weight, final List<?> cacheEntries, final boolean overwriteKeyform) {
            applyMapCalls++;
            lastCacheEntries = List.copyOf(cacheEntries);
        }
    }
}
