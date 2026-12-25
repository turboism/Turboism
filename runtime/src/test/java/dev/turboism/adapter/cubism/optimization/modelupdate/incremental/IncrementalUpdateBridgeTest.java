package dev.turboism.adapter.cubism.optimization.modelupdate.incremental;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.ACC_FINAL;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ACC_STATIC;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.FRETURN;
import static org.objectweb.asm.Opcodes.GETFIELD;
import static org.objectweb.asm.Opcodes.GETSTATIC;
import static org.objectweb.asm.Opcodes.IADD;
import static org.objectweb.asm.Opcodes.ICONST_1;
import static org.objectweb.asm.Opcodes.ILOAD;
import static org.objectweb.asm.Opcodes.INVOKEINTERFACE;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.IRETURN;
import static org.objectweb.asm.Opcodes.LRETURN;
import static org.objectweb.asm.Opcodes.PUTFIELD;
import static org.objectweb.asm.Opcodes.PUTSTATIC;
import static org.objectweb.asm.Opcodes.RETURN;
import static org.objectweb.asm.Opcodes.V17;

import dev.turboism.adapter.cubism.optimization.ExternalMutationVersion;
import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipBridge;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

class IncrementalUpdateBridgeTest {

    private static final String N = "com/live2d/cubism/";
    private static final IncrementalUpdateTarget T5303 =
            IncrementalUpdateTarget.of(ReviewedHostArtifacts.CUBISM_5_3_03).orElseThrow();

    private static final class Loader extends ClassLoader {
        private final Map<String, byte[]> classes = new HashMap<>();

        Loader() {
            super(IncrementalUpdateBridgeTest.class.getClassLoader());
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

    /** Emits a stub class: public fields plus trivial getters returning them. */
    private static byte[] emit(
            String name, String sup, String[] ifaces, String[] fields, String[] statics, String[][] methods) {
        ClassWriter w = new ClassWriter(0);
        if ("interface".equals(sup)) {
            w.visit(V17, ACC_PUBLIC | 0x0600, name, null, "java/lang/Object", null);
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
        for (String[] method : methods) {
            String ret = method[1].substring(method[1].indexOf(')') + 1);
            m = w.visitMethod(ACC_PUBLIC | ACC_FINAL, method[0], method[1], null, null);
            m.visitCode();
            m.visitVarInsn(ALOAD, 0);
            m.visitFieldInsn(GETFIELD, name, method[2], ret);
            m.visitInsn(
                    ret.startsWith("L") || ret.startsWith("[")
                            ? ARETURN
                            : ret.equals("J") ? LRETURN : ret.equals("F") ? FRETURN : IRETURN);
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

    /** The updater singleton: static instance {@code a} plus static skip flag {@code e}. */
    private static byte[] emitUpdater(String name) {
        ClassWriter w = new ClassWriter(0);
        w.visit(V17, ACC_PUBLIC, name, null, "java/lang/Object", null);
        w.visitField(ACC_PUBLIC | ACC_STATIC, "a", "L" + name + ";", null, null).visitEnd();
        w.visitField(ACC_PUBLIC | ACC_STATIC, "e", "Z", null, null).visitEnd();
        MethodVisitor m = w.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        m.visitInsn(RETURN);
        m.visitMaxs(1, 1);
        m.visitEnd();
        m = w.visitMethod(ACC_PUBLIC | ACC_FINAL, "b", "()Z", null, null);
        m.visitCode();
        m.visitFieldInsn(GETSTATIC, name, "e", "Z");
        m.visitInsn(IRETURN);
        m.visitMaxs(1, 1);
        m.visitEnd();
        m = w.visitMethod(ACC_PUBLIC | ACC_FINAL, "b", "(Z)V", null, null);
        m.visitCode();
        m.visitVarInsn(ILOAD, 1);
        m.visitFieldInsn(PUTSTATIC, name, "e", "Z");
        m.visitInsn(RETURN);
        m.visitMaxs(1, 2);
        m.visitEnd();
        m = w.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        m.visitCode();
        m.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, name);
        m.visitInsn(org.objectweb.asm.Opcodes.DUP);
        m.visitMethodInsn(INVOKESPECIAL, name, "<init>", "()V", false);
        m.visitFieldInsn(PUTSTATIC, name, "a", "L" + name + ";");
        m.visitInsn(RETURN);
        m.visitMaxs(2, 0);
        m.visitEnd();
        w.visitEnd();
        return w.toByteArray();
    }

    /** CModel: list fields plus {@code getDeformer(guid)} resolving through a guid map. */
    private static byte[] emitModel(String name) {
        ClassWriter w = new ClassWriter(0);
        String M = N + "doc/model/";
        w.visit(V17, ACC_PUBLIC, name, null, "java/lang/Object", null);
        for (String field : new String[] {"deformers", "paths", "affecters", "drawables", "guidMap", "paramSet"}) {
            String desc = field.equals("paramSet") ? "L" + M + "param/CParameterSet;" : "Ljava/util/List;";
            if (field.equals("guidMap")) desc = "Ljava/util/Map;";
            w.visitField(ACC_PUBLIC, field, desc, null, null).visitEnd();
        }
        w.visitField(ACC_PUBLIC, "source", "L" + M + "CModelSource;", null, null)
                .visitEnd();
        w.visitField(ACC_PUBLIC | ACC_STATIC, "getAllDeformersCalls", "I", null, null)
                .visitEnd();
        w.visitField(ACC_PUBLIC | ACC_STATIC, "getDeformerCalls", "I", null, null)
                .visitEnd();
        MethodVisitor m = w.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        m.visitInsn(RETURN);
        m.visitMaxs(1, 1);
        m.visitEnd();
        for (String[] g : new String[][] {
            {"getSource", "()L" + M + "CModelSource;", "source"},
            {"getAllDeformers", "()Ljava/util/List;", "deformers"},
            {"getAllArtPaths", "()Ljava/util/List;", "paths"},
            {"getAllAffecters", "()Ljava/util/List;", "affecters"},
            {"getAllDrawables", "()Ljava/util/List;", "drawables"},
            {"getParameterSet", "()L" + M + "param/CParameterSet;", "paramSet"}
        }) {
            String ret = g[1].substring(g[1].indexOf(')') + 1);
            m = w.visitMethod(ACC_PUBLIC | ACC_FINAL, g[0], g[1], null, null);
            m.visitCode();
            if ("getAllDeformers".equals(g[0])) {
                m.visitFieldInsn(GETSTATIC, name, "getAllDeformersCalls", "I");
                m.visitInsn(ICONST_1);
                m.visitInsn(IADD);
                m.visitFieldInsn(PUTSTATIC, name, "getAllDeformersCalls", "I");
            }
            m.visitVarInsn(ALOAD, 0);
            m.visitFieldInsn(GETFIELD, name, g[2], ret);
            m.visitInsn(ARETURN);
            m.visitMaxs(2, 3);
            m.visitEnd();
        }
        m = w.visitMethod(
                ACC_PUBLIC | ACC_FINAL,
                "getDeformer",
                "(Lcom/live2d/type/CDeformerGuid;)L" + M + "deformer/ACDeformer;",
                null,
                null);
        m.visitCode();
        m.visitFieldInsn(GETSTATIC, name, "getDeformerCalls", "I");
        m.visitInsn(ICONST_1);
        m.visitInsn(IADD);
        m.visitFieldInsn(PUTSTATIC, name, "getDeformerCalls", "I");
        m.visitVarInsn(ALOAD, 0);
        m.visitFieldInsn(GETFIELD, name, "guidMap", "Ljava/util/Map;");
        m.visitVarInsn(ALOAD, 1);
        m.visitMethodInsn(INVOKEINTERFACE, "java/util/Map", "get", "(Ljava/lang/Object;)Ljava/lang/Object;", true);
        m.visitTypeInsn(org.objectweb.asm.Opcodes.CHECKCAST, M + "deformer/ACDeformer");
        m.visitInsn(ARETURN);
        m.visitMaxs(3, 3);
        m.visitEnd();
        w.visitEnd();
        return w.toByteArray();
    }

    /** ACDeformer: stateful dirty flag plus form/parent/transform getters. */
    private static byte[] emitDeformer(String name) {
        ClassWriter w = new ClassWriter(0);
        String M = N + "doc/model/";
        w.visit(V17, ACC_PUBLIC, name, null, "java/lang/Object", null);
        w.visitField(ACC_PUBLIC, "dirty", "Z", null, null).visitEnd();
        w.visitField(ACC_PUBLIC, "iform", "L" + M + "deformer/ACDeformerForm;", null, null)
                .visitEnd();
        w.visitField(ACC_PUBLIC, "aform", "L" + M + "deformer/ACDeformerForm;", null, null)
                .visitEnd();
        w.visitField(ACC_PUBLIC, "tguid", "Lcom/live2d/type/CDeformerGuid;", null, null)
                .visitEnd();
        w.visitField(ACC_PUBLIC, "guid", "Lcom/live2d/type/CDeformerGuid;", null, null)
                .visitEnd();
        w.visitField(ACC_PUBLIC, "transform", "Lcom/live2d/doc/selection/d;", null, null)
                .visitEnd();
        w.visitField(ACC_PUBLIC | ACC_STATIC, "getDirtyCalls", "I", null, null).visitEnd();
        w.visitField(ACC_PUBLIC | ACC_STATIC, "getTargetDeformerGuidCalls", "I", null, null)
                .visitEnd();
        MethodVisitor m = w.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        m.visitInsn(RETURN);
        m.visitMaxs(1, 1);
        m.visitEnd();
        for (String[] g : new String[][] {
            {"getDirtyDeformedForm", "()Z", "dirty"},
            {"getInterpolatedForm", "()L" + M + "deformer/ACDeformerForm;", "iform"},
            {"getLocalAnimatedForm", "()L" + M + "deformer/ACDeformerForm;", "aform"},
            {"getTargetDeformerGuid", "()Lcom/live2d/type/CDeformerGuid;", "tguid"},
            {"getGuid", "()Lcom/live2d/type/CDeformerGuid;", "guid"},
            {"getCreateLocalToCanvasTransform", "()Lcom/live2d/doc/selection/d;", "transform"}
        }) {
            String ret = g[1].substring(g[1].indexOf(')') + 1);
            m = w.visitMethod(ACC_PUBLIC | ACC_FINAL, g[0], g[1], null, null);
            m.visitCode();
            if ("getDirtyDeformedForm".equals(g[0])) {
                m.visitFieldInsn(GETSTATIC, name, "getDirtyCalls", "I");
                m.visitInsn(ICONST_1);
                m.visitInsn(IADD);
                m.visitFieldInsn(PUTSTATIC, name, "getDirtyCalls", "I");
            } else if ("getTargetDeformerGuid".equals(g[0])) {
                m.visitFieldInsn(GETSTATIC, name, "getTargetDeformerGuidCalls", "I");
                m.visitInsn(ICONST_1);
                m.visitInsn(IADD);
                m.visitFieldInsn(PUTSTATIC, name, "getTargetDeformerGuidCalls", "I");
            }
            m.visitVarInsn(ALOAD, 0);
            m.visitFieldInsn(GETFIELD, name, g[2], ret);
            m.visitInsn(ret.equals("Z") ? IRETURN : ARETURN);
            m.visitMaxs(2, 3);
            m.visitEnd();
        }
        m = w.visitMethod(ACC_PUBLIC | ACC_FINAL, "setDirtyDeformedForm", "(Z)V", null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitVarInsn(ILOAD, 1);
        m.visitFieldInsn(PUTFIELD, name, "dirty", "Z");
        m.visitInsn(RETURN);
        m.visitMaxs(2, 2);
        m.visitEnd();
        w.visitEnd();
        return w.toByteArray();
    }

    /** CArtMeshForm: positions getter plus a transform that counts invocations. */
    private static byte[] emitMeshForm(String name, String sup) {
        ClassWriter w = new ClassWriter(0);
        String M = N + "doc/model/";
        w.visit(V17, ACC_PUBLIC, name, null, sup, null);
        w.visitField(ACC_PUBLIC, "positions", "[F", null, null).visitEnd();
        w.visitField(ACC_PUBLIC | ACC_STATIC, "transformCalls", "I", null, null).visitEnd();
        MethodVisitor m = w.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(INVOKESPECIAL, sup, "<init>", "()V", false);
        m.visitInsn(RETURN);
        m.visitMaxs(1, 1);
        m.visitEnd();
        m = w.visitMethod(ACC_PUBLIC | ACC_FINAL, "getPositions", "()[F", null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitFieldInsn(GETFIELD, name, "positions", "[F");
        m.visitInsn(ARETURN);
        m.visitMaxs(2, 2);
        m.visitEnd();
        m = w.visitMethod(
                ACC_PUBLIC | ACC_FINAL,
                "transform",
                "(Lcom/live2d/doc/selection/d;L" + M + "ACForm;)L" + name + ";",
                null,
                null);
        m.visitCode();
        m.visitFieldInsn(GETSTATIC, name, "transformCalls", "I");
        m.visitInsn(ICONST_1);
        m.visitInsn(IADD);
        m.visitFieldInsn(PUTSTATIC, name, "transformCalls", "I");
        m.visitVarInsn(ALOAD, 0);
        m.visitInsn(ARETURN);
        m.visitMaxs(2, 3);
        m.visitEnd();
        w.visitEnd();
        return w.toByteArray();
    }

    /** The complete 5.3.03 dependency surface for slice B. */
    private static Loader host() {
        String C = N + "view/context/", M = N + "doc/model/";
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
                .add("com/live2d/type/CDeformerGuid", emit("com/live2d/type/CDeformerGuid", null, null, f(), f(), m()))
                .add("com/live2d/doc/selection/d", emit("com/live2d/doc/selection/d", null, null, f(), f(), m()))
                .add(
                        "com/live2d/type/CArrayList",
                        emit("com/live2d/type/CArrayList", "java/util/ArrayList", null, f(), f(), m()))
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
                        C + "CEViewContext",
                        emit(
                                C + "CEViewContext",
                                null,
                                null,
                                f("doc:Lcom/live2d/cubism/doc/IDocument;", "editMode:Lcom/live2d/doc/IEditMode;"),
                                f(),
                                m(
                                        g("getDoc", "()Lcom/live2d/cubism/doc/IDocument;", "doc"),
                                        g("getCurrentEditMode", "()Lcom/live2d/doc/IEditMode;", "editMode"))))
                .add(C + "bL", emit(C + "bL", null, null, f(), f(), m()))
                .add(M + "ax", emit(M + "ax", null, null, f(), f(), m()))
                .add(M + "CModel", emitModel(M + "CModel"))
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
                        emit(M + "param/CParameter", null, null, f("value:F"), f(), m(g("getValue", "()F", "value"))))
                .add(M + "ACForm", emit(M + "ACForm", null, null, f(), f(), m()))
                .add(M + "deformer/ACDeformer", emitDeformer(M + "deformer/ACDeformer"))
                .add(
                        M + "deformer/ACDeformerForm",
                        emit(M + "deformer/ACDeformerForm", M + "ACForm", null, f(), f(), m()))
                .add(
                        M + "deformer/rotation/CRotationDeformerForm",
                        emit(
                                M + "deformer/rotation/CRotationDeformerForm",
                                M + "deformer/ACDeformerForm",
                                null,
                                f(),
                                f(),
                                m()))
                .add(
                        M + "deformer/warp/CWarpDeformerForm",
                        emit(M + "deformer/warp/CWarpDeformerForm", M + "deformer/ACDeformerForm", null, f(), f(), m()))
                .add(
                        M + "drawable/ACDrawableForm",
                        emit(M + "drawable/ACDrawableForm", M + "ACForm", null, f(), f(), m()))
                .add(
                        M + "drawable/ACDrawable",
                        emit(
                                M + "drawable/ACDrawable",
                                null,
                                null,
                                f(
                                        "form:L" + M + "drawable/ACDrawableForm;",
                                        "affected:L" + M + "drawable/ACDrawableForm;",
                                        "order:I"),
                                f(),
                                m(
                                        g("getDeformedForm", "()L" + M + "drawable/ACDrawableForm;", "form"),
                                        g("getAffectedForm", "()L" + M + "drawable/ACDrawableForm;", "affected"),
                                        g("getDrawOrder", "()I", "order"))))
                .add(M + "affecter/ACAffecter", emit(M + "affecter/ACAffecter", null, null, f(), f(), m()))
                .add(
                        M + "affecter/glue/CGlue",
                        emit(M + "affecter/glue/CGlue", M + "affecter/ACAffecter", null, f(), f(), m()))
                .add(
                        M + "drawable/artMesh/CArtMesh",
                        emit(
                                M + "drawable/artMesh/CArtMesh",
                                M + "drawable/ACDrawable",
                                null,
                                f(
                                        "iform:L" + M + "drawable/artMesh/CArtMeshForm;",
                                        "aform:L" + M + "drawable/artMesh/CArtMeshForm;"),
                                f(),
                                m(
                                        g("getInterpolatedForm", "()L" + M + "drawable/artMesh/CArtMeshForm;", "iform"),
                                        g(
                                                "getLocalAnimatedForm",
                                                "()L" + M + "drawable/artMesh/CArtMeshForm;",
                                                "aform"))))
                .add(
                        M + "drawable/artMesh/CArtMeshForm",
                        emitMeshForm(M + "drawable/artMesh/CArtMeshForm", M + "drawable/ACDrawableForm"))
                .add(
                        M + "drawable/artPath/CArtPath",
                        emit(M + "drawable/artPath/CArtPath", M + "drawable/ACDrawable", null, f(), f(), m()))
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
                .add(N + "view/ay", emitUpdater(N + "view/ay"));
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
            var f = (target instanceof Class<?> c ? c : target.getClass()).getField(field);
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
            final Class<?> owner = target instanceof Class<?> c ? c : target.getClass();
            return owner.getField(name).get(target instanceof Class ? null : target);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /** A small host world: two deformers (parent/child) and one artMesh. */
    private static final class World {
        final Loader loader;
        final Object model, ctx, ax, parent, child, mesh, meshForm, deformedOut, doc, editMode;
        final Object parentForm, childForm;
        final List<Object> deformers = new ArrayList<>();

        World(Loader loader) {
            this.loader = loader;
            String M = N + "doc/model/";
            model = make(loader, M + "CModel");
            set(model, "source", make(loader, M + "CModelSource"));
            ctx = make(loader, N + "view/context/CEViewContext");
            ax = make(loader, M + "ax");
            doc = make(loader, N + "doc/modeling/CModelingDocument");
            editMode = make(loader, N + "doc/ACEditMode");
            set(doc, "lastModified", 7L);
            set(ctx, "doc", doc);
            set(ctx, "editMode", editMode);
            parent = make(loader, M + "deformer/ACDeformer");
            child = make(loader, M + "deformer/ACDeformer");
            parentForm = make(loader, M + "deformer/warp/CWarpDeformerForm");
            childForm = make(loader, M + "deformer/rotation/CRotationDeformerForm");
            set(parent, "iform", parentForm);
            set(child, "iform", childForm);
            set(parent, "transform", make(loader, "com/live2d/doc/selection/d"));
            set(child, "transform", make(loader, "com/live2d/doc/selection/d"));
            Object parentGuid = make(loader, "com/live2d/type/CDeformerGuid");
            Object childGuid = make(loader, "com/live2d/type/CDeformerGuid");
            set(parent, "guid", parentGuid);
            set(child, "guid", childGuid);
            set(child, "tguid", parentGuid);
            deformers.add(parent);
            deformers.add(child);
            set(model, "deformers", deformers);
            set(model, "paths", new ArrayList<>());
            set(model, "affecters", new ArrayList<>());
            set(model, "drawables", new ArrayList<>());
            Map<Object, Object> guidMap = new HashMap<>();
            guidMap.put(parentGuid, parent);
            guidMap.put(childGuid, child);
            set(model, "guidMap", guidMap);
            Object paramSet = make(loader, M + "param/CParameterSet");
            set(paramSet, "params", new ArrayList<>());
            set(paramSet, "version", 1);
            set(model, "paramSet", paramSet);
            mesh = make(loader, M + "drawable/artMesh/CArtMesh");
            meshForm = make(loader, M + "drawable/artMesh/CArtMeshForm");
            set(meshForm, "positions", new float[] {1f, 2f});
            set(mesh, "iform", meshForm);
            set(mesh, "form", meshForm);
            deformedOut = make(loader, M + "drawable/artMesh/CArtMeshForm");
        }

        Object[] epoch() {
            return new Object[] {model, ctx};
        }
    }

    private static IncrementalUpdateBridge installed(Loader loader) throws Exception {
        IncrementalUpdateBridge bridge = new IncrementalUpdateBridge(T5303, loader);
        bridge.install();
        return bridge;
    }

    private static Properties props() {
        return System.getProperties();
    }

    @SuppressWarnings("unchecked")
    private static Consumer<Object> begin() {
        return (Consumer<Object>) props().get(IncrementalUpdateBridge.BEGIN_PROPERTY);
    }

    @SuppressWarnings("unchecked")
    private static Consumer<Object> end() {
        return (Consumer<Object>) props().get(IncrementalUpdateBridge.END_PROPERTY);
    }

    @SuppressWarnings("unchecked")
    private static BiConsumer<Object, Object> mark() {
        return (BiConsumer<Object, Object>) props().get(IncrementalUpdateBridge.MARK_PROPERTY);
    }

    @SuppressWarnings("unchecked")
    private static Function<Object[], Object> deform() {
        return (Function<Object[], Object>) props().get(IncrementalUpdateBridge.DEFORM_PROPERTY);
    }

    @SuppressWarnings("unchecked")
    private static Consumer<Object> form() {
        return (Consumer<Object>) props().get(IncrementalUpdateBridge.FORM_PROPERTY);
    }

    @AfterEach
    void cleanup() {
        System.clearProperty(IncrementalUpdateBridge.ENABLE_PROPERTY);
        System.clearProperty(IncrementalUpdateBridge.AFFECTER_PROPERTY);
        System.clearProperty(IncrementalUpdateBridge.PROBE_PROPERTY);
        System.clearProperty(IncrementalUpdateBridge.RESULT_PROPERTY);
    }

    @Test
    void installOccupiesSlotsWithoutSkippingInitialInterpolation() throws Exception {
        Loader loader = host();
        IncrementalUpdateBridge bridge = installed(loader);
        try {
            assertNotNull(begin());
            assertNotNull(end());
            assertNotNull(mark());
            assertNotNull(deform());
            assertNotNull(form());
            assertNotNull(props().get(IncrementalUpdateBridge.STATS_PROPERTY));
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
        } finally {
            bridge.close();
        }
        assertNull(props().get(IncrementalUpdateBridge.BEGIN_PROPERTY));
        assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
    }

    @Test
    void unchangedEpochMarksNothingDirty() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        IncrementalUpdateBridge bridge = installed(loader);
        try {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            assertFalse((boolean) field(world.parent, "dirty"));
            assertFalse((boolean) field(world.child, "dirty"));
            Map<String, Long> stats = bridge.snapshot();
            assertEquals(2L, stats.get("markedClean"));
            assertEquals(0L, stats.get("markedDirty"));
        } finally {
            bridge.close();
        }
    }

    @Test
    void interpolatedFormMarksSelfAndDescendants() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        IncrementalUpdateBridge bridge = installed(loader);
        try {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            form().accept(world.parentForm);
            mark().accept(world.parent, world.model);
            assertTrue((boolean) field(world.parent, "dirty"));
            // Eager propagation: the child was flag-set even though its own mark ran clean path.
            assertTrue((boolean) field(world.child, "dirty"));
            Map<String, Long> stats = bridge.snapshot();
            assertEquals(1L, stats.get("markedDirty"));
            assertEquals(1L, stats.get("descendantsMarked"));
        } finally {
            bridge.close();
        }
    }

    @Test
    void childMarkedDirtyWhenAncestorChanged() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        IncrementalUpdateBridge bridge = installed(loader);
        try {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            // Child processed BEFORE parent: ancestor check finds nothing, stays clean.
            mark().accept(world.child, world.model);
            assertFalse((boolean) field(world.child, "dirty"));
            // Parent later turns out changed: eager descendant marking fixes the child flag.
            form().accept(world.parentForm);
            mark().accept(world.parent, world.model);
            assertTrue((boolean) field(world.parent, "dirty"));
            assertTrue((boolean) field(world.child, "dirty"));
        } finally {
            bridge.close();
        }
    }

    @Test
    void animatedFormMarksDirty() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        IncrementalUpdateBridge bridge = installed(loader);
        try {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            set(world.parent, "aform", make(loader, N + "doc/model/deformer/warp/CWarpDeformerForm"));
            mark().accept(world.parent, world.model);
            assertTrue((boolean) field(world.parent, "dirty"));
        } finally {
            bridge.close();
        }
    }

    @Test
    void disabledEnableMarksEverything() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "false");
        IncrementalUpdateBridge bridge = installed(loader);
        try {
            begin().accept(world.epoch());
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            assertTrue((boolean) field(world.parent, "dirty"));
            assertTrue((boolean) field(world.child, "dirty"));
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
        } finally {
            bridge.close();
        }
    }

    @Test
    void artMeshDeformSkippedWhenUnchanged() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        IncrementalUpdateBridge bridge = installed(loader);
        try {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            Object out = deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertSame(world.deformedOut, out);
            assertEquals(0, (int) field(loader.of(N + "doc/model/drawable/artMesh/CArtMeshForm"), "transformCalls"));
            Map<String, Long> stats = bridge.snapshot();
            assertEquals(1L, stats.get("meshSkipped"));
        } finally {
            bridge.close();
        }
    }

    @Test
    void artMeshDeformRunsWhenTargetDirty() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        IncrementalUpdateBridge bridge = installed(loader);
        try {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            form().accept(world.childForm);
            mark().accept(world.child, world.model);
            Object out = deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertSame(world.meshForm, out);
            assertEquals(1, (int) field(loader.of(N + "doc/model/drawable/artMesh/CArtMeshForm"), "transformCalls"));
        } finally {
            bridge.close();
        }
    }

    @Test
    void artMeshDeformRunsWhenOwnFormChanged() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        IncrementalUpdateBridge bridge = installed(loader);
        try {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            form().accept(world.meshForm);
            deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertEquals(1, (int) field(loader.of(N + "doc/model/drawable/artMesh/CArtMeshForm"), "transformCalls"));
        } finally {
            bridge.close();
        }
    }

    @Test
    void artPathPresenceForcesDeform() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        set(world.model, "paths", List.of(new Object()));
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        IncrementalUpdateBridge bridge = installed(loader);
        try {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertEquals(1, (int) field(loader.of(N + "doc/model/drawable/artMesh/CArtMeshForm"), "transformCalls"));
        } finally {
            bridge.close();
        }
    }

    @Test
    void probeAlternatesFullAndComparesDigests() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        Object drawable = make(loader, N + "doc/model/drawable/ACDrawable");
        set(drawable, "form", world.meshForm);
        set(world.model, "drawables", List.of(drawable));
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        System.setProperty(IncrementalUpdateBridge.PROBE_PROPERTY, "true");
        IncrementalUpdateBridge bridge = installed(loader);
        try {
            // Epoch 1: forced full baseline.
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
            // Epoch 2: narrowed.
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
            // Epoch 3: forced full → digest compared against epoch 2.
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
            Map<String, Long> stats = bridge.snapshot();
            assertEquals(1L, stats.get("probePairs"));
            assertEquals(0L, stats.get("probeMismatch"));
        } finally {
            bridge.close();
        }
    }

    @Test
    void digestMismatchRecordsProbeFailure() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        Object drawable = make(loader, N + "doc/model/drawable/ACDrawable");
        set(drawable, "form", world.meshForm);
        set(world.model, "drawables", List.of(drawable));
        java.nio.file.Path report = java.nio.file.Files.createTempFile("inc-probe", ".jsonl");
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        System.setProperty(IncrementalUpdateBridge.PROBE_PROPERTY, "true");
        System.setProperty(IncrementalUpdateBridge.RESULT_PROPERTY, report.toString());
        IncrementalUpdateBridge bridge = installed(loader);
        try {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            end().accept(world.epoch());
            // Mutate mesh output between narrowed and forced-full epochs.
            set(world.meshForm, "positions", new float[] {9f, 9f});
            // inputsVersion must stay equal: positions are not an input term.
            begin().accept(world.epoch());
            end().accept(world.epoch());
            Map<String, Long> stats = bridge.snapshot();
            assertEquals(1L, stats.get("probeMismatch"));
        } finally {
            bridge.close();
            java.nio.file.Files.deleteIfExists(report);
        }
    }

    @Test
    void interactiveEditModeAndDocumentModificationForceFullDeform() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        IncrementalUpdateBridge bridge = installed(loader);
        try {
            end().accept(world.epoch());
            begin().accept(world.epoch());
            end().accept(world.epoch());
            // Baseline narrowed epoch.
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));

            // Interactive drag (e.g. WarpDeformer handle/bounding-box drag) sets ACEditMode.isEditing()=true
            // while parameters and document.lastModified remain unchanged.
            set(world.editMode, "editing", true);
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            assertTrue((boolean) field(world.parent, "dirty"));
            assertTrue((boolean) field(world.child, "dirty"));
            deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertEquals(1, (int) field(loader.of(N + "doc/model/drawable/artMesh/CArtMeshForm"), "transformCalls"));

            // First epoch after mouseReleased (editing=false) still forces one full pass, then resumes narrowed.
            set(world.editMode, "editing", false);
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));

            // Instantaneous edit or Undo/Redo advances document.lastModified -> forces full pass.
            set(world.doc, "lastModified", 8L);
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
        } finally {
            bridge.close();
        }
    }

    @Test
    void firstUpdateAndInterruptedUpdateMustRunFullUntilCompletion() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"), "first update needs a full baseline");
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            assertTrue((boolean) field(world.parent, "dirty"));
            assertTrue((boolean) field(world.child, "dirty"));
            deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertEquals(1L, bridge.snapshot().get("meshDeformed"));
            // No normal-return callback: the previous native update failed or was interrupted.
            // activeDepth remains > 0, so subsequent updates fail closed until invalidate() resets it.
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
            bridge.invalidate();
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
        }
    }

    @Test
    void documentSwitchAndReenableRequireCompletedFullBaseline() throws Exception {
        Loader loader = host();
        World a = new World(loader);
        World b = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            for (World world : List.of(a, b, a)) {
                begin().accept(world.epoch());
                assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
                end().accept(world.epoch());
                begin().accept(world.epoch());
                assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
                end().accept(world.epoch());
            }
            System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "false");
            begin().accept(a.epoch());
            end().accept(a.epoch());
            System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
            begin().accept(a.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
        }
    }

    @Test
    void sourceEditingAloneForcesEveryDescendantAndMeshToUpdate() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            set(field(world.model, "source"), "editing", true);
            for (int frame = 0; frame < 3; frame++) {
                begin().accept(world.epoch());
                assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
                mark().accept(world.child, world.model);
                mark().accept(world.parent, world.model);
                deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
                assertTrue((boolean) field(world.parent, "dirty"));
                assertTrue((boolean) field(world.child, "dirty"));
                end().accept(world.epoch());
            }
            assertEquals(3L, bridge.snapshot().get("meshDeformed"));
            set(field(world.model, "source"), "editing", false);
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
        }
    }

    @Test
    void unsupportedInputsMustDisableInterpolationAndDeformerReuseNotJustMeshReuse() throws Exception {
        for (String input : List.of("paths", "affecters")) {
            Loader loader = host();
            World world = new World(loader);
            System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
            try (IncrementalUpdateBridge bridge = installed(loader)) {
                begin().accept(world.epoch());
                end().accept(world.epoch());
                set(world.model, input, List.of(new Object()));
                begin().accept(world.epoch());
                assertFalse((boolean) field(loader.of(N + "view/ay"), "e"), input);
                mark().accept(world.parent, world.model);
                mark().accept(world.child, world.model);
                assertTrue((boolean) field(world.parent, "dirty"), input);
                assertTrue((boolean) field(world.child, "dirty"), input);
                deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
                assertEquals(
                        1, (int) field(loader.of(N + "doc/model/drawable/artMesh/CArtMeshForm"), "transformCalls"));
            }
        }
    }

    @Test
    void glueAffecterModelsAdmittedByDefaultAndRespectExplicitOptOut() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        set(world.model, "affecters", List.of(make(loader, N + "doc/model/affecter/glue/CGlue")));
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            assertNull(bridge.affecterReuseRefusal(), "known CGlue models should be admitted by default");
            begin().accept(world.epoch());
            end().accept(world.epoch());
            // Default: glue-only affecter models are admitted without needing AFFECTER_PROPERTY=true.
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            // Glue is applied by the host after this call, from the reused deformed form.
            assertSame(
                    world.deformedOut,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());

            // Explicit opt-out keeps glue affecter models on the native path.
            System.setProperty(IncrementalUpdateBridge.AFFECTER_PROPERTY, "false");
            assertEquals("preference-disabled", bridge.affecterReuseRefusal());
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());

            System.setProperty(IncrementalUpdateBridge.AFFECTER_PROPERTY, "true");
            assertNull(bridge.affecterReuseRefusal());
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
        }
    }

    @Test
    void savedAffecterPreferenceControlsGlueWithoutAProperty() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        set(world.model, "affecters", List.of(make(loader, N + "doc/model/affecter/glue/CGlue")));
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        IncrementalUpdateBridge.setAffecterConfiguredDefault(false);
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());

            IncrementalUpdateBridge.setAffecterConfiguredDefault(true);
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
        } finally {
            IncrementalUpdateBridge.setAffecterConfiguredDefault(true);
        }
    }

    @Test
    void unknownAffecterTypeStaysNativeEvenWithOptIn() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        set(world.model, "affecters", List.of(new Object()));
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        System.setProperty(IncrementalUpdateBridge.AFFECTER_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertEquals(1, (int) field(loader.of(N + "doc/model/drawable/artMesh/CArtMeshForm"), "transformCalls"));
            end().accept(world.epoch());
        }
    }

    @Test
    void closeRestoresPriorSkipFlag() throws Exception {
        Loader loader = host();
        set(loader.of(N + "view/ay"), "e", true);
        IncrementalUpdateBridge bridge = installed(loader);
        bridge.close();
        assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
    }

    @Test
    void viewContextSwitchForcesFullUpdateOnFirstFrameThenResumesIncremental() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        Object ctx2 = make(loader, N + "view/context/CEViewContext");
        set(ctx2, "doc", world.doc);
        set(ctx2, "editMode", world.editMode);

        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            // Establish baseline on ctx1
            begin().accept(new Object[] {world.model, world.ctx});
            end().accept(new Object[] {world.model, world.ctx});

            // Frame 2 on ctx1: unchanged, ArtMesh deformation is skipped
            begin().accept(new Object[] {world.model, world.ctx});
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            Object out1 = deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertSame(world.deformedOut, out1, "unchanged frame under ctx1 reuses deformedOut");
            end().accept(new Object[] {world.model, world.ctx});

            // Switch to ctx2 (first frame on ctx2)
            begin().accept(new Object[] {world.model, ctx2});
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            Object out2 = deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertSame(world.meshForm, out2, "first frame after viewContext switch must not skip deformation");
            set(world.parent, "dirty", false);
            set(world.child, "dirty", false);
            end().accept(new Object[] {world.model, ctx2});

            // Second frame on ctx2: unchanged, deformation is skipped
            begin().accept(new Object[] {world.model, ctx2});
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            Object out3 = deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertSame(world.deformedOut, out3, "subsequent frame under ctx2 resumes incremental reuse");
            end().accept(new Object[] {world.model, ctx2});

            // Switch back to ctx1 (first frame back on ctx1)
            begin().accept(new Object[] {world.model, world.ctx});
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            Object out4 = deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertSame(world.meshForm, out4, "first frame switching back to ctx1 must not skip deformation");
            set(world.parent, "dirty", false);
            set(world.child, "dirty", false);
            end().accept(new Object[] {world.model, world.ctx});

            // Second frame back on ctx1: deformation is skipped again
            begin().accept(new Object[] {world.model, world.ctx});
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            Object out5 = deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertSame(world.deformedOut, out5, "subsequent frame under ctx1 resumes incremental reuse");
            end().accept(new Object[] {world.model, world.ctx});
        }
    }

    @Test
    void foreignThreadCallbacksReplayNativeAcrossReviewedVersionsAndInvalidateBaseline() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertSame(
                    world.deformedOut,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));

            java.util.concurrent.atomic.AtomicReference<Throwable> foreignFailure =
                    new java.util.concurrent.atomic.AtomicReference<>();
            Thread foreign = new Thread(() -> {
                try {
                    // Real Bridge callbacks plus transformed call sites, including legacy descriptors.
                    for (IncrementalUpdateTarget target : IncrementalUpdateTarget.all()) {
                        IncrementalUpdateTransformerTest.assertInstalledCallbacksReplayNative(target);
                    }
                    assertThrows(IllegalStateException.class, () -> mark().accept(world.parent, world.model));
                    assertThrows(
                            IllegalStateException.class,
                            () -> deform().apply(
                                            new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
                } catch (Throwable failure) {
                    foreignFailure.set(failure);
                }
            });
            foreign.start();
            foreign.join();
            assertNull(foreignFailure.get(), () -> "foreign callback fallback failed: " + foreignFailure.get());

            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            // Completing the interrupted epoch must not publish its invalidated baseline.
            end().accept(world.epoch());
            // Rejected callbacks invalidate the baseline even without a beginUpdate thread switch.
            begin().accept(world.epoch());
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertSame(
                    world.deformedOut,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());
        }
    }

    @Test
    void crossThreadBeginUpdateForcesFullUpdateAndResetsBaseline() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            // Main thread establishes baseline and verifies incremental skip
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            Object outMain = deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertSame(world.deformedOut, outMain, "main thread reuses deformedOut on unchanged frame");
            end().accept(world.epoch());

            // Background thread calls beginUpdate: switches observed thread, forces full update
            java.util.concurrent.atomic.AtomicReference<Object> bgDeformOut =
                    new java.util.concurrent.atomic.AtomicReference<>();
            Thread bg = new Thread(() -> {
                begin().accept(world.epoch());
                mark().accept(world.parent, world.model);
                mark().accept(world.child, world.model);
                bgDeformOut.set(
                        deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
                set(world.parent, "dirty", false);
                set(world.child, "dirty", false);
                end().accept(world.epoch());
            });
            bg.start();
            bg.join();

            assertSame(world.meshForm, bgDeformOut.get(), "cross-thread beginUpdate forces full update (deforms)");

            // Main thread calls again: baseline was reset by thread switch, so it must force full update
            begin().accept(world.epoch());
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            Object outMainAfter =
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertSame(world.meshForm, outMainAfter, "main thread first frame after thread switch forces full update");
            set(world.parent, "dirty", false);
            set(world.child, "dirty", false);
            end().accept(world.epoch());

            // Subsequent frame on main thread resumes incremental reuse
            begin().accept(world.epoch());
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            Object outMainResumed =
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            assertSame(world.deformedOut, outMainResumed, "main thread resumes incremental reuse after fresh baseline");
            end().accept(world.epoch());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void sourceReinitWithoutTimestampOrInterpolationRefreshesChildAndResumesReuse() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertSame(
                    world.deformedOut,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());

            // Undo restores source geometry in place, without a document timestamp change
            // or an interpolate__testImpl callback. The source rebuild must invalidate reuse.
            Object callback = System.getProperties().get(IncrementalUpdateBridge.REINIT_PROPERTY);
            assertTrue(callback instanceof Consumer<?>, "source rebuild callback must be installed");
            ((Consumer<Object>) callback).accept(world.parent);
            begin().accept(world.epoch());
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}),
                    "child ArtMesh must execute its native transform after Undo");
            set(world.parent, "dirty", false);
            set(world.child, "dirty", false);
            end().accept(world.epoch());

            begin().accept(world.epoch());
            assertSame(
                    world.deformedOut,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}),
                    "stable frame resumes reuse after rebuilt geometry was evaluated");
            end().accept(world.epoch());
        }
        assertNull(System.getProperties().get(IncrementalUpdateBridge.REINIT_PROPERTY));
    }

    @Test
    @SuppressWarnings("unchecked")
    void sourceReinitDuringNarrowedFrameDiscardsPendingBaselineAndRestoresNativeInterpolation() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            Consumer<Object> reinit = (Consumer<Object>) props().get(IncrementalUpdateBridge.REINIT_PROPERTY);
            // Rebuild notifications must invalidate even when delivered off the observed update thread.
            Thread undo = new Thread(() -> reinit.accept(world.parent));
            undo.start();
            undo.join();
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertFalse(
                    (boolean) field(loader.of(N + "view/ay"), "e"),
                    "the interrupted frame must not publish a reusable baseline");
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
        }
    }

    @Test
    void externalMutationVersionForcesFullInterpolationForLivePreview() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        AtomicLong mutationVersion = new AtomicLong();
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        props().put(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY, mutationVersion);
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            begin().accept(world.epoch());
            end().accept(world.epoch());

            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            assertSame(
                    world.deformedOut,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());

            // Live color-chooser previews mutate keyform colors without bumping document timestamps.
            mutationVersion.incrementAndGet();
            begin().accept(world.epoch());
            assertFalse(
                    (boolean) field(loader.of(N + "view/ay"), "e"),
                    "live color-chooser mutation must disable skip-interpolation for the frame");
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}),
                    "live color-chooser mutation must force native mesh evaluation");
            end().accept(world.epoch());

            begin().accept(world.epoch());
            assertTrue(
                    (boolean) field(loader.of(N + "view/ay"), "e"),
                    "stable frame resumes incremental reuse after live preview was evaluated");
            end().accept(world.epoch());
        } finally {
            props().remove(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY, mutationVersion);
        }
    }

    @Test
    void externalMutationVersionWorksWithoutModelUpdateSkipBridge() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        assertNull(props().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY));
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            final Object published = props().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY);
            assertTrue(
                    published instanceof AtomicLong,
                    "IncrementalUpdateBridge must publish MUTATION_VERSION_PROPERTY when absent");

            begin().accept(world.epoch());
            end().accept(world.epoch());

            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());

            ExternalMutationVersion.bump();
            begin().accept(world.epoch());
            assertFalse(
                    (boolean) field(loader.of(N + "view/ay"), "e"),
                    "external mutation bump must disable skip-interpolation without ModelUpdateSkipBridge");
            end().accept(world.epoch());

            begin().accept(world.epoch());
            assertTrue(
                    (boolean) field(loader.of(N + "view/ay"), "e"),
                    "unchanged frame resumes incremental reuse after native refresh");
            end().accept(world.epoch());
        }
        assertNull(
                props().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY),
                "closing sole IncrementalUpdateBridge must remove owned MUTATION_VERSION_PROPERTY slot");
    }

    @Test
    void deformerAnimatedFormClearedAfterFullAndIncrementalFramesRecomputesOnceThenSkips() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        Object animForm = make(loader, N + "doc/model/deformer/warp/CWarpDeformerForm");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            // 1) Animated during the initial FULL baseline frame.
            set(world.parent, "aform", animForm);
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
            set(world.parent, "dirty", false);
            set(world.child, "dirty", false);
            end().accept(world.epoch());

            // Animation clears on the next (incremental) frame: child visited before parent must still
            // see parent in previousAnimatedObjects via ancestorChanged and deform once.
            set(world.parent, "aform", null);
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            mark().accept(world.child, world.model);
            assertTrue((boolean) field(world.child, "dirty"), "child must re-evaluate when parent animation clears");
            mark().accept(world.parent, world.model);
            assertTrue((boolean) field(world.parent, "dirty"), "parent must re-evaluate when its animation clears");
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}),
                    "mesh under cleared animated deformer must deform once");
            set(world.parent, "dirty", false);
            set(world.child, "dirty", false);
            end().accept(world.epoch());

            // Following unchanged frame resumes incremental skipping.
            begin().accept(world.epoch());
            mark().accept(world.child, world.model);
            mark().accept(world.parent, world.model);
            assertFalse((boolean) field(world.parent, "dirty"));
            assertFalse((boolean) field(world.child, "dirty"));
            assertSame(
                    world.deformedOut,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());

            // 2) Animated during an INCREMENTAL frame, then cleared on the following frame.
            set(world.parent, "aform", animForm);
            begin().accept(world.epoch());
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            assertTrue((boolean) field(world.parent, "dirty"));
            assertTrue((boolean) field(world.child, "dirty"));
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            set(world.parent, "dirty", false);
            set(world.child, "dirty", false);
            end().accept(world.epoch());

            set(world.parent, "aform", null);
            begin().accept(world.epoch());
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            assertTrue((boolean) field(world.parent, "dirty"));
            assertTrue((boolean) field(world.child, "dirty"));
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            set(world.parent, "dirty", false);
            set(world.child, "dirty", false);
            end().accept(world.epoch());

            // Subsequent stable frame skips again.
            begin().accept(world.epoch());
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            assertFalse((boolean) field(world.parent, "dirty"));
            assertFalse((boolean) field(world.child, "dirty"));
            assertSame(
                    world.deformedOut,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());
        }
    }

    @Test
    void artMeshAnimatedFormClearedAfterFullAndIncrementalFramesDeformsOnceThenSkips() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        Object meshAnim = make(loader, N + "doc/model/drawable/artMesh/CArtMeshForm");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            // 1) Animated ArtMesh during the initial FULL baseline frame.
            set(world.mesh, "aform", meshAnim);
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());

            // Animation clears on the next (incremental) frame: ArtMesh must deform once.
            set(world.mesh, "aform", null);
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}),
                    "ArtMesh must deform once after animation clears following a full frame");
            end().accept(world.epoch());

            // Following unchanged frame resumes skipping.
            begin().accept(world.epoch());
            assertSame(
                    world.deformedOut,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());

            // 2) Animated ArtMesh during an INCREMENTAL frame, then cleared on the next frame.
            set(world.mesh, "aform", meshAnim);
            begin().accept(world.epoch());
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());

            set(world.mesh, "aform", null);
            begin().accept(world.epoch());
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}),
                    "ArtMesh must deform once after animation clears following an incremental frame");
            end().accept(world.epoch());

            // Subsequent stable frame resumes skipping.
            begin().accept(world.epoch());
            assertSame(
                    world.deformedOut,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());
        }
    }

    @Test
    void reentrantSameThreadBeginUpdateFailsClosedWithoutPrematureCommit() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            // Establish completed baseline.
            begin().accept(world.epoch());
            end().accept(world.epoch());

            // Start outer incremental update.
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            form().accept(world.parentForm);
            mark().accept(world.parent, world.model);
            assertTrue((boolean) field(world.parent, "dirty"));
            set(world.parent, "dirty", false);
            set(world.child, "dirty", false);

            // Reentrant same-thread beginUpdate must fail closed and disable skip-interpolation.
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            mark().accept(world.child, world.model);
            assertTrue((boolean) field(world.child, "dirty"));
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            set(world.child, "dirty", false);

            // Inner afterUpdate must not commit completedUpdate and must keep skip-interpolation off.
            end().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));

            // Remaining outer work stays in full mode.
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));

            // Outer afterUpdate finishes nesting without committing an invalidated baseline.
            end().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));

            // Next top-level update must run a full baseline before incremental reuse resumes.
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());

            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
        }
    }

    @Test
    void afterUpdateResetsSkipInterpolationFlagOnExit() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            begin().accept(world.epoch());
            end().accept(world.epoch());

            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
            assertFalse(
                    (boolean) field(loader.of(N + "view/ay"), "e"),
                    "afterUpdate must reset host skip-interpolation to false on exit");
        }
    }

    @Test
    void concurrentCrossThreadBeginUpdateDoesNotLeakActiveDepthAndResumesAfterFullBaseline() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            // Establish completed baseline on main thread.
            begin().accept(world.epoch());
            end().accept(world.epoch());

            // Start an incremental update on main thread.
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));

            // Concurrent foreign thread calls beginUpdate and afterUpdate while main thread is active.
            java.util.concurrent.atomic.AtomicReference<Throwable> foreignFailure =
                    new java.util.concurrent.atomic.AtomicReference<>();
            Thread foreign = new Thread(() -> {
                try {
                    begin().accept(world.epoch());
                    end().accept(world.epoch());
                } catch (Throwable failure) {
                    foreignFailure.set(failure);
                }
            });
            foreign.start();
            foreign.join();
            assertNull(foreignFailure.get(), () -> "foreign thread call failed: " + foreignFailure.get());

            // Interrupted frame must fail closed and disable skip-interpolation.
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}),
                    "interrupted frame must fail closed to native deform");

            // Main thread exits: activeDepth must return to 0 without committing a baseline.
            end().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            java.lang.reflect.Field depthField = IncrementalUpdateBridge.class.getDeclaredField("activeDepth");
            depthField.setAccessible(true);
            assertEquals(0, depthField.getInt(bridge), "activeDepth must return to 0 after concurrent foreign entry");

            // Next frame runs a full baseline.
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            assertSame(
                    world.meshForm,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());

            // Following frame resumes incremental reuse.
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            assertSame(
                    world.deformedOut,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());
        }
    }

    @Test
    void abortedAfterUpdateAndMalformedThreadSwitchBeginUpdateKeepActiveDepthBalanced() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            java.lang.reflect.Field depthField = IncrementalUpdateBridge.class.getDeclaredField("activeDepth");
            depthField.setAccessible(true);

            // Establish baseline and start incremental frame, then abort via afterUpdate(null).
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(null);
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            assertEquals(0, depthField.getInt(bridge), "afterUpdate(null) must decrement activeDepth to 0");

            // Next frame must run a full baseline, then incremental reuse resumes.
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());

            // Sequential thread switch with malformed/null args at activeDepth == 0 must still balance activeDepth.
            java.util.concurrent.atomic.AtomicReference<Throwable> otherFailure =
                    new java.util.concurrent.atomic.AtomicReference<>();
            Thread other = new Thread(() -> {
                try {
                    begin().accept(null);
                    end().accept(null);
                } catch (Throwable failure) {
                    otherFailure.set(failure);
                }
            });
            other.start();
            other.join();
            assertNull(otherFailure.get(), () -> "other thread call failed: " + otherFailure.get());
            assertEquals(0, depthField.getInt(bridge), "thread switch with null args must balance activeDepth");

            // Main thread rebuilds full baseline and resumes incremental reuse.
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());
        }
    }

    /** Package-private fixture for end-to-end transformer + bridge tests. */
    static final class BridgeFixture implements AutoCloseable {
        final Loader loader;
        final World world;
        final IncrementalUpdateBridge bridge;
        private final String priorEnable;

        BridgeFixture() throws Exception {
            priorEnable = System.getProperty(IncrementalUpdateBridge.ENABLE_PROPERTY);
            System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
            loader = host();
            world = new World(loader);
            bridge = installed(loader);
        }

        boolean skipInterpolation() throws Exception {
            return (boolean) field(loader.of(N + "view/ay"), "e");
        }

        Object[] epoch() {
            return world.epoch();
        }

        @Override
        public void close() {
            bridge.close();
            if (priorEnable == null) {
                System.clearProperty(IncrementalUpdateBridge.ENABLE_PROPERTY);
            } else {
                System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, priorEnable);
            }
        }
    }

    @Test
    void closePreservesStaticConfiguredDefaults() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        set(world.model, "affecters", List.of(make(loader, N + "doc/model/affecter/glue/CGlue")));
        IncrementalUpdateBridge.setConfiguredDefault(true);
        IncrementalUpdateBridge.setAffecterConfiguredDefault(true);
        try {
            IncrementalUpdateBridge first = installed(loader);
            first.close();

            assertTrue(
                    IncrementalUpdateBridge.flagEnabled(),
                    "close() must preserve configuredDefault for subsequent bridges");
            try (IncrementalUpdateBridge second = installed(loader)) {
                assertNull(
                        second.affecterReuseRefusal(),
                        "close() must preserve configuredAffecterDefault for subsequent bridges");
                begin().accept(world.epoch());
                end().accept(world.epoch());
                begin().accept(world.epoch());
                assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
                end().accept(world.epoch());
            }
        } finally {
            IncrementalUpdateBridge.setConfiguredDefault(false);
            IncrementalUpdateBridge.setAffecterConfiguredDefault(true);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void staticTopologyRebuildsOnceAcrossFramesAndInvalidatesOnMutations() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        World otherWorld = new World(loader);
        Class<?> modelClass = loader.of(N + "doc/model/CModel");
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            // Baseline full frame: does not build topology.
            begin().accept(world.epoch());
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            set(world.parent, "dirty", false);
            set(world.child, "dirty", false);
            end().accept(world.epoch());
            assertEquals(0L, bridge.snapshot().get("topologyRebuilds"));

            // Five consecutive static-topology incremental frames: only 1 topology build total.
            for (int frame = 0; frame < 5; frame++) {
                begin().accept(world.epoch());
                form().accept(world.parentForm);
                mark().accept(world.parent, world.model);
                mark().accept(world.child, world.model);
                assertTrue((boolean) field(world.parent, "dirty"));
                assertTrue((boolean) field(world.child, "dirty"));
                set(world.parent, "dirty", false);
                set(world.child, "dirty", false);
                end().accept(world.epoch());
            }
            assertEquals(1L, bridge.snapshot().get("topologyRebuilds"));
            assertEquals(1, (int) field(modelClass, "getAllDeformersCalls"));

            // 1) documentModified bump invalidates topology cache.
            set(world.doc, "lastModified", 8L);
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            mark().accept(world.child, world.model);
            end().accept(world.epoch());
            assertEquals(2L, bridge.snapshot().get("topologyRebuilds"));

            // 2) externalMutationVersion bump invalidates topology cache.
            ExternalMutationVersion.bump();
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            mark().accept(world.child, world.model);
            end().accept(world.epoch());
            assertEquals(3L, bridge.snapshot().get("topologyRebuilds"));

            // 3) sourceReinitialized invalidates topology cache.
            ((Consumer<Object>) props().get(IncrementalUpdateBridge.REINIT_PROPERTY)).accept(world.parent);
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            mark().accept(world.child, world.model);
            end().accept(world.epoch());
            assertEquals(4L, bridge.snapshot().get("topologyRebuilds"));

            // 4) invalidate() invalidates topology cache.
            bridge.invalidate();
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            mark().accept(world.child, world.model);
            end().accept(world.epoch());
            assertEquals(5L, bridge.snapshot().get("topologyRebuilds"));

            // 5) Model switch invalidates topology cache.
            begin().accept(otherWorld.epoch());
            end().accept(otherWorld.epoch());
            begin().accept(otherWorld.epoch());
            mark().accept(otherWorld.child, otherWorld.model);
            end().accept(otherWorld.epoch());
            assertEquals(6L, bridge.snapshot().get("topologyRebuilds"));
        }
    }

    @Test
    void deepDeformerTreeMemoizesCleanAncestorsInAmortizedLinearCalls() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        String M = N + "doc/model/";
        int chains = 40;
        int depth = 15; // 600 deformers, depth 15
        List<Object> allDeformers = new ArrayList<>(chains * depth);
        Map<Object, Object> guidMap = new HashMap<>(chains * depth * 2);
        Object[][] tree = new Object[chains][depth];
        Object[][] forms = new Object[chains][depth];
        for (int c = 0; c < chains; c++) {
            Object parentGuid = null;
            for (int d = 0; d < depth; d++) {
                Object def = make(loader, M + "deformer/ACDeformer");
                Object form = make(loader, M + "deformer/warp/CWarpDeformerForm");
                Object guid = make(loader, "com/live2d/type/CDeformerGuid");
                set(def, "iform", form);
                set(def, "guid", guid);
                set(def, "tguid", parentGuid);
                set(def, "transform", make(loader, "com/live2d/doc/selection/d"));
                tree[c][d] = def;
                forms[c][d] = form;
                allDeformers.add(def);
                guidMap.put(guid, def);
                parentGuid = guid;
            }
        }
        set(world.model, "deformers", allDeformers);
        set(world.model, "guidMap", guidMap);

        Class<?> modelClass = loader.of(M + "CModel");
        Class<?> deformerClass = loader.of(M + "deformer/ACDeformer");
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            // Baseline full frame.
            begin().accept(world.epoch());
            for (Object def : allDeformers) {
                mark().accept(def, world.model);
                set(def, "dirty", false);
            }
            end().accept(world.epoch());

            // Frame 1 (incremental): builds topology once, drags chain 0's root (15 dirty, 585 clean).
            // Visit leaves-first (worst case for unmemoized ancestor walk!).
            begin().accept(world.epoch());
            form().accept(forms[0][0]);
            for (int d = depth - 1; d >= 0; d--) {
                for (int c = 0; c < chains; c++) {
                    mark().accept(tree[c][d], world.model);
                }
            }
            for (int c = 0; c < chains; c++) {
                for (int d = 0; d < depth; d++) {
                    assertEquals(c == 0, (boolean) field(tree[c][d], "dirty"), "chain " + c + " depth " + d);
                    set(tree[c][d], "dirty", false);
                }
            }
            end().accept(world.epoch());
            assertEquals(1L, bridge.snapshot().get("topologyRebuilds"));

            // Reset counters and run 10 steady-state frames dragging a single parameter (chain 0 root).
            set(modelClass, "getAllDeformersCalls", 0);
            set(modelClass, "getDeformerCalls", 0);
            set(deformerClass, "getTargetDeformerGuidCalls", 0);
            set(deformerClass, "getDirtyCalls", 0);

            int frames = 10;
            for (int frame = 0; frame < frames; frame++) {
                begin().accept(world.epoch());
                form().accept(forms[0][0]);
                for (int d = depth - 1; d >= 0; d--) {
                    for (int c = 0; c < chains; c++) {
                        mark().accept(tree[c][d], world.model);
                    }
                }
                for (int c = 0; c < chains; c++) {
                    for (int d = 0; d < depth; d++) {
                        assertEquals(c == 0, (boolean) field(tree[c][d], "dirty"));
                        set(tree[c][d], "dirty", false);
                    }
                }
                end().accept(world.epoch());
            }

            assertEquals(1L, bridge.snapshot().get("topologyRebuilds"), "topology must not rebuild in static frames");
            assertEquals(0, (int) field(modelClass, "getAllDeformersCalls"), "zero getAllDeformers calls after cache");
            assertEquals(0, (int) field(modelClass, "getDeformerCalls"), "zero getDeformer calls with topology cache");
            assertEquals(
                    0,
                    (int) field(deformerClass, "getTargetDeformerGuidCalls"),
                    "zero getTargetDeformerGuid calls with topology cache");
            int dirtyCallsPerFrame = (int) field(deformerClass, "getDirtyCalls") / frames;
            assertTrue(
                    dirtyCallsPerFrame <= allDeformers.size() * 2,
                    "cleanDeformers memoization must keep getDirty calls O(D), observed " + dirtyCallsPerFrame);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void artPathAndGlueModelAdmittedWithProbeZeroMismatch() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        String M = N + "doc/model/";
        Object artPath = make(loader, M + "drawable/artPath/CArtPath");
        Object pathForm = make(loader, M + "drawable/artPath/CArtPathForm");
        Object points = make(loader, "com/live2d/type/CArrayList");
        Object point = make(loader, M + "drawable/artPath/CArtPathPoint");
        Object curve = make(loader, "com/live2d/graphics/splineCurve/CSplineCurvePoint");
        Object vec = make(loader, "com/live2d/graphics3d/type/GVector2");
        set(vec, "x", 3.5f);
        set(vec, "y", -1.25f);
        set(curve, "p", vec);
        set(curve, "s", vec);
        set(curve, "e", vec);
        set(point, "curve", curve);
        set(point, "width", 2.0f);
        set(point, "opacity", 1.0f);
        ((List<Object>) points).add(point);
        set(pathForm, "points", points);
        set(artPath, "form", pathForm);

        Object glue = make(loader, M + "affecter/glue/CGlue");
        set(world.model, "paths", List.of(artPath));
        set(world.model, "affecters", List.of(glue));
        set(world.model, "drawables", List.of(world.mesh, artPath));

        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        System.setProperty(IncrementalUpdateBridge.PROBE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            Consumer<Object> reinit = (Consumer<Object>) props().get(IncrementalUpdateBridge.REINIT_PROPERTY);

            // Epoch 1: forced full baseline.
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            reinit.accept(artPath);
            end().accept(world.epoch());

            // Epoch 2: narrowed incremental frame with ArtPath + CGlue.
            begin().accept(world.epoch());
            assertTrue(
                    (boolean) field(loader.of(N + "view/ay"), "e"),
                    "ArtPath + CGlue model must enter incremental mode");
            mark().accept(world.parent, world.model);
            mark().accept(world.child, world.model);
            assertSame(
                    world.deformedOut,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}),
                    "unaffected ArtMesh must skip deformation");
            // Cubism's native ArtPath pass calls CArtPathSource.reinitInstance(artPath) mid-frame.
            reinit.accept(artPath);
            assertFalse(
                    (boolean) field(loader.of(N + "view/ay"), "e"),
                    "in-frame CArtPath reinit must turn off skipInterpolation so ArtPaths interpolate natively");
            end().accept(world.epoch());

            // Epoch 3: forced full probe comparison against epoch 2.
            begin().accept(world.epoch());
            assertFalse((boolean) field(loader.of(N + "view/ay"), "e"));
            reinit.accept(artPath);
            end().accept(world.epoch());

            Map<String, Long> stats = bridge.snapshot();
            assertEquals(1L, stats.get("probePairs"));
            assertEquals(0L, stats.get("probeMismatch"));
            assertEquals(1L, stats.get("meshSkipped"));

            // Epoch 4: incremental reuse resumes because in-frame CArtPath reinit preserved the baseline.
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            end().accept(world.epoch());

            // Out-of-frame CArtPath reinit (e.g. Undo/Redo) must invalidate the baseline.
            reinit.accept(artPath);
            begin().accept(world.epoch());
            assertFalse(
                    (boolean) field(loader.of(N + "view/ay"), "e"),
                    "out-of-frame CArtPath reinit must invalidate baseline");
            end().accept(world.epoch());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void concurrentForeignInvalidationDuringLockFreeHotPathRecoversCleanly() throws Exception {
        Loader loader = host();
        World world = new World(loader);
        System.setProperty(IncrementalUpdateBridge.ENABLE_PROPERTY, "true");
        try (IncrementalUpdateBridge bridge = installed(loader)) {
            Consumer<Object> reinit = (Consumer<Object>) props().get(IncrementalUpdateBridge.REINIT_PROPERTY);
            java.util.concurrent.atomic.AtomicBoolean running = new java.util.concurrent.atomic.AtomicBoolean(true);
            java.util.concurrent.atomic.AtomicReference<Throwable> foreignError =
                    new java.util.concurrent.atomic.AtomicReference<>();
            Thread invalidator = new Thread(() -> {
                try {
                    while (running.get()) {
                        reinit.accept(world.parent);
                        Thread.yield();
                    }
                } catch (Throwable failure) {
                    foreignError.set(failure);
                }
            });
            invalidator.start();
            try {
                for (int i = 0; i < 200; i++) {
                    begin().accept(world.epoch());
                    form().accept(world.parentForm);
                    mark().accept(world.parent, world.model);
                    mark().accept(world.child, world.model);
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh});
                    set(world.parent, "dirty", false);
                    set(world.child, "dirty", false);
                    end().accept(world.epoch());
                }
            } finally {
                running.set(false);
                invalidator.join();
            }
            assertNull(foreignError.get(), () -> "foreign invalidation thread threw: " + foreignError.get());

            // After contention stops, a full baseline restores clean incremental reuse.
            bridge.invalidate();
            begin().accept(world.epoch());
            end().accept(world.epoch());
            begin().accept(world.epoch());
            assertTrue((boolean) field(loader.of(N + "view/ay"), "e"));
            assertSame(
                    world.deformedOut,
                    deform().apply(new Object[] {world.meshForm, world.child, world.deformedOut, world.mesh}));
            end().accept(world.epoch());
        }
    }
}
