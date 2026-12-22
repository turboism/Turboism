package dev.turboism.adapter.cubism.editor;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.model.Point2;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeDeformPathBridgeTest {

    @TempDir
    static Path tempDir;

    private static URLClassLoader hostLoader;
    private static Class<?> fixtureClass;

    @BeforeAll
    static void compileSyntheticHost() throws Exception {
        final String instanceMethod = hostSymbol("nativeSkinningBridge.instance");
        final Path srcRoot = tempDir.resolve("src");
        final Path classesRoot = tempDir.resolve("classes");
        Files.createDirectories(classesRoot);

        final List<Path> files = new ArrayList<>();
        files.add(writeSource(srcRoot, "kotlin/jvm/functions/Function1.java", """
                package kotlin.jvm.functions;
                public interface Function1<P1, R> {
                    R invoke(P1 p1);
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/graphics3d/type/GVector2.java", """
                package com.live2d.graphics3d.type;
                public final class GVector2 {
                    private final float x;
                    private final float y;
                    public GVector2(float x, float y) {
                        this.x = x;
                        this.y = y;
                    }
                    public float getX() { return x; }
                    public float getY() { return y; }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/type/CFormGuid.java", """
                package com.live2d.type;
                public final class CFormGuid {
                    private final String uuid;
                    public CFormGuid(String uuid) { this.uuid = uuid; }
                    public String getUuidString() { return uuid; }
                    @Override public String toString() { return uuid; }
                    @Override public boolean equals(Object o) {
                        return (o instanceof CFormGuid other) && uuid.equals(other.uuid);
                    }
                    @Override public int hashCode() { return uuid.hashCode(); }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/ACForm.java", """
                package com.live2d.cubism.doc.model;
                import com.live2d.type.CFormGuid;
                public class ACForm {
                    private final CFormGuid guid;
                    public ACForm(String uuid) { this.guid = new CFormGuid(uuid); }
                    public CFormGuid getGuid() { return guid; }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/extension/ACExtension.java", """
                package com.live2d.cubism.doc.model.extension;
                public abstract class ACExtension {}
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/ACParameterControllableSource.java", """
                package com.live2d.cubism.doc.model;
                import com.live2d.cubism.doc.model.extension.ACExtension;
                import java.util.ArrayList;
                import java.util.List;
                public abstract class ACParameterControllableSource {
                    public static final class Id {
                        private final String value;
                        public Id(String value) { this.value = value; }
                        public String getIdString() { return value; }
                    }
                    private final Id id;
                    public boolean locked;
                    public final List<ACExtension> extensions = new ArrayList<>();
                    public final List<ACForm> keyforms = new ArrayList<>();
                    protected ACParameterControllableSource(String id) {
                        this.id = new Id(id);
                    }
                    public Id getId() { return id; }
                    public boolean isLockedInHierarchy() { return locked; }
                    public List<ACExtension> getExtensions() { return extensions; }
                    public void addExtension(ACExtension ext, int index) { extensions.add(index, ext); }
                    public void removeExtension(ACExtension ext) { extensions.remove(ext); }
                    public List<ACForm> getKeyforms() { return keyforms; }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource.java", """
                package com.live2d.cubism.doc.model.drawable.artMesh;
                import com.live2d.cubism.doc.model.ACParameterControllableSource;
                public final class CArtMeshSource extends ACParameterControllableSource {
                    public CArtMeshSource(String id) { super(id); }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/deformer/warp/CWarpDeformerSource.java", """
                package com.live2d.cubism.doc.model.deformer.warp;
                import com.live2d.cubism.doc.model.ACParameterControllableSource;
                public final class CWarpDeformerSource extends ACParameterControllableSource {
                    public CWarpDeformerSource(String id) { super(id); }
                }
                """));
        files.add(writeSource(
                srcRoot, "com/live2d/cubism/doc/model/deformer/rotation/CRotationDeformerSource.java", """
                package com.live2d.cubism.doc.model.deformer.rotation;
                import com.live2d.cubism.doc.model.ACParameterControllableSource;
                public final class CRotationDeformerSource extends ACParameterControllableSource {
                    public CRotationDeformerSource(String id) { super(id); }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/extension/controller/CControllerCurve.java", """
                package com.live2d.cubism.doc.model.extension.controller;
                import java.util.ArrayList;
                import java.util.List;
                import java.util.concurrent.atomic.AtomicInteger;
                public final class CControllerCurve {
                    private static final AtomicInteger SEQ = new AtomicInteger(1);
                    private final String guid = "curve-" + SEQ.getAndIncrement();
                    private final List<CControllerPoint> points = new ArrayList<>();
                    private boolean open = true;
                    private float lineWidth = 50.0f;
                    private float lineHardnessPercent = 50.0f;
                    public String getCurveGuid() { return guid; }
                    public List<CControllerPoint> getCurvePoints() { return points; }
                    public void addCurvePointAt(CControllerPoint pt, int idx) { points.add(idx, pt); }
                    public boolean isOpen() { return open; }
                    public void setOpen(boolean open) { this.open = open; }
                    public float getLineWidth() { return lineWidth; }
                    public void setLineWidth(float lineWidth) { this.lineWidth = lineWidth; }
                    public float getLineHardnessPercent() { return lineHardnessPercent; }
                    public void setLineHardnessPercent(float percent) { this.lineHardnessPercent = percent; }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/extension/controller/CControllerPoint.java", """
                package com.live2d.cubism.doc.model.extension.controller;
                import com.live2d.graphics3d.type.GVector2;
                import com.live2d.type.CFormGuid;
                import java.util.HashMap;
                import java.util.Map;
                import java.util.concurrent.atomic.AtomicInteger;
                public final class CControllerPoint {
                    private static final AtomicInteger SEQ = new AtomicInteger(1);
                    public static int failOnWriteNumber = -1;
                    public static int writeCounter = 0;
                    private final String id = "pt-" + SEQ.getAndIncrement();
                    private GVector2 defaultPos = new GVector2(0, 0);
                    private final Map<CFormGuid, GVector2> keyformPositions = new HashMap<>();
                    private CControllerCurve assignedCurve;
                    private boolean corner;
                    public CControllerPoint(CControllerExtension owner) {}
                    public String getCtrlPtId() { return id; }
                    public GVector2 getPosOnLocalOfDefaultKeyform() { return defaultPos; }
                    public void setPosOnLocalOfDefaultKeyform(GVector2 pos) {
                        if (failOnWriteNumber > 0 && ++writeCounter == failOnWriteNumber) {
                            throw new RuntimeException("simulated point write failure");
                        }
                        this.defaultPos = pos;
                    }
                    public GVector2 getPosOnLocal(CFormGuid formGuid) {
                        return keyformPositions.get(formGuid);
                    }
                    public void setPosOnLocal(CFormGuid formGuid, GVector2 pos) {
                        if (failOnWriteNumber > 0 && ++writeCounter == failOnWriteNumber) {
                            throw new RuntimeException("simulated keyform point write failure");
                        }
                        keyformPositions.put(formGuid, pos);
                    }
                    public void setAssignedCurve(CControllerCurve curve) { this.assignedCurve = curve; }
                    public CControllerCurve getAssignedCurve() { return assignedCurve; }
                    public boolean isCorner() { return corner; }
                }
                """));
        files.add(writeSource(
                srcRoot, "com/live2d/cubism/doc/model/extension/controller/CControllerExtension.java", """
                package com.live2d.cubism.doc.model.extension.controller;
                import com.live2d.cubism.doc.model.ACParameterControllableSource;
                import com.live2d.cubism.doc.model.CModel;
                import com.live2d.cubism.doc.model.extension.ACExtension;
                import java.util.ArrayList;
                import java.util.List;
                public final class CControllerExtension extends ACExtension {
                    public enum BindMethod {
                        DISTANCE_SIMPLE,
                        DISTANCE_AND_DIRECTION,
                        LINE_SIMPLE,
                        LINE_AND_DIRECTION
                    }
                    public static boolean failOnBind = false;
                    public static int bindCount = 0;
                    private int editLevel = 0;
                    private int maxBindCount = 2;
                    private BindMethod bindMethod = BindMethod.LINE_AND_DIRECTION;
                    private final List<CControllerPoint> controlPoints = new ArrayList<>();
                    private final List<CControllerCurve> controlCurves = new ArrayList<>();
                    public CControllerExtension(ACParameterControllableSource owner) {}
                    public List<CControllerPoint> getControlPoints() { return controlPoints; }
                    public List<CControllerCurve> getControlCurves() { return controlCurves; }
                    public int getEditLevel() { return editLevel; }
                    public void setEditLevel(int level) { this.editLevel = level; }
                    public int getMaxBindCount() { return maxBindCount; }
                    public BindMethod getBindMethod() { return bindMethod; }
                    public void setBindMethod(BindMethod method) { this.bindMethod = method; }
                    public void resetTargetPoints(CModel model) {}
                    public void bind(CModel model) {
                        if (failOnBind) {
                            throw new RuntimeException("simulated bind failure");
                        }
                        bindCount++;
                    }
                    public void deleteCurve(CControllerCurve curve) {
                        controlCurves.remove(curve);
                        controlPoints.removeAll(curve.getCurvePoints());
                    }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/modeling/CModelingDocument.java", """
                package com.live2d.cubism.doc.modeling;
                public final class CModelingDocument {
                    public int dirtyCount = 0;
                    public void updateLastModifiedTime() { dirtyCount++; }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/modeling/CModelingEditMode_Main.java", """
                package com.live2d.cubism.doc.modeling;
                import kotlin.jvm.functions.Function1;
                public final class CModelingEditMode_Main {
                    public static final class GroupUndo {
                        public final String label;
                        public int undoCount = 0;
                        public GroupUndo(String label) { this.label = label; }
                        public void undo() { undoCount++; }
                    }
                    public boolean editing = false;
                    public int beginCount = 0;
                    public int commitCount = 0;
                    public int abortCount = 0;
                    public GroupUndo lastUndo;
                    public boolean isEditing() { return editing; }
                    public GroupUndo beginEdit(String label) {
                        beginCount++;
                        editing = true;
                        lastUndo = new GroupUndo(label);
                        return lastUndo;
                    }
                    public void endEdit(boolean abort, Function1<?, ?> callback) {
                        editing = false;
                        if (abort) abortCount++; else commitCount++;
                    }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/CModelSource.java", """
                package com.live2d.cubism.doc.model;
                import com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshSource;
                import java.util.ArrayList;
                import java.util.List;
                public final class CModelSource {
                    public final List<CArtMeshSource> artMeshes = new ArrayList<>();
                    public final List<ACParameterControllableSource> deformers = new ArrayList<>();
                    public int refreshCount = 0;
                    public List<CArtMeshSource> getAllArtMeshes() { return artMeshes; }
                    public List<ACParameterControllableSource> getAllDeformers() { return deformers; }
                    public void updateModelInstances() { refreshCount++; }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/CModel.java", """
                package com.live2d.cubism.doc.model;
                public final class CModel {
                    public final CModelSource source = new CModelSource();
                    public CModelSource getSource() { return source; }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/CEAppCtrl.java", """
                package com.live2d.cubism;
                import com.live2d.cubism.doc.model.ACForm;
                import com.live2d.cubism.doc.model.CModel;
                import com.live2d.cubism.doc.model.deformer.rotation.CRotationDeformerSource;
                import com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerSource;
                import com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshSource;
                import com.live2d.cubism.doc.model.extension.controller.CControllerExtension;
                import com.live2d.cubism.doc.model.extension.controller.CControllerPoint;
                import com.live2d.cubism.doc.modeling.CModelingDocument;
                import com.live2d.cubism.doc.modeling.CModelingEditMode_Main;
                public final class CEAppCtrl {
                    public static final class CompanionObj {
                        public CEAppCtrl current;
                        public CEAppCtrl %s() { return current; }
                    }
                    public static final class ViewContext {
                        public final CModel model = new CModel();
                        public CModel getModel() { return model; }
                    }
                    public static final class CompletePack {
                        public int repaintCount = 0;
                        public void repaintCanvas(boolean force) { repaintCount++; }
                    }
                    public static final CompanionObj Companion = new CompanionObj();
                    public final CModelingEditMode_Main mode = new CModelingEditMode_Main();
                    public final CModelingDocument document = new CModelingDocument();
                    public final ViewContext view = new ViewContext();
                    public final CompletePack pack = new CompletePack();
                    public CModelingEditMode_Main getCurrentEditMode() { return mode; }
                    public ViewContext getCurrentViewContext() { return view; }
                    public CModelingDocument getCurrentDoc() { return document; }
                    public CompletePack getCompletePack() { return pack; }
                    public static CEAppCtrl resetFixture() {
                        CControllerExtension.failOnBind = false;
                        CControllerExtension.bindCount = 0;
                        CControllerPoint.failOnWriteNumber = -1;
                        CControllerPoint.writeCounter = 0;
                        CEAppCtrl app = new CEAppCtrl();
                        CArtMeshSource mesh = new CArtMeshSource("ArtMesh1");
                        mesh.keyforms.add(new ACForm("form-default"));
                        mesh.keyforms.add(new ACForm("form-smile"));
                        app.view.model.source.artMeshes.add(mesh);

                        CWarpDeformerSource warp = new CWarpDeformerSource("Warp1");
                        warp.keyforms.add(new ACForm("warp-default"));
                        warp.keyforms.add(new ACForm("warp-pose"));
                        app.view.model.source.deformers.add(warp);

                        CWarpDeformerSource lockedWarp = new CWarpDeformerSource("WarpLocked");
                        lockedWarp.locked = true;
                        app.view.model.source.deformers.add(lockedWarp);

                        CRotationDeformerSource rot = new CRotationDeformerSource("Rot1");
                        app.view.model.source.deformers.add(rot);

                        Companion.current = app;
                        return app;
                    }
                    public void addDuplicateWarpId(String id) {
                        view.model.source.deformers.add(new CWarpDeformerSource(id));
                    }
                }
                """.formatted(instanceMethod)));

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK JavaCompiler is required");
        final List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(classesRoot.toString());
        for (Path file : files) {
            args.add(file.toString());
        }
        assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)));

        hostLoader = new URLClassLoader(new URL[] {classesRoot.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
        fixtureClass = Class.forName("com.live2d.cubism.CEAppCtrl", true, hostLoader);
    }

    @AfterAll
    static void closeHostLoader() throws Exception {
        if (hostLoader != null) {
            hostLoader.close();
        }
    }

    private Object app;

    @BeforeEach
    void resetHost() throws Exception {
        app = fixtureClass.getMethod("resetFixture").invoke(null);
        NativeDeformPathBridge.connect(hostLoader);
    }

    @Test
    void createAndRemoveWrapInUndoAndMarkDocumentDirty() throws Exception {
        onEdt(() -> {
            final DeformPathService.CreatedCurve created =
                    NativeDeformPathBridge.create(new DeformPathService.CreateRequest(
                            "ArtMesh1",
                            List.of(new Point2(0, 0), new Point2(10, 50)),
                            true,
                            40.0f,
                            60.0f,
                            1,
                            "LINE_AND_DIRECTION"));
            assertEquals("ArtMesh1", created.artMeshId());
            assertFalse(created.curveId().isBlank());
            assertEquals(2, created.points().size());

            assertEquals(1, intField(field(app, "mode"), "beginCount"));
            assertEquals(1, intField(field(app, "mode"), "commitCount"));
            assertEquals(0, intField(field(app, "mode"), "abortCount"));
            assertEquals(1, intField(field(app, "document"), "dirtyCount"));
            assertEquals(1, intField(field(field(field(app, "view"), "model"), "source"), "refreshCount"));
            assertEquals(1, intField(field(app, "pack"), "repaintCount"));

            final DeformPathService.RemoveResult removed =
                    NativeDeformPathBridge.remove("ArtMesh1", Optional.of(created.curveId()));
            assertEquals(1, removed.removedCurves());
            assertTrue(removed.extensionRemoved());
            assertEquals(2, intField(field(app, "mode"), "beginCount"));
            assertEquals(2, intField(field(app, "mode"), "commitCount"));
            assertEquals(2, intField(field(app, "document"), "dirtyCount"));
        });
    }

    @Test
    void createRollsBackExtensionAndUndoWhenBindFails() throws Exception {
        final Class<?> extClass = Class.forName(
                "com.live2d.cubism.doc.model.extension.controller.CControllerExtension", true, hostLoader);
        extClass.getField("failOnBind").setBoolean(null, true);

        onEdt(() -> {
            assertThrows(
                    IllegalStateException.class,
                    () -> NativeDeformPathBridge.create(new DeformPathService.CreateRequest(
                            "ArtMesh1",
                            List.of(new Point2(0, 0), new Point2(20, 40)),
                            true,
                            50.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION")));

            final Object mode = field(app, "mode");
            assertEquals(1, intField(mode, "beginCount"));
            assertEquals(0, intField(mode, "commitCount"));
            assertEquals(1, intField(mode, "abortCount"));
            assertEquals(1, intField(field(mode, "lastUndo"), "undoCount"));
            assertEquals(0, intField(field(app, "document"), "dirtyCount"));

            final DeformPathService.Inspection after = NativeDeformPathBridge.inspect(Optional.of("ArtMesh1"));
            assertTrue(after.available());
            assertTrue(after.pathSets().isEmpty(), "partial extension must be rolled back");
        });
    }

    @Test
    void rejectsMutationsWhenEditorEditAlreadyActive() throws Exception {
        final Object mode = field(app, "mode");
        mode.getClass().getField("editing").setBoolean(mode, true);

        onEdt(() -> {
            assertThrows(
                    IllegalStateException.class,
                    () -> NativeDeformPathBridge.create(new DeformPathService.CreateRequest(
                            "ArtMesh1",
                            List.of(new Point2(0, 0), new Point2(10, 10)),
                            true,
                            50.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION")));
            assertThrows(
                    IllegalStateException.class, () -> NativeDeformPathBridge.remove("ArtMesh1", Optional.empty()));
            assertThrows(
                    IllegalStateException.class,
                    () -> NativeDeformPathBridge.updatePoints(new DeformPathService.UpdatePointsRequest(
                            "ArtMesh1",
                            Optional.empty(),
                            Optional.empty(),
                            List.of(new Point2(1, 2), new Point2(3, 4)))));
            assertEquals(0, intField(mode, "beginCount"));
            assertEquals(0, intField(field(app, "document"), "dirtyCount"));
        });
    }

    @Test
    void supportsWarpDeformerTargetsAndRejectsLockedOrAmbiguousTargets() throws Exception {
        onEdt(() -> {
            final DeformPathService.CreatedCurve created =
                    NativeDeformPathBridge.create(new DeformPathService.CreateRequest(
                            "Warp1",
                            List.of(new Point2(0, 0), new Point2(0, 100)),
                            true,
                            50.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION"));
            assertEquals("Warp1", created.artMeshId());

            final DeformPathService.Inspection all = NativeDeformPathBridge.inspect(Optional.empty());
            assertEquals(1, all.pathSets().size());
            assertEquals("Warp1", all.pathSets().get(0).artMeshId());

            // Rotation deformers are excluded from Deform Path targets.
            assertThrows(IllegalArgumentException.class, () -> NativeDeformPathBridge.inspect(Optional.of("Rot1")));

            // Locked Warp Deformer is rejected before beginEdit.
            final int beginsBefore = intField(field(app, "mode"), "beginCount");
            assertThrows(
                    IllegalArgumentException.class,
                    () -> NativeDeformPathBridge.create(new DeformPathService.CreateRequest(
                            "WarpLocked",
                            List.of(new Point2(0, 0), new Point2(10, 10)),
                            true,
                            50.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION")));
            assertEquals(beginsBefore, intField(field(app, "mode"), "beginCount"));

            // Duplicate target ID across ArtMesh and Warp Deformer is rejected before beginEdit.
            app.getClass().getMethod("addDuplicateWarpId", String.class).invoke(app, "ArtMesh1");
            assertThrows(
                    IllegalArgumentException.class,
                    () -> NativeDeformPathBridge.create(new DeformPathService.CreateRequest(
                            "ArtMesh1",
                            List.of(new Point2(0, 0), new Point2(10, 10)),
                            true,
                            50.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION")));
            assertEquals(beginsBefore, intField(field(app, "mode"), "beginCount"));
        });
    }

    @Test
    void updatesKeyformControlPointsWithoutClobberingDefaultAndRollsBackOnFailure() throws Exception {
        onEdt(() -> {
            final DeformPathService.CreatedCurve created =
                    NativeDeformPathBridge.create(new DeformPathService.CreateRequest(
                            "Warp1",
                            List.of(new Point2(0, 0), new Point2(0, 100)),
                            true,
                            50.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION"));

            // Missing keyform rejected before beginEdit.
            final int beginsBeforeMissing = intField(field(app, "mode"), "beginCount");
            assertThrows(
                    IllegalArgumentException.class,
                    () -> NativeDeformPathBridge.updatePoints(new DeformPathService.UpdatePointsRequest(
                            "Warp1",
                            Optional.of(created.curveId()),
                            Optional.of("missing-form"),
                            List.of(new Point2(5, 5), new Point2(15, 105)))));
            assertEquals(beginsBeforeMissing, intField(field(app, "mode"), "beginCount"));

            // Update keyform control points.
            final DeformPathService.UpdatedCurve updated =
                    NativeDeformPathBridge.updatePoints(new DeformPathService.UpdatePointsRequest(
                            "Warp1",
                            Optional.of(created.curveId()),
                            Optional.of("warp-pose"),
                            List.of(new Point2(5, 10), new Point2(25, 110))));
            assertEquals("Warp1", updated.targetId());
            assertEquals(created.curveId(), updated.curveId());
            assertEquals(Optional.of("warp-pose"), updated.formGuid());
            assertEquals(5.0f, updated.points().get(0).x(), 1e-4f);
            assertEquals(110.0f, updated.points().get(1).y(), 1e-4f);
            assertEquals(2, intField(field(app, "document"), "dirtyCount"));

            // Default keyform remains untouched; keyform inspect reads updated positions.
            final DeformPathService.Inspection defaultSnap =
                    NativeDeformPathBridge.inspect(Optional.of("Warp1"), Optional.empty());
            assertEquals(
                    0.0f,
                    defaultSnap
                            .pathSets()
                            .get(0)
                            .curves()
                            .get(0)
                            .points()
                            .get(0)
                            .x(),
                    1e-4f);
            final DeformPathService.Inspection poseSnap =
                    NativeDeformPathBridge.inspect(Optional.of("Warp1"), Optional.of("warp-pose"));
            assertEquals(
                    25.0f,
                    poseSnap.pathSets().get(0).curves().get(0).points().get(1).x(),
                    1e-4f);

            // Mid-write failure rolls back partial keyform point mutations and aborts edit.
            final Class<?> pointClass = Class.forName(
                    "com.live2d.cubism.doc.model.extension.controller.CControllerPoint", true, hostLoader);
            pointClass.getField("writeCounter").setInt(null, 0);
            pointClass.getField("failOnWriteNumber").setInt(null, 2);
            try {
                assertThrows(
                        IllegalStateException.class,
                        () -> NativeDeformPathBridge.updatePoints(new DeformPathService.UpdatePointsRequest(
                                "Warp1",
                                Optional.of(created.curveId()),
                                Optional.of("warp-pose"),
                                List.of(new Point2(99, 99), new Point2(88, 88)))));
            } finally {
                pointClass.getField("failOnWriteNumber").setInt(null, -1);
            }
            assertEquals(1, intField(field(app, "mode"), "abortCount"));
            assertEquals(2, intField(field(app, "document"), "dirtyCount"));
            final DeformPathService.Inspection afterRollback =
                    NativeDeformPathBridge.inspect(Optional.of("Warp1"), Optional.of("warp-pose"));
            assertEquals(
                    5.0f,
                    afterRollback
                            .pathSets()
                            .get(0)
                            .curves()
                            .get(0)
                            .points()
                            .get(0)
                            .x(),
                    1e-4f);
            assertEquals(
                    25.0f,
                    afterRollback
                            .pathSets()
                            .get(0)
                            .curves()
                            .get(0)
                            .points()
                            .get(1)
                            .x(),
                    1e-4f);
        });
    }

    @Test
    void removeRollsBackDeletedCurveWhenRebindFails() throws Exception {
        onEdt(() -> {
            final DeformPathService.CreatedCurve first =
                    NativeDeformPathBridge.create(new DeformPathService.CreateRequest(
                            "ArtMesh1",
                            List.of(new Point2(0, 0), new Point2(10, 10)),
                            true,
                            50.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION"));
            final DeformPathService.CreatedCurve second =
                    NativeDeformPathBridge.create(new DeformPathService.CreateRequest(
                            "ArtMesh1",
                            List.of(new Point2(20, 20), new Point2(30, 30)),
                            true,
                            50.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION"));
            assertNotEquals(first.curveId(), second.curveId());

            final Class<?> extClass = Class.forName(
                    "com.live2d.cubism.doc.model.extension.controller.CControllerExtension", true, hostLoader);
            extClass.getField("failOnBind").setBoolean(null, true);
            try {
                assertThrows(
                        IllegalStateException.class,
                        () -> NativeDeformPathBridge.remove("ArtMesh1", Optional.of(first.curveId())));
            } finally {
                extClass.getField("failOnBind").setBoolean(null, false);
            }

            assertEquals(1, intField(field(app, "mode"), "abortCount"));
            assertEquals(2, intField(field(app, "document"), "dirtyCount"));
            final DeformPathService.Inspection after = NativeDeformPathBridge.inspect(Optional.of("ArtMesh1"));
            assertEquals(2, after.pathSets().get(0).curves().size());
        });
    }

    private static Path writeSource(final Path root, final String relative, final String content) throws IOException {
        final Path path = root.resolve(relative);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
        return path;
    }

    private static Object field(final Object target, final String name) throws ReflectiveOperationException {
        final Field f = target.getClass().getField(name);
        return f.get(target);
    }

    private static int intField(final Object target, final String name) throws ReflectiveOperationException {
        return target.getClass().getField(name).getInt(target);
    }

    private static void onEdt(final ThrowingRunnable action) throws Exception {
        final AtomicReference<Throwable> thrown = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                action.run();
            } catch (Throwable t) {
                thrown.set(t);
            }
        });
        if (thrown.get() != null) {
            if (thrown.get() instanceof Exception ex) throw ex;
            if (thrown.get() instanceof Error err) throw err;
            throw new AssertionError(thrown.get());
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
