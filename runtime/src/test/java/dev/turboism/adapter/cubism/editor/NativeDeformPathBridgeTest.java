package dev.turboism.adapter.cubism.editor;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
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
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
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
    private static URLClassLoader warpCompatibleHostLoader;
    private static Class<?> warpCompatibleFixtureClass;

    @BeforeAll
    static void compileSyntheticHosts() throws Exception {
        hostLoader = compileHost(tempDir.resolve("cubism5"), true);
        fixtureClass = Class.forName("com.live2d.cubism.CEAppCtrl", true, hostLoader);

        warpCompatibleHostLoader = compileHost(tempDir.resolve("warp-compatible"), false);
        warpCompatibleFixtureClass = Class.forName("com.live2d.cubism.CEAppCtrl", true, warpCompatibleHostLoader);
    }

    private static URLClassLoader compileHost(final Path root, final boolean castToArtMeshInResetTargetPoints)
            throws Exception {
        final String instanceMethod = hostSymbol("nativeSkinningBridge.instance");
        final Path srcRoot = root.resolve("src");
        final Path classesRoot = root.resolve("classes");
        Files.createDirectories(classesRoot);

        final String resetTargetPointsBody = castToArtMeshInResetTargetPoints ? """
                  // Mirror real Cubism 5.x bytecode: CControllerExtension.resetTargetPoints casts owner to CArtMeshSource.
                  CArtMeshSource unused = (CArtMeshSource) owner;
                  if (unused == null) throw new NullPointerException();
                  """ : """
                  if (owner == null) throw new NullPointerException();
                  """;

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
        files.add(writeSource(srcRoot, "com/live2d/type/CFormGuid.java", """
                package com.live2d.type;
                public final class CFormGuid {
                    private final String uuid;
                    public CFormGuid(String uuid) { this.uuid = uuid; }
                    public String getUuidString() { return uuid; }
                    @Override public boolean equals(Object o) { return o instanceof CFormGuid g && uuid.equals(g.uuid); }
                    @Override public int hashCode() { return uuid.hashCode(); }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/doc/selection/IPointRef.java", """
                package com.live2d.doc.selection;
                public interface IPointRef {
                    int index();
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/doc/selection/IPointRefEx.java", """
                package com.live2d.doc.selection;
                import com.live2d.graphics3d.type.GVector2;
                public interface IPointRefEx {
                    GVector2 e();
                    void a(GVector2 pos, float weight);
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/graphics/curve/CPointCurve.java", """
                package com.live2d.graphics.curve;
                import java.util.List;
                public final class CPointCurve {
                    public static final class CCurvePt {
                        public final float x;
                        public final float y;
                        public final boolean corner;
                        public CCurvePt(float x, float y, boolean corner) {
                            this.x = x;
                            this.y = y;
                            this.corner = corner;
                        }
                    }
                    public final List<CCurvePt> points;
                    public final boolean open;
                    public CPointCurve(List<CCurvePt> points, boolean open) {
                        this.points = List.copyOf(points);
                        this.open = open;
                    }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/parameter/CParameterSource.java", """
                package com.live2d.cubism.doc.model.parameter;
                public final class CParameterSource {
                    public static final class Id {
                        private final String value;
                        public Id(String value) { this.value = value; }
                        public String getIdString() { return value; }
                    }
                    public static final class Guid {
                        private final String uuid;
                        public Guid(String uuid) { this.uuid = uuid; }
                        public String getUuidString() { return uuid; }
                    }
                    private final Id id;
                    private final Guid guid;
                    private final float defaultValue;
                    public CParameterSource(String id, String guid, float defaultValue) {
                        this.id = new Id(id);
                        this.guid = new Guid(guid);
                        this.defaultValue = defaultValue;
                    }
                    public Id getId() { return id; }
                    public Guid getGuid() { return guid; }
                    public float getDefaultValue() { return defaultValue; }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/interpolator/KeyOnParameter.java", """
                package com.live2d.cubism.doc.model.interpolator;
                import com.live2d.cubism.doc.model.parameter.CParameterSource;
                public final class KeyOnParameter {
                    private final CParameterSource parameter;
                    private final float value;
                    public KeyOnParameter(CParameterSource parameter, float value) {
                        this.parameter = parameter;
                        this.value = value;
                    }
                    public CParameterSource.Guid getParameterGuid() { return parameter.getGuid(); }
                    public float getValue() { return value; }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/interpolator/KeyformGridAccessKey.java", """
                package com.live2d.cubism.doc.model.interpolator;
                import java.util.List;
                public final class KeyformGridAccessKey {
                    private final List<KeyOnParameter> keys;
                    public KeyformGridAccessKey(List<KeyOnParameter> keys) { this.keys = List.copyOf(keys); }
                    public List<KeyOnParameter> getKeys() { return keys; }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/interpolator/KeyformBinding.java", """
                package com.live2d.cubism.doc.model.interpolator;
                import com.live2d.cubism.doc.model.parameter.CParameterSource;
                public final class KeyformBinding {
                    private final CParameterSource parameter;
                    public KeyformBinding(CParameterSource parameter) { this.parameter = parameter; }
                    public CParameterSource.Guid getParameterGuid() { return parameter.getGuid(); }
                    public CParameterSource.Id getParameterId() { return parameter.getId(); }
                    public CParameterSource getParameter() { return parameter; }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/interpolator/KeyformOnGrid.java", """
                package com.live2d.cubism.doc.model.interpolator;
                import com.live2d.type.CFormGuid;
                public final class KeyformOnGrid {
                    private final KeyformGridAccessKey key;
                    private final CFormGuid formGuid;
                    public KeyformOnGrid(KeyformGridAccessKey key, CFormGuid formGuid) {
                        this.key = key;
                        this.formGuid = formGuid;
                    }
                    public KeyformGridAccessKey getAccessKey() { return key; }
                    public CFormGuid getFormGuid() { return formGuid; }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/interpolator/KeyformGridSource.java", """
                package com.live2d.cubism.doc.model.interpolator;
                import java.util.ArrayList;
                import java.util.List;
                public final class KeyformGridSource {
                    public final List<KeyformBinding> bindings = new ArrayList<>();
                    public final List<KeyformOnGrid> keyforms = new ArrayList<>();
                    public List<KeyformBinding> getKeyformBindings() { return bindings; }
                    public List<KeyformOnGrid> getKeyformsOnGrid() { return keyforms; }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/keyform/ACForm.java", """
                package com.live2d.cubism.doc.model.keyform;
                import com.live2d.cubism.doc.model.CModel;
                import com.live2d.doc.selection.IPointRef;
                import com.live2d.doc.selection.IPointRefEx;
                import com.live2d.graphics3d.type.GVector2;
                import java.util.Arrays;
                public final class ACForm {
                    private float[] positions;
                    public int updatedCount = 0;
                    public ACForm(float[] positions) { this.positions = Arrays.copyOf(positions, positions.length); }
                    public float[] getPositions() { return positions; }
                    public float[] copyPositions() { return Arrays.copyOf(positions, positions.length); }
                    public void restorePositions(float[] snapshot) { this.positions = Arrays.copyOf(snapshot, snapshot.length); }
                    public int getPointCount() { return positions.length / 2; }
                    public void setUpdated() { updatedCount++; }
                    public IPointRefEx getCompatiblePointRefEx(IPointRef ref, CModel model) {
                        final int index = ref.index();
                        return new IPointRefEx() {
                            @Override
                            public GVector2 e() {
                                return new GVector2(positions[index * 2], positions[index * 2 + 1]);
                            }
                            @Override
                            public void a(GVector2 pos, float weight) {
                                positions[index * 2] = pos.getX();
                                positions[index * 2 + 1] = pos.getY();
                            }
                        };
                    }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/extension/ACExtension.java", """
                package com.live2d.cubism.doc.model.extension;
                public abstract class ACExtension {}
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/ACParameterControllableHandler.java", """
                package com.live2d.cubism.doc.model;
                import com.live2d.cubism.doc.model.extension.ACExtension;
                import com.live2d.cubism.doc.model.keyform.ACForm;
                import com.live2d.type.CFormGuid;
                import com.live2d.undo.ACUndoable;
                import java.util.LinkedHashMap;
                import java.util.Map;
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
                    public ACUndoable createUndo_forKeyformEdit(String label) {
                        final Map<CFormGuid, float[]> undoPositions = new LinkedHashMap<>();
                        for (Map.Entry<CFormGuid, ACForm> entry : source.forms.entrySet()) {
                            undoPositions.put(entry.getKey(), entry.getValue().copyPositions());
                        }
                        return new ACUndoable() {
                            private final Map<CFormGuid, float[]> redoPositions = new LinkedHashMap<>();
                            @Override
                            public void undo() {
                                redoPositions.clear();
                                for (Map.Entry<CFormGuid, ACForm> entry : source.forms.entrySet()) {
                                    redoPositions.put(entry.getKey(), entry.getValue().copyPositions());
                                    float[] snap = undoPositions.get(entry.getKey());
                                    if (snap != null) entry.getValue().restorePositions(snap);
                                }
                                fireListeners();
                            }
                            @Override
                            public void redo() {
                                for (Map.Entry<CFormGuid, float[]> entry : redoPositions.entrySet()) {
                                    ACForm form = source.forms.get(entry.getKey());
                                    if (form != null) form.restorePositions(entry.getValue());
                                }
                                fireListeners();
                            }
                        };
                    }
                }
                """));
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/ACParameterControllableSource.java", """
                package com.live2d.cubism.doc.model;
                import com.live2d.cubism.doc.model.extension.ACExtension;
                import com.live2d.cubism.doc.model.interpolator.KeyformGridSource;
                import com.live2d.cubism.doc.model.keyform.ACForm;
                import com.live2d.type.CFormGuid;
                import java.util.ArrayList;
                import java.util.LinkedHashMap;
                import java.util.List;
                import java.util.Map;
                public abstract class ACParameterControllableSource {
                    public static final class Id {
                        private final String value;
                        public Id(String value) { this.value = value; }
                        public String getIdString() { return value; }
                    }
                    private final Id id;
                    private final ACParameterControllableHandler handler = new ACParameterControllableHandler(this);
                    private final KeyformGridSource grid = new KeyformGridSource();
                    public final Map<CFormGuid, ACForm> forms = new LinkedHashMap<>();
                    public ACForm defaultForm;
                    public boolean locked;
                    public final List<ACExtension> extensions = new ArrayList<>();
                    protected ACParameterControllableSource(String id) { this.id = new Id(id); }
                    public Id getId() { return id; }
                    public boolean isLockedInHierarchy() { return locked; }
                    public List<ACExtension> getExtensions() { return extensions; }
                    public ACParameterControllableHandler getHandler() { return handler; }
                    public KeyformGridSource getKeyformGridSource() { return grid; }
                    public ACForm getDefaultKeyForm() { return defaultForm; }
                    public ACForm getKeyForm(CFormGuid guid) { return forms.get(guid); }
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
        files.add(writeSource(srcRoot, "com/live2d/cubism/doc/model/extension/controller/PointInTriangle.java", """
                package com.live2d.cubism.doc.model.extension.controller;
                import com.live2d.graphics3d.type.GVector2;
                public final class PointInTriangle {
                    private final int vertexIndex;
                    private final float offsetX;
                    private final float offsetY;
                    public PointInTriangle(int vertexIndex, float offsetX, float offsetY) {
                        this.vertexIndex = vertexIndex;
                        this.offsetX = offsetX;
                        this.offsetY = offsetY;
                    }
                    public GVector2 a(float[] positions, GVector2 out) {
                        if (positions == null || positions.length < (vertexIndex + 1) * 2) {
                            return out;
                        }
                        return new GVector2(positions[vertexIndex * 2] + offsetX, positions[vertexIndex * 2 + 1] + offsetY);
                    }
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
                    private PointInTriangle pointInTriangle;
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
                    public PointInTriangle getPointInTriangle() { return pointInTriangle; }
                    public void setPointInTriangle(PointInTriangle pit) { this.pointInTriangle = pit; }
                    CControllerPoint copy(CControllerExtension ext, CControllerCurve curve) {
                        CControllerPoint pt = new CControllerPoint(id);
                        pt.defaultPos = new GVector2(defaultPos.getX(), defaultPos.getY());
                        pt.assignedCurve = curve;
                        pt.corner = corner;
                        pt.pointInTriangle = pointInTriangle;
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
                import com.live2d.cubism.doc.model.keyform.ACForm;
                import com.live2d.doc.selection.IPointRef;
                import com.live2d.graphics.curve.CPointCurve;
                import com.live2d.graphics3d.type.GVector2;
                import java.util.ArrayList;
                import java.util.List;
                public final class CControllerExtension extends ACExtension implements ICopyable {
                    public enum BindMethod {
                        DISTANCE_SIMPLE,
                        DISTANCE_AND_DIRECTION,
                        LINE_SIMPLE,
                        LINE_AND_DIRECTION
                    }
                    public static final class TargetPoint {
                        private final IPointRef point;
                        private final List<Effect> effects;
                        public TargetPoint(IPointRef point, List<Effect> effects) {
                            this.point = point;
                            this.effects = effects;
                        }
                        public IPointRef getPoint() { return point; }
                        public List<Effect> getEffects() { return effects; }
                    }
                    public static final class Effect {
                        private final float weight;
                        public Effect(float weight) { this.weight = weight; }
                        public float getWeight() { return weight; }
                        public GVector2 getDstTargetPtPosOnCanvas(
                                CModel model,
                                GVector2 srcPt,
                                List<CPointCurve> srcCurves,
                                List<CPointCurve> dstCurves,
                                List<CControllerPoint> ctrlPts,
                                List<CControllerCurve> ctrlCurves) {
                            if (srcCurves.isEmpty() || dstCurves.isEmpty()) {
                                return srcPt;
                            }
                            List<CPointCurve.CCurvePt> srcPts = srcCurves.get(0).points;
                            List<CPointCurve.CCurvePt> dstPts = dstCurves.get(0).points;
                            int nearest = 0;
                            float bestDist = Float.MAX_VALUE;
                            for (int i = 0; i < srcPts.size(); i++) {
                                float dx = srcPt.getX() - srcPts.get(i).x;
                                float dy = srcPt.getY() - srcPts.get(i).y;
                                float d = dx * dx + dy * dy;
                                if (d < bestDist) {
                                    bestDist = d;
                                    nearest = i;
                                }
                            }
                            float deltaX = dstPts.get(nearest).x - srcPts.get(nearest).x;
                            float deltaY = dstPts.get(nearest).y - srcPts.get(nearest).y;
                            return new GVector2(srcPt.getX() + deltaX, srcPt.getY() + deltaY);
                        }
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
                    private final List<TargetPoint> targetPoints = new ArrayList<>();
                    public CControllerExtension(ACParameterControllableSource owner) { this.owner = owner; }
                    public List<CControllerPoint> getControlPoints() { return controlPoints; }
                    public List<CControllerCurve> getControlCurves() { return controlCurves; }
                    public List<TargetPoint> getTargetPoints() { return targetPoints; }
                    public int getEditLevel() { return editLevel; }
                    public void setEditLevel(int level) { this.editLevel = level; }
                    public int getMaxBindCount() { return maxBindCount; }
                    public BindMethod getBindMethod() { return bindMethod; }
                    public void setBindMethod(BindMethod method) { this.bindMethod = method; }
                    public void setNeedBind(boolean needBind) { this.needBind = needBind; }
                    public void resetTargetPoints(CModel model) {
                        %s
                        targetPoints.clear();
                        ACForm defaultForm = owner.getDefaultKeyForm();
                        if (defaultForm != null) {
                            for (int i = 0; i < defaultForm.getPointCount(); i++) {
                                final int idx = i;
                                targetPoints.add(new TargetPoint(() -> idx, List.of(new Effect(1.0f))));
                            }
                        }
                    }
                    public void bind(CModel model) {
                        if (failOnBind) {
                            throw new RuntimeException("simulated bind failure");
                        }
                        bindCount++;
                        ACForm defaultForm = owner.getDefaultKeyForm();
                        if (defaultForm != null && defaultForm.getPointCount() > 0) {
                            float[] pos = defaultForm.getPositions();
                            for (int i = 0; i < controlPoints.size(); i++) {
                                int vIdx = Math.min(i, defaultForm.getPointCount() - 1);
                                CControllerPoint pt = controlPoints.get(i);
                                GVector2 p = pt.getPosOnLocalOfDefaultKeyform();
                                pt.setPointInTriangle(new PointInTriangle(
                                        vIdx, p.getX() - pos[vIdx * 2], p.getY() - pos[vIdx * 2 + 1]));
                            }
                        }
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
                        copy.targetPoints.addAll(targetPoints);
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
                        this.targetPoints.clear();
                        this.targetPoints.addAll(other.targetPoints);
                        this.controlCurves.clear();
                        this.controlPoints.clear();
                        for (CControllerCurve curve : other.controlCurves) {
                            CControllerCurve curveCopy = curve.copy(this);
                            this.controlCurves.add(curveCopy);
                            this.controlPoints.addAll(curveCopy.getCurvePoints());
                        }
                    }
                }
                """.formatted(
                                resetTargetPointsBody)));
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
                import com.live2d.cubism.doc.model.CModel;
                import com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerSource;
                import com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshSource;
                import com.live2d.cubism.doc.model.extension.controller.CControllerExtension;
                import com.live2d.cubism.doc.model.extension.controller.CControllerPoint;
                import com.live2d.cubism.doc.model.interpolator.KeyOnParameter;
                import com.live2d.cubism.doc.model.interpolator.KeyformBinding;
                import com.live2d.cubism.doc.model.interpolator.KeyformGridAccessKey;
                import com.live2d.cubism.doc.model.interpolator.KeyformOnGrid;
                import com.live2d.cubism.doc.model.keyform.ACForm;
                import com.live2d.cubism.doc.model.parameter.CParameterSource;
                import com.live2d.cubism.doc.modeling.CModelingDocument;
                import com.live2d.cubism.doc.modeling.CModelingEditMode_Main;
                import com.live2d.type.CFormGuid;
                import java.util.List;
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
                        CParameterSource paramX = new CParameterSource("ParamAngleX", "guid-angle-x", 0.0f);

                        CArtMeshSource mesh1 = new CArtMeshSource("ArtMesh1");
                        mesh1.getKeyformGridSource().bindings.add(new KeyformBinding(paramX));
                        CFormGuid meshDefaultGuid = new CFormGuid("mesh1-kf-0");
                        CFormGuid meshRightGuid = new CFormGuid("mesh1-kf-1");
                        ACForm meshDefaultForm = new ACForm(new float[] {0.0f, 0.0f, 10.0f, 50.0f});
                        ACForm meshRightForm = new ACForm(new float[] {100.0f, 0.0f, 110.0f, 50.0f});
                        mesh1.defaultForm = meshDefaultForm;
                        mesh1.forms.put(meshDefaultGuid, meshDefaultForm);
                        mesh1.forms.put(meshRightGuid, meshRightForm);
                        mesh1.getKeyformGridSource().keyforms.add(new KeyformOnGrid(
                                new KeyformGridAccessKey(List.of(new KeyOnParameter(paramX, 0.0f))),
                                meshDefaultGuid));
                        mesh1.getKeyformGridSource().keyforms.add(new KeyformOnGrid(
                                new KeyformGridAccessKey(List.of(new KeyOnParameter(paramX, 1.0f))),
                                meshRightGuid));
                        app.view.model.source.artMeshes.add(mesh1);

                        CArtMeshSource lockedMesh = new CArtMeshSource("ArtMeshLocked");
                        lockedMesh.locked = true;
                        app.view.model.source.artMeshes.add(lockedMesh);

                        CWarpDeformerSource warp1 = new CWarpDeformerSource("Warp1");
                        warp1.getKeyformGridSource().bindings.add(new KeyformBinding(paramX));
                        CFormGuid warpDefaultGuid = new CFormGuid("warp1-kf-0");
                        CFormGuid warpRightGuid = new CFormGuid("warp1-kf-1");
                        ACForm warpDefaultForm = new ACForm(new float[] {0.0f, 0.0f, 20.0f, 40.0f});
                        ACForm warpRightForm = new ACForm(new float[] {50.0f, 0.0f, 70.0f, 40.0f});
                        warp1.defaultForm = warpDefaultForm;
                        warp1.forms.put(warpDefaultGuid, warpDefaultForm);
                        warp1.forms.put(warpRightGuid, warpRightForm);
                        warp1.getKeyformGridSource().keyforms.add(new KeyformOnGrid(
                                new KeyformGridAccessKey(List.of(new KeyOnParameter(paramX, 0.0f))),
                                warpDefaultGuid));
                        warp1.getKeyformGridSource().keyforms.add(new KeyformOnGrid(
                                new KeyformGridAccessKey(List.of(new KeyOnParameter(paramX, 1.0f))),
                                warpRightGuid));
                        app.view.model.source.deformers.add(warp1);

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

        return new URLClassLoader(new URL[] {classesRoot.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    @AfterAll
    static void closeHostLoaders() throws Exception {
        if (hostLoader != null) {
            hostLoader.close();
        }
        if (warpCompatibleHostLoader != null) {
            warpCompatibleHostLoader.close();
        }
    }

    private Object app;
    private SyntheticTransactionHost txHost;
    private EditorAuthoringTransactionCoordinator coordinator;
    private NativeDeformPathBridge bridge;

    @BeforeEach
    void resetHost() throws Exception {
        app = fixtureClass.getMethod("resetFixture").invoke(null);
        txHost = new SyntheticTransactionHost(app);
        coordinator = new EditorAuthoringTransactionCoordinator(txHost);
        bridge = new NativeDeformPathBridge(hostLoader, writerFor(coordinator), coordinator);
    }

    @Test
    void createUpdateAndRemoveAdmitRealUndoEntriesAndSupportReplay() throws Exception {
        onEdt(() -> {
            final DeformPathService.CreatedCurve created = bridge.create(new DeformPathService.CreateRequest(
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
                    bridge.updatePoints(new DeformPathService.UpdatePointsRequest(
                            "ArtMesh1",
                            Optional.of(created.curveId()),
                            List.of(new Point2(5, 10), new Point2(25, 70))));
            assertEquals(5.0f, updated.points().get(0).x(), 1e-4f);
            assertEquals(70.0f, updated.points().get(1).y(), 1e-4f);

            // Replaying native Undo restores original control point coordinates.
            final Object updateUndo = field(mode, "lastUndo");
            assertEquals(1, ((List<?>) field(updateUndo, "edits")).size());
            updateUndo.getClass().getMethod("undo").invoke(updateUndo);
            final DeformPathService.Inspection afterUndo = bridge.inspect(Optional.of("ArtMesh1"));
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
            final DeformPathService.Inspection afterRedo = bridge.inspect(Optional.of("ArtMesh1"));
            assertEquals(
                    5.0f,
                    afterRedo.pathSets().get(0).curves().get(0).points().get(0).x(),
                    1e-4f);

            // Removing the curve removes the extension and admits a reversible Undo entry.
            final DeformPathService.RemoveResult removed = bridge.remove("ArtMesh1", Optional.of(created.curveId()));
            assertEquals(1, removed.removedCurves());
            assertTrue(removed.extensionRemoved());
            assertTrue(bridge.inspect(Optional.of("ArtMesh1")).pathSets().isEmpty());

            final Object removeUndo = field(mode, "lastUndo");
            removeUndo.getClass().getMethod("undo").invoke(removeUndo);
            assertEquals(1, bridge.inspect(Optional.of("ArtMesh1")).pathSets().size());
        });
    }

    @Test
    void ambientTransactionJoinsCreateAndDeformIntoOneGroupUndoAndRollsBackOnLaterFailure() throws Exception {
        onEdt(() -> {
            final DeformPathService.Target target = DeformPathService.Target.artMesh("ArtMesh1");
            final AuthoringTransactionResult<String> txResult =
                    coordinator.execute(binding(), AuthoringTransactionOptions.of("Create and deform path"), () -> {
                        final DeformPathService.TargetCreatedCurve created =
                                bridge.createTarget(new DeformPathService.TargetCreateRequest(
                                        target,
                                        List.of(new Point2(0, 0), new Point2(10, 50)),
                                        true,
                                        40.0f,
                                        50.0f,
                                        0,
                                        "LINE_AND_DIRECTION"));
                        final DeformPathService.TargetUpdatedCurve deformed =
                                bridge.updateTargetPoints(new DeformPathService.TargetUpdatePointsRequest(
                                        target,
                                        Optional.of(created.curveId()),
                                        List.of(new Point2(100, 0), new Point2(125, 65)),
                                        List.of(new DeformPathService.KeyformCoordinate("ParamAngleX", 1.0f)),
                                        true));
                        assertEquals(2, deformed.affectedVertexCount());
                        return created.curveId();
                    });
            assertTrue(txResult.successful(), "ambient transaction should commit: " + txResult.outcome());

            final Object mode = field(app, "mode");
            assertEquals(1, intField(mode, "beginCount"), "multi-step transaction should open one GroupUndo");
            assertEquals(1, intField(mode, "commitCount"));
            final Object groupUndo = field(mode, "lastUndo");
            assertTrue(((List<?>) field(groupUndo, "edits")).size() >= 2);

            // Single native Undo reverts both keyform deformation and path creation.
            groupUndo.getClass().getMethod("undo").invoke(groupUndo);
            assertTrue(bridge.inspect(Optional.of("ArtMesh1")).pathSets().isEmpty());
            final float[] rightAfterUndo = meshFormPositions(app, "ArtMesh1", 1);
            assertEquals(110.0f, rightAfterUndo[2], 1e-4f);
            assertEquals(50.0f, rightAfterUndo[3], 1e-4f);

            // Single native Redo restores both path creation and keyform deformation.
            groupUndo.getClass().getMethod("redo").invoke(groupUndo);
            assertEquals(1, bridge.inspect(Optional.of("ArtMesh1")).pathSets().size());
            final float[] rightAfterRedo = meshFormPositions(app, "ArtMesh1", 1);
            assertEquals(125.0f, rightAfterRedo[2], 1e-4f);
            assertEquals(65.0f, rightAfterRedo[3], 1e-4f);

            // A later step failure inside an ambient transaction rolls back all earlier deform path writes.
            final AuthoringTransactionResult<Void> failedTx =
                    coordinator.execute(binding(), AuthoringTransactionOptions.of("Failing transaction"), () -> {
                        bridge.updateTargetPoints(new DeformPathService.TargetUpdatePointsRequest(
                                target,
                                Optional.empty(),
                                List.of(new Point2(100, 0), new Point2(200, 200)),
                                List.of(new DeformPathService.KeyformCoordinate("ParamAngleX", 1.0f)),
                                true));
                        throw new IllegalStateException("downstream step failed");
                    });
            assertFalse(failedTx.successful());
            final float[] rightAfterRollback = meshFormPositions(app, "ArtMesh1", 1);
            assertEquals(125.0f, rightAfterRollback[2], 1e-4f);
            assertEquals(65.0f, rightAfterRollback[3], 1e-4f);
        });
    }

    @Test
    void nonDefaultKeyformInspectAndNativeCurveDeformationStayAlignedAndReplayUndoRedo() throws Exception {
        onEdt(() -> {
            final DeformPathService.Target target = DeformPathService.Target.artMesh("ArtMesh1");
            final DeformPathService.TargetCreatedCurve created =
                    bridge.createTarget(new DeformPathService.TargetCreateRequest(
                            target,
                            List.of(new Point2(0, 0), new Point2(10, 50)),
                            true,
                            50.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION"));

            final List<DeformPathService.KeyformCoordinate> rightCoord =
                    List.of(new DeformPathService.KeyformCoordinate("ParamAngleX", 1.0f));
            final DeformPathService.TargetInspection beforeDeform =
                    bridge.inspectTarget(new DeformPathService.InspectRequest(Optional.of(target), rightCoord));
            assertTrue(beforeDeform.available());
            final List<DeformPathService.ControlPoint> rightPointsBefore =
                    beforeDeform.pathSets().get(0).curves().get(0).points();
            assertEquals(100.0f, rightPointsBefore.get(0).x(), 1e-4f);
            assertEquals(110.0f, rightPointsBefore.get(1).x(), 1e-4f);

            // Deform at non-default keyform ParamAngleX = 1.0.
            final DeformPathService.TargetUpdatedCurve deformed =
                    bridge.updateTargetPoints(new DeformPathService.TargetUpdatePointsRequest(
                            target,
                            Optional.of(created.curveId()),
                            List.of(new Point2(100, 0), new Point2(130, 80)),
                            rightCoord,
                            true));
            assertEquals(2, deformed.affectedVertexCount());
            assertEquals(130.0f, deformed.points().get(1).x(), 1e-4f);
            assertEquals(80.0f, deformed.points().get(1).y(), 1e-4f);

            // Default keyform geometry must remain untouched.
            final float[] defaultPos = meshFormPositions(app, "ArtMesh1", 0);
            assertEquals(10.0f, defaultPos[2], 1e-4f);
            assertEquals(50.0f, defaultPos[3], 1e-4f);

            // Non-default keyform geometry and inspected control points remain aligned.
            final float[] rightPos = meshFormPositions(app, "ArtMesh1", 1);
            assertEquals(130.0f, rightPos[2], 1e-4f);
            assertEquals(80.0f, rightPos[3], 1e-4f);
            final DeformPathService.TargetInspection afterDeform =
                    bridge.inspectTarget(new DeformPathService.InspectRequest(Optional.of(target), rightCoord));
            assertEquals(
                    130.0f,
                    afterDeform
                            .pathSets()
                            .get(0)
                            .curves()
                            .get(0)
                            .points()
                            .get(1)
                            .x(),
                    1e-4f);

            // Undo & Redo replay cleanly.
            final Object undo = field(field(app, "mode"), "lastUndo");
            undo.getClass().getMethod("undo").invoke(undo);
            final float[] rightUndone = meshFormPositions(app, "ArtMesh1", 1);
            assertEquals(110.0f, rightUndone[2], 1e-4f);
            assertEquals(50.0f, rightUndone[3], 1e-4f);

            undo.getClass().getMethod("redo").invoke(undo);
            final float[] rightRedone = meshFormPositions(app, "ArtMesh1", 1);
            assertEquals(130.0f, rightRedone[2], 1e-4f);
            assertEquals(80.0f, rightRedone[3], 1e-4f);
        });
    }

    @Test
    void warpDeformerFailsClosedOnCubism5HostAndSucceedsOnWarpCompatibleHost() throws Exception {
        onEdt(() -> {
            final DeformPathService.Target warpTarget = DeformPathService.Target.warpDeformer("Warp1");

            // On Cubism 5.x host where CControllerExtension.resetTargetPoints casts to CArtMeshSource,
            // createTarget must fail closed with UnsupportedOperationException (not ClassCastException)
            // and leave no partial writes.
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> bridge.createTarget(new DeformPathService.TargetCreateRequest(
                            warpTarget,
                            List.of(new Point2(0, 0), new Point2(20, 40)),
                            true,
                            50.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION")));
            assertEquals(0, intField(field(app, "mode"), "beginCount"));
            assertTrue(bridge.inspectTarget(new DeformPathService.InspectRequest(Optional.of(warpTarget), List.of()))
                    .pathSets()
                    .isEmpty());

            // On a host whose CControllerExtension.resetTargetPoints supports non-ArtMesh targets,
            // Warp Deformer create, inspect, native deform, and remove all succeed.
            final Object warpApp =
                    warpCompatibleFixtureClass.getMethod("resetFixture").invoke(null);
            final SyntheticTransactionHost warpTxHost = new SyntheticTransactionHost(warpApp);
            final EditorAuthoringTransactionCoordinator warpCoordinator =
                    new EditorAuthoringTransactionCoordinator(warpTxHost);
            final NativeDeformPathBridge warpBridge =
                    new NativeDeformPathBridge(warpCompatibleHostLoader, writerFor(warpCoordinator), warpCoordinator);

            final DeformPathService.TargetCreatedCurve created =
                    warpBridge.createTarget(new DeformPathService.TargetCreateRequest(
                            warpTarget,
                            List.of(new Point2(0, 0), new Point2(20, 40)),
                            true,
                            50.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION"));
            assertEquals(
                    DeformPathService.TargetType.WARP_DEFORMER, created.target().type());
            assertEquals("Warp1", created.target().id());

            final DeformPathService.TargetInspection inspected =
                    warpBridge.inspectTarget(new DeformPathService.InspectRequest(Optional.of(warpTarget), List.of()));
            assertEquals(1, inspected.pathSets().size());
            assertEquals(warpTarget, inspected.pathSets().get(0).target());

            final DeformPathService.TargetUpdatedCurve deformed =
                    warpBridge.updateTargetPoints(new DeformPathService.TargetUpdatePointsRequest(
                            warpTarget,
                            Optional.of(created.curveId()),
                            List.of(new Point2(50, 0), new Point2(90, 60)),
                            List.of(new DeformPathService.KeyformCoordinate("ParamAngleX", 1.0f)),
                            true));
            assertEquals(2, deformed.affectedVertexCount());

            final DeformPathService.TargetRemoveResult removed =
                    warpBridge.removeTarget(warpTarget, Optional.of(created.curveId()));
            assertEquals(1, removed.removedCurves());
            assertTrue(removed.extensionRemoved());
        });
    }

    @Test
    void failureRollsBackViaNativeUndoAndRejectsLockedOrUnknownTargets() throws Exception {
        onEdt(() -> {
            final DeformPathService.CreatedCurve created = bridge.create(new DeformPathService.CreateRequest(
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
                        RuntimeException.class,
                        () -> bridge.updatePoints(new DeformPathService.UpdatePointsRequest(
                                "ArtMesh1",
                                Optional.of(created.curveId()),
                                List.of(new Point2(99, 99), new Point2(88, 88)))));
            } finally {
                pointCls.getField("failOnWriteNumber").setInt(null, -1);
            }

            final Object mode = field(app, "mode");
            assertEquals(1, intField(mode, "abortCount"));
            final DeformPathService.Curve restored = bridge.inspect(Optional.of("ArtMesh1"))
                    .pathSets()
                    .get(0)
                    .curves()
                    .get(0);
            assertEquals(0.0f, restored.points().get(0).x(), 1e-4f);
            assertEquals(50.0f, restored.points().get(1).y(), 1e-4f);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> bridge.create(new DeformPathService.CreateRequest(
                            "ArtMeshLocked",
                            List.of(new Point2(0, 0), new Point2(10, 10)),
                            true,
                            30.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION")));
            assertThrows(IllegalArgumentException.class, () -> bridge.inspect(Optional.of("UnknownMesh")));
        });
    }

    private static EditorAuthoringTransactionCoordinator.Binding binding() {
        return new EditorAuthoringTransactionCoordinator.Binding(
                "test.plugin", "doc-1", 1L, "model-1", 1L, Thread.currentThread());
    }

    private static EditorAuthoringWriter writerFor(final EditorAuthoringTransactionCoordinator coordinator) {
        return write -> coordinator.mutateEnvelopeOrStandalone(
                binding(), write.contribution(coordinator::ambientGroupUndoApplied));
    }

    private static float[] meshFormPositions(final Object app, final String meshId, final int keyformIndex)
            throws Exception {
        final Object view = field(app, "view");
        final Object model = field(view, "model");
        final Object source = field(model, "source");
        final List<?> meshes = (List<?>) field(source, "artMeshes");
        for (Object mesh : meshes) {
            final Object idObj = mesh.getClass().getMethod("getId").invoke(mesh);
            if (meshId.equals(idObj.getClass().getMethod("getIdString").invoke(idObj))) {
                final Object grid =
                        mesh.getClass().getMethod("getKeyformGridSource").invoke(mesh);
                final List<?> keyforms =
                        (List<?>) grid.getClass().getMethod("getKeyformsOnGrid").invoke(grid);
                final Object kf = keyforms.get(keyformIndex);
                final Object formGuid = kf.getClass().getMethod("getFormGuid").invoke(kf);
                final Object form = mesh.getClass()
                        .getMethod("getKeyForm", formGuid.getClass())
                        .invoke(mesh, formGuid);
                return (float[]) form.getClass().getMethod("getPositions").invoke(form);
            }
        }
        throw new AssertionError("Mesh not found: " + meshId);
    }

    @Test
    void repeatedCreateTargetCallsReuseCachedHandlesWithoutAdditionalClassLoads() throws Exception {
        final AtomicInteger hostClassLoads = new AtomicInteger();
        final ClassLoader countingLoader = new ClassLoader(hostLoader) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("com.live2d.") || name.startsWith("kotlin.")) {
                    hostClassLoads.incrementAndGet();
                }
                return super.loadClass(name, resolve);
            }
        };
        final Object app = fixtureClass.getMethod("resetFixture").invoke(null);
        final SyntheticTransactionHost txHost = new SyntheticTransactionHost(app);
        final EditorAuthoringTransactionCoordinator localCoordinator =
                new EditorAuthoringTransactionCoordinator(txHost);
        final NativeDeformPathBridge countingBridge =
                new NativeDeformPathBridge(countingLoader, writerFor(localCoordinator), localCoordinator);

        onEdt(() -> {
            final DeformPathService.Target target =
                    new DeformPathService.Target(DeformPathService.TargetType.ART_MESH, "ArtMesh1");
            final DeformPathService.TargetCreatedCurve first =
                    countingBridge.createTarget(new DeformPathService.TargetCreateRequest(
                            target,
                            List.of(new Point2(0, 0), new Point2(20, 40)),
                            true,
                            50.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION"));
            assertNotNull(first.curveId());
            final int loadsAfterFirst = hostClassLoads.get();
            assertTrue(loadsAfterFirst > 0, "First createTarget call should resolve host classes");

            final DeformPathService.TargetCreatedCurve second =
                    countingBridge.createTarget(new DeformPathService.TargetCreateRequest(
                            target,
                            List.of(new Point2(10, 10), new Point2(30, 50)),
                            true,
                            50.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION"));
            assertNotNull(second.curveId());
            final int loadsAfterSecond = hostClassLoads.get();

            final DeformPathService.TargetCreatedCurve third =
                    countingBridge.createTarget(new DeformPathService.TargetCreateRequest(
                            target,
                            List.of(new Point2(20, 20), new Point2(40, 60)),
                            true,
                            50.0f,
                            50.0f,
                            0,
                            "LINE_AND_DIRECTION"));
            assertNotNull(third.curveId());
            assertEquals(
                    loadsAfterSecond,
                    hostClassLoads.get(),
                    "Steady-state createTarget calls must reuse cached handles without additional ClassLoader lookups");
        });
    }

    private static final class SyntheticTransactionHost implements EditorAuthoringTransactionCoordinator.Host {
        private final Object app;
        private final List<HistoryEntry> historyEntries = new ArrayList<>();
        private final AtomicInteger seq = new AtomicInteger();

        SyntheticTransactionHost(final Object app) {
            this.app = app;
        }

        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return true;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    1L,
                    historyEntries.size(),
                    historyEntries.size(),
                    List.copyOf(historyEntries),
                    !historyEntries.isEmpty(),
                    false);
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding binding, final String label) {
            try {
                final Object mode = field(app, "mode");
                return mode.getClass().getMethod("beginEdit", String.class).invoke(mode, label);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit, final boolean abort) {
            try {
                final Object mode = field(app, "mode");
                final Class<?> fn1 = Class.forName(
                        "kotlin.jvm.functions.Function1", false, app.getClass().getClassLoader());
                mode.getClass().getMethod("endEdit", boolean.class, fn1).invoke(mode, abort, null);
                if (!abort) {
                    final int idx = historyEntries.size();
                    seq.incrementAndGet();
                    historyEntries.add(new HistoryEntry(idx, String.valueOf(field(edit, "label")), true));
                }
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit) {
            try {
                edit.getClass().getMethod("undo").invoke(edit);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final Set<EditorRefreshRequirement> requirements) {
            try {
                if (requirements.contains(EditorRefreshRequirement.MODEL_INSTANCES)) {
                    final Object source = field(field(field(app, "view"), "model"), "source");
                    source.getClass().getMethod("updateModelInstances").invoke(source);
                }
                if (requirements.contains(EditorRefreshRequirement.MARK_DIRTY)) {
                    final Object doc = field(app, "document");
                    doc.getClass().getMethod("updateLastModifiedTime").invoke(doc);
                }
                if (requirements.contains(EditorRefreshRequirement.CANVAS)) {
                    final Object pack = field(app, "pack");
                    pack.getClass().getMethod("repaintCanvas", boolean.class).invoke(pack, true);
                }
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            if (after.entries().size() > before.entries().size()) {
                return Optional.of("entry-" + after.entries().size());
            }
            return Optional.empty();
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            return "diag-" + code;
        }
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
