package dev.turboism.adapter.cubism.optimization.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.*;

import dev.turboism.adapter.cubism.optimization.RuntimeExportScope;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

/**
 * Verifies primitive-array export token transfer and throwaway export Undo elision contracts.
 */
final class ExportCloneAndDeformerOptimizationTest {

    private static final int EXPECTED_TOTAL_JARS = 21;
    private static final long VERIFY_TIMEOUT_SECONDS = 120L;
    private static final String JAR_NAME = "Live2D_Cubism.jar";
    private static final String CLASS_SUFFIX = ".class";
    private static final String JAR_SUFFIX = ".jar";
    private static final String VERSION_5305 = "5.3.05";
    private static final String REF_PROPERTY = "turboism.test.cubismRefDir";
    private static final String REF_ENV = "TURBOISM_CUBISM_REF";
    private static final String ARTIFACTS_DIR_NAME = "cubism-host-artifacts";
    private static final String REFERENCE_5305_SUBPATH =
            "proton/pfx/drive_c/Program Files/Live2D Cubism 5.3/app/lib/" + JAR_NAME;
    private static final Set<String> STUB_PREFIXES =
            Set.of("org.jdom.", "org.apache.logging.", "org.apache.commons.", "com.jogamp.");
    private static final String INT_ARRAY_CLASS = "com/live2d/serialize/impl/H";
    private static final String DOUBLE_ARRAY_CLASS = "com/live2d/serialize/impl/D";
    private static final String BOOLEAN_ARRAY_CLASS = "com/live2d/serialize/impl/z";
    private static final String DEFORMER_REPARENT_CLASS = "com/live2d/cubism/doc/model/deformer/k";
    private static final String EXPORTER_V_CLASS = "com/live2d/cubism/doc/model/exporter/v$a";
    private static final String EXPORTER_W_CLASS = "com/live2d/cubism/doc/model/exporter/w$a";
    private static final String EXPORTER_X_CLASS = "com/live2d/cubism/doc/model/exporter/x$a";
    private static final String VERSION_5004 = "5.0.04";
    private static final String CONTROLLABLE_HANDLER_INTERNAL =
            "com/live2d/cubism/doc/model/ACParameterControllableHandler";
    private static final String ROTATION_HANDLER_INTERNAL =
            "com/live2d/cubism/doc/model/deformer/rotation/RotationDeformerHandler";
    private static final String UNDOABLE_INTERNAL = "com/live2d/undo/ACUndoable";
    private static final String GROUP_UNDO_INTERNAL = "com/live2d/undo/GroupUndo";
    private static final String CMODEL_INTERNAL = "com/live2d/cubism/doc/model/CModel";
    private static final String CMODEL_SOURCE_INTERNAL = "com/live2d/cubism/doc/model/CModelSource";
    private static final String CONTROLLABLE_SOURCE_INTERNAL =
            "com/live2d/cubism/doc/model/ACParameterControllableSource";
    private static final String DEFORMER_GUID_INTERNAL = "com/live2d/type/CDeformerGuid";
    private static final String EXPORT_SETTING_INTERNAL = "com/live2d/cubism/doc/model/exporter/CMocExportSetting";
    private static final String PROGRESS_INTERNAL = "com/live2d/util/a/a";
    private static final String DEFORMER_REPARENT_DESC = "(L"
            + CMODEL_INTERNAL
            + ";L"
            + CONTROLLABLE_SOURCE_INTERNAL
            + ";L"
            + DEFORMER_GUID_INTERNAL
            + ";L"
            + GROUP_UNDO_INTERNAL
            + ";ZZ)V";
    private static final String ORIGIN_REPARENT_DESC = "(L" + CMODEL_INTERNAL + ";L" + EXPORT_SETTING_INTERNAL + ";)V";
    private static final String CLONER_DESC =
            "(L" + CMODEL_SOURCE_INTERNAL + ";L" + PROGRESS_INTERNAL + ";)L" + CMODEL_SOURCE_INTERNAL + ";";
    private static final String CREATE_UNDO_DESC = "(Ljava/lang/String;)L" + UNDOABLE_INTERNAL + ";";
    private static final String SYNTHETIC_MODEL_INTERNAL = "com/live2d/cubism/doc/model/CModelSource";
    private static final String CONTROLLABLE_INTERNAL = "com/live2d/cubism/doc/model/ACParameterControllableSource";
    private static final String EXTENDED_INTERPOLATION_INTERNAL =
            "com/live2d/cubism/doc/model/interpolator/extendedInterpolation/l";
    private static final String EXTENDED_INTERPOLATION_EXTENSION_INTERNAL =
            "com/live2d/cubism/doc/model/interpolator/extendedInterpolation/CExtendedInterpolationExtension";
    private static final String ROOT_DEFORMER_ANCHOR = "__root_deformer_for_model_export__";

    @Test
    void primitiveArrayTokensIsolateDefensiveClonesAndFallbackOutsideScope() {
        assertNull(RuntimeExportScope.tryTakeIntArray("@i0"));
        assertNull(RuntimeExportScope.tryTakeDoubleArray("@d0"));
        assertNull(RuntimeExportScope.tryTakeBooleanArray("@b0"));
        assertNull(RuntimeExportScope.tryTakeIntArrayFromList(List.of("@i0")));
        assertNull(RuntimeExportScope.tryTakeDoubleArrayFromList(List.of("@d0")));
        assertNull(RuntimeExportScope.tryTakeBooleanArrayFromList(List.of("@b0")));

        RuntimeExportScope.enter(null);
        try {
            final int[] ints = new int[] {0, 1, 2, 2, 3, 0};
            final double[] doubles = new double[] {1.25, -3.5, 0.0};
            final boolean[] booleans = new boolean[] {true, false, true};

            final String intToken = RuntimeExportScope.storeIntArray(ints);
            final String doubleToken = RuntimeExportScope.storeDoubleArray(doubles);
            final String boolToken = RuntimeExportScope.storeBooleanArray(booleans);

            assertEquals("@i0", intToken);
            assertEquals("@d0", doubleToken);
            assertEquals("@b0", boolToken);

            // Mutate source arrays after storing to verify defensive clone isolation.
            ints[0] = 999;
            doubles[0] = -999.0;
            booleans[0] = false;

            final int[] restoredInts = RuntimeExportScope.tryTakeIntArrayFromList(List.of(intToken));
            final double[] restoredDoubles = RuntimeExportScope.tryTakeDoubleArrayFromList(List.of(doubleToken));
            final boolean[] restoredBooleans = RuntimeExportScope.tryTakeBooleanArrayFromList(List.of(boolToken));

            assertNotSame(ints, restoredInts);
            assertNotSame(doubles, restoredDoubles);
            assertNotSame(booleans, restoredBooleans);
            assertArrayEquals(new int[] {0, 1, 2, 2, 3, 0}, restoredInts);
            assertArrayEquals(new double[] {1.25, -3.5, 0.0}, restoredDoubles);
            assertArrayEquals(new boolean[] {true, false, true}, restoredBooleans);

            // Reject cross-type tokens, out-of-range indices, malformed tokens, and multi-token lists.
            assertNull(RuntimeExportScope.tryTakeFloatArray(intToken));
            assertNull(RuntimeExportScope.tryTakeIntArray(doubleToken));
            assertNull(RuntimeExportScope.tryTakeDoubleArray(boolToken));
            assertNull(RuntimeExportScope.tryTakeBooleanArray(intToken));
            assertNull(RuntimeExportScope.tryTakeIntArray("@i99"));
            assertNull(RuntimeExportScope.tryTakeIntArray("@i"));
            assertNull(RuntimeExportScope.tryTakeIntArray("@inope"));
            assertNull(RuntimeExportScope.tryTakeIntArrayFromList(List.of(intToken, "1")));
        } finally {
            RuntimeExportScope.exit();
        }

        assertNull(RuntimeExportScope.tryTakeIntArray("@i0"));
        assertNull(RuntimeExportScope.tryTakeDoubleArray("@d0"));
        assertNull(RuntimeExportScope.tryTakeBooleanArray("@b0"));
    }

    @Test
    void throwawayExportEditScopeSupportsReentrancyAndCleansUp() {
        assertFalse(RuntimeExportScope.isThrowawayExportEditActive());
        RuntimeExportScope.exitThrowawayExportEdit();
        assertFalse(RuntimeExportScope.isThrowawayExportEditActive());

        RuntimeExportScope.enterThrowawayExportEdit();
        assertTrue(RuntimeExportScope.isThrowawayExportEditActive());
        assertFalse(RuntimeExportScope.isActive());

        RuntimeExportScope.enterThrowawayExportEdit();
        assertTrue(RuntimeExportScope.isThrowawayExportEditActive());

        RuntimeExportScope.exitThrowawayExportEdit();
        assertTrue(RuntimeExportScope.isThrowawayExportEditActive());

        RuntimeExportScope.exitThrowawayExportEdit();
        assertFalse(RuntimeExportScope.isThrowawayExportEditActive());
    }

    @Test
    void deformerReparentPatchElidesUndoOnlyInsideThrowawayExportEdit() throws Exception {
        final byte[] raw = buildSyntheticDeformerReparentClass();
        final byte[] patched = ExportCloneBypassPatcher.patch(DEFORMER_REPARENT_CLASS, raw);
        assertNotNull(patched, "Expected deformer/k patch bytes");
        assertNull(ExportCloneBypassPatcher.patch(DEFORMER_REPARENT_CLASS, patched), "Patch must be idempotent");

        final Map<String, byte[]> classes = new LinkedHashMap<>();
        classes.put(UNDOABLE_INTERNAL, buildStubClass(UNDOABLE_INTERNAL, "java/lang/Object"));
        classes.put(GROUP_UNDO_INTERNAL, buildSyntheticGroupUndoClass());
        classes.put(CMODEL_INTERNAL, buildStubClass(CMODEL_INTERNAL, "java/lang/Object"));
        classes.put(CONTROLLABLE_SOURCE_INTERNAL, buildStubClass(CONTROLLABLE_SOURCE_INTERNAL, "java/lang/Object"));
        classes.put(DEFORMER_GUID_INTERNAL, buildStubClass(DEFORMER_GUID_INTERNAL, "java/lang/Object"));
        classes.put(
                CONTROLLABLE_HANDLER_INTERNAL,
                buildSyntheticHandlerClass(CONTROLLABLE_HANDLER_INTERNAL, "java/lang/Object"));
        classes.put(
                ROTATION_HANDLER_INTERNAL,
                buildSyntheticHandlerClass(ROTATION_HANDLER_INTERNAL, CONTROLLABLE_HANDLER_INTERNAL));
        classes.put(DEFORMER_REPARENT_CLASS, patched);

        final SyntheticClassLoader loader = new SyntheticClassLoader(classes);
        final Class<?> kClass = loader.loadClass(DEFORMER_REPARENT_CLASS.replace('/', '.'));
        final Class<?> groupClass = loader.loadClass(GROUP_UNDO_INTERNAL.replace('/', '.'));
        final Class<?> modelClass = loader.loadClass(CMODEL_INTERNAL.replace('/', '.'));
        final Class<?> srcClass = loader.loadClass(CONTROLLABLE_SOURCE_INTERNAL.replace('/', '.'));
        final Class<?> guidClass = loader.loadClass(DEFORMER_GUID_INTERNAL.replace('/', '.'));
        final Class<?> handlerClass = loader.loadClass(CONTROLLABLE_HANDLER_INTERNAL.replace('/', '.'));
        final Class<?> rotHandlerClass = loader.loadClass(ROTATION_HANDLER_INTERNAL.replace('/', '.'));

        final Object kInstance = kClass.getDeclaredConstructor().newInstance();
        final Object handler = rotHandlerClass.getDeclaredConstructor().newInstance();
        kClass.getField("handler").set(kInstance, handler);
        kClass.getField("rotHandler").set(kInstance, handler);

        final Method reparent =
                kClass.getMethod("a", modelClass, srcClass, guidClass, groupClass, boolean.class, boolean.class);
        final Object normalGroup = groupClass.getDeclaredConstructor().newInstance();
        reparent.invoke(kInstance, null, null, null, normalGroup, false, false);
        assertEquals(4, groupClass.getField("addedCount").getInt(normalGroup));
        assertEquals(4, handlerClass.getField("createCount").getInt(handler));

        final Object exportGroup = groupClass.getDeclaredConstructor().newInstance();
        RuntimeExportScope.enterThrowawayExportEdit();
        try {
            reparent.invoke(kInstance, null, null, null, exportGroup, false, false);
        } finally {
            RuntimeExportScope.exitThrowawayExportEdit();
        }
        assertEquals(0, groupClass.getField("addedCount").getInt(exportGroup));
        assertEquals(4, handlerClass.getField("createCount").getInt(handler));
    }

    @Test
    void exporterOriginReparentWrapsThrowawayScopeOnNormalAndExceptionalExit() throws Exception {
        final byte[] raw = buildSyntheticExporterClass();
        final byte[] patched = ExportCloneBypassPatcher.patch(EXPORTER_X_CLASS, raw);
        assertNotNull(patched, "Expected exporter patch bytes");
        assertNull(ExportCloneBypassPatcher.patch(EXPORTER_X_CLASS, patched), "Patch must be idempotent");

        final Map<String, byte[]> classes = new LinkedHashMap<>();
        classes.put(CMODEL_INTERNAL, buildStubClass(CMODEL_INTERNAL, "java/lang/Object"));
        classes.put(CMODEL_SOURCE_INTERNAL, buildStubClass(CMODEL_SOURCE_INTERNAL, "java/lang/Object"));
        classes.put(EXPORT_SETTING_INTERNAL, buildStubClass(EXPORT_SETTING_INTERNAL, "java/lang/Object"));
        classes.put(PROGRESS_INTERNAL, buildStubClass(PROGRESS_INTERNAL, "java/lang/Object"));
        classes.put(EXPORTER_X_CLASS, patched);

        final SyntheticClassLoader loader = new SyntheticClassLoader(classes);
        final Class<?> expClass = loader.loadClass(EXPORTER_X_CLASS.replace('/', '.'));
        final Class<?> modelClass = loader.loadClass(CMODEL_INTERNAL.replace('/', '.'));
        final Class<?> settingClass = loader.loadClass(EXPORT_SETTING_INTERNAL.replace('/', '.'));
        final Object instance = expClass.getDeclaredConstructor().newInstance();
        final Method originMethod = expClass.getDeclaredMethod("a", modelClass, settingClass);
        originMethod.setAccessible(true);

        assertFalse(RuntimeExportScope.isThrowawayExportEditActive());
        originMethod.invoke(instance, null, null);
        assertTrue(expClass.getField("observedThrowaway").getBoolean(instance));
        assertFalse(RuntimeExportScope.isThrowawayExportEditActive());

        expClass.getField("shouldThrow").setBoolean(instance, true);
        assertThrows(Exception.class, () -> originMethod.invoke(instance, null, null));
        assertFalse(RuntimeExportScope.isThrowawayExportEditActive());
    }

    @Test
    @ReviewedCubismArtifactTest
    void patchesAll21HostReleasesForNewTargetsWithStrictVerifyAll(@TempDir final Path tempDir) throws Exception {
        final Map<String, Path> releaseJars = discoverAll21ReleaseJars();
        Assumptions.assumeTrue(
                releaseJars.size() == EXPECTED_TOTAL_JARS,
                "Expected 21 local Cubism host JARs, found " + releaseJars.size());

        final RuntimeExportAccelerationTransformer transformer = new RuntimeExportAccelerationTransformer();
        final List<String> manifestLines = new ArrayList<>();

        for (final Map.Entry<String, Path> release : releaseJars.entrySet()) {
            final String version = release.getKey();
            final Path jarPath = release.getValue();
            final Path patchDir = tempDir.resolve(version);
            final String exporterClass = expectedExporterClass(version);
            final List<String> targets = List.of(
                    INT_ARRAY_CLASS, DOUBLE_ARRAY_CLASS, BOOLEAN_ARRAY_CLASS, DEFORMER_REPARENT_CLASS, exporterClass);

            try (JarFile jarFile = new JarFile(jarPath.toFile(), false)) {
                for (final String internalName : targets) {
                    final JarEntry entry = jarFile.getJarEntry(internalName + CLASS_SUFFIX);
                    assertNotNull(entry, version + " missing " + internalName);
                    final byte[] raw;
                    try (InputStream in = jarFile.getInputStream(entry)) {
                        raw = in.readAllBytes();
                    }
                    final byte[] patched = transformer.transform(null, internalName, null, null, raw);
                    assertNotNull(patched, version + " failed to patch " + internalName);
                    assertFalse(
                            java.util.Arrays.equals(raw, patched),
                            version + " returned identical bytes for " + internalName);
                    assertNull(
                            transformer.transform(null, internalName, null, null, patched),
                            version + " patch was not idempotent for " + internalName);

                    final Path outFile = patchDir.resolve(internalName + CLASS_SUFFIX);
                    Files.createDirectories(outFile.getParent());
                    Files.write(outFile, patched);
                    manifestLines.add(
                            String.join("\t", version, jarPath.toString(), patchDir.toString(), internalName));
                }
            }
        }

        final Path manifest = tempDir.resolve("manifest.tsv");
        Files.write(manifest, manifestLines);
        runStrictVerifySubprocess(manifest, manifestLines.size());
    }

    private static String expectedExporterClass(final String version) {
        if (VERSION_5305.equals(version)) {
            return EXPORTER_X_CLASS;
        }
        return version.compareTo(VERSION_5004) <= 0 ? EXPORTER_V_CLASS : EXPORTER_W_CLASS;
    }

    private static byte[] buildStubClass(final String internalName, final String superInternal) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, internalName, null, superInternal, null);
        final MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESPECIAL, superInternal, "<init>", "()V", false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildSyntheticGroupUndoClass() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V17, ACC_PUBLIC, GROUP_UNDO_INTERNAL, null, UNDOABLE_INTERNAL, null);
        cw.visitField(ACC_PUBLIC, "addedCount", "I", null, null).visitEnd();

        final MethodVisitor ctor = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(ALOAD, 0);
        ctor.visitMethodInsn(INVOKESPECIAL, UNDOABLE_INTERNAL, "<init>", "()V", false);
        ctor.visitInsn(RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor plus =
                cw.visitMethod(ACC_PUBLIC, "plusAssign", "(L" + UNDOABLE_INTERNAL + ";)V", null, null);
        plus.visitCode();
        final org.objectweb.asm.Label done = new org.objectweb.asm.Label();
        plus.visitVarInsn(ALOAD, 1);
        plus.visitJumpInsn(IFNULL, done);
        plus.visitVarInsn(ALOAD, 0);
        plus.visitInsn(DUP);
        plus.visitFieldInsn(GETFIELD, GROUP_UNDO_INTERNAL, "addedCount", "I");
        plus.visitInsn(ICONST_1);
        plus.visitInsn(IADD);
        plus.visitFieldInsn(PUTFIELD, GROUP_UNDO_INTERNAL, "addedCount", "I");
        plus.visitLabel(done);
        plus.visitInsn(RETURN);
        plus.visitMaxs(0, 0);
        plus.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildSyntheticHandlerClass(final String internalName, final String superInternal) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, internalName, null, superInternal, null);
        if (CONTROLLABLE_HANDLER_INTERNAL.equals(internalName)) {
            cw.visitField(ACC_PUBLIC, "createCount", "I", null, null).visitEnd();
        }

        final MethodVisitor ctor = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(ALOAD, 0);
        ctor.visitMethodInsn(INVOKESPECIAL, superInternal, "<init>", "()V", false);
        ctor.visitInsn(RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        for (final String methodName : List.of("createUndo_forBasicSetting", "createUndo_forKeyformEdit")) {
            final MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, methodName, CREATE_UNDO_DESC, null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitInsn(DUP);
            mv.visitFieldInsn(GETFIELD, CONTROLLABLE_HANDLER_INTERNAL, "createCount", "I");
            mv.visitInsn(ICONST_1);
            mv.visitInsn(IADD);
            mv.visitFieldInsn(PUTFIELD, CONTROLLABLE_HANDLER_INTERNAL, "createCount", "I");
            mv.visitTypeInsn(NEW, UNDOABLE_INTERNAL);
            mv.visitInsn(DUP);
            mv.visitMethodInsn(INVOKESPECIAL, UNDOABLE_INTERNAL, "<init>", "()V", false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildSyntheticDeformerReparentClass() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, DEFORMER_REPARENT_CLASS, null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC, "handler", "L" + CONTROLLABLE_HANDLER_INTERNAL + ";", null, null)
                .visitEnd();
        cw.visitField(ACC_PUBLIC, "rotHandler", "L" + ROTATION_HANDLER_INTERNAL + ";", null, null)
                .visitEnd();

        final MethodVisitor ctor = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(ALOAD, 0);
        ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "a", DEFORMER_REPARENT_DESC, null, null);
        mv.visitCode();
        emitUndoAssign(mv, "handler", CONTROLLABLE_HANDLER_INTERNAL, "createUndo_forBasicSetting");
        emitUndoAssign(mv, "handler", CONTROLLABLE_HANDLER_INTERNAL, "createUndo_forKeyformEdit");
        emitUndoAssign(mv, "rotHandler", ROTATION_HANDLER_INTERNAL, "createUndo_forBasicSetting");
        emitUndoAssign(mv, "rotHandler", ROTATION_HANDLER_INTERNAL, "createUndo_forKeyformEdit");
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitUndoAssign(
            final MethodVisitor mv, final String fieldName, final String handlerOwner, final String undoMethod) {
        mv.visitVarInsn(ALOAD, 4);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, DEFORMER_REPARENT_CLASS, fieldName, "L" + handlerOwner + ";");
        mv.visitLdcInsn("undo");
        mv.visitMethodInsn(INVOKEVIRTUAL, handlerOwner, undoMethod, CREATE_UNDO_DESC, false);
        mv.visitMethodInsn(INVOKEVIRTUAL, GROUP_UNDO_INTERNAL, "plusAssign", "(L" + UNDOABLE_INTERNAL + ";)V", false);
    }

    @Test
    void copyEngineCloneAppliesHostPostCloneStepsAndRestoresProgress(@TempDir final Path dir) throws Exception {
        final SyntheticHostLoader loader = compileSyntheticHost(dir, true);
        final Class<?> modelClass = loader.loadClass(SYNTHETIC_MODEL_INTERNAL.replace('/', '.'));
        final Class<?> progressClass = loader.loadClass(PROGRESS_INTERNAL.replace('/', '.'));
        final Object source = modelClass.getDeclaredConstructor().newInstance();
        final Object progress = progressClass.getDeclaredConstructor().newInstance();

        final Object clone = ExportDeepCopySupport.tryDeepCopyClone(source, progress, 1);

        assertNotNull(clone, "A model without extended interpolation must clone through the host copy engine");
        assertNotSame(source, clone, "The clone must be a detached copy");
        assertEquals(1, modelClass.getField("verifyCount").getInt(clone), "The clone must be verified once");
        assertTrue(modelClass.getField("lastVerifyFlag").getBoolean(clone), "Verification must stay thorough");
        assertEquals(
                0,
                modelClass.getField("setupCount").getInt(clone),
                "A model without extended interpolation must not rerun setup");
        assertEquals(0, extendedInterpolationRebuilds(loader), "No extended interpolation rebuild may run");
        assertTrue(progressClass.getField("lastFlag").getBoolean(progress), "Progress state must be restored");

        final Object extended = modelClass.getDeclaredConstructor().newInstance();
        addExtendedInterpolationControllable(loader, extended);
        final Object extendedClone = ExportDeepCopySupport.tryDeepCopyClone(extended, null, 0);

        assertNotNull(extendedClone, "A model with extended interpolation must still clone through the copy engine");
        assertEquals(1, extendedInterpolationRebuilds(loader), "The clone must get the extended interpolation pass");
        assertEquals(1, modelClass.getField("setupCount").getInt(extendedClone), "The pass must rerun setup");
        assertEquals(2, modelClass.getField("verifyCount").getInt(extendedClone), "The pass must reverify the clone");
    }

    @Test
    void copyEngineCloneFallsBackToSerializationWhenTheCopyEngineCannotDeliver(@TempDir final Path dir)
            throws Exception {
        final SyntheticHostLoader loader = compileSyntheticHost(dir, true);
        final Class<?> modelClass = loader.loadClass(SYNTHETIC_MODEL_INTERNAL.replace('/', '.'));
        final Class<?> progressClass = loader.loadClass(PROGRESS_INTERNAL.replace('/', '.'));
        final Object source = modelClass.getDeclaredConstructor().newInstance();
        final Object progress = progressClass.getDeclaredConstructor().newInstance();

        modelClass.getField("failCopy").setBoolean(null, true);
        assertNull(
                ExportDeepCopySupport.tryDeepCopyClone(source, progress, 1),
                "A throwing host copy must fall back to the serialization clone");
        assertFalse(
                progressClass.getField("lastFlag").getBoolean(progress),
                "A failed fast clone must leave the progress state to the serialization path");
        modelClass.getField("failCopy").setBoolean(null, false);

        final SyntheticHostLoader stripped = compileSyntheticHost(dir.resolve("stripped"), false);
        final Class<?> strippedModel = stripped.loadClass(SYNTHETIC_MODEL_INTERNAL.replace('/', '.'));
        final Object extended = strippedModel.getDeclaredConstructor().newInstance();
        addExtendedInterpolationControllable(stripped, extended);
        assertNull(
                ExportDeepCopySupport.tryDeepCopyClone(extended, null, 0),
                "Extended interpolation without its rebuild driver must fall back to the serialization clone");
    }

    private static int extendedInterpolationRebuilds(final SyntheticHostLoader loader) throws Exception {
        return loader.loadClass(EXTENDED_INTERPOLATION_INTERNAL.replace('/', '.'))
                .getField("rebuildCount")
                .getInt(null);
    }

    @SuppressWarnings("unchecked")
    private static void addExtendedInterpolationControllable(final SyntheticHostLoader loader, final Object model)
            throws Exception {
        final Class<?> controllableClass = loader.loadClass(CONTROLLABLE_INTERNAL.replace('/', '.'));
        final Class<?> extensionClass = loader.loadClass(EXTENDED_INTERPOLATION_EXTENSION_INTERNAL.replace('/', '.'));
        final Object controllable = controllableClass.getDeclaredConstructor().newInstance();
        final List<Object> extensions =
                (List<Object>) controllableClass.getMethod("getExtensions").invoke(controllable);
        extensions.add(extensionClass.getDeclaredConstructor().newInstance());
        ((List<Object>) model.getClass().getMethod("getAllObjects").invoke(model)).add(controllable);
    }

    private static SyntheticHostLoader compileSyntheticHost(final Path dir, final boolean withRebuildDriver)
            throws IOException {
        final Path classes = dir.resolve("classes");
        final List<Path> sources = new ArrayList<>();
        for (final Map.Entry<String, String> entry :
                syntheticHostSources(withRebuildDriver).entrySet()) {
            final Path file = dir.resolve("sources").resolve(entry.getKey().replace('.', '/') + ".java");
            Files.createDirectories(file.getParent());
            Files.writeString(file, entry.getValue());
            sources.add(file);
        }
        Files.createDirectories(classes);
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "The clone tests need a JDK compiler");
        final List<String> arguments = new ArrayList<>(
                List.of("-d", classes.toString(), "-classpath", System.getProperty("java.class.path"), "-proc:none"));
        sources.forEach(file -> arguments.add(file.toString()));
        assertEquals(
                0,
                compiler.run(null, null, null, arguments.toArray(new String[0])),
                "Synthetic host compilation must succeed");
        return new SyntheticHostLoader(
                new URL[] {classes.toUri().toURL()}, ExportCloneAndDeformerOptimizationTest.class.getClassLoader());
    }

    private static Map<String, String> syntheticHostSources(final boolean withRebuildDriver) {
        final Map<String, String> sources = new LinkedHashMap<>();
        sources.put("com.live2d.core.a", """
                package com.live2d.core;

                public class a {

                    public enum c {
                        a,
                        b
                    }

                    public a(c kind, boolean keepIdentities) {}

                    public Object a(kotlin.jvm.functions.Function0<?> body) {
                        return body.invoke();
                    }
                }
                """);
        sources.put(SYNTHETIC_MODEL_INTERNAL.replace('/', '.'), """
                package com.live2d.cubism.doc.model;

                import com.live2d.cubism.doc.model.texture.CTextureManager;
                import java.util.ArrayList;
                import java.util.List;

                public class CModelSource {

                    public static boolean failCopy;

                    public int verifyCount;

                    public int setupCount;

                    public boolean lastVerifyFlag;

                    private final List<Object> objects = new ArrayList<>();

                    private final CTextureManager textureManager = new CTextureManager();

                    public List<Object> getAllObjects() {
                        return objects;
                    }

                    public CTextureManager getTextureManager() {
                        return textureManager;
                    }

                    public CModelSource deepCopy(com.live2d.core.a context) {
                        if (failCopy) {
                            throw new IllegalStateException("parameter not found in model");
                        }
                        return new CModelSource();
                    }

                    public void verify(boolean thorough, com.live2d.util.verify.a report) {
                        verifyCount++;
                        lastVerifyFlag = thorough;
                    }

                    public void setup() {
                        setupCount++;
                    }
                }
                """);
        sources.put("com.live2d.cubism.doc.model.texture.CTextureManager", """
                package com.live2d.cubism.doc.model.texture;

                import java.util.ArrayList;
                import java.util.List;

                public class CTextureManager {

                    public List<Object> getTextureAtlases() {
                        return new ArrayList<>();
                    }
                }
                """);
        sources.put(CONTROLLABLE_INTERNAL.replace('/', '.'), """
                package com.live2d.cubism.doc.model;

                import java.util.ArrayList;
                import java.util.List;

                public class ACParameterControllableSource {

                    private final List<Object> extensions = new ArrayList<>();

                    public List<Object> getExtensions() {
                        return extensions;
                    }
                }
                """);
        sources.put("com.live2d.util.verify.a", """
                package com.live2d.util.verify;

                public class a {}
                """);
        sources.put(PROGRESS_INTERNAL.replace('/', '.'), """
                package com.live2d.util.a;

                public class a {

                    public boolean lastFlag;

                    public void b(boolean value) {
                        lastFlag = value;
                    }
                }
                """);
        sources.put(EXTENDED_INTERPOLATION_EXTENSION_INTERNAL.replace('/', '.'), """
                package com.live2d.cubism.doc.model.interpolator.extendedInterpolation;

                public class CExtendedInterpolationExtension {}
                """);
        if (withRebuildDriver) {
            sources.put(EXTENDED_INTERPOLATION_INTERNAL.replace('/', '.'), """
                    package com.live2d.cubism.doc.model.interpolator.extendedInterpolation;

                    import com.live2d.cubism.doc.model.CModelSource;

                    public final class l {

                        public static final l a = new l();

                        public static int rebuildCount;

                        public boolean a() {
                            return true;
                        }

                        public void a(CModelSource model) {
                            rebuildCount++;
                        }
                    }
                    """);
        }
        return sources;
    }

    private static final class SyntheticHostLoader extends URLClassLoader {
        SyntheticHostLoader(final URL[] urls, final ClassLoader parent) {
            super(urls, parent);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith("com.live2d.")) {
                return super.loadClass(name, resolve);
            }
            synchronized (getClassLoadingLock(name)) {
                Class<?> resolved = findLoadedClass(name);
                if (resolved == null) {
                    try {
                        resolved = findClass(name);
                    } catch (ClassNotFoundException absent) {
                        resolved = super.loadClass(name, false);
                    }
                }
                if (resolve) {
                    resolveClass(resolved);
                }
                return resolved;
            }
        }
    }

    /** Public bridge exposing throwaway export edit state to synthetic classloaders. */
    public static final class ScopeProbe {
        private ScopeProbe() {}

        /** Returns whether the throwaway export edit scope is currently active. */
        public static boolean sampleThrowawayActive() {
            return RuntimeExportScope.isThrowawayExportEditActive();
        }
    }

    private static byte[] buildSyntheticExporterClass() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V17, ACC_PUBLIC, EXPORTER_X_CLASS, null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC, "observedThrowaway", "Z", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC, "shouldThrow", "Z", null, null).visitEnd();

        final MethodVisitor ctor = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(ALOAD, 0);
        ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor cloneMv = cw.visitMethod(ACC_PUBLIC, "a", CLONER_DESC, null, null);
        cloneMv.visitCode();
        cloneMv.visitVarInsn(ALOAD, 1);
        cloneMv.visitInsn(ARETURN);
        cloneMv.visitMaxs(0, 0);
        cloneMv.visitEnd();

        final MethodVisitor originMv = cw.visitMethod(ACC_PRIVATE | ACC_FINAL, "a", ORIGIN_REPARENT_DESC, null, null);
        originMv.visitCode();
        originMv.visitLdcInsn(ROOT_DEFORMER_ANCHOR);
        originMv.visitInsn(POP);
        originMv.visitVarInsn(ALOAD, 0);
        originMv.visitMethodInsn(
                INVOKESTATIC, ScopeProbe.class.getName().replace('.', '/'), "sampleThrowawayActive", "()Z", false);
        originMv.visitFieldInsn(PUTFIELD, EXPORTER_X_CLASS, "observedThrowaway", "Z");
        final org.objectweb.asm.Label normalReturn = new org.objectweb.asm.Label();
        originMv.visitVarInsn(ALOAD, 0);
        originMv.visitFieldInsn(GETFIELD, EXPORTER_X_CLASS, "shouldThrow", "Z");
        originMv.visitJumpInsn(IFEQ, normalReturn);
        originMv.visitTypeInsn(NEW, "java/lang/IllegalStateException");
        originMv.visitInsn(DUP);
        originMv.visitLdcInsn("boom");
        originMv.visitMethodInsn(
                INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false);
        originMv.visitInsn(ATHROW);
        originMv.visitLabel(normalReturn);
        originMv.visitInsn(RETURN);
        originMv.visitMaxs(0, 0);
        originMv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static Map<String, Path> discoverAll21ReleaseJars() throws IOException {
        final Map<String, Path> result = new LinkedHashMap<>();
        final Path root = resolveArtifactsRoot();
        if (Files.isDirectory(root)) {
            try (var dirs = Files.list(root)) {
                dirs.filter(Files::isDirectory)
                        .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                        .forEach(dir -> {
                            final Path jar = dir.resolve(JAR_NAME);
                            if (Files.isRegularFile(jar)) {
                                result.put(dir.getFileName().toString(), jar);
                            }
                        });
            }
        }
        if (!result.containsKey(VERSION_5305)) {
            final Path ref5305 = resolve5305Jar();
            if (Files.isRegularFile(ref5305)) {
                result.put(VERSION_5305, ref5305);
            }
        }
        return result;
    }

    private static Path resolveArtifactsRoot() {
        final String prop = System.getProperty(REF_PROPERTY);
        if (prop != null && !prop.isBlank()) {
            return Path.of(prop);
        }
        final String env = System.getenv(REF_ENV);
        if (env != null && !env.isBlank()) {
            return Path.of(env);
        }
        return Path.of(System.getProperty("user.home"), ARTIFACTS_DIR_NAME);
    }

    private static Path resolve5305Jar() {
        return Path.of(
                System.getProperty("user.home"),
                ".local",
                "share",
                "cubism-reference",
                VERSION_5305,
                REFERENCE_5305_SUBPATH);
    }

    private static void runStrictVerifySubprocess(final Path manifestList, final int expectedVerifiedCount)
            throws Exception {
        final String javaExe =
                Path.of(System.getProperty("java.home"), "bin", "java").toString();
        final String classpath = System.getProperty("java.class.path");
        final Process process = new ProcessBuilder(
                        javaExe,
                        "-Xverify:all",
                        "-cp",
                        classpath,
                        ChildVerifier.class.getName(),
                        manifestList.toString(),
                        Integer.toString(expectedVerifiedCount))
                .redirectErrorStream(true)
                .start();

        final String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes());
        }
        assertTrue(process.waitFor(VERIFY_TIMEOUT_SECONDS, TimeUnit.SECONDS), "Verifier subprocess timed out");
        assertEquals(0, process.exitValue(), "Bytecode verification failed:\n" + output);
    }

    /** Loads and links patched host classes under {@code -Xverify:all} inside an isolated loader. */
    public static final class ChildVerifier {
        private ChildVerifier() {}

        /**
         * Verifies all manifest entries using strict JVM bytecode verification.
         *
         * @param args manifest path and expected verified class count
         * @throws Exception if any patched class fails verification or count mismatches
         */
        public static void main(final String[] args) throws Exception {
            final List<String> lines = Files.readAllLines(Path.of(args[0]));
            final int expectedCount = Integer.parseInt(args[1]);
            String currentVersion = null;
            PatchedJarLoader currentLoader = null;
            int verifiedCount = 0;
            try {
                for (final String line : lines) {
                    if (line.isBlank()) {
                        continue;
                    }
                    final String[] parts = line.split("\t");
                    final String version = parts[0];
                    final Path jarPath = Path.of(parts[1]);
                    final Path patchRoot = Path.of(parts[2]);
                    final String internalName = parts[3];
                    if (!version.equals(currentVersion)) {
                        if (currentLoader != null) {
                            currentLoader.close();
                        }
                        currentVersion = version;
                        currentLoader = new PatchedJarLoader(jarPath, patchRoot, ChildVerifier.class.getClassLoader());
                    }
                    final Class<?> defined = Class.forName(internalName.replace('/', '.'), false, currentLoader);
                    defined.getDeclaredMethods();
                    verifiedCount++;
                }
            } finally {
                if (currentLoader != null) {
                    currentLoader.close();
                }
            }
            if (verifiedCount != expectedCount) {
                throw new IllegalStateException(
                        "Expected " + expectedCount + " verified classes, got " + verifiedCount);
            }
        }
    }

    private static final class SyntheticClassLoader extends ClassLoader {
        private final Map<String, byte[]> classes;

        SyntheticClassLoader(final Map<String, byte[]> classes) {
            super(ExportCloneAndDeformerOptimizationTest.class.getClassLoader());
            this.classes = classes;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final byte[] bytes = classes.get(name.replace('.', '/'));
            if (bytes != null) {
                return defineClass(name, bytes, 0, bytes.length);
            }
            return super.findClass(name);
        }
    }

    private static final class PatchedJarLoader extends URLClassLoader {
        private final JarFile hostJar;
        private final Path patchRoot;
        private final ClassLoader hostParent;

        PatchedJarLoader(final Path jarPath, final Path patchRoot, final ClassLoader hostParent) throws IOException {
            super(siblingUrls(jarPath), ClassLoader.getPlatformClassLoader());
            this.hostJar = new JarFile(jarPath.toFile(), false);
            this.patchRoot = patchRoot;
            this.hostParent = hostParent;
        }

        private static URL[] siblingUrls(final Path jarPath) throws IOException {
            final List<URL> urls = new ArrayList<>();
            try (var files = Files.walk(jarPath.getParent(), 2)) {
                for (final Path file : files.toList()) {
                    if (Files.isRegularFile(file) && file.toString().endsWith(JAR_SUFFIX) && !file.equals(jarPath)) {
                        urls.add(file.toUri().toURL());
                    }
                }
            }
            return urls.toArray(URL[]::new);
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            final Path patchedFile = patchRoot.resolve(internal + CLASS_SUFFIX);
            if (Files.isRegularFile(patchedFile)) {
                try {
                    final byte[] bytes = Files.readAllBytes(patchedFile);
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (IOException failure) {
                    throw new ClassNotFoundException(name, failure);
                }
            }
            final JarEntry hostEntry = hostJar.getJarEntry(internal + CLASS_SUFFIX);
            if (hostEntry != null) {
                try (InputStream in = hostJar.getInputStream(hostEntry)) {
                    final byte[] bytes = in.readAllBytes();
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (IOException failure) {
                    throw new ClassNotFoundException(name, failure);
                }
            }
            try {
                return super.findClass(name);
            } catch (ClassNotFoundException ignored) {
                try {
                    return hostParent.loadClass(name);
                } catch (ClassNotFoundException absent) {
                    for (final String prefix : STUB_PREFIXES) {
                        if (name.startsWith(prefix)) {
                            final ClassWriter cw = new ClassWriter(0);
                            cw.visit(V17, ACC_PUBLIC, internal, null, "java/lang/Object", null);
                            cw.visitEnd();
                            final byte[] stub = cw.toByteArray();
                            return defineClass(name, stub, 0, stub.length);
                        }
                    }
                    throw absent;
                }
            }
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("dev.turboism.") || name.startsWith("kotlin.")) {
                return hostParent.loadClass(name);
            }
            return super.loadClass(name, resolve);
        }

        @Override
        public void close() throws IOException {
            try {
                super.close();
            } finally {
                hostJar.close();
            }
        }
    }
}
