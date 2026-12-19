package dev.turboism.adapter.cubism.optimization.extendedinterpolation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.objectweb.asm.Opcodes.*;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

final class ExtendedInterpolationSetupBridgeTest {

    private static final String EXTENSION = ExtendedInterpolationSetupTarget.EXTENSION;
    private static final String CONTROLLABLE = "com/live2d/cubism/doc/model/ACParameterControllableSource";
    private static final String GRID = "com/live2d/cubism/doc/model/interpolator/KeyformGridSource";
    private static final String BINDING = "com/live2d/cubism/doc/model/interpolator/KeyformBindingSource";
    private static final String EXT_TYPE =
            "com/live2d/cubism/doc/model/interpolator/extendedInterpolation/ExtendedInterpolationType";
    private static final String MORPH_SET =
            "com/live2d/cubism/doc/model/morphTarget/extendedInterpolation/ExtendedKeyFormMorphTargetSet";
    private static final String PROBE_CLASS =
            "dev/turboism/adapter/cubism/optimization/extendedinterpolation/ExtendedInterpolationSetupBridgeTest$Probe";

    /** Records fixture class initialization from the isolated fixture loader. */
    public static final class Probe {
        private static final java.util.concurrent.atomic.AtomicInteger EXT_TYPE_INITIALIZATIONS =
                new java.util.concurrent.atomic.AtomicInteger();

        public static void recordExtTypeInitialization() {
            EXT_TYPE_INITIALIZATIONS.incrementAndGet();
        }

        static int extTypeInitializations() {
            return EXT_TYPE_INITIALIZATIONS.get();
        }

        static void reset() {
            EXT_TYPE_INITIALIZATIONS.set(0);
        }
    }

    private FixtureLoader loader;
    private ExtendedInterpolationSetupBridge bridge;

    private static final class FixtureLoader extends ClassLoader {
        FixtureLoader() {
            super(ExtendedInterpolationSetupBridgeTest.class.getClassLoader());
        }

        Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name.replace('/', '.'), bytes, 0, bytes.length);
        }

        Class<?> type(final String name) throws ClassNotFoundException {
            return Class.forName(name.replace('/', '.'), true, this);
        }

        void setStatic(final String name, final String field, final Object value) throws Exception {
            type(name).getField(field).set(null, value);
        }

        Object getStatic(final String name, final String field) throws Exception {
            return type(name).getField(field).get(null);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        loader = new FixtureLoader();
        loader.define(EXT_TYPE, fixtureExtType());
        loader.define(BINDING, fixtureBinding());
        loader.define(GRID, fixtureGrid());
        loader.define(CONTROLLABLE, fixtureControllable());
        loader.define(MORPH_SET, fixtureMorphSet());
        loader.define(EXTENSION, fixtureExtension());
        seedHealthyFixtureState();
        bridge = newBridge();
        bridge.install();
    }

    @AfterEach
    void tearDown() {
        if (bridge != null) bridge.close();
        ExtendedInterpolationSetupBridge.clearNativeEditIntent();
        System.getProperties().remove(ExtendedInterpolationSetupBridge.CONSULT_PROPERTY);
        System.getProperties().remove(ExtendedInterpolationSetupBridge.STATS_PROPERTY);
        System.getProperties().remove(ExtendedInterpolationSetupBridge.GENERAL_INCREMENTAL_PROPERTY);
    }

    @Test
    void constructorDoesNotInitializeHostEnumClass() throws Exception {
        final FixtureLoader fresh = new FixtureLoader();
        fresh.define(EXT_TYPE, fixtureExtType());
        fresh.define(BINDING, fixtureBinding());
        fresh.define(GRID, fixtureGrid());
        fresh.define(CONTROLLABLE, fixtureControllable());
        fresh.define(MORPH_SET, fixtureMorphSet());
        fresh.define(EXTENSION, fixtureExtension());
        Probe.reset();

        final ExtendedInterpolationSetupBridge freshBridge = new ExtendedInterpolationSetupBridge(fresh);
        freshBridge.close();

        assertEquals(
                0,
                Probe.extTypeInitializations(),
                "bridge binding must not initialize the host enum before the editor language applies");
    }

    @Test
    void withoutEditIntentTheForcedRebuildIsKept() throws Exception {
        assertEquals(Boolean.FALSE, consult(currentExtension()));
        assertEquals(0, updates());
    }

    @Test
    void editIntentCallsTheHostIncrementalUpdate() throws Exception {
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.TRUE, consult(currentExtension()));
        assertEquals(1, updates());
        assertEquals(0, lastForce());
        assertEquals(1L, bridge.snapshot().get("incremental"));
    }

    @Test
    void generalIncrementalModeCallsTheHostIncrementalUpdateWithoutIntent() throws Exception {
        System.setProperty(ExtendedInterpolationSetupBridge.GENERAL_INCREMENTAL_PROPERTY, "true");
        assertEquals(Boolean.TRUE, consult(currentExtension()));
        assertEquals(1, updates());
    }

    @Test
    void disabledExtensionFallsBackToForcedRebuild() throws Exception {
        loader.setStatic(EXTENSION, "enabledFlag", Boolean.FALSE);
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(currentExtension()));
        assertEquals(0, updates());
        assertEquals(1L, bridge.snapshot().get("fallback.notEnabled"));
    }

    @Test
    void bindingCurveTypeOrScaleChangeFallsBackToForcedRebuild() throws Exception {
        final Object sns = loader.getStatic(EXT_TYPE, "SNS_CURVE");
        final Object ownerBinding = newBinding("p1", sns, 1.0f, 1, List.of(-1.0f, 0.0f, 1.0f));
        loader.setStatic(CONTROLLABLE, "grid", newGrid(List.of(ownerBinding)));
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(currentExtension()));
        assertEquals(0, updates());
        assertEquals(1L, bridge.snapshot().get("fallback.bindingChanged"));

        final Object ellipse = loader.getStatic(EXT_TYPE, "ELLIPSE");
        final Object rescaledBinding = newBinding("p1", ellipse, 0.5f, 1, List.of(-1.0f, 0.0f, 1.0f));
        loader.setStatic(CONTROLLABLE, "grid", newGrid(List.of(rescaledBinding)));
        assertEquals(Boolean.FALSE, consult(currentExtension()));
        assertEquals(0, updates());
        assertEquals(2L, bridge.snapshot().get("fallback.bindingChanged"));
    }

    @Test
    void hostRebuildStillSkipsTheForcedCall() throws Exception {
        loader.setStatic(EXTENSION, "rebuilds", Boolean.TRUE);
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.TRUE, consult(currentExtension()));
        assertEquals(1, updates());
        assertEquals(1L, bridge.snapshot().get("hostRebuilds"));
        assertEquals(0L, bridge.snapshot().get("failures"));
    }

    @Test
    void thrownIncrementalUpdateFallsBack() throws Exception {
        loader.setStatic(EXTENSION, "throwsOnUpdate", Boolean.TRUE);
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(currentExtension()));
        assertEquals(0, updates());
        assertEquals(1L, bridge.snapshot().get("failures"));
        assertEquals(1L, bridge.snapshot().get("nativeFallbacks"));
    }

    @Test
    void unknownObjectFallsBack() throws Exception {
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(new Object()));
        assertEquals(0L, bridge.snapshot().get("consults"));
    }

    @Test
    void closeStopsTheIncrementalPath() throws Exception {
        bridge.close();
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(currentExtension()));
        assertEquals(0, updates());
    }

    @Test
    void installsAndRemovesItsSlots() {
        assertInstanceOf(
                java.util.function.Function.class,
                System.getProperties().get(ExtendedInterpolationSetupBridge.CONSULT_PROPERTY));
        assertInstanceOf(
                java.util.function.Supplier.class,
                System.getProperties().get(ExtendedInterpolationSetupBridge.STATS_PROPERTY));
        bridge.close();
        assertEquals(null, System.getProperties().get(ExtendedInterpolationSetupBridge.CONSULT_PROPERTY));
        assertEquals(null, System.getProperties().get(ExtendedInterpolationSetupBridge.STATS_PROPERTY));
    }

    private void seedHealthyFixtureState() throws Exception {
        final Object ellipse = loader.getStatic(EXT_TYPE, "ELLIPSE");
        final Object ownerBinding = newBinding("p1", ellipse, 1.0f, 1, List.of(-1.0f, 0.0f, 1.0f));
        final Object rebuiltBinding = newBinding("p1", ellipse, 1.0f, 1, List.of(-1.0f, -0.5f, 0.0f, 0.5f, 1.0f));
        final Object ownerGrid = newGrid(List.of(ownerBinding));
        final Object rebuiltGrid = newGrid(List.of(rebuiltBinding));
        final Object owner = loader.type(CONTROLLABLE).getDeclaredConstructor().newInstance();
        final Object morph = loader.type(MORPH_SET).getDeclaredConstructor().newInstance();
        loader.setStatic(CONTROLLABLE, "grid", ownerGrid);
        loader.setStatic(EXTENSION, "enabledFlag", Boolean.TRUE);
        loader.setStatic(EXTENSION, "ownerObj", owner);
        loader.setStatic(EXTENSION, "rebuiltGridObj", rebuiltGrid);
        loader.setStatic(EXTENSION, "normalForms", List.of(new Object()));
        loader.setStatic(EXTENSION, "morphForms", List.of());
        loader.setStatic(EXTENSION, "morphSetObj", morph);
    }

    @Test
    void fallsBackWhenAnchorKeyValueMovesWithUnchangedCount() throws Exception {
        final Object ellipse = loader.getStatic(EXT_TYPE, "ELLIPSE");
        final Object movedOwner = newBinding("p1", ellipse, 1.0f, 1, List.of(-1.0f, 0.25f, 1.0f));
        loader.setStatic(CONTROLLABLE, "grid", newGrid(List.of(movedOwner)));
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();

        final Object answer = consult(currentExtension());

        assertEquals(Boolean.FALSE, answer);
        assertEquals(0, updates());
        assertEquals(1L, bridge.snapshot().get("fallback.bindingChanged"));
    }

    private Object newGrid(final List<?> bindings) throws Exception {
        final Object grid = loader.type(GRID).getDeclaredConstructor().newInstance();
        loader.type(GRID).getField("bindings").set(grid, bindings);
        return grid;
    }

    private Object newBinding(
            final Object guid, final Object type, final float scale, final int insertPoints, final List<?> keys)
            throws Exception {
        final Class<?> cls = loader.type(BINDING);
        final Object binding = cls.getDeclaredConstructor().newInstance();
        cls.getField("guid").set(binding, guid);
        cls.getField("type").set(binding, type);
        cls.getField("scale").setFloat(binding, scale);
        cls.getField("insertPoints").setInt(binding, insertPoints);
        cls.getField("keys").set(binding, keys);
        return binding;
    }

    private ExtendedInterpolationSetupBridge newBridge() {
        try {
            return new ExtendedInterpolationSetupBridge(loader);
        } catch (ReflectiveOperationException unavailable) {
            throw new AssertionError(unavailable);
        }
    }

    private Object consult(final Object extension) throws Exception {
        final var method = ExtendedInterpolationSetupBridge.class.getDeclaredMethod("onConsult", Object.class);
        method.setAccessible(true);
        return method.invoke(bridge, extension);
    }

    private Object currentExtension() throws Exception {
        return loader.type(EXTENSION).getDeclaredConstructor().newInstance();
    }

    private int updates() throws Exception {
        return ((Number) loader.getStatic(EXTENSION, "updates")).intValue();
    }

    private int lastForce() throws Exception {
        return ((Number) loader.getStatic(EXTENSION, "lastForce")).intValue();
    }

    private static ClassWriter writer() {
        return new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
    }

    private static void emitDefaultCtor(final ClassWriter writer) {
        final MethodVisitor init = writer.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
    }

    private static void emitStaticGetter(
            final ClassWriter writer, final String owner, final String method, final String field, final String desc) {
        final MethodVisitor mv = writer.visitMethod(ACC_PUBLIC, method, "()" + desc, null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, owner, field, desc);
        mv.visitInsn(returnOpcode(desc));
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitFieldGetter(
            final ClassWriter writer, final String owner, final String method, final String field, final String desc) {
        final MethodVisitor mv = writer.visitMethod(ACC_PUBLIC, method, "()" + desc, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, owner, field, desc);
        mv.visitInsn(returnOpcode(desc));
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static int returnOpcode(final String desc) {
        return switch (desc) {
            case "Z", "I" -> IRETURN;
            case "F" -> FRETURN;
            default -> ARETURN;
        };
    }

    private static byte[] fixtureExtType() {
        final ClassWriter writer = writer();
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, EXT_TYPE, null, "java/lang/Object", null);
        for (final String name : new String[] {"LINEAR", "ELLIPSE", "SNS_CURVE"}) {
            writer.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, name, "Ljava/lang/Object;", null, null)
                    .visitEnd();
        }
        emitDefaultCtor(writer);
        final MethodVisitor clinit = writer.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitMethodInsn(INVOKESTATIC, PROBE_CLASS, "recordExtTypeInitialization", "()V", false);
        for (final String name : new String[] {"LINEAR", "ELLIPSE", "SNS_CURVE"}) {
            clinit.visitLdcInsn(name);
            clinit.visitFieldInsn(PUTSTATIC, EXT_TYPE, name, "Ljava/lang/Object;");
        }
        clinit.visitInsn(RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureBinding() {
        final ClassWriter writer = writer();
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, BINDING, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC, "guid", "Ljava/lang/Object;", null, null).visitEnd();
        writer.visitField(ACC_PUBLIC, "type", "Ljava/lang/Object;", null, null).visitEnd();
        writer.visitField(ACC_PUBLIC, "scale", "F", null, null).visitEnd();
        writer.visitField(ACC_PUBLIC, "insertPoints", "I", null, null).visitEnd();
        writer.visitField(ACC_PUBLIC, "keys", "Ljava/util/List;", null, null).visitEnd();
        emitDefaultCtor(writer);
        emitFieldGetter(writer, BINDING, "getParameterGuid", "guid", "Ljava/lang/Object;");
        emitFieldGetter(writer, BINDING, "getExtendedInterpolationType", "type", "Ljava/lang/Object;");
        emitFieldGetter(writer, BINDING, "getExtendedInterpolationScale", "scale", "F");
        emitFieldGetter(writer, BINDING, "getInsertPointCount", "insertPoints", "I");
        emitFieldGetter(writer, BINDING, "getKeys", "keys", "Ljava/util/List;");
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureGrid() {
        final ClassWriter writer = writer();
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, GRID, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC, "bindings", "Ljava/util/List;", null, null)
                .visitEnd();
        emitDefaultCtor(writer);
        emitFieldGetter(writer, GRID, "getKeyformBindings", "bindings", "Ljava/util/List;");
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureControllable() {
        final ClassWriter writer = writer();
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, CONTROLLABLE, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "grid", "Ljava/lang/Object;", null, null)
                .visitEnd();
        emitDefaultCtor(writer);
        emitStaticGetter(writer, CONTROLLABLE, "getKeyformGridSource", "grid", "Ljava/lang/Object;");
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureMorphSet() {
        final ClassWriter writer = writer();
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, MORPH_SET, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "enabled", "Z", null, null).visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "needsSetup", "Z", null, null)
                .visitEnd();
        emitDefaultCtor(writer);
        emitStaticGetter(writer, MORPH_SET, "isExtendedInterpolationEnabled", "enabled", "Z");
        emitStaticGetter(writer, MORPH_SET, "isNeedSetupFormStructure", "needsSetup", "Z");
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** Minimal extension fixture exposing the reviewed incremental entry and parity getters. */
    private static byte[] fixtureExtension() {
        final ClassWriter writer = writer();
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, EXTENSION, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "updates", "I", null, null).visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "lastForce", "I", null, null).visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "rebuilds", "Z", null, null).visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "throwsOnUpdate", "Z", null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "enabledFlag", "Z", null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "ownerObj", "Ljava/lang/Object;", null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "rebuiltGridObj", "Ljava/lang/Object;", null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "normalForms", "Ljava/util/List;", null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "morphForms", "Ljava/util/List;", null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "morphSetObj", "Ljava/lang/Object;", null, null)
                .visitEnd();

        emitDefaultCtor(writer);
        emitStaticGetter(writer, EXTENSION, "isExtendedInterpolationEnabled", "enabledFlag", "Z");
        emitStaticGetter(writer, EXTENSION, "getOwner", "ownerObj", "Ljava/lang/Object;");
        emitStaticGetter(writer, EXTENSION, "getExtendedKeyformGridSource", "rebuiltGridObj", "Ljava/lang/Object;");
        emitStaticGetter(writer, EXTENSION, "getNormalExtendedKeyforms", "normalForms", "Ljava/util/List;");
        emitStaticGetter(writer, EXTENSION, "getMorphTargetExtendedKeyforms", "morphForms", "Ljava/util/List;");
        emitStaticGetter(writer, EXTENSION, "getExtendedKeyformMorphTargetSet", "morphSetObj", "Ljava/lang/Object;");

        final MethodVisitor update = writer.visitMethod(ACC_PUBLIC, "updateInterpolatedForms", "(Z)Z", null, null);
        update.visitCode();
        final Label noThrow = new Label();
        update.visitFieldInsn(GETSTATIC, EXTENSION, "throwsOnUpdate", "Z");
        update.visitJumpInsn(IFEQ, noThrow);
        update.visitTypeInsn(NEW, "java/lang/IllegalStateException");
        update.visitInsn(DUP);
        update.visitLdcInsn("boom");
        update.visitMethodInsn(
                INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false);
        update.visitInsn(ATHROW);
        update.visitLabel(noThrow);
        update.visitFieldInsn(GETSTATIC, EXTENSION, "updates", "I");
        update.visitInsn(ICONST_1);
        update.visitInsn(IADD);
        update.visitFieldInsn(PUTSTATIC, EXTENSION, "updates", "I");
        update.visitVarInsn(ILOAD, 1);
        update.visitInsn(ICONST_1);
        update.visitInsn(IAND);
        update.visitFieldInsn(PUTSTATIC, EXTENSION, "lastForce", "I");
        update.visitFieldInsn(GETSTATIC, EXTENSION, "rebuilds", "Z");
        update.visitInsn(IRETURN);
        update.visitMaxs(0, 0);
        update.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }
}
