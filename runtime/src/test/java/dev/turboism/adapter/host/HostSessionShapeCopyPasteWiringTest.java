package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.adapter.HostVerificationEvidence;
import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.mapping.verification.ShapeCopyPasteVerificationManifest;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeBlendPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeConstraintPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopySnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMappedPastePair;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMappedPasteRequest;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PluginPermission;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * End-to-end production wiring test proving that {@link HostSession}, {@link HostConnectionBinding},
 * {@link DynamicShapeCopyPasteService}, {@link RuntimeHostAdapterAccess}, and
 * {@link CubismFacadeImpl#shapeCopyPaste()} compose a live {@link ShapeCopyPasteService} without
 * substituting a fake facade, and fail closed when detached into safe mode.
 */
final class HostSessionShapeCopyPasteWiringTest {

    private static final int PUBLIC = Modifier.PUBLIC;
    private static final int PUBLIC_STATIC = Modifier.PUBLIC | Modifier.STATIC;

    @Test
    void hostSessionBindsLiveShapeCopyPasteServiceThroughCubismFacadeImplAndFailsClosedOnDetach() {
        FakeUtil.instance = new FakeUtil();
        FakeApp.instance = new FakeApp();
        FakeApp.currentModel = new FakeModel(Map.of("mesh1", new FakeArtMesh(List.of("p1", "p2"), new float[] {0.5f})));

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
                                "cubism.editor-command.canvas.model", canvas, "model", "()L" + model + ";", PUBLIC)),
                HostSessionShapeCopyPasteWiringTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver editorModelResolver() {
        final String modelSource = internal(FakeModelSource.class);
        final String controllableSource = internal(FakeControllableSource.class);
        final String model = internal(FakeModel.class);
        final String controllable = internal(FakeControllable.class);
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
                                PUBLIC)),
                HostSessionShapeCopyPasteWiringTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver shapeCopyPasteResolver() {
        final String util = internal(FakeUtil.class);
        final String controllable = internal(FakeControllable.class);
        final String form = internal(FakeForm.class);
        final String copyData = internal(FakeCopyData.class);
        final String artMesh = internal(FakeArtMesh.class);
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
                                "shape.copypaste.form.get-all-point-ref",
                                form,
                                "getAllPointRef",
                                "()Ljava/util/List;",
                                PUBLIC),
                        StaticSelector.method(
                                "shape.copypaste.copy-data.weight-list", copyData, "weightList", "()[F", PUBLIC),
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

        public static FakeApp instance() {
            return instance;
        }

        public FakeViewContext currentViewContext() {
            return new FakeViewContext();
        }
    }

    public static final class FakeViewContext {
        public FakeDoc modelingDoc() {
            return new FakeDoc();
        }

        public FakeEditMode editMode() {
            return new FakeEditMode();
        }

        public FakeCanvas canvas() {
            return new FakeCanvas();
        }
    }

    public static final class FakeDoc {
        public FakeModelSource modelSource() {
            return new FakeModelSource();
        }
    }

    public static final class FakeModelSource {
        public FakeControllableSource getObject(final String id) {
            return FakeApp.currentModel != null && FakeApp.currentModel.getObject(id) != null
                    ? new FakeControllableSource(id)
                    : null;
        }
    }

    public static final class FakeControllableSource {
        private final String id;

        FakeControllableSource(final String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }
    }

    public static final class FakeCanvas {
        public FakeModel model() {
            return FakeApp.currentModel;
        }
    }

    public static final class FakeEditMode {
        public boolean isEditing() {
            return false;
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
        final FakeForm form;
        final float[] weights;

        FakeControllable(final List<String> points, final float[] weights) {
            this.form = new FakeForm(points);
            this.weights = weights;
        }

        public FakeForm getCalculatedForm() {
            return form;
        }
    }

    public static final class FakeArtMesh extends FakeControllable {
        FakeArtMesh(final List<String> points, final float[] weights) {
            super(points, weights);
        }
    }

    public static final class FakeUnused {}

    public static final class FakeForm {
        private final List<String> points;

        FakeForm(final List<String> points) {
            this.points = points;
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

        public FakeCopyData copyOne(final FakeControllable target) {
            return new FakeCopyData(target.weights);
        }
    }
}
