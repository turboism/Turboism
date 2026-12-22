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
        files.add(writeSource(srcRoot, "com/live2d/core/a.java", """
                package com.live2d.core;
                public final class a {}
                """));
        files.add(writeSource(srcRoot, "com/live2d/core/ICopyable.java", """
                package com.live2d.core;
                public interface ICopyable {
                    ICopyable deepCopy(a param);
                    void reinit(ICopyable src, a param);
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/undo/ACUndoable.java", """
                package com.live2d.undo;
                import java.util.ArrayList;
                import java.util.List;
                import kotlin.jvm.functions.Function1;
                public abstract class ACUndoable {
                    private final List<Function1<Object, Object>> listeners = new ArrayList<>();
                    public abstract void undo();
                    public abstract void redo();
                    public Object addUndoRedoListener(Function1<Object, Object> listener) {
                        listeners.add(listener);
                        return listener;
                    }
                    protected final void fireListeners() {
                        for (Function1<Object, Object> listener : listeners) {
                            listener.invoke(this);
                        }
                    }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/undo/SimpleUndo.java", """
                package com.live2d.undo;
                import com.live2d.core.ICopyable;
                import com.live2d.core.a;
                public final class SimpleUndo extends ACUndoable {
                    private final ICopyable target;
                    private final ICopyable undoData;
                    private ICopyable redoData;
                    public SimpleUndo(String label, ICopyable target, a param) {
                        this.target = target;
                        this.undoData = target.deepCopy(param);
                    }
                    @Override
                    public void undo() {
                        redoData = target.deepCopy(null);
                        target.reinit(undoData, null);
                        fireListeners();
                    }
                    @Override
                    public void redo() {
                        if (redoData != null) {
                            target.reinit(redoData, null);
                            fireListeners();
                        }
                    }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/undo/GroupUndo.java", """
                package com.live2d.undo;
                import java.util.ArrayList;
                import java.util.List;
                public final class GroupUndo extends ACUndoable {
                    public final String label;
                    public final List<ACUndoable> edits = new ArrayList<>();
                    public int undoCount = 0;
                    public GroupUndo(String label) { this.label = label; }
                    public boolean addEdit(ACUndoable edit, boolean significant) {
                        edits.add(edit);
                        return true;
                    }
                    @Override
                    public void undo() {
                        undoCount++;
                        for (int i = edits.size() - 1; i >= 0; i--) {
                            edits.get(i).undo();
                        }
                    }
                    @Override
                    public void redo() {
                        for (ACUndoable edit : edits) {
                            edit.redo();
                        }
                    }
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
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/extension/ACExtension.java", """
                package com.live2d.cubism.doc.model.extension;
                public abstract class ACExtension {}
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/ACParameterControllableHandler.java", """
                package com.live2d.cubism.doc.model;
                import com.live2d.cubism.doc.model.extension.ACExtension;
                import com.live2d.undo.ACUndoable;
                public final class ACParameterControllableHandler {
                    private final ACParameterControllableSource source;
                    public ACParameterControllableHandler(ACParameterControllableSource source) {
                        this.source = source;
                    }
                    public ACUndoable addExtension(ACExtension ext, int index) {
                        ACUndoable undo = new ACUndoable() {
                            @Override public void undo() { source.extensions.remove(ext); fireListeners(); }
                            @Override public void redo() {
                                if (!source.extensions.contains(ext)) source.extensions.add(index, ext);
                                fireListeners();
                            }
                        };
                        undo.redo();
                        return undo;
                    }
                    public ACUndoable removeExtension(ACExtension ext) {
                        final int oldIndex = source.extensions.indexOf(ext);
                        ACUndoable undo = new ACUndoable() {
                            @Override public void undo() {
                                if (!source.extensions.contains(ext)) {
                                    source.extensions.add(Math.max(0, Math.min(oldIndex, source.extensions.size())), ext);
                                }
                                fireListeners();
                            }
                            @Override public void redo() { source.extensions.remove(ext); fireListeners(); }
                        };
                        undo.redo();
                        return undo;
                    }
                }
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
                    private final ACParameterControllableHandler handler = new ACParameterControllableHandler(this);
                    public boolean locked;
                    public final List<ACExtension> extensions = new ArrayList<>();
                    protected ACParameterControllableSource(String id) { this.id = new Id(id); }
                    public Id getId() { return id; }
                    public boolean isLockedInHierarchy() { return locked; }
                    public List<ACExtension> getExtensions() { return extensions; }
                    public ACParameterControllableHandler getHandler() { return handler; }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource.java", """
                package com.live2d.cubism.doc.model.drawable.artMesh;
                import com.live2d.cubism.doc.model.ACParameterControllableSource;
                public final class CArtMeshSource extends ACParameterControllableSource {
                    public CArtMeshSource(String id) { super(id); }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/extension/controller/CControllerCurve.java", """
                package com.live2d.cubism.doc.model.extension.controller;
                import java.util.ArrayList;
                import java.util.List;
                import java.util.concurrent.atomic.AtomicInteger;
                public final class CControllerCurve {
                    private static final AtomicInteger SEQ = new AtomicInteger(1);
                    private final String guid;
                    private final List<CControllerPoint> points = new ArrayList<>();
                    private boolean open = true;
                    private float lineWidth = 50.0f;
                    private float lineHardnessPercent = 50.0f;
                    public CControllerCurve() { this("curve-" + SEQ.getAndIncrement()); }
                    private CControllerCurve(String guid) { this.guid = guid; }
                    public String getCurveGuid() { return guid; }
                    public List<CControllerPoint> getCurvePoints() { return points; }
                    public void addCurvePointAt(CControllerPoint pt, int idx) { points.add(idx, pt); }
                    public boolean isOpen() { return open; }
                    public void setOpen(boolean open) { this.open = open; }
                    public float getLineWidth() { return lineWidth; }
                    public void setLineWidth(float lineWidth) { this.lineWidth = lineWidth; }
                    public float getLineHardnessPercent() { return lineHardnessPercent; }
                    public void setLineHardnessPercent(float percent) { this.lineHardnessPercent = percent; }
                    CControllerCurve copy(CControllerExtension ext) {
                        CControllerCurve copy = new CControllerCurve(guid);
                        copy.open = open;
                        copy.lineWidth = lineWidth;
                        copy.lineHardnessPercent = lineHardnessPercent;
                        for (CControllerPoint pt : points) {
                            CControllerPoint ptCopy = pt.copy(ext, copy);
                            copy.points.add(ptCopy);
                        }
                        return copy;
                    }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/extension/controller/CControllerPoint.java", """
                package com.live2d.cubism.doc.model.extension.controller;
                import com.live2d.graphics3d.type.GVector2;
                import java.util.concurrent.atomic.AtomicInteger;
                public final class CControllerPoint {
                    private static final AtomicInteger SEQ = new AtomicInteger(1);
                    public static int failOnWriteNumber = -1;
                    public static int writeCounter = 0;
                    private final String id;
                    private GVector2 defaultPos = new GVector2(0, 0);
                    private CControllerCurve assignedCurve;
                    private boolean corner;
                    public CControllerPoint(CControllerExtension owner) { this("pt-" + SEQ.getAndIncrement()); }
                    private CControllerPoint(String id) { this.id = id; }
                    public String getCtrlPtId() { return id; }
                    public GVector2 getPosOnLocalOfDefaultKeyform() { return defaultPos; }
                    public void setPosOnLocalOfDefaultKeyform(GVector2 pos) {
                        if (failOnWriteNumber > 0 && ++writeCounter == failOnWriteNumber) {
                            throw new RuntimeException("simulated point write failure");
                        }
                        this.defaultPos = pos;
                    }
                    public void setAssignedCurve(CControllerCurve curve) { this.assignedCurve = curve; }
                    public CControllerCurve getAssignedCurve() { return assignedCurve; }
                    public boolean isCorner() { return corner; }
                    CControllerPoint copy(CControllerExtension ext, CControllerCurve curve) {
                        CControllerPoint pt = new CControllerPoint(id);
                        pt.defaultPos = new GVector2(defaultPos.getX(), defaultPos.getY());
                        pt.assignedCurve = curve;
                        pt.corner = corner;
                        return pt;
                    }
                }
                """));
        files.add(writeSource(
                srcRoot, "com/live2d/cubism/doc/model/extension/controller/CControllerExtension.java", """
                package com.live2d.cubism.doc.model.extension.controller;
                import com.live2d.core.ICopyable;
                import com.live2d.core.a;
                import com.live2d.cubism.doc.model.ACParameterControllableSource;
                import com.live2d.cubism.doc.model.CModel;
                import com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshSource;
                import com.live2d.cubism.doc.model.extension.ACExtension;
                import java.util.ArrayList;
                import java.util.List;
                public final class CControllerExtension extends ACExtension implements ICopyable {
                    public enum BindMethod {
                        DISTANCE_SIMPLE,
                        DISTANCE_AND_DIRECTION,
                        LINE_SIMPLE,
                        LINE_AND_DIRECTION
                    }
                    public static boolean failOnBind = false;
                    public static int bindCount = 0;
                    private final ACParameterControllableSource owner;
                    private int editLevel = 0;
                    private int maxBindCount = 2;
                    private boolean needBind = false;
                    private BindMethod bindMethod = BindMethod.LINE_AND_DIRECTION;
                    private final List<CControllerPoint> controlPoints = new ArrayList<>();
                    private final List<CControllerCurve> controlCurves = new ArrayList<>();
                    public CControllerExtension(ACParameterControllableSource owner) { this.owner = owner; }
                    public List<CControllerPoint> getControlPoints() { return controlPoints; }
                    public List<CControllerCurve> getControlCurves() { return controlCurves; }
                    public int getEditLevel() { return editLevel; }
                    public void setEditLevel(int level) { this.editLevel = level; }
                    public int getMaxBindCount() { return maxBindCount; }
                    public BindMethod getBindMethod() { return bindMethod; }
                    public void setBindMethod(BindMethod method) { this.bindMethod = method; }
                    public void setNeedBind(boolean needBind) { this.needBind = needBind; }
                    public void resetTargetPoints(CModel model) {
                        // Mirror real Cubism 5.x bytecode: CControllerExtension.resetTargetPoints casts owner to CArtMeshSource.
                        CArtMeshSource unused = (CArtMeshSource) owner;
                        if (unused == null) throw new NullPointerException();
                    }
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
                    @Override
                    public ICopyable deepCopy(a param) {
                        CControllerExtension copy = new CControllerExtension(owner);
                        copy.editLevel = editLevel;
                        copy.maxBindCount = maxBindCount;
                        copy.bindMethod = bindMethod;
                        for (CControllerCurve curve : controlCurves) {
                            CControllerCurve curveCopy = curve.copy(copy);
                            copy.controlCurves.add(curveCopy);
                            copy.controlPoints.addAll(curveCopy.getCurvePoints());
                        }
                        return copy;
                    }
                    @Override
                    public void reinit(ICopyable src, a param) {
                        CControllerExtension other = (CControllerExtension) src;
                        this.editLevel = other.editLevel;
                        this.maxBindCount = other.maxBindCount;
                        this.bindMethod = other.bindMethod;
                        this.controlCurves.clear();
                        this.controlPoints.clear();
                        for (CControllerCurve curve : other.controlCurves) {
                            CControllerCurve curveCopy = curve.copy(this);
                            this.controlCurves.add(curveCopy);
                            this.controlPoints.addAll(curveCopy.getCurvePoints());
                        }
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
                import com.live2d.undo.GroupUndo;
                import kotlin.jvm.functions.Function1;
                public final class CModelingEditMode_Main {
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
                    public int refreshCount = 0;
                    public List<CArtMeshSource> getAllArtMeshes() { return artMeshes; }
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
                import com.live2d.cubism.doc.model.CModel;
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
                        app.view.model.source.artMeshes.add(new CArtMeshSource("ArtMesh1"));
                        CArtMeshSource lockedMesh = new CArtMeshSource("ArtMeshLocked");
                        lockedMesh.locked = true;
                        app.view.model.source.artMeshes.add(lockedMesh);
                        Companion.current = app;
                        return app;
                    }
                }
                """.formatted(instanceMethod)));

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK JavaCompiler is required");
        final List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(classesRoot.toString());
        for (final Path file : files) {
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
    void createUpdateAndRemoveAdmitRealUndoEntriesAndSupportReplay() throws Exception {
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
            assertEquals(2, created.points().size());

            final Object mode = field(app, "mode");
            final Object createUndo = field(mode, "lastUndo");
            assertEquals(1, ((List<?>) field(createUndo, "edits")).size());
            assertEquals(1, intField(mode, "commitCount"));
            assertEquals(1, intField(field(app, "document"), "dirtyCount"));

            final DeformPathService.UpdatedCurve updated =
                    NativeDeformPathBridge.updatePoints(new DeformPathService.UpdatePointsRequest(
                            "ArtMesh1",
                            Optional.of(created.curveId()),
                            List.of(new Point2(5, 10), new Point2(25, 70))));
            assertEquals(5.0f, updated.points().get(0).x(), 1e-4f);
            assertEquals(70.0f, updated.points().get(1).y(), 1e-4f);

            // Replaying native Undo restores original control point coordinates.
            final Object updateUndo = field(mode, "lastUndo");
            assertEquals(1, ((List<?>) field(updateUndo, "edits")).size());
            updateUndo.getClass().getMethod("undo").invoke(updateUndo);
            final DeformPathService.Inspection afterUndo = NativeDeformPathBridge.inspect(Optional.of("ArtMesh1"));
            assertEquals(
                    0.0f,
                    afterUndo.pathSets().get(0).curves().get(0).points().get(0).x(),
                    1e-4f);
            assertEquals(
                    50.0f,
                    afterUndo.pathSets().get(0).curves().get(0).points().get(1).y(),
                    1e-4f);

            // Replaying native Redo restores updated coordinates.
            updateUndo.getClass().getMethod("redo").invoke(updateUndo);
            final DeformPathService.Inspection afterRedo = NativeDeformPathBridge.inspect(Optional.of("ArtMesh1"));
            assertEquals(
                    5.0f,
                    afterRedo.pathSets().get(0).curves().get(0).points().get(0).x(),
                    1e-4f);

            // Removing the curve removes the extension and admits a reversible Undo entry.
            final DeformPathService.RemoveResult removed =
                    NativeDeformPathBridge.remove("ArtMesh1", Optional.of(created.curveId()));
            assertEquals(1, removed.removedCurves());
            assertTrue(removed.extensionRemoved());
            assertTrue(NativeDeformPathBridge.inspect(Optional.of("ArtMesh1"))
                    .pathSets()
                    .isEmpty());

            final Object removeUndo = field(mode, "lastUndo");
            removeUndo.getClass().getMethod("undo").invoke(removeUndo);
            assertEquals(
                    1,
                    NativeDeformPathBridge.inspect(Optional.of("ArtMesh1"))
                            .pathSets()
                            .size());
        });
    }

    @Test
    void failureRollsBackViaNativeUndoAndRejectsLockedOrUnknownTargets() throws Exception {
        onEdt(() -> {
            final DeformPathService.CreatedCurve created =
                    NativeDeformPathBridge.create(new DeformPathService.CreateRequest(
                            "ArtMesh1",
                            List.of(new Point2(0, 0), new Point2(10, 50)),
                            true,
                            40.0f,
                            60.0f,
                            0,
                            "LINE_AND_DIRECTION"));

            // Simulate point write failure mid-update; Undo restores original points and aborts edit.
            final Class<?> pointCls = Class.forName(
                    "com.live2d.cubism.doc.model.extension.controller.CControllerPoint", true, hostLoader);
            pointCls.getField("failOnWriteNumber").setInt(null, 2);
            pointCls.getField("writeCounter").setInt(null, 0);
            try {
                assertThrows(
                        IllegalStateException.class,
                        () -> NativeDeformPathBridge.updatePoints(new DeformPathService.UpdatePointsRequest(
                                "ArtMesh1",
                                Optional.of(created.curveId()),
                                List.of(new Point2(99, 99), new Point2(88, 88)))));
            } finally {
                pointCls.getField("failOnWriteNumber").setInt(null, -1);
            }

            final Object mode = field(app, "mode");
            assertEquals(1, intField(mode, "abortCount"));
            final DeformPathService.Curve restored = NativeDeformPathBridge.inspect(Optional.of("ArtMesh1"))
                    .pathSets()
                    .get(0)
                    .curves()
                    .get(0);
            assertEquals(0.0f, restored.points().get(0).x(), 1e-4f);
            assertEquals(50.0f, restored.points().get(1).y(), 1e-4f);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> NativeDeformPathBridge.create(new DeformPathService.CreateRequest(
                            "ArtMeshLocked",
                            List.of(new Point2(0, 0), new Point2(10, 10)),
                            true,
                            30.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION")));
            assertThrows(IllegalArgumentException.class, () -> NativeDeformPathBridge.inspect(Optional.of("Warp1")));
        });
    }

    private static void onEdt(final ThrowingRunnable action) throws Exception {
        final AtomicReference<Throwable> error = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                action.run();
            } catch (Throwable failure) {
                error.set(failure);
            }
        });
        if (error.get() instanceof Exception ex) throw ex;
        if (error.get() instanceof Error err) throw err;
    }

    private static Object field(final Object target, final String name) throws Exception {
        final Field f = target.getClass().getField(name);
        return f.get(target);
    }

    private static int intField(final Object target, final String name) throws Exception {
        return ((Number) field(target, name)).intValue();
    }

    private static Path writeSource(final Path root, final String relativePath, final String content)
            throws IOException {
        final Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
