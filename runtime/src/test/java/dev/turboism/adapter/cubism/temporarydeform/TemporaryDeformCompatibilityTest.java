package dev.turboism.adapter.cubism.temporarydeform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostBindingTable;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformPointerEvent;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformRenderScene;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformSession;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformTool;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies cross-version compatibility of {@code TemporaryDeform} point material uniform writes
 * (Cubism 5.0-5.2 two-arg vs. 5.3+ three-arg {@code GMaterial}) and versioned
 * {@code bezierCacheKeyClass} resolution across all 21 reviewed Cubism Editor versions.
 */
final class TemporaryDeformCompatibilityTest {

    private static final String KEY_50_51 = "com.live2d.cubism.doc.model.extension.warpBezier.a";
    private static final String KEY_512_523 = "com.live2d.cubism.doc.model.extension.warpBezier.c";
    private static final String KEY_53_PLUS = "com.live2d.cubism.doc.model.extension.warpBezier.d";

    private static final Set<String> VERSIONS_KEY_A =
            Set.of("5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01");
    private static final Set<String> VERSIONS_KEY_C =
            Set.of("5.1.02", "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03");
    private static final Set<String> VERSIONS_KEY_D =
            Set.of("5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05");

    @Test
    void applyPointMaterialSupportsTwoArgGMaterialForCubism50To52() throws Exception {
        final MaterialHostLoader loader = new MaterialHostLoader(false);
        final TemporaryDeformHostProfile profile =
                TemporaryDeformHostProfile.forVersion("5.0.00").orElseThrow();
        final NativeTemporaryDeformHandlerAdapter adapter =
                new NativeTemporaryDeformHandlerAdapter(profile, loader, dummyTool(), () -> {}, () -> {}, () -> {});

        final Class<?> materialClass = loader.loadClass("com.live2d.graphics3d.material.GMaterial");
        final Object material = materialClass.getConstructor().newInstance();
        final Object renderer = new FakePointRenderer(material);

        adapter.applyPointMaterial(
                renderer, new UiColor(0.25F, 0.5F, 0.75F, 1.0F), new UiColor(1.0F, 0.1F, 0.2F, 0.8F));

        @SuppressWarnings("unchecked")
        final Map<String, Object> colors =
                (Map<String, Object>) materialClass.getField("colors").get(material);
        @SuppressWarnings("unchecked")
        final Map<String, Object> vectors =
                (Map<String, Object>) materialClass.getField("vectors").get(material);

        assertEquals(Set.of("innerColor", "outerColor"), colors.keySet());
        assertEquals(Set.of("pointSteps"), vectors.keySet());
        assertNotNull(colors.get("innerColor"));
        assertNotNull(colors.get("outerColor"));

        final Object steps = vectors.get("pointSteps");
        final float[] coords = (float[]) steps.getClass().getField("values").get(steps);
        assertEquals(0.5F, coords[0], 1e-5F);
        assertEquals(0.45F, coords[1], 1e-5F);
        assertEquals(0.25F, coords[2], 1e-5F);
        assertEquals(0.2F, coords[3], 1e-5F);
    }

    @Test
    void applyPointMaterialSupportsThreeArgGMaterialForCubism53Plus() throws Exception {
        final MaterialHostLoader loader = new MaterialHostLoader(true);
        final TemporaryDeformHostProfile profile =
                TemporaryDeformHostProfile.forVersion("5.3.05").orElseThrow();
        final NativeTemporaryDeformHandlerAdapter adapter =
                new NativeTemporaryDeformHandlerAdapter(profile, loader, dummyTool(), () -> {}, () -> {}, () -> {});

        final Class<?> materialClass = loader.loadClass("com.live2d.graphics3d.material.GMaterial");
        final Object material = materialClass.getConstructor().newInstance();
        final Object renderer = new FakePointRenderer(material);

        adapter.applyPointMaterial(renderer, new UiColor(0.1F, 0.2F, 0.3F, 1.0F), new UiColor(0.9F, 0.8F, 0.7F, 1.0F));

        @SuppressWarnings("unchecked")
        final Map<String, Object> colors =
                (Map<String, Object>) materialClass.getField("colors").get(material);
        @SuppressWarnings("unchecked")
        final Map<String, Object> vectors =
                (Map<String, Object>) materialClass.getField("vectors").get(material);
        @SuppressWarnings("unchecked")
        final Map<String, Object> thirdArgs =
                (Map<String, Object>) materialClass.getField("thirdArgs").get(material);

        assertEquals(Set.of("innerColor", "outerColor"), colors.keySet());
        assertEquals(Set.of("pointSteps"), vectors.keySet());
        assertTrue(thirdArgs.containsKey("innerColor"));
        assertTrue(thirdArgs.containsKey("outerColor"));
        assertTrue(thirdArgs.containsKey("pointSteps"));
        assertNull(thirdArgs.get("innerColor"));
        assertNull(thirdArgs.get("outerColor"));
        assertNull(thirdArgs.get("pointSteps"));
    }

    @Test
    void everyReviewedVersionResolvesConsistentBezierCacheKeyClassAndPreservesTargetScope() {
        final Set<String> reviewed = new TreeSet<>(ReviewedHostArtifacts.reviewedCubismVersions());
        assertTrue(!reviewed.isEmpty());

        for (final String version : reviewed) {
            final TemporaryDeformHostProfile profile =
                    TemporaryDeformHostProfile.forVersion(version).orElseThrow();
            final String expectedKeyClass;
            if (VERSIONS_KEY_A.contains(version)) {
                expectedKeyClass = KEY_50_51;
            } else if (VERSIONS_KEY_C.contains(version)) {
                expectedKeyClass = KEY_512_523;
            } else if (VERSIONS_KEY_D.contains(version)) {
                expectedKeyClass = KEY_53_PLUS;
            } else {
                throw new AssertionError("Unclassified reviewed Cubism version: " + version);
            }

            assertEquals(expectedKeyClass, profile.bezierCacheKeyClassName(), "profile mismatch on " + version);
            assertEquals(
                    expectedKeyClass,
                    ReviewedResourceTable.hostSymbol(version, "bezierCacheKeyClass"),
                    "host-symbols mismatch on " + version);
            assertEquals(3, profile.targetClassNames().size(), "transformer scope must stay 3 classes on " + version);
            assertFalse(
                    profile.targetClassNames().contains(expectedKeyClass.replace('.', '/')),
                    "bezier cache key must not enter transformer target scope on " + version);
        }
    }

    @Test
    void warpDeformerTargetBuildsVersionedBezierCacheKeyAcrossAllThreeVersionGroups() throws Exception {
        verifyWarpBezierCacheResolution("5.0.00", KEY_50_51);
        verifyWarpBezierCacheResolution("5.1.02", KEY_512_523);
        verifyWarpBezierCacheResolution("5.3.00", KEY_53_PLUS);
    }

    @Test
    void everyReviewedVersionResolvesModelClassAndParentDeformersBinding() {
        final HostBindingTable.Table table = HostBindingTable.load(TemporaryDeformHostBindings.TABLE);
        final Set<String> reviewed = new TreeSet<>(ReviewedHostArtifacts.reviewedCubismVersions());
        assertTrue(!reviewed.isEmpty());

        for (final String version : reviewed) {
            assertEquals(
                    "com/live2d/cubism/doc/model/CModel",
                    table.requireClass(version, "model").internalName(),
                    "model class alias mismatch on " + version);
            final HostBindingTable.BindingSpec parentDeformers =
                    table.requireBinding(version, "controllableSourceGetAllParentDeformers");
            assertEquals("getAllParentDeformers", parentDeformers.member(), "member mismatch on " + version);
            assertEquals("()Ljava/lang/Iterable;", parentDeformers.descriptor(), "descriptor mismatch on " + version);
        }
    }

    private static void verifyWarpBezierCacheResolution(final String version, final String expectedKeyClass)
            throws Exception {
        final TemporaryDeformHostProfile profile =
                TemporaryDeformHostProfile.forVersion(version).orElseThrow();
        assertEquals(expectedKeyClass, profile.bezierCacheKeyClassName());

        final BezierHostLoader loader = new BezierHostLoader(expectedKeyClass);
        final Class<?> gridClass = loader.loadClass("com.live2d.cubism.doc.model.deformer.warp.bezier.CBezierGrid");
        final Object grid = gridClass.getConstructor(Object[][].class).newInstance((Object)
                new Object[][] {{new FakeBezierPt(12.5F, -7.25F)}});
        final Class<?> cacheClass = loader.loadClass("fixture.FakeBezierCache");
        final Object cache = cacheClass.getConstructor(gridClass).newInstance(grid);
        final Class<?> extClass =
                loader.loadClass("com.live2d.cubism.doc.model.extension.warpBezier.CWarpDeformerBezierExtension");
        final Object extension = extClass.getConstructor(Object.class).newInstance(cache);

        final FakeWarpSource source = new FakeWarpSource("Warp_" + version, List.of(extension));
        final FakeWarpDeformer deformer = new FakeWarpDeformer(source);
        final NativeWarpDeformerTargetAdapter adapter = new NativeWarpDeformerTargetAdapter(
                deformer, new Object(), 2, loader, profile.bezierCacheKeyClassName());

        adapter.snapshotStrokeBaseline();
        final Optional<TemporaryDeformContext.GridLayer> resolved = adapter.bezierGrid();
        assertTrue(resolved.isPresent(), "Expected Bezier grid to resolve for Cubism " + version);
        assertEquals(1, resolved.get().rows());
        assertEquals(1, resolved.get().columns());
        assertEquals(List.of(new Point2(12.5F, -7.25F)), resolved.get().points());

        final Object capturedKey = extClass.getField("lastKey").get(extension);
        assertNotNull(capturedKey, "setupBezier must receive constructed cache key for " + version);
        assertEquals(expectedKeyClass, capturedKey.getClass().getName());
        assertEquals(3, capturedKey.getClass().getField("a").getInt(capturedKey));
        assertEquals(4, capturedKey.getClass().getField("b").getInt(capturedKey));
        assertEquals(2, capturedKey.getClass().getField("c").getInt(capturedKey));
        assertEquals(5, capturedKey.getClass().getField("d").getInt(capturedKey));
        assertEquals(0, capturedKey.getClass().getField("e").getInt(capturedKey));
        assertEquals(9, capturedKey.getClass().getField("f").getInt(capturedKey));
    }

    private static TemporaryDeformTool dummyTool() {
        return new TemporaryDeformTool() {
            @Override
            public String id() {
                return "compat-test";
            }

            @Override
            public String label() {
                return "Compat Test";
            }

            @Override
            public TemporaryDeformSession createSession(final TemporaryDeformContext context) {
                return new TemporaryDeformSession() {
                    @Override
                    public void onPointerPress(final TemporaryDeformPointerEvent event) {}

                    @Override
                    public void onPointerDrag(final TemporaryDeformPointerEvent event) {}

                    @Override
                    public TemporaryDeformRenderScene render(final float cameraScale, final boolean valid) {
                        return TemporaryDeformRenderScene.EMPTY;
                    }
                };
            }
        };
    }

    public static final class FakePointRenderer {
        private final Object material;

        FakePointRenderer(final Object material) {
            this.material = material;
        }

        public Object getMaterial() {
            return material;
        }
    }

    public static final class FakeVec2 {
        private final float x;
        private final float y;

        FakeVec2(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }
    }

    public static final class FakeBezierPt {
        private final FakeVec2 anchor;

        FakeBezierPt(final float x, final float y) {
            this.anchor = new FakeVec2(x, y);
        }

        public FakeVec2 getAnchor() {
            return anchor;
        }

        public FakeVec2 getCn() {
            return null;
        }

        public FakeVec2 getCs() {
            return null;
        }

        public FakeVec2 getCw() {
            return null;
        }

        public FakeVec2 getCe() {
            return null;
        }
    }

    public static final class FakeWarpSource {
        private final String id;
        private final List<Object> extensions;

        FakeWarpSource(final String id, final List<Object> extensions) {
            this.id = id;
            this.extensions = extensions;
        }

        public String getId() {
            return id;
        }

        public int getCol() {
            return 2;
        }

        public int getRow() {
            return 5;
        }

        public int getUpdateVersion() {
            return 9;
        }

        public List<Object> getExtensions() {
            return extensions;
        }
    }

    public static final class FakeWarpDeformer {
        private final FakeWarpSource source;

        FakeWarpDeformer(final FakeWarpSource source) {
            this.source = source;
        }

        public FakeWarpSource getSource() {
            return source;
        }

        public List<Object> getAllPointRefEx() {
            return List.of();
        }

        public List<Object> getBezierControllerCache_forEditor() {
            return List.of();
        }
    }

    /** Isolated host classloader defining GMaterial with either 2-arg (5.0-5.2) or 3-arg (5.3+) methods. */
    private static final class MaterialHostLoader extends ClassLoader {
        private final boolean threeArgMaterial;
        private final Map<String, Class<?>> defined = new HashMap<>();

        private static final Set<String> SIMULATED_CLASSES = Set.of(
                "com.live2d.cubism.view.context.temporaryHandler.d",
                "com.live2d.type.CColor",
                "com.live2d.graphics3d.type.GVector4",
                "com.live2d.graphics3d.material.GMaterial");

        MaterialHostLoader(final boolean threeArgMaterial) {
            super(TemporaryDeformCompatibilityTest.class.getClassLoader());
            this.threeArgMaterial = threeArgMaterial;
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (SIMULATED_CLASSES.contains(name)) {
                final Class<?> loaded = findClass(name);
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
            return super.loadClass(name, resolve);
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final Class<?> cached = defined.get(name);
            if (cached != null) {
                return cached;
            }
            final byte[] bytes =
                    switch (name) {
                        case "com.live2d.cubism.view.context.temporaryHandler.d" ->
                            defineEmptyInterface("com/live2d/cubism/view/context/temporaryHandler/d");
                        case "com.live2d.type.CColor" -> defineCColor();
                        case "com.live2d.graphics3d.type.GVector4" -> defineGVector4();
                        case "com.live2d.graphics3d.material.GMaterial" -> defineGMaterial(threeArgMaterial);
                        default -> throw new ClassNotFoundException(name);
                    };
            final Class<?> loaded = defineClass(name, bytes, 0, bytes.length);
            defined.put(name, loaded);
            return loaded;
        }

        private static byte[] defineEmptyInterface(final String internalName) {
            final ClassWriter cw = new ClassWriter(0);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                    internalName,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] defineCColor() {
            final String internal = "com/live2d/type/CColor";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internal, null, "java/lang/Object", null);
            final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FFFF)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor premul = cw.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                    "toPremultiplied$default",
                    "(Lcom/live2d/type/CColor;FFFFILjava/lang/Object;)Lcom/live2d/type/CColor;",
                    null,
                    null);
            premul.visitCode();
            premul.visitVarInsn(Opcodes.ALOAD, 0);
            premul.visitInsn(Opcodes.ARETURN);
            premul.visitMaxs(0, 0);
            premul.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] defineGVector4() {
            final String internal = "com/live2d/graphics3d/type/GVector4";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internal, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "values", "[F", null, null)
                    .visitEnd();

            final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitInsn(Opcodes.ICONST_4);
            ctor.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_FLOAT);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, internal, "values", "[F");
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor set = cw.visitMethod(Opcodes.ACC_PUBLIC, "set", "(IF)V", null, null);
            set.visitCode();
            set.visitVarInsn(Opcodes.ALOAD, 0);
            set.visitFieldInsn(Opcodes.GETFIELD, internal, "values", "[F");
            set.visitVarInsn(Opcodes.ILOAD, 1);
            set.visitVarInsn(Opcodes.FLOAD, 2);
            set.visitInsn(Opcodes.FASTORE);
            set.visitInsn(Opcodes.RETURN);
            set.visitMaxs(0, 0);
            set.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] defineGMaterial(final boolean threeArg) {
            final String internal = "com/live2d/graphics3d/material/GMaterial";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internal, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "colors", "Ljava/util/Map;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "vectors", "Ljava/util/Map;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "thirdArgs", "Ljava/util/Map;", null, null)
                    .visitEnd();

            final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            for (final String field : List.of("colors", "vectors", "thirdArgs")) {
                ctor.visitVarInsn(Opcodes.ALOAD, 0);
                ctor.visitTypeInsn(Opcodes.NEW, "java/util/HashMap");
                ctor.visitInsn(Opcodes.DUP);
                ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/util/HashMap", "<init>", "()V", false);
                ctor.visitFieldInsn(Opcodes.PUTFIELD, internal, field, "Ljava/util/Map;");
            }
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final String colorDesc = threeArg
                    ? "(Ljava/lang/String;Lcom/live2d/type/CColor;Ljava/lang/Integer;)V"
                    : "(Ljava/lang/String;Lcom/live2d/type/CColor;)V";
            final MethodVisitor setColor =
                    cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "setColor", colorDesc, null, null);
            setColor.visitCode();
            setColor.visitVarInsn(Opcodes.ALOAD, 0);
            setColor.visitFieldInsn(Opcodes.GETFIELD, internal, "colors", "Ljava/util/Map;");
            setColor.visitVarInsn(Opcodes.ALOAD, 1);
            setColor.visitVarInsn(Opcodes.ALOAD, 2);
            setColor.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    "java/util/Map",
                    "put",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                    true);
            setColor.visitInsn(Opcodes.POP);
            if (threeArg) {
                setColor.visitVarInsn(Opcodes.ALOAD, 0);
                setColor.visitFieldInsn(Opcodes.GETFIELD, internal, "thirdArgs", "Ljava/util/Map;");
                setColor.visitVarInsn(Opcodes.ALOAD, 1);
                setColor.visitVarInsn(Opcodes.ALOAD, 3);
                setColor.visitMethodInsn(
                        Opcodes.INVOKEINTERFACE,
                        "java/util/Map",
                        "put",
                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                        true);
                setColor.visitInsn(Opcodes.POP);
            }
            setColor.visitInsn(Opcodes.RETURN);
            setColor.visitMaxs(0, 0);
            setColor.visitEnd();

            final String vecDesc = threeArg
                    ? "(Ljava/lang/String;Lcom/live2d/graphics3d/type/GVector4;Ljava/lang/Integer;)V"
                    : "(Ljava/lang/String;Lcom/live2d/graphics3d/type/GVector4;)V";
            final MethodVisitor setVec4 =
                    cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "setVector4", vecDesc, null, null);
            setVec4.visitCode();
            setVec4.visitVarInsn(Opcodes.ALOAD, 0);
            setVec4.visitFieldInsn(Opcodes.GETFIELD, internal, "vectors", "Ljava/util/Map;");
            setVec4.visitVarInsn(Opcodes.ALOAD, 1);
            setVec4.visitVarInsn(Opcodes.ALOAD, 2);
            setVec4.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    "java/util/Map",
                    "put",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                    true);
            setVec4.visitInsn(Opcodes.POP);
            if (threeArg) {
                setVec4.visitVarInsn(Opcodes.ALOAD, 0);
                setVec4.visitFieldInsn(Opcodes.GETFIELD, internal, "thirdArgs", "Ljava/util/Map;");
                setVec4.visitVarInsn(Opcodes.ALOAD, 1);
                setVec4.visitVarInsn(Opcodes.ALOAD, 3);
                setVec4.visitMethodInsn(
                        Opcodes.INVOKEINTERFACE,
                        "java/util/Map",
                        "put",
                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                        true);
                setVec4.visitInsn(Opcodes.POP);
            }
            setVec4.visitInsn(Opcodes.RETURN);
            setVec4.visitMaxs(0, 0);
            setVec4.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }
    }

    /** Isolated host classloader defining one versioned 6-int cache key class and CWarpDeformerBezierExtension. */
    private static final class BezierHostLoader extends ClassLoader {
        private final String activeKeyClassName;
        private final Map<String, Class<?>> defined = new HashMap<>();

        BezierHostLoader(final String activeKeyClassName) {
            super(TemporaryDeformCompatibilityTest.class.getClassLoader());
            this.activeKeyClassName = activeKeyClassName;
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (name.equals(activeKeyClassName)
                    || KEY_53_PLUS.equals(name)
                    || "com.live2d.cubism.doc.model.deformer.warp.bezier.CBezierGrid".equals(name)
                    || "fixture.FakeBezierCache".equals(name)
                    || "com.live2d.cubism.doc.model.extension.warpBezier.CWarpDeformerBezierExtension".equals(name)) {
                final Class<?> loaded = findClass(name);
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
            return super.loadClass(name, resolve);
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final Class<?> cached = defined.get(name);
            if (cached != null) {
                return cached;
            }
            final byte[] bytes;
            if (name.equals(activeKeyClassName)) {
                bytes = defineSixIntKeyClass(name.replace('.', '/'));
            } else if (KEY_53_PLUS.equals(name)) {
                // On 5.0-5.2, warpBezier.d exists but has NO 6-int constructor.
                bytes = defineDecoyKeyClass(name.replace('.', '/'));
            } else if ("com.live2d.cubism.doc.model.deformer.warp.bezier.CBezierGrid".equals(name)) {
                bytes = defineCBezierGrid();
            } else if ("fixture.FakeBezierCache".equals(name)) {
                bytes = defineFakeBezierCache();
            } else if ("com.live2d.cubism.doc.model.extension.warpBezier.CWarpDeformerBezierExtension".equals(name)) {
                bytes = defineBezierExtension(activeKeyClassName.replace('.', '/'));
            } else {
                throw new ClassNotFoundException(name);
            }
            final Class<?> loaded = defineClass(name, bytes, 0, bytes.length);
            defined.put(name, loaded);
            return loaded;
        }

        private static byte[] defineSixIntKeyClass(final String internalName) {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
            for (final String f : List.of("a", "b", "c", "d", "e", "f")) {
                cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, f, "I", null, null)
                        .visitEnd();
            }
            final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(IIIIII)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            final String[] fields = {"a", "b", "c", "d", "e", "f"};
            for (int i = 0; i < fields.length; i++) {
                ctor.visitVarInsn(Opcodes.ALOAD, 0);
                ctor.visitVarInsn(Opcodes.ILOAD, i + 1);
                ctor.visitFieldInsn(Opcodes.PUTFIELD, internalName, fields[i], "I");
            }
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] defineDecoyKeyClass(final String internalName) {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
            final MethodVisitor ctor =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/Object;)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] defineCBezierGrid() {
            final String internal = "com/live2d/cubism/doc/model/deformer/warp/bezier/CBezierGrid";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internal, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "refs", "[[Ljava/lang/Object;", null, null)
                    .visitEnd();

            final MethodVisitor ctor =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "([[Ljava/lang/Object;)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.ALOAD, 1);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, internal, "refs", "[[Ljava/lang/Object;");
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor getRefs =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getBezierPtRef", "()[[Ljava/lang/Object;", null, null);
            getRefs.visitCode();
            getRefs.visitVarInsn(Opcodes.ALOAD, 0);
            getRefs.visitFieldInsn(Opcodes.GETFIELD, internal, "refs", "[[Ljava/lang/Object;");
            getRefs.visitInsn(Opcodes.ARETURN);
            getRefs.visitMaxs(0, 0);
            getRefs.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] defineFakeBezierCache() {
            final String internal = "fixture/FakeBezierCache";
            final String gridDesc = "Lcom/live2d/cubism/doc/model/deformer/warp/bezier/CBezierGrid;";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internal, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "grid", gridDesc, null, null)
                    .visitEnd();

            final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + gridDesc + ")V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.ALOAD, 1);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, internal, "grid", gridDesc);
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor getter = cw.visitMethod(Opcodes.ACC_PUBLIC, "a", "()" + gridDesc, null, null);
            getter.visitCode();
            getter.visitVarInsn(Opcodes.ALOAD, 0);
            getter.visitFieldInsn(Opcodes.GETFIELD, internal, "grid", gridDesc);
            getter.visitInsn(Opcodes.ARETURN);
            getter.visitMaxs(0, 0);
            getter.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] defineBezierExtension(final String keyInternalName) {
            final String internal = "com/live2d/cubism/doc/model/extension/warpBezier/CWarpDeformerBezierExtension";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internal, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "cache", "Ljava/lang/Object;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "lastKey", "Ljava/lang/Object;", null, null)
                    .visitEnd();

            final MethodVisitor ctor =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/Object;)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.ALOAD, 1);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, internal, "cache", "Ljava/lang/Object;");
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor getCol = cw.visitMethod(Opcodes.ACC_PUBLIC, "getBezierCol", "()I", null, null);
            getCol.visitCode();
            getCol.visitInsn(Opcodes.ICONST_3);
            getCol.visitInsn(Opcodes.IRETURN);
            getCol.visitMaxs(0, 0);
            getCol.visitEnd();

            final MethodVisitor getRow = cw.visitMethod(Opcodes.ACC_PUBLIC, "getBezierRow", "()I", null, null);
            getRow.visitCode();
            getRow.visitInsn(Opcodes.ICONST_4);
            getRow.visitInsn(Opcodes.IRETURN);
            getRow.visitMaxs(0, 0);
            getRow.visitEnd();

            final String setupDesc =
                    "(Ljava/lang/Object;Ljava/lang/Object;L" + keyInternalName + ";)Ljava/lang/Object;";
            final MethodVisitor setup =
                    cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "setupBezier", setupDesc, null, null);
            setup.visitCode();
            setup.visitVarInsn(Opcodes.ALOAD, 0);
            setup.visitVarInsn(Opcodes.ALOAD, 3);
            setup.visitFieldInsn(Opcodes.PUTFIELD, internal, "lastKey", "Ljava/lang/Object;");
            setup.visitVarInsn(Opcodes.ALOAD, 0);
            setup.visitFieldInsn(Opcodes.GETFIELD, internal, "cache", "Ljava/lang/Object;");
            setup.visitInsn(Opcodes.ARETURN);
            setup.visitMaxs(0, 0);
            setup.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }
    }
}
