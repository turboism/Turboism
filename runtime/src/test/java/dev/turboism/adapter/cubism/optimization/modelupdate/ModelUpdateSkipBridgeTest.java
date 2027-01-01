package dev.turboism.adapter.cubism.optimization.modelupdate;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.optimization.ExternalMutationVersion;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

/**
 * End-to-end bridge tests against an ASM-emitted stub host carrying every reviewed
 * dependency signature. No Cubism classes are loaded; the stub world reproduces the
 * exact getter surface the bridge resolves.
 */
public class ModelUpdateSkipBridgeTest {

    private static final String N = "com/live2d/cubism/";
    private static final String APP_SETTING = N + "setting/AppSetting";
    private static final String FORM_ANIMATION = N + "doc/animation/formAnimation/t";
    private static final ModelUpdateSkipTarget T5303 =
            ModelUpdateSkipTarget.of(ReviewedHostArtifacts.CUBISM_5_3_03).orElseThrow();

    private static final class Loader extends ClassLoader {
        private final Map<String, byte[]> classes = new HashMap<>();
        private final List<String> initializedSingletons = new ArrayList<>();

        Loader() {
            super(ModelUpdateSkipBridgeTest.class.getClassLoader());
        }

        Loader add(String name, byte[] bytes) {
            classes.put(name.replace('/', '.'), bytes);
            return this;
        }

        Class<?> of(String name) {
            try {
                return loadClass(name.replace('/', '.'));
            } catch (ClassNotFoundException failure) {
                throw new IllegalStateException(failure);
            }
        }
        /** Child-first for registered stubs: the test classpath carries real com.live2d stand-ins. */
        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> type = findLoadedClass(name);
                if (type == null && classes.containsKey(name)) type = findClass(name);
                if (type == null) type = super.loadClass(name, false);
                if (resolve) resolveClass(type);
                return type;
            }
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] bytes = classes.get(name);
            if (bytes == null) throw new ClassNotFoundException(name);
            return defineClass(name, bytes, 0, bytes.length);
        }
    }

    public static void recordHostSingletonInitialization(final Class<?> singleton) {
        ((Loader) singleton.getClassLoader()).initializedSingletons.add(singleton.getName());
    }

    /** Emits a stub class: public fields plus trivial getters returning them. */
    private static byte[] emit(
            String name, String sup, String[] ifaces, String[] fields, String[] statics, String[][] methods) {
        ClassWriter w = new ClassWriter(0);
        if ("interface".equals(sup)) {
            w.visit(V17, ACC_PUBLIC | ACC_ABSTRACT | ACC_INTERFACE, name, null, "java/lang/Object", null);
            w.visitEnd();
            return w.toByteArray();
        }
        w.visit(V17, ACC_PUBLIC, name, null, sup == null ? "java/lang/Object" : sup, ifaces);
        for (String field : fields) {
            String[] p = field.split(":", 2);
            w.visitField(ACC_PUBLIC, p[0], p[1], null, null).visitEnd();
        }
        for (String field : statics) {
            String[] p = field.split(":", 2);
            w.visitField(ACC_PUBLIC | ACC_STATIC, p[0], p[1], null, null).visitEnd();
        }
        MethodVisitor m = w.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(INVOKESPECIAL, sup == null ? "java/lang/Object" : sup, "<init>", "()V", false);
        m.visitInsn(RETURN);
        m.visitMaxs(1, 1);
        m.visitEnd();
        if (statics.length > 0) {
            m = w.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
            m.visitCode();
            for (String field : statics) {
                String[] p = field.split(":", 2);
                m.visitTypeInsn(NEW, name);
                m.visitInsn(DUP);
                m.visitMethodInsn(INVOKESPECIAL, name, "<init>", "()V", false);
                m.visitFieldInsn(PUTSTATIC, name, p[0], p[1]);
            }
            if (APP_SETTING.equals(name) || FORM_ANIMATION.equals(name)) {
                m.visitLdcInsn(Type.getObjectType(name));
                m.visitMethodInsn(
                        INVOKESTATIC,
                        Type.getInternalName(ModelUpdateSkipBridgeTest.class),
                        "recordHostSingletonInitialization",
                        "(Ljava/lang/Class;)V",
                        false);
            }
            m.visitInsn(RETURN);
            m.visitMaxs(2, 0);
            m.visitEnd();
        }
        for (String[] method : methods) {
            String ret = method[1].substring(method[1].indexOf(')') + 1);
            m = w.visitMethod(ACC_PUBLIC | ACC_FINAL, method[0], method[1], null, null);
            m.visitCode();
            m.visitVarInsn(ALOAD, 0);
            m.visitFieldInsn(GETFIELD, name, method[2], ret);
            m.visitInsn(
                    ret.startsWith("L") || ret.startsWith("[")
                            ? ARETURN
                            : ret.equals("J")
                                    ? LRETURN
                                    : ret.equals("F") ? FRETURN : ret.equals("D") ? DRETURN : IRETURN);
            m.visitMaxs(2, 3);
            m.visitEnd();
        }
        w.visitEnd();
        return w.toByteArray();
    }

    private static String[] f(String... fields) {
        return fields;
    }

    private static String[][] m(String[]... methods) {
        return methods;
    }

    private static String[] g(String name, String desc, String field) {
        return new String[] {name, desc, field};
    }

    /** The complete 5.3.03 dependency surface. */
    private static Loader host() {
        String C = N + "view/context/", S = N + "setting/AppSetting$", M = N + "doc/model/";
        return new Loader()
                .add(
                        "com/live2d/cubism/doc/IDocument",
                        emit("com/live2d/cubism/doc/IDocument", "interface", null, f(), f(), m()))
                .add("com/live2d/doc/IEditMode", emit("com/live2d/doc/IEditMode", "interface", null, f(), f(), m()))
                .add(
                        N + "doc/ACEditMode",
                        emit(
                                N + "doc/ACEditMode",
                                null,
                                new String[] {"com/live2d/doc/IEditMode"},
                                f("editing:Z"),
                                f(),
                                m(g("isEditing", "()Z", "editing"))))
                .add(
                        N + "doc/modeling/CModelingDocument",
                        emit(
                                N + "doc/modeling/CModelingDocument",
                                null,
                                new String[] {"com/live2d/cubism/doc/IDocument"},
                                f("lastModified:J"),
                                f(),
                                m(g("getLastModifiedTime", "()J", "lastModified"))))
                .add(
                        N + "doc/modeling/CModelingEditMode_Main",
                        emit(N + "doc/modeling/CModelingEditMode_Main", N + "doc/ACEditMode", null, f(), f(), m()))
                .add(
                        C + "CEViewContext",
                        emit(
                                C + "CEViewContext",
                                null,
                                null,
                                f(
                                        "doc:Lcom/live2d/cubism/doc/IDocument;",
                                        "develop:L" + C + "bS$b;",
                                        "appear:L" + C + "bS$a;",
                                        "editMode:Lcom/live2d/doc/IEditMode;"),
                                f(),
                                m(
                                        g("getDoc", "()Lcom/live2d/cubism/doc/IDocument;", "doc"),
                                        g("getDevelopSetting", "()L" + C + "bS$b;", "develop"),
                                        g("getAppearanceSetting", "()L" + C + "bS$a;", "appear"),
                                        g("getCurrentEditMode", "()Lcom/live2d/doc/IEditMode;", "editMode"))))
                .add(
                        C + "CEViewContext_ModelingView",
                        emit(
                                C + "CEViewContext_ModelingView",
                                C + "CEViewContext",
                                null,
                                f("z1:Z", "z2:Z", "z3:Z", "viewMode:L" + C + "CEViewContext_ModelingView$c;"),
                                f(),
                                m(
                                        g("isRandomPoseAnimation", "()Z", "z1"),
                                        g("isExternalAppAnimation", "()Z", "z2"),
                                        g("isRecording", "()Z", "z3"),
                                        g(
                                                "getCurrentViewMode",
                                                "()L" + C + "CEViewContext_ModelingView$c;",
                                                "viewMode"))))
                .add(
                        C + "CEViewContext_ModelingView$c",
                        emit(C + "CEViewContext_ModelingView$c", null, null, f(), f(), m()))
                .add(
                        C + "bS$b",
                        emit(C + "bS$b", null, null, f("h:Z", "k:Z"), f(), m(g("h", "()Z", "h"), g("k", "()Z", "k"))))
                .add(C + "bS$a", emit(C + "bS$a", null, null, f("d:F"), f(), m(g("d", "()F", "d"))))
                .add(C + "bL", emit(C + "bL", null, null, f(), f(), m()))
                .add(
                        M + "CModel",
                        emit(
                                M + "CModel",
                                null,
                                null,
                                f(
                                        "cur:L" + M + "param/CParameterSet;",
                                        "last:L" + M + "param/CParameterSet;",
                                        "source:L" + M + "CModelSource;",
                                        "drawables:Ljava/util/List;"),
                                f(),
                                m(
                                        g("getParameterSet", "()L" + M + "param/CParameterSet;", "cur"),
                                        g("getLastUpdatedParameterSet", "()L" + M + "param/CParameterSet;", "last"),
                                        g("getSource", "()L" + M + "CModelSource;", "source"),
                                        g("getAllDrawables", "()Ljava/util/List;", "drawables"))))
                .add(
                        M + "CModelSource",
                        emit(
                                M + "CModelSource",
                                null,
                                null,
                                f("editing:Z"),
                                f(),
                                m(g("isModelEditing", "()Z", "editing"))))
                .add(
                        M + "param/CParameterSet",
                        emit(
                                M + "param/CParameterSet",
                                null,
                                null,
                                f("params:Ljava/util/List;", "version:I"),
                                f(),
                                m(
                                        g("getParameters", "()Ljava/util/List;", "params"),
                                        g("getUpdateVersion", "()I", "version"))))
                .add(
                        M + "param/CParameter",
                        emit(
                                M + "param/CParameter",
                                null,
                                null,
                                f("value:F", "id:L" + M + "id/CParameterId;"),
                                f(),
                                m(g("getValue", "()F", "value"), g("getId", "()L" + M + "id/CParameterId;", "id"))))
                .add(M + "id/CParameterId", emit(M + "id/CParameterId", null, null, f(), f(), m()))
                .add(
                        M + "ax",
                        emit(
                                M + "ax",
                                null,
                                null,
                                f(
                                        "a:Z",
                                        "b:Z",
                                        "c:F",
                                        "d:Z",
                                        "e:Z",
                                        "f:Z",
                                        "g:L" + C + "CEViewContext_ModelingView;",
                                        "h:L" + N + "doc/modeling/CModelingEditMode_Main;",
                                        "i:Ljava/util/List;",
                                        "l:Ljava/util/ArrayList;",
                                        "m:Ljava/lang/Integer;",
                                        "n:Ljava/util/ArrayList;"),
                                f(),
                                m(
                                        g("a", "()Z", "a"),
                                        g("b", "()Z", "b"),
                                        g("c", "()F", "c"),
                                        g("d", "()Z", "d"),
                                        g("e", "()Z", "e"),
                                        g("f", "()Z", "f"),
                                        g("g", "()L" + C + "CEViewContext_ModelingView;", "g"),
                                        g("h", "()L" + N + "doc/modeling/CModelingEditMode_Main;", "h"),
                                        g("i", "()Ljava/util/List;", "i"),
                                        g("l", "()Ljava/util/ArrayList;", "l"),
                                        g("m", "()Ljava/lang/Integer;", "m"),
                                        g("n", "()Ljava/util/ArrayList;", "n"))))
                .add(
                        N + "doc/animation/formAnimation/t",
                        emit(
                                N + "doc/animation/formAnimation/t",
                                null,
                                null,
                                f("z:Z"),
                                f("a:L" + N + "doc/animation/formAnimation/t;"),
                                m(g("a", "(L" + C + "CEViewContext;)Z", "z"))))
                .add(
                        N + "setting/AppSetting",
                        emit(
                                N + "setting/AppSetting",
                                null,
                                null,
                                f(
                                        "draw:L" + S + "DrawSetting;",
                                        "gui:L" + S + "GuiSetting;",
                                        "canvas:L" + S + "CanvasSetting;",
                                        "developer:L" + S + "DeveloperSetting;"),
                                f("INSTANCE:L" + N + "setting/AppSetting;"),
                                m(
                                        g("getDraw", "()L" + S + "DrawSetting;", "draw"),
                                        g("getGui", "()L" + S + "GuiSetting;", "gui"),
                                        g("getCanvas", "()L" + S + "CanvasSetting;", "canvas"),
                                        g("getDeveloper", "()L" + S + "DeveloperSetting;", "developer"))))
                .add(
                        S + "DrawSetting",
                        emit(
                                S + "DrawSetting",
                                null,
                                null,
                                f("a:Z", "b:Z", "c:Z", "d:Z"),
                                f(),
                                m(
                                        g("getOptimizeArtMesh", "()Z", "a"),
                                        g("getOptimizeDeformer", "()Z", "b"),
                                        g("getOptimizeDrawOrder", "()Z", "c"),
                                        g("getOptimizeHierarchy", "()Z", "d"))))
                .add(
                        S + "GuiSetting",
                        emit(
                                S + "GuiSetting",
                                null,
                                null,
                                f("warn:L" + S + "Warning;"),
                                f(),
                                m(g("getWarning", "()L" + S + "Warning;", "warn"))))
                .add(
                        S + "Warning",
                        emit(
                                S + "Warning",
                                null,
                                null,
                                f("x:Z", "y:Z"),
                                f(),
                                m(
                                        g("isVisibleMaskWarning", "()Z", "x"),
                                        g("isBlendModeAppearanceWarning", "()Z", "y"))))
                .add(
                        S + "CanvasSetting",
                        emit(S + "CanvasSetting", null, null, f("x:Z"), f(), m(g("getHideSelectedState", "()Z", "x"))))
                .add(
                        S + "DeveloperSetting",
                        emit(
                                S + "DeveloperSetting",
                                null,
                                null,
                                f("x:Z"),
                                f(),
                                m(g("getHighLightDeformerChild", "()Z", "x"))))
                .add(
                        M + "drawable/ACDrawable",
                        emit(
                                M + "drawable/ACDrawable",
                                null,
                                null,
                                f("form:L" + M + "drawable/ACDrawableForm;", "order:I"),
                                f(),
                                m(
                                        g("getDeformedForm", "()L" + M + "drawable/ACDrawableForm;", "form"),
                                        g("getDrawOrder", "()I", "order"))))
                .add(M + "drawable/ACDrawableForm", emit(M + "drawable/ACDrawableForm", null, null, f(), f(), m()))
                .add(
                        M + "drawable/artMesh/CArtMeshForm",
                        emit(
                                M + "drawable/artMesh/CArtMeshForm",
                                M + "drawable/ACDrawableForm",
                                null,
                                f("positions:[F"),
                                f(),
                                m(g("getPositions", "()[F", "positions"))))
                .add(
                        M + "drawable/artPath/CArtPathForm",
                        emit(
                                M + "drawable/artPath/CArtPathForm",
                                M + "drawable/ACDrawableForm",
                                null,
                                f("points:Lcom/live2d/type/CArrayList;"),
                                f(),
                                m(g("getPositions", "()Lcom/live2d/type/CArrayList;", "points"))))
                .add(
                        M + "drawable/artPath/CArtPathPoint",
                        emit(
                                M + "drawable/artPath/CArtPathPoint",
                                null,
                                null,
                                f("curve:Lcom/live2d/graphics/splineCurve/CSplineCurvePoint;", "width:F", "opacity:F"),
                                f(),
                                m(
                                        g(
                                                "getCurvePointPosition",
                                                "()Lcom/live2d/graphics/splineCurve/CSplineCurvePoint;",
                                                "curve"),
                                        g("getWidth", "()F", "width"),
                                        g("getOpacity", "()F", "opacity"))))
                .add(
                        "com/live2d/graphics/splineCurve/CSplineCurvePoint",
                        emit(
                                "com/live2d/graphics/splineCurve/CSplineCurvePoint",
                                null,
                                null,
                                f(
                                        "p:Lcom/live2d/graphics3d/type/GVector2;",
                                        "s:Lcom/live2d/graphics3d/type/GVector2;",
                                        "e:Lcom/live2d/graphics3d/type/GVector2;"),
                                f(),
                                m(
                                        g("getPoint", "()Lcom/live2d/graphics3d/type/GVector2;", "p"),
                                        g("getStartVelocity", "()Lcom/live2d/graphics3d/type/GVector2;", "s"),
                                        g("getEndVelocity", "()Lcom/live2d/graphics3d/type/GVector2;", "e"))))
                .add(
                        "com/live2d/graphics3d/type/GVector2",
                        emit(
                                "com/live2d/graphics3d/type/GVector2",
                                null,
                                null,
                                f("x:F", "y:F"),
                                f(),
                                m(g("getX", "()F", "x"), g("getY", "()F", "y"))))
                .add(
                        "com/live2d/type/CArrayList",
                        emit("com/live2d/type/CArrayList", "java/util/ArrayList", null, f(), f(), m()))
                .add(
                        N + "view/ay",
                        emit(
                                N + "view/ay",
                                null,
                                null,
                                f("a:Z", "b:Z"),
                                f(),
                                m(g("a", "()Z", "a"), g("b", "()Z", "b"))));
    }

    private static Object make(Loader loader, String name) {
        try {
            return loader.of(name).getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static void set(Object target, String field, Object value) {
        try {
            var f = target.getClass().getField(field);
            if (f.getType() == boolean.class && value instanceof Boolean b) f.setBoolean(target, b);
            else if (f.getType() == int.class && value instanceof Integer i) f.setInt(target, i);
            else if (f.getType() == long.class && value instanceof Long l) f.setLong(target, l);
            else if (f.getType() == float.class && value instanceof Float x) f.setFloat(target, x);
            else f.set(target, value);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static Object field(Object target, String name) {
        try {
            return target.getClass().getField(name).get(target);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /** A fully consistent 5.3.03 host world whose update inputs never drift. */
    private static final class World {
        final Object updater, view, doc, model, ax, source, paramSet, lastUpdated;
        final Object meshForm, drawable, appSetting, formAnimation;
        final List<Object> currentParams = new ArrayList<>(), updatedParams = new ArrayList<>();

        World(Loader loader) {
            updater = make(loader, N + "view/ay");
            view = make(loader, N + "view/context/CEViewContext_ModelingView");
            doc = make(loader, N + "doc/modeling/CModelingDocument");
            set(doc, "lastModified", 42L);
            set(view, "doc", doc);
            Object develop = make(loader, N + "view/context/bS$b");
            set(view, "develop", develop);
            Object appear = make(loader, N + "view/context/bS$a");
            set(appear, "d", 0.5f);
            set(view, "appear", appear);
            Object editMode = make(loader, N + "doc/modeling/CModelingEditMode_Main");
            set(view, "editMode", editMode);
            set(view, "viewMode", make(loader, N + "view/context/CEViewContext_ModelingView$c"));
            appSetting = make(loader, N + "setting/AppSetting");
            set(appSetting, "draw", make(loader, N + "setting/AppSetting$DrawSetting"));
            Object gui = make(loader, N + "setting/AppSetting$GuiSetting");
            set(gui, "warn", make(loader, N + "setting/AppSetting$Warning"));
            set(appSetting, "gui", gui);
            set(appSetting, "canvas", make(loader, N + "setting/AppSetting$CanvasSetting"));
            set(appSetting, "developer", make(loader, N + "setting/AppSetting$DeveloperSetting"));
            try {
                loader.of(N + "setting/AppSetting").getField("INSTANCE").set(null, appSetting);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
            try {
                formAnimation = loader.of(N + "doc/animation/formAnimation/t")
                        .getField("a")
                        .get(null);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
            source = make(loader, N + "doc/model/CModelSource");
            paramSet = make(loader, N + "doc/model/param/CParameterSet");
            lastUpdated = make(loader, N + "doc/model/param/CParameterSet");
            for (int i = 0; i < 3; i++) {
                Object id = make(loader, N + "doc/model/id/CParameterId");
                Object current = make(loader, N + "doc/model/param/CParameter");
                set(current, "value", (float) i);
                set(current, "id", id);
                currentParams.add(current);
                Object updated = make(loader, N + "doc/model/param/CParameter");
                set(updated, "value", (float) i);
                set(updated, "id", id);
                updatedParams.add(updated);
            }
            set(paramSet, "params", currentParams);
            set(paramSet, "version", 7);
            set(lastUpdated, "params", updatedParams);
            set(lastUpdated, "version", 7);
            meshForm = make(loader, N + "doc/model/drawable/artMesh/CArtMeshForm");
            set(meshForm, "positions", new float[] {1f, 2f, 3f, 4f});
            drawable = make(loader, N + "doc/model/drawable/ACDrawable");
            set(drawable, "form", meshForm);
            set(drawable, "order", 5);
            model = make(loader, N + "doc/model/CModel");
            set(model, "cur", paramSet);
            set(model, "last", lastUpdated);
            set(model, "source", source);
            set(model, "drawables", List.of(drawable));
            ax = make(loader, N + "doc/model/ax");
            set(ax, "g", view);
            set(ax, "h", editMode);
            set(ax, "i", List.of());
            set(ax, "l", new ArrayList<>());
            set(ax, "m", Integer.valueOf(3));
            set(ax, "n", new ArrayList<>());
        }

        Object[] args() {
            return new Object[] {updater, view, model, Boolean.FALSE, ax, Boolean.FALSE, null, Boolean.FALSE};
        }
    }

    @SuppressWarnings("unchecked")
    private static Predicate<Object[]> predicate() {
        return (Predicate<Object[]>) System.getProperties().get(ModelUpdateSkipBridge.CALLBACK_PROPERTY);
    }

    @SuppressWarnings("unchecked")
    private static Consumer<Object> after() {
        return (Consumer<Object>) System.getProperties().get(ModelUpdateSkipBridge.AFTER_PROPERTY);
    }

    private static void withProperties(String... pairs) {
        PropertiesBackup.restore();
        for (int i = 0; i < pairs.length; i += 2) {
            System.setProperty(pairs[i], pairs[i + 1]);
        }
        ModelUpdateSkipBridge.refreshFlags();
    }

    private static final class PropertiesBackup {
        private static final Map<String, Object> saved = new HashMap<>();

        static void restore() {
            for (String key : List.of(
                    ModelUpdateSkipBridge.ENABLE_PROPERTY,
                    ModelUpdateSkipBridge.PROBE_PROPERTY,
                    ModelUpdateSkipBridge.RESULT_PROPERTY,
                    ModelUpdateSkipBridge.TIMING_PROPERTY)) {
                if (!saved.containsKey(key)) {
                    saved.put(key, System.getProperties().get(key));
                }
            }
        }

        static void revert() {
            for (var entry : saved.entrySet()) {
                if (entry.getValue() == null) System.getProperties().remove(entry.getKey());
                else System.getProperties().put(entry.getKey(), entry.getValue());
            }
            ModelUpdateSkipBridge.refreshFlags();
        }
    }

    @Test
    void installingTheBridgeDoesNotInitializeHostSettings() throws Exception {
        final Loader loader = host();
        try (var bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            assertTrue(loader.initializedSingletons.isEmpty(), () -> loader.initializedSingletons.toString());
        }
    }

    @Test
    void mutableSelectionMustNotMutateTheCompletedBaseline() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        List<Object> selection = new ArrayList<>();
        set(world.ax, "i", selection);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                assertTrue(predicate().test(world.args()));
                selection.add(new Object());
                assertFalse(predicate().test(world.args()), "in-place selection change needs a full update");
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void failedNativeUpdateCannotReuseAnOlderCompletedBaseline() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                set(world.doc, "lastModified", 43L);
                assertFalse(predicate().test(world.args()));
                // Native update throws: no successful-return callback, then the authoring state rolls back.
                set(world.doc, "lastModified", 42L);
                assertFalse(predicate().test(world.args()), "interrupted update invalidates its old geometry baseline");
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void sourceReplacementAndReenableInvalidateTheGeometryBaseline() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                assertTrue(predicate().test(world.args()));
                set(world.model, "source", make(loader, N + "doc/model/CModelSource"));
                assertFalse(predicate().test(world.args()), "same model with a new source needs full evaluation");
                after().accept(world.model);
                assertTrue(predicate().test(world.args()));
                System.setProperty(ModelUpdateSkipBridge.ENABLE_PROPERTY, "false");
                ModelUpdateSkipBridge.refreshFlags();
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                System.setProperty(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
                ModelUpdateSkipBridge.refreshFlags();
                assertFalse(predicate().test(world.args()), "reenabling cannot reuse a baseline from before disable");
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void installsAndSkipsUnchangedFrame() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                assertNotNull(predicate());
                assertNotNull(after());
                assertNotNull(System.getProperties().get(ModelUpdateSkipBridge.STATS_PROPERTY));
                assertFalse(predicate().test(world.args()), "no completed baseline");
                after().accept(world.model);
                assertTrue(predicate().test(world.args()), "unchanged inputs");
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void everyDriftForcesFullUpdate() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                assertTrue(predicate().test(world.args()), "baseline");

                set(world.currentParams.get(0), "value", 9f);
                assertFalse(predicate().test(world.args()), "parameter value drift");
                set(world.currentParams.get(0), "value", 0f);
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                assertTrue(predicate().test(world.args()));

                Object foreignId = make(loader, N + "doc/model/id/CParameterId");
                set(world.currentParams.get(0), "id", foreignId);
                assertFalse(predicate().test(world.args()), "parameter identity drift");
                set(world.currentParams.get(0), "id", field(world.updatedParams.get(0), "id"));

                set(world.doc, "lastModified", 43L);
                assertFalse(predicate().test(world.args()), "document generation drift");
                set(world.doc, "lastModified", 42L);

                set(world.view, "z3", true);
                assertFalse(predicate().test(world.args()), "recording");
                set(world.view, "z3", false);

                set(world.source, "editing", true);
                assertFalse(predicate().test(world.args()), "model editing");
                set(world.source, "editing", false);

                set(field(world.view, "editMode"), "editing", true);
                assertFalse(predicate().test(world.args()), "interactive editMode editing (e.g. warp deformer drag)");
                after().accept(world.model);
                set(field(world.view, "editMode"), "editing", false);
                assertFalse(predicate().test(world.args()), "first frame after editMode drag ends must not skip");
                after().accept(world.model);
                assertTrue(predicate().test(world.args()), "idle after post-drag baseline skips again");

                set(world.ax, "a", true);
                assertFalse(predicate().test(world.args()), "mesh-edit context");
                set(world.ax, "a", false);

                set(world.ax, "i", List.of(new Object()));
                assertFalse(predicate().test(world.args()), "selection drift");
                set(world.ax, "i", List.of());

                set(field(world.view, "develop"), "h", true);
                assertFalse(predicate().test(world.args()), "develop setting h");
                set(field(world.view, "develop"), "h", false);

                set(world.formAnimation, "z", true);
                assertFalse(predicate().test(world.args()), "form animation gate");
                set(world.formAnimation, "z", false);

                Object[] movie = world.args();
                movie[6] = new Object();
                assertFalse(predicate().test(movie), "context param present");

                Object[] conflict = world.args();
                conflict[7] = Boolean.TRUE;
                assertFalse(predicate().test(conflict), "conflict polygon");

                Object[] animated = world.args();
                animated[3] = Boolean.TRUE;
                assertFalse(predicate().test(animated), "animation arg");

                Object[] formArg = world.args();
                formArg[5] = Boolean.TRUE;
                assertFalse(predicate().test(formArg), "form-animation arg");

                set(world.ax, "l", new ArrayList<>(List.of(new Object())));
                assertFalse(predicate().test(world.args()), "pre-populated alias stack");
                set(world.ax, "l", new ArrayList<>());

                set(world.ax, "m", Integer.valueOf(4));
                assertFalse(predicate().test(world.args()), "render hash drift");
                set(world.ax, "m", Integer.valueOf(3));

                set(field(world.appSetting, "draw"), "a", true);
                assertFalse(predicate().test(world.args()), "optimize-artmesh setting drift");
                set(field(world.appSetting, "draw"), "a", false);

                set(world.updater, "a", true);
                assertFalse(predicate().test(world.args()), "updater flag drift");
                set(world.updater, "a", false);

                Object[] missingView = world.args();
                missingView[1] = make(loader, N + "view/context/CEViewContext");
                assertFalse(predicate().test(missingView), "non-modeling context");

                assertFalse(predicate().test(world.args()), "interrupted calls require a fresh baseline");
                after().accept(world.model);
                assertTrue(predicate().test(world.args()), "all restored");
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void failClosedOnMalformedOrAlienArguments() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                assertFalse(predicate().test(null));
                assertFalse(predicate().test(new Object[] {world.updater}));
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                assertTrue(predicate().test(world.args()));
                Object[] alien = world.args();
                alien[4] = "not an update context";
                assertFalse(predicate().test(alien));
                assertTrue(bridge.snapshot().get("failures") > 0);
                assertFalse(predicate().test(world.args()), "failure invalidates the baseline");
                after().accept(world.model);
                assertTrue(predicate().test(world.args()), "successful full update restores reuse");
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void probeModeRunsNativeAndDiffsDigests() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true", ModelUpdateSkipBridge.PROBE_PROPERTY, "true");
            try {
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                assertFalse(predicate().test(world.args()), "probe never skips");
                after().accept(world.model);
                assertEquals(0L, (long) bridge.snapshot().get("probeMismatch"));
                assertTrue(bridge.snapshot().get("digestNanos") > 0, "digests were measured");
                assertFalse(predicate().test(world.args()), "decided skip runs native in probe");
                set(world.meshForm, "positions", new float[] {9f, 9f, 9f, 9f});
                after().accept(world.model);
                assertEquals(
                        1L,
                        (long) bridge.snapshot().get("probeMismatch"),
                        "geometry changed between decision and completion");
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void probeDigestFailureCountsMismatchAndWritesReport() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        final Path report = Files.createTempFile("mus-probe", ".jsonl");
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(
                    ModelUpdateSkipBridge.ENABLE_PROPERTY,
                    "true",
                    ModelUpdateSkipBridge.PROBE_PROPERTY,
                    "true",
                    ModelUpdateSkipBridge.RESULT_PROPERTY,
                    report.toString());
            try {
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                set(world.drawable, "form", null);
                assertFalse(predicate().test(world.args()), "null form digests as an absent-value marker");
                after().accept(world.model);
                set(world.model, "drawables", java.util.Arrays.asList((Object) null));
                assertFalse(predicate().test(world.args()), "undigestable frame runs native");
                assertEquals(1L, (long) bridge.snapshot().get("probeMismatch"));
                assertEquals(
                        0L,
                        (long) bridge.snapshot().get("failures"),
                        "digest errors are mismatches, not generic failures");
                final String json = Files.readString(report);
                assertTrue(json.contains("\"error\""), "report records the failure");
                assertTrue(json.contains("null drawable"), "report names the cause");
            } finally {
                PropertiesBackup.revert();
                Files.deleteIfExists(report);
            }
        }
    }

    @Test
    void disabledAndClosedSlotsNeverSkip() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            System.setProperty(ModelUpdateSkipBridge.ENABLE_PROPERTY, "false");
            assertFalse(predicate().test(world.args()), "enable property false");
            bridge.close();
            assertNull(System.getProperties().get(ModelUpdateSkipBridge.CALLBACK_PROPERTY));
            assertNull(System.getProperties().get(ModelUpdateSkipBridge.AFTER_PROPERTY));
            assertNull(System.getProperties().get(ModelUpdateSkipBridge.STATS_PROPERTY));
        }
    }

    @Test
    void installRefusesOccupiedSlotsAndReinstallsAfterClose() throws Exception {
        Loader loader = host();
        ModelUpdateSkipBridge first = new ModelUpdateSkipBridge(T5303, loader);
        ModelUpdateSkipBridge second = new ModelUpdateSkipBridge(T5303, loader);
        first.install();
        assertThrows(IllegalStateException.class, second::install);
        assertThrows(IllegalStateException.class, first::install);
        first.close();
        second.install();
        second.close();
        assertNull(System.getProperties().get(ModelUpdateSkipBridge.CALLBACK_PROPERTY));
        first.close();
    }

    @Test
    void countersTrackCallsSkipsFulls() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                predicate().test(world.args());
                after().accept(world.model);
                predicate().test(world.args());
                predicate().test(world.args());
                Map<String, Long> stats = bridge.snapshot();
                assertEquals(3L, (long) stats.get("calls"));
                assertEquals(2L, (long) stats.get("skipped"));
                assertEquals(1L, (long) stats.get("full"));
                assertEquals(0L, (long) stats.get("predicateNanos"));
                assertEquals(0L, (long) stats.get("predicateMaxNanos"));
                assertEquals(2L, (long) stats.get("decidedSkip"));
                assertEquals(0L, (long) stats.get("readFrameSamples"));
                assertEquals(0L, (long) stats.get("decisionSamples"));
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void diagnosticsExposeBlockerAndSeparateHotPathCosts() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(
                    ModelUpdateSkipBridge.ENABLE_PROPERTY, "true", ModelUpdateSkipBridge.TIMING_PROPERTY, "true");
            try {
                predicate().test(world.args());
                after().accept(world.model);
                set(world.currentParams.get(0), "value", 9f);
                assertFalse(predicate().test(world.args()));
                Map<String, Long> stats = bridge.snapshot();
                assertEquals(1L, (long) stats.get("reject.PARAMETERS_CHANGED"));
                assertTrue(stats.get("predicateNanos") > 0L);
                assertTrue(stats.get("readFrameNanos") > 0L);
                assertTrue(stats.get("decisionNanos") > 0L);
                assertTrue(stats.containsKey("readFrameMaxNanos"));
                assertTrue(stats.containsKey("decisionMaxNanos"));
                assertEquals(3L, (long) stats.get("parameterCount"));
                assertEquals(2L, (long) stats.get("readFrameSamples"));
                assertEquals(2L, (long) stats.get("decisionSamples"));
                assertEquals(1L, (long) stats.get("reject.NO_BASELINE"));
                assertEquals(0L, (long) stats.get("decidedSkip"));
                System.setProperty(ModelUpdateSkipBridge.TIMING_PROPERTY, "false");
                ModelUpdateSkipBridge.refreshFlags();
                assertFalse(predicate().test(world.args()));
                Map<String, Long> untimed = bridge.snapshot();
                assertEquals(1L, (long) untimed.get("reject.PARAMETERS_CHANGED"));
                assertEquals(2L, (long) untimed.get("reject.NO_BASELINE"));
                assertEquals(stats.get("readFrameSamples"), untimed.get("readFrameSamples"));
                assertEquals(stats.get("decisionSamples"), untimed.get("decisionSamples"));
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void crossThreadInvocationForcesFullUpdateAndInvalidatesBaseline() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                // Main thread establishes baseline and confirms skip
                assertFalse(predicate().test(world.args()), "first frame needs baseline");
                after().accept(world.model);
                assertTrue(predicate().test(world.args()), "same thread unchanged frame skips");

                // Background thread invokes shouldSkip: must return false (force native full update)
                java.util.concurrent.atomic.AtomicBoolean backgroundResult =
                        new java.util.concurrent.atomic.AtomicBoolean(true);
                Thread background = new Thread(() -> {
                    backgroundResult.set(predicate().test(world.args()));
                });
                background.start();
                background.join();

                assertFalse(backgroundResult.get(), "cross-thread invocation must force full update (return false)");

                // Main thread calls again: baseline was invalidated by the thread switch, so it cannot skip
                assertFalse(predicate().test(world.args()), "thread switch must invalidate old thread baseline");
                after().accept(world.model);

                // Subsequent cycle on main thread establishes fresh baseline and resumes skip
                assertFalse(predicate().test(world.args()), "evaluating with fresh baseline setup");
                after().accept(world.model);
                assertTrue(predicate().test(world.args()), "new baseline established on main thread allows skip");
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void highlightDeformerChildToggleForcesUpdateWithoutAppearanceAuxSettings() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        ModelUpdateSkipTarget pre53Target = new ModelUpdateSkipTarget(
                T5303.digest(),
                "5.2.03",
                T5303.owner(),
                T5303.methodDescriptor(),
                T5303.updateContext(),
                T5303.developSetting(),
                T5303.appearanceSetting(),
                T5303.conflictPolygonFlag(),
                T5303.extendedUpdateContext(),
                false,
                T5303.hasExternalApp());
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(pre53Target, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                assertFalse(predicate().test(world.args()), "initial frame must establish baseline");
                after().accept(world.model);
                assertTrue(predicate().test(world.args()), "unchanged frame skips");

                set(field(world.appSetting, "developer"), "x", true);
                assertFalse(
                        predicate().test(world.args()),
                        "highlightDeformerChild toggle must force update immediately on pre-5.3 targets");
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void externalMutationVersionBumpForcesUpdateAndResumesSkip() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                assertFalse(predicate().test(world.args()), "initial frame establishes baseline");
                after().accept(world.model);
                assertTrue(predicate().test(world.args()), "unchanged frame skips");

                final var mutationSlot = (java.util.concurrent.atomic.AtomicLong)
                        System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY);
                assertNotNull(mutationSlot, "mutation version slot must be published while installed");
                mutationSlot.incrementAndGet();

                assertFalse(predicate().test(world.args()), "color chooser mutation forces native update");
                after().accept(world.model);
                assertTrue(predicate().test(world.args()), "unchanged frame resumes skipping after update");
            } finally {
                PropertiesBackup.revert();
            }
        }
        assertNull(
                System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY),
                "close must clear mutation version slot");
    }

    @Test
    void disabledFastPathIsLockFreeAndCachedFlagsRequireRefresh() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "false");
            try {
                // Disabled fast path returns false without incrementing active calls.
                assertFalse(predicate().test(world.args()));
                assertEquals(0L, (long) bridge.snapshot().get("calls"));

                // Mutating ENABLE_PROPERTY without refreshFlags keeps cached disabled state.
                System.setProperty(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
                assertFalse(predicate().test(world.args()));
                assertEquals(0L, (long) bridge.snapshot().get("calls"));

                // Refreshing flags activates evaluation.
                ModelUpdateSkipBridge.refreshFlags();
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                assertTrue(predicate().test(world.args()));
                assertEquals(2L, (long) bridge.snapshot().get("calls"));
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void concurrentInvalidatePreventsStaleBaselinePromotion() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                // Establish a baseline, then invalidate between shouldSkip and updateCompleted.
                assertFalse(predicate().test(world.args()));
                bridge.invalidate();
                after().accept(world.model);
                assertFalse(
                        predicate().test(world.args()),
                        "updateCompleted after concurrent invalidate must not promote stale baseline");

                // Concurrent invalidation stress loop must never throw or corrupt state.
                final java.util.concurrent.atomic.AtomicBoolean running =
                        new java.util.concurrent.atomic.AtomicBoolean(true);
                final java.util.concurrent.atomic.AtomicReference<Throwable> workerError =
                        new java.util.concurrent.atomic.AtomicReference<>();
                final Thread invalidator = new Thread(() -> {
                    try {
                        while (running.get()) {
                            bridge.invalidate();
                        }
                    } catch (Throwable failure) {
                        workerError.set(failure);
                    }
                });
                invalidator.start();
                try {
                    for (int i = 0; i < 500; i++) {
                        if (!predicate().test(world.args())) {
                            after().accept(world.model);
                        }
                    }
                } finally {
                    running.set(false);
                    invalidator.join(5_000L);
                }
                assertNull(workerError.get());
                assertEquals(0L, (long) bridge.snapshot().get("failures"));
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void externalMutationVersionSlotIsRefcountedAndPreservesPreInstalledSlot() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        final java.util.concurrent.atomic.AtomicLong shared = ExternalMutationVersion.acquire();
        try {
            try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
                bridge.install();
                assertSame(
                        shared,
                        System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY),
                        "ModelUpdateSkipBridge must share an already-acquired MUTATION_VERSION_PROPERTY slot");
                withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
                try {
                    assertFalse(predicate().test(world.args()));
                    after().accept(world.model);
                    assertTrue(predicate().test(world.args()));

                    ExternalMutationVersion.bump();
                    assertFalse(predicate().test(world.args()), "shared bump must invalidate ModelUpdateSkipBridge");
                    after().accept(world.model);
                    assertTrue(predicate().test(world.args()));
                } finally {
                    PropertiesBackup.revert();
                }
            }
            assertSame(
                    shared,
                    System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY),
                    "closing ModelUpdateSkipBridge must keep shared slot alive while another holder remains");
        } finally {
            ExternalMutationVersion.release();
        }
        assertNull(
                System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY),
                "releasing last holder must clear owned mutation version slot");

        final java.util.concurrent.atomic.AtomicLong preInstalled = new java.util.concurrent.atomic.AtomicLong(5L);
        System.getProperties().put(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY, preInstalled);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            assertSame(preInstalled, System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY));
        } finally {
            assertSame(
                    preInstalled,
                    System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY),
                    "closing ModelUpdateSkipBridge must not remove a pre-installed custom slot");
            System.getProperties().remove(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY, preInstalled);
        }
    }

    @Test
    void projectCloseClearsRetainedFrameSourceAndParameterListsForGarbageCollection() throws Exception {
        Loader loader = host();
        try (ProjectFileLifecycleCoordinator lifecycle = new ProjectFileLifecycleCoordinator();
                ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader, lifecycle)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                World world = new World(loader);
                final WeakReference<Object> modelRef = new WeakReference<>(world.model);
                final WeakReference<Object> docRef = new WeakReference<>(world.doc);
                final WeakReference<Object> sourceRef = new WeakReference<>(world.source);
                final WeakReference<Object> paramSetRef = new WeakReference<>(world.paramSet);
                final WeakReference<Object> currentParamsRef = new WeakReference<>(world.currentParams);
                final WeakReference<Object> updatedParamsRef = new WeakReference<>(world.updatedParams);

                assertFalse(predicate().test(world.args()), "first frame establishes baseline");
                after().accept(world.model);
                assertTrue(predicate().test(world.args()), "unchanged frame skips while document is open");

                // Non-CLOSE operations (e.g. SAVE) must not evict baseline.
                fireProjectLifecycle(lifecycle, ProjectFileOperationType.SAVE, true);
                assertTrue(predicate().test(world.args()), "SAVE must not invalidate active baseline");

                // Rejected CLOSE must not evict baseline.
                fireProjectLifecycle(lifecycle, ProjectFileOperationType.CLOSE, false);
                assertTrue(predicate().test(world.args()), "rejected CLOSE must not invalidate active baseline");

                // Drop test strong references and fire successful CLOSE without closing the bridge.
                world = null;
                fireProjectLifecycle(lifecycle, ProjectFileOperationType.CLOSE, true);

                assertCollected(modelRef, "CModel must be collectible after document CLOSE");
                assertCollected(docRef, "CModelingDocument must be collectible after document CLOSE");
                assertCollected(sourceRef, "CModelSource must be collectible after document CLOSE");
                assertCollected(paramSetRef, "CParameterSet must be collectible after document CLOSE");
                assertCollected(currentParamsRef, "current parameter list must be collectible after document CLOSE");
                assertCollected(
                        updatedParamsRef, "last-updated parameter list must be collectible after document CLOSE");
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void attachProjectFileLifecycleWorksAfterInstallAndCloseUnregistersListener() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        try (ProjectFileLifecycleCoordinator lifecycle = new ProjectFileLifecycleCoordinator();
                ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            bridge.attachProjectFileLifecycle(null);
            bridge.attachProjectFileLifecycle(lifecycle);
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                assertTrue(predicate().test(world.args()));

                fireProjectLifecycle(lifecycle, ProjectFileOperationType.CLOSE, true);
                assertFalse(
                        predicate().test(world.args()),
                        "CLOSE fired via post-install attached lifecycle must invalidate baseline");
                after().accept(world.model);
                assertTrue(predicate().test(world.args()));

                // Close bridge and verify subsequent CLOSE events no longer invoke listener.
                bridge.close();
                final long mutationVersionBeforeClose = ExternalMutationVersion.read();
                fireProjectLifecycle(lifecycle, ProjectFileOperationType.CLOSE, true);
                assertEquals(
                        mutationVersionBeforeClose,
                        ExternalMutationVersion.read(),
                        "unregistered bridge listener must not bump mutation version after bridge.close()");
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void projectCloseBetweenShouldSkipAndUpdateCompletedPreventsBaselineResurrection() throws Exception {
        Loader loader = host();
        try (ProjectFileLifecycleCoordinator lifecycle = new ProjectFileLifecycleCoordinator();
                ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader, lifecycle)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                World world = new World(loader);
                final WeakReference<Object> modelRef = new WeakReference<>(world.model);
                final WeakReference<Object> sourceRef = new WeakReference<>(world.source);
                final WeakReference<Object> paramSetRef = new WeakReference<>(world.paramSet);

                assertFalse(predicate().test(world.args()));
                fireProjectLifecycle(lifecycle, ProjectFileOperationType.CLOSE, true);
                after().accept(world.model);

                world = null;
                assertCollected(modelRef, "in-flight updateCompleted after CLOSE must not resurrect model");
                assertCollected(sourceRef, "in-flight updateCompleted after CLOSE must not resurrect source");
                assertCollected(paramSetRef, "in-flight updateCompleted after CLOSE must not resurrect parameterSet");
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void invalidateAndRuntimeDisableClearParameterListsWithoutClosingBridge() throws Exception {
        Loader loader = host();
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                // 1. invalidate() releases model, source, parameter sets, and parameter lists without close().
                World firstWorld = new World(loader);
                final WeakReference<Object> firstModelRef = new WeakReference<>(firstWorld.model);
                final WeakReference<Object> firstCurrentParamsRef = new WeakReference<>(firstWorld.currentParams);
                final WeakReference<Object> firstUpdatedParamsRef = new WeakReference<>(firstWorld.updatedParams);

                assertFalse(predicate().test(firstWorld.args()));
                after().accept(firstWorld.model);
                assertTrue(predicate().test(firstWorld.args()));

                firstWorld = null;
                bridge.invalidate();

                assertCollected(firstModelRef, "invalidate() must release model without close()");
                assertCollected(firstCurrentParamsRef, "invalidate() must clear currentParams.list without close()");
                assertCollected(
                        firstUpdatedParamsRef, "invalidate() must clear lastUpdatedParams.list without close()");

                // 2. Disabling at runtime releases all retained state and parameter lists on next check.
                World secondWorld = new World(loader);
                final WeakReference<Object> secondModelRef = new WeakReference<>(secondWorld.model);
                final WeakReference<Object> secondCurrentParamsRef = new WeakReference<>(secondWorld.currentParams);
                final WeakReference<Object> secondUpdatedParamsRef = new WeakReference<>(secondWorld.updatedParams);

                assertFalse(predicate().test(secondWorld.args()));
                after().accept(secondWorld.model);
                assertTrue(predicate().test(secondWorld.args()));

                System.setProperty(ModelUpdateSkipBridge.ENABLE_PROPERTY, "false");
                ModelUpdateSkipBridge.refreshFlags();
                assertFalse(predicate().test(secondWorld.args()));

                secondWorld = null;
                assertCollected(secondModelRef, "runtime disable must release model without close()");
                assertCollected(
                        secondCurrentParamsRef, "runtime disable must clear currentParams.list without close()");
                assertCollected(
                        secondUpdatedParamsRef, "runtime disable must clear lastUpdatedParams.list without close()");
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void activeFramesShortCircuitBeforeReadingAppSettingAndRecoverImmediately() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        var appSettingInstanceField = loader.of(N + "setting/AppSetting").getField("INSTANCE");
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(
                    ModelUpdateSkipBridge.ENABLE_PROPERTY, "true", ModelUpdateSkipBridge.TIMING_PROPERTY, "true");
            try {
                // Verify each self-disqualifying active condition short-circuits before AppSetting,
                // records the expected reject counter on transition from a valid baseline,
                // records NO_BASELINE on subsequent active frames without promoting pendingFrame,
                // maintains predicateNanos/predicateMaxNanos, and recovers immediately when inactive.
                record ActiveCase(
                        String name,
                        String expectedRejectKey,
                        Runnable activate,
                        Runnable deactivate,
                        java.util.function.Supplier<Object[]> argsSupplier) {}

                Object editMode = field(world.view, "editMode");
                Object develop = field(world.view, "develop");
                List<ActiveCase> cases = List.of(
                        new ActiveCase(
                                "modelEditing",
                                "reject.TEMPORAL_MODE_ACTIVE",
                                () -> set(world.source, "editing", true),
                                () -> set(world.source, "editing", false),
                                world::args),
                        new ActiveCase(
                                "editModeEditing",
                                "reject.TEMPORAL_MODE_ACTIVE",
                                () -> set(editMode, "editing", true),
                                () -> set(editMode, "editing", false),
                                world::args),
                        new ActiveCase(
                                "randomPoseAnimation",
                                "reject.TEMPORAL_MODE_ACTIVE",
                                () -> set(world.view, "z1", true),
                                () -> set(world.view, "z1", false),
                                world::args),
                        new ActiveCase(
                                "externalAppAnimation",
                                "reject.TEMPORAL_MODE_ACTIVE",
                                () -> set(world.view, "z2", true),
                                () -> set(world.view, "z2", false),
                                world::args),
                        new ActiveCase(
                                "recording",
                                "reject.TEMPORAL_MODE_ACTIVE",
                                () -> set(world.view, "z3", true),
                                () -> set(world.view, "z3", false),
                                world::args),
                        new ActiveCase(
                                "formAnimationGate",
                                "reject.TEMPORAL_MODE_ACTIVE",
                                () -> set(world.formAnimation, "z", true),
                                () -> set(world.formAnimation, "z", false),
                                world::args),
                        new ActiveCase(
                                "developSettingH",
                                "reject.TEMPORAL_MODE_ACTIVE",
                                () -> set(develop, "h", true),
                                () -> set(develop, "h", false),
                                world::args),
                        new ActiveCase(
                                "developSettingK",
                                "reject.TEMPORAL_MODE_ACTIVE",
                                () -> set(develop, "k", true),
                                () -> set(develop, "k", false),
                                world::args),
                        new ActiveCase(
                                "updateContextA",
                                "reject.SELECTION_MODE_ACTIVE",
                                () -> set(world.ax, "a", true),
                                () -> set(world.ax, "a", false),
                                world::args),
                        new ActiveCase(
                                "contextParamPresent", "reject.CONTEXT_PARAM_PRESENT", () -> {}, () -> {}, () -> {
                                    Object[] args = world.args();
                                    args[6] = new Object();
                                    return args;
                                }),
                        new ActiveCase(
                                "mutableAliasStack",
                                "reject.MUTABLE_STACKS",
                                () -> set(world.ax, "l", new ArrayList<>(List.of(new Object()))),
                                () -> set(world.ax, "l", new ArrayList<>()),
                                world::args),
                        new ActiveCase(
                                "mutableRenderCodes",
                                "reject.MUTABLE_STACKS",
                                () -> set(world.ax, "n", new ArrayList<>(List.of(new Object()))),
                                () -> set(world.ax, "n", new ArrayList<>()),
                                world::args));

                // Establish initial baseline.
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                assertTrue(predicate().test(world.args()));

                for (ActiveCase activeCase : cases) {
                    Map<String, Long> before = bridge.snapshot();
                    long beforeReadSamples = before.get("readFrameSamples");
                    long beforeDecisionSamples = before.get("decisionSamples");
                    long beforeReject = before.get(activeCase.expectedRejectKey());
                    long beforeNoBaseline = before.get("reject.NO_BASELINE");
                    long beforePredicateNanos = before.get("predicateNanos");

                    // Poison AppSetting.INSTANCE so reaching readFrame's AppSetting reads would fail.
                    appSettingInstanceField.set(null, null);
                    activeCase.activate().run();
                    try {
                        // First active frame transitions from valid baseline -> specific blocker reject.
                        assertFalse(
                                predicate().test(activeCase.argsSupplier().get()),
                                activeCase.name() + ": active frame must not skip");
                        after().accept(world.model);

                        Map<String, Long> afterFirst = bridge.snapshot();
                        assertEquals(
                                0L,
                                (long) afterFirst.get("failures"),
                                activeCase.name() + ": short-circuit must not dereference AppSetting");
                        assertEquals(
                                beforeReadSamples,
                                (long) afterFirst.get("readFrameSamples"),
                                activeCase.name() + ": short-circuit must bypass full readFrame");
                        assertEquals(
                                beforeDecisionSamples,
                                (long) afterFirst.get("decisionSamples"),
                                activeCase.name() + ": short-circuit must bypass UnchangedFramePredicate.check");
                        assertEquals(
                                beforeReject + 1L,
                                (long) afterFirst.get(activeCase.expectedRejectKey()),
                                activeCase.name() + ": must record expected reject reason when baseline existed");
                        assertTrue(
                                afterFirst.get("predicateNanos") > beforePredicateNanos,
                                activeCase.name() + ": timing must still record predicateNanos on short-circuit");
                        assertTrue(
                                afterFirst.get("predicateMaxNanos") > 0L,
                                activeCase.name() + ": timing must still record predicateMaxNanos on short-circuit");

                        // Second active frame after updateCompleted: no invalid baseline was promoted -> NO_BASELINE.
                        assertFalse(
                                predicate().test(activeCase.argsSupplier().get()),
                                activeCase.name() + ": consecutive active frame must not skip");
                        after().accept(world.model);

                        Map<String, Long> afterSecond = bridge.snapshot();
                        assertEquals(0L, (long) afterSecond.get("failures"), activeCase.name());
                        assertEquals(beforeReadSamples, (long) afterSecond.get("readFrameSamples"), activeCase.name());
                        assertEquals(
                                beforeNoBaseline + 1L,
                                (long) afterSecond.get("reject.NO_BASELINE"),
                                activeCase.name() + ": active frame must not promote invalid baseline");
                    } finally {
                        activeCase.deactivate().run();
                        appSettingInstanceField.set(null, world.appSetting);
                    }

                    // Exiting active mode immediately re-establishes baseline on first idle frame and skips on next.
                    assertFalse(
                            predicate().test(world.args()),
                            activeCase.name() + ": first idle frame after active mode establishes baseline");
                    after().accept(world.model);
                    assertTrue(
                            predicate().test(world.args()),
                            activeCase.name() + ": second idle frame after active mode skips");
                }
            } finally {
                appSettingInstanceField.set(null, world.appSetting);
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void shortCircuitPreservesMalformedAndMissingRequiredStateSemantics() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        var appSettingInstanceField = loader.of(N + "setting/AppSetting").getField("INSTANCE");
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                // Malformed args without baseline still record MISSING_REQUIRED_STATE and reset parameterCount.
                appSettingInstanceField.set(null, null);
                assertFalse(predicate().test(null));
                assertFalse(predicate().test(new Object[] {world.updater}));
                Map<String, Long> malformedStats = bridge.snapshot();
                assertEquals(0L, (long) malformedStats.get("failures"));
                assertEquals(2L, (long) malformedStats.get("reject.MISSING_REQUIRED_STATE"));
                assertEquals(-1L, (long) malformedStats.get("parameterCount"));

                // Missing required references without baseline record NO_BASELINE without touching AppSetting.
                Object[] missingModel = world.args();
                missingModel[2] = null;
                assertFalse(predicate().test(missingModel));
                assertEquals(0L, (long) bridge.snapshot().get("failures"));
                assertEquals(1L, (long) bridge.snapshot().get("reject.NO_BASELINE"));

                // Establish a valid baseline, then verify missing required references record MISSING_REQUIRED_STATE.
                appSettingInstanceField.set(null, world.appSetting);
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                assertTrue(predicate().test(world.args()));

                appSettingInstanceField.set(null, null);
                Object[] missingUpdate = world.args();
                missingUpdate[4] = null;
                assertFalse(predicate().test(missingUpdate));
                Map<String, Long> missingWithBaseline = bridge.snapshot();
                assertEquals(0L, (long) missingWithBaseline.get("failures"));
                assertEquals(3L, (long) missingWithBaseline.get("reject.MISSING_REQUIRED_STATE"));
            } finally {
                appSettingInstanceField.set(null, world.appSetting);
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void steadyStateSkipWithLargeSelectionAvoidsCopyAndIteratorAndDetectsChanges() throws Exception {
        final class ObservableSelectionList extends java.util.AbstractList<Object> implements java.util.RandomAccess {
            private final ArrayList<Object> delegate;
            int toArrayCalls;
            int iteratorCalls;

            ObservableSelectionList(final int count) {
                this.delegate = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    delegate.add(new Object());
                }
            }

            void resetCounters() {
                toArrayCalls = 0;
                iteratorCalls = 0;
            }

            @Override
            public Object get(final int index) {
                return delegate.get(index);
            }

            @Override
            public int size() {
                return delegate.size();
            }

            @Override
            public Object set(final int index, final Object element) {
                return delegate.set(index, element);
            }

            @Override
            public boolean add(final Object element) {
                return delegate.add(element);
            }

            @Override
            public Object remove(final int index) {
                return delegate.remove(index);
            }

            @Override
            public Object[] toArray() {
                toArrayCalls++;
                return delegate.toArray();
            }

            @Override
            public <T> T[] toArray(final T[] a) {
                toArrayCalls++;
                return delegate.toArray(a);
            }

            @Override
            public java.util.Iterator<Object> iterator() {
                iteratorCalls++;
                return delegate.iterator();
            }

            @Override
            public java.util.ListIterator<Object> listIterator() {
                iteratorCalls++;
                return delegate.listIterator();
            }

            @Override
            public java.util.ListIterator<Object> listIterator(final int index) {
                iteratorCalls++;
                return delegate.listIterator(index);
            }
        }

        Loader loader = host();
        World world = new World(loader);
        ObservableSelectionList selection = new ObservableSelectionList(1200);
        set(world.ax, "i", selection);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                // First frame (no baseline) materializes detached snapshot.
                assertFalse(predicate().test(world.args()));
                assertTrue(selection.toArrayCalls > 0, "initial baseline frame must copy selection");
                after().accept(world.model);

                // Steady-state skipped frames must not copy selection or allocate iterators.
                selection.resetCounters();
                for (int i = 0; i < 10; i++) {
                    assertTrue(predicate().test(world.args()));
                }
                assertEquals(0, selection.toArrayCalls, "steady-state skip must not call toArray / List.copyOf");
                assertEquals(0, selection.iteratorCalls, "steady-state skip must not allocate iterators");

                // Replacing an element triggers SELECTION_CHANGED immediately and establishes new baseline.
                long beforeSelChanged = bridge.snapshot().get("reject.SELECTION_CHANGED");
                selection.set(777, new Object());
                assertFalse(predicate().test(world.args()), "element replacement must prevent skip");
                assertEquals(beforeSelChanged + 1L, (long) bridge.snapshot().get("reject.SELECTION_CHANGED"));
                after().accept(world.model);

                selection.resetCounters();
                assertTrue(predicate().test(world.args()));
                assertEquals(0, selection.toArrayCalls);
                assertEquals(0, selection.iteratorCalls);

                // Adding an element triggers SELECTION_CHANGED immediately.
                beforeSelChanged = bridge.snapshot().get("reject.SELECTION_CHANGED");
                selection.add(new Object());
                assertFalse(predicate().test(world.args()), "element addition must prevent skip");
                assertEquals(beforeSelChanged + 1L, (long) bridge.snapshot().get("reject.SELECTION_CHANGED"));
                after().accept(world.model);

                selection.resetCounters();
                assertTrue(predicate().test(world.args()));
                assertEquals(0, selection.toArrayCalls);
                assertEquals(0, selection.iteratorCalls);

                // Removing an element triggers SELECTION_CHANGED immediately.
                beforeSelChanged = bridge.snapshot().get("reject.SELECTION_CHANGED");
                selection.remove(selection.size() - 1);
                assertFalse(predicate().test(world.args()), "element removal must prevent skip");
                assertEquals(beforeSelChanged + 1L, (long) bridge.snapshot().get("reject.SELECTION_CHANGED"));
                after().accept(world.model);
                assertTrue(predicate().test(world.args()));

                // Null liveSelection returns MISSING_REQUIRED_STATE without failing.
                long beforeMissing = bridge.snapshot().get("reject.MISSING_REQUIRED_STATE");
                long beforeFailures = bridge.snapshot().get("failures");
                set(world.ax, "i", null);
                assertFalse(predicate().test(world.args()), "null liveSelection must not skip");
                assertEquals(beforeMissing + 1L, (long) bridge.snapshot().get("reject.MISSING_REQUIRED_STATE"));
                assertEquals(beforeFailures, (long) bridge.snapshot().get("failures"));

                // Re-establish valid baseline, then inject a null element into liveSelection.
                set(world.ax, "i", selection);
                after().accept(world.model);
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                assertTrue(predicate().test(world.args()));

                Object saved = selection.set(500, null);
                beforeFailures = bridge.snapshot().get("failures");
                assertFalse(
                        predicate().test(world.args()), "null element in liveSelection must conservatively not skip");
                assertEquals(
                        beforeFailures + 1L,
                        (long) bridge.snapshot().get("failures"),
                        "null element in liveSelection must fall back via failure path");

                // Removing null element recovers cleanly.
                selection.set(500, saved);
                after().accept(world.model);
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                assertTrue(predicate().test(world.args()));
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void nonSkipNoBaselineAndProbeFramesMaterializeDetachedSelectionCopy() throws Exception {
        // 1. No-baseline frame and non-skip frame must materialize detached copies.
        Loader loader = host();
        World world = new World(loader);
        ArrayList<Object> liveSelection = new ArrayList<>(List.of(new Object(), new Object()));
        set(world.ax, "i", liveSelection);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
            try {
                // No-baseline frame establishes baseline with detached copy.
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                // In-place mutation of host liveSelection must be detected on next frame.
                liveSelection.set(0, new Object());
                long beforeSelChanged = bridge.snapshot().get("reject.SELECTION_CHANGED");
                assertFalse(predicate().test(world.args()), "in-place mutation after no-baseline must not skip");
                assertEquals(beforeSelChanged + 1L, (long) bridge.snapshot().get("reject.SELECTION_CHANGED"));
                after().accept(world.model);
                assertTrue(predicate().test(world.args()));

                // Non-skip frame (document modified) establishes new baseline with detached copy.
                set(world.doc, "lastModified", 99L);
                assertFalse(predicate().test(world.args()));
                after().accept(world.model);
                liveSelection.add(new Object());
                beforeSelChanged = bridge.snapshot().get("reject.SELECTION_CHANGED");
                assertFalse(predicate().test(world.args()), "in-place mutation after non-skip frame must not skip");
                assertEquals(beforeSelChanged + 1L, (long) bridge.snapshot().get("reject.SELECTION_CHANGED"));
            } finally {
                PropertiesBackup.revert();
            }
        }

        // 2. Probe-mode frame (Decision.SKIP with probe=true) must also materialize detached copy.
        Loader probeLoader = host();
        World probeWorld = new World(probeLoader);
        ArrayList<Object> probeSelection = new ArrayList<>(List.of(new Object(), new Object()));
        set(probeWorld.ax, "i", probeSelection);
        try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, probeLoader)) {
            bridge.install();
            withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true", ModelUpdateSkipBridge.PROBE_PROPERTY, "true");
            try {
                assertFalse(predicate().test(probeWorld.args()));
                after().accept(probeWorld.model);

                // Probe mode: decided skip still runs native and materializes pendingFrame.
                long beforeDecidedSkip = bridge.snapshot().get("decidedSkip");
                assertFalse(predicate().test(probeWorld.args()));
                assertEquals(beforeDecidedSkip + 1L, (long) bridge.snapshot().get("decidedSkip"));
                after().accept(probeWorld.model);
                assertEquals(0L, (long) bridge.snapshot().get("probeMismatch"));

                // Mutate liveSelection in-place after probe-mode updateCompleted: next frame must detect change.
                probeSelection.set(1, new Object());
                long beforeSelChanged = bridge.snapshot().get("reject.SELECTION_CHANGED");
                assertFalse(predicate().test(probeWorld.args()));
                assertEquals(beforeSelChanged + 1L, (long) bridge.snapshot().get("reject.SELECTION_CHANGED"));
            } finally {
                PropertiesBackup.revert();
            }
        }
    }

    @Test
    void steadyStateSkipBenchmarkAcrossSelectionSizes() throws Exception {
        final com.sun.management.ThreadMXBean threadMx =
                (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        final long tid = Thread.currentThread().getId();
        final int[] sizes = {500, 1000, 2000};
        final int warmupFrames = 10_000;
        final int measuredFrames = 20_000;
        for (int size : sizes) {
            Loader loader = host();
            World world = new World(loader);
            ArrayList<Object> selection = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                selection.add(new Object());
            }
            set(world.ax, "i", selection);
            Object[] args = world.args();
            try (ModelUpdateSkipBridge bridge = new ModelUpdateSkipBridge(T5303, loader)) {
                bridge.install();
                withProperties(ModelUpdateSkipBridge.ENABLE_PROPERTY, "true");
                try {
                    Predicate<Object[]> pred = predicate();
                    assertFalse(pred.test(args));
                    after().accept(world.model);
                    assertTrue(pred.test(args));

                    for (int i = 0; i < warmupFrames; i++) {
                        assertTrue(pred.test(args));
                    }

                    long allocBefore = threadMx.getThreadAllocatedBytes(tid);
                    long startNanos = System.nanoTime();
                    for (int i = 0; i < measuredFrames; i++) {
                        assertTrue(pred.test(args));
                    }
                    long elapsedNanos = System.nanoTime() - startNanos;
                    long allocAfter = threadMx.getThreadAllocatedBytes(tid);
                    long bytesPerFrame = (allocAfter - allocBefore) / measuredFrames;
                    double nanosPerFrame = (double) elapsedNanos / measuredFrames;
                    System.out.printf(
                            Locale.ROOT,
                            "[BENCH] selectionSize=%d frames=%d nsPerFrame=%.1f bytesPerFrame=%d totalBytes=%d%n",
                            size,
                            measuredFrames,
                            nanosPerFrame,
                            bytesPerFrame,
                            allocAfter - allocBefore);
                    assertEquals(
                            0L,
                            bytesPerFrame,
                            "steady-state skip must allocate 0 bytes/frame for selectionSize=" + size);
                } finally {
                    PropertiesBackup.revert();
                }
            }
        }
    }

    private static void fireProjectLifecycle(
            final ProjectFileLifecycleCoordinator lifecycle,
            final ProjectFileOperationType type,
            final boolean succeeded) {
        final ProjectFileOperation op =
                new ProjectFileOperation(ProjectContentKind.MODEL, type, Optional.empty(), "Model A", Optional.empty());
        final ProjectFileLifecycleCoordinator.Invocation invocation = lifecycle.begin(op);
        final ProjectContentSnapshot snapshot = new ProjectContentSnapshot(
                ProjectContentKind.MODEL.name().toLowerCase(Locale.ROOT) + "-a",
                "Model A",
                ProjectContentKind.MODEL,
                Optional.empty(),
                List.of(),
                List.of());
        lifecycle.complete(invocation, snapshot, succeeded, null);
    }

    private static void assertCollected(final WeakReference<?> ref, final String message) {
        for (int attempt = 0; attempt < 40 && ref.get() != null; attempt++) {
            System.gc();
            try {
                Thread.sleep(15L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertNull(ref.get(), message);
    }
}
