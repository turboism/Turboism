package dev.turboism.adapter.cubism.temporarydeform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.sdk.plugin.Registration;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class TemporaryDeformNativeTransformerTest {

    private static final String ENV_CUBISM_REF = "TURBOISM_CUBISM_REF";
    private static final String ARTIFACTS_DIR_NAME = "cubism-host-artifacts";
    private static final String HOST_JAR_NAME = "Live2D_Cubism.jar";

    /**
     * Reviewed host-name matrix captured from the pre-refactor Java rows. Every reviewed version
     * must keep resolving exactly these names now that the target-class table owns them.
     */
    private static final String[][] RECORDED_HOST_NAMES = {
        // version, manager, handler interface, snapshot, enum, tool detail, lock, unlock,
        // point shader class, point shader method, cursor class, hover cursor, default cursor,
        // shift, ctrl, hit radius, handler type method
        row(
                "5.0.00",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "ad",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "af",
                "c",
                "d",
                "com.live2d.cubism.setting.ec",
                "j",
                "com.live2d.cubism.setting.P",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.0.01",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "ad",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "af",
                "c",
                "d",
                "com.live2d.cubism.setting.ec",
                "j",
                "com.live2d.cubism.setting.P",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.0.02",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "ad",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "af",
                "c",
                "d",
                "com.live2d.cubism.setting.ec",
                "j",
                "com.live2d.cubism.setting.P",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.0.03",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "ad",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "af",
                "c",
                "d",
                "com.live2d.cubism.setting.ec",
                "j",
                "com.live2d.cubism.setting.P",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.0.04",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "ad",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "af",
                "c",
                "d",
                "com.live2d.cubism.setting.ec",
                "j",
                "com.live2d.cubism.setting.P",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.0.05",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "ad",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "af",
                "c",
                "d",
                "com.live2d.cubism.setting.ec",
                "j",
                "com.live2d.cubism.setting.P",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.0.06",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "ad",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "af",
                "c",
                "d",
                "com.live2d.cubism.setting.ec",
                "j",
                "com.live2d.cubism.setting.P",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.1.00",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "ad",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "af",
                "c",
                "d",
                "com.live2d.cubism.setting.eb",
                "j",
                "com.live2d.cubism.setting.P",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.1.01",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "ad",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "af",
                "c",
                "d",
                "com.live2d.cubism.setting.eb",
                "j",
                "com.live2d.cubism.setting.P",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.1.02",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "ad",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "af",
                "c",
                "d",
                "com.live2d.cubism.setting.eb",
                "j",
                "com.live2d.cubism.setting.P",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.1.03",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "ad",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "af",
                "c",
                "d",
                "com.live2d.cubism.setting.eb",
                "j",
                "com.live2d.cubism.setting.P",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.2.00",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "V",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "X",
                "c",
                "d",
                "com.live2d.cubism.setting.ej",
                "j",
                "com.live2d.cubism.setting.Q",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.2.01",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "V",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "X",
                "c",
                "d",
                "com.live2d.cubism.setting.ej",
                "j",
                "com.live2d.cubism.setting.Q",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.2.02",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "V",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "X",
                "c",
                "d",
                "com.live2d.cubism.setting.ej",
                "j",
                "com.live2d.cubism.setting.Q",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.2.03",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "V",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager$Type",
                "X",
                "c",
                "d",
                "com.live2d.cubism.setting.ej",
                "j",
                "com.live2d.cubism.setting.Q",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "false"),
        row(
                "5.3.00",
                "com/live2d/cubism/view/context/temporaryHandler/g",
                "com/live2d/cubism/view/context/temporaryHandler/e",
                "V",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerType",
                "X",
                "d",
                "e",
                "com.live2d.cubism.setting.el",
                "p",
                "com.live2d.cubism.setting.S",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "true"),
        row(
                "5.3.01",
                "com/live2d/cubism/view/context/temporaryHandler/g",
                "com/live2d/cubism/view/context/temporaryHandler/e",
                "V",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerType",
                "X",
                "d",
                "e",
                "com.live2d.cubism.setting.el",
                "p",
                "com.live2d.cubism.setting.S",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "true"),
        row(
                "5.3.02",
                "com/live2d/cubism/view/context/temporaryHandler/f",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "W",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerType",
                "Y",
                "d",
                "e",
                "com.live2d.cubism.setting.el",
                "p",
                "com.live2d.cubism.setting.S",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "true"),
        row(
                "5.3.03",
                "com/live2d/cubism/view/context/temporaryHandler/f",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "R",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerType",
                "T",
                "d",
                "e",
                "com.live2d.cubism.setting.em",
                "p",
                "com.live2d.cubism.setting.T",
                "G",
                "C",
                "aB",
                "az",
                "aM",
                "true"),
        row(
                "5.3.04",
                "com/live2d/cubism/view/context/temporaryHandler/f",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "R",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerType",
                "T",
                "d",
                "e",
                "com.live2d.cubism.setting.em",
                "p",
                "com.live2d.cubism.setting.T",
                "G",
                "C",
                "aE",
                "aC",
                "aP",
                "true"),
        row(
                "5.3.05",
                "com/live2d/cubism/view/context/temporaryHandler/f",
                "com/live2d/cubism/view/context/temporaryHandler/d",
                "R",
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerType",
                "T",
                "d",
                "e",
                "com.live2d.cubism.setting.em",
                "p",
                "com.live2d.cubism.setting.T",
                "G",
                "C",
                "aE",
                "aC",
                "aP",
                "true"),
    };

    static Path resolveCubismArtifactsRoot() {
        final String refEnv = System.getenv(ENV_CUBISM_REF);
        if (refEnv != null && !refEnv.isBlank()) {
            return Path.of(refEnv);
        }
        return Path.of(System.getProperty("user.home"), ARTIFACTS_DIR_NAME);
    }

    static Path resolveFirstAvailableCubismJar(final String... versions) {
        final Path root = resolveCubismArtifactsRoot();
        for (final String version : versions) {
            final Path candidate = root.resolve(version).resolve(HOST_JAR_NAME);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return root.resolve(versions[0]).resolve(HOST_JAR_NAME);
    }

    @Test
    @ReviewedCubismArtifactTest
    void transformsRealCubismHostJarsAcrossSupportedVersionsWithZeroTurboismReferences() throws Exception {
        final Path baseDir = resolveCubismArtifactsRoot();
        assumeTrue(Files.isDirectory(baseDir), "local Cubism host artifacts directory is absent");

        for (final String version : new java.util.TreeSet<>(ReviewedHostArtifacts.reviewedCubismVersions())) {
            final Path jarPath = baseDir.resolve(version).resolve(HOST_JAR_NAME);
            assumeTrue(Files.isRegularFile(jarPath), "missing artifact " + jarPath);
            final TemporaryDeformHostProfile profile =
                    TemporaryDeformHostProfile.forVersion(version).orElseThrow();
            try (URLClassLoader loader =
                            new URLClassLoader(new URL[] {jarPath.toUri().toURL()}, null);
                    JarFile jar = new JarFile(jarPath.toFile())) {
                final ProtectionDomain domain =
                        new ProtectionDomain(new CodeSource(jarPath.toUri().toURL(), (Certificate[]) null), null);
                final TemporaryDeformNativeTransformer transformer =
                        new TemporaryDeformNativeTransformer(profile, loader, jarPath, ignored -> {});

                for (final String target : transformer.targetClassNames()) {
                    final JarEntry entry = jar.getJarEntry(target + ".class");
                    assertNotNull(entry, "missing entry " + target + " in " + version);
                    final byte[] original;
                    try (InputStream in = jar.getInputStream(entry)) {
                        original = in.readAllBytes();
                    }
                    final byte[] transformed = transformer.transform(null, loader, target, null, domain, original);
                    assertNotNull(transformed, "failed transforming " + target + " in " + version);
                    final String bytesAsAscii = new String(transformed, java.nio.charset.StandardCharsets.ISO_8859_1);
                    assertTrue(
                            !bytesAsAscii.contains("dev/turboism/"),
                            "emitted bytecode must remain loader-neutral in " + version);
                    if (profile.comboBoxInternalName().equals(target)) {
                        assertTrue(
                                bytesAsAscii.contains("java/util/function/BiFunction"),
                                "expected BiFunction bridge lookup for CComboBox2 in " + version);
                    } else {
                        assertTrue(
                                bytesAsAscii.contains("java/util/function/BiConsumer"),
                                "expected BiConsumer bridge lookup in " + version);
                    }
                }
                assertEquals(3, transformer.transformedCount(), "expected all 3 targets transformed for " + version);
                assertEquals(TemporaryDeformNativeTransformer.Outcome.TARGET_TRANSFORMED, transformer.outcome());
            }
        }
    }

    @Test
    void rejectsMismatchedLoaderAndMissingMethodShapeFailClosed() throws Exception {
        final TemporaryDeformHostProfile profile =
                TemporaryDeformHostProfile.forVersion("5.3.04").orElseThrow();
        final Path expectedJar =
                Path.of("/tmp/fake-cubism.jar").toAbsolutePath().normalize();
        final ClassLoader loader = TemporaryDeformNativeTransformerTest.class.getClassLoader();
        final TemporaryDeformNativeTransformer transformer =
                new TemporaryDeformNativeTransformer(profile, loader, expectedJar, ignored -> {});
        final ProtectionDomain wrongDomain = new ProtectionDomain(
                new CodeSource(Path.of("/tmp/other.jar").toUri().toURL(), (Certificate[]) null), null);

        final byte[] minimalClass = emptyClassBytes(profile.managerInternalName());
        assertNull(transformer.transform(null, null, profile.managerInternalName(), null, wrongDomain, minimalClass));
        assertEquals(TemporaryDeformNativeTransformer.Outcome.LOADER_MISMATCH, transformer.outcome());

        final ProtectionDomain rightDomain =
                new ProtectionDomain(new CodeSource(expectedJar.toUri().toURL(), (Certificate[]) null), null);
        assertNull(transformer.transform(null, loader, profile.managerInternalName(), null, rightDomain, minimalClass));
        assertEquals(TemporaryDeformNativeTransformer.Outcome.METHOD_SHAPE_MISMATCH, transformer.outcome());
    }

    @Test
    void weavesComboBoxSetOnSelectedGuardLoaderNeutralAndPreservesWrapperAcrossHostRebinds() throws Exception {
        final TemporaryDeformHostProfile profile =
                TemporaryDeformHostProfile.forVersion("5.3.04").orElseThrow();
        final Path expectedJar =
                Path.of("/tmp/fake-cubism-combo.jar").toAbsolutePath().normalize();
        final ProtectionDomain rightDomain =
                new ProtectionDomain(new CodeSource(expectedJar.toUri().toURL(), (Certificate[]) null), null);
        final SyntheticComboLoader loader = new SyntheticComboLoader();
        final TemporaryDeformNativeTransformer transformer =
                new TemporaryDeformNativeTransformer(profile, loader, expectedJar, ignored -> {});

        final String comboInternal = profile.comboBoxInternalName();
        final byte[] original = syntheticComboBoxBytes(
                comboInternal,
                profile.comboBoxOnSelectedField(),
                profile.comboBoxSetOnSelectedMethod(),
                profile.comboBoxSetOnSelectedDescriptor());
        final byte[] transformed = transformer.transform(null, loader, comboInternal, null, rightDomain, original);
        assertNotNull(transformed, "expected CComboBox2 to be transformed");
        final String bytesAsAscii = new String(transformed, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertTrue(!bytesAsAscii.contains("dev/turboism/"), "CComboBox2 bytecode must remain loader-neutral");
        assertTrue(bytesAsAscii.contains("java/util/function/BiFunction"), "expected BiFunction slot lookup");

        final Class<?> comboClass = loader.define(comboInternal.replace('/', '.'), transformed);
        final Object combo = comboClass.getDeclaredConstructor().newInstance();
        final var setOnSelected =
                comboClass.getMethod(profile.comboBoxSetOnSelectedMethod(), kotlin.jvm.functions.Function1.class);
        final var field = comboClass.getDeclaredField(profile.comboBoxOnSelectedField());
        field.setAccessible(true);

        final kotlin.jvm.functions.Function1<Object, kotlin.Unit> wrapper = item -> kotlin.Unit.INSTANCE;
        final kotlin.jvm.functions.Function1<Object, kotlin.Unit> host1 = item -> kotlin.Unit.INSTANCE;
        final kotlin.jvm.functions.Function1<Object, kotlin.Unit> host2 = item -> kotlin.Unit.INSTANCE;
        final kotlin.jvm.functions.Function1<Object, kotlin.Unit> hostAfterTeardown = item -> kotlin.Unit.INSTANCE;
        try (Registration comboBridge = TemporaryDeformComboBoxCallbackBridge.install()) {
            assertTrue(
                    HostSlotRegistry.containsKey(
                            TemporaryDeformComboBoxCallbackBridge.ON_COMBO_SET_ON_SELECTED_PROPERTY),
                    "combo callback slot must be published while installed");
            TemporaryDeformComboBoxCallbackBridge.registerWrapper(combo, wrapper, host1);
            setOnSelected.invoke(combo, host2);
            assertEquals(wrapper, field.get(combo), "host rebind must keep Turboism wrapper installed");
            assertEquals(
                    host2,
                    TemporaryDeformComboBoxCallbackBridge.currentOriginal(combo, wrapper),
                    "latest host callback must be captured for delegation");

            // Explicit host clear setOnSelected(null) must be distinguished from "no update recorded".
            setOnSelected.invoke(combo, new Object[] {null});
            assertEquals(wrapper, field.get(combo), "host null clear must keep Turboism wrapper installed");
            final var clearedState = TemporaryDeformComboBoxCallbackBridge.currentOriginalState(combo, wrapper);
            assertTrue(clearedState.active());
            assertTrue(clearedState.hasCapturedOriginal(), "explicit null clear must mark hasCapturedOriginal");
            assertNull(clearedState.callback(), "explicit null clear must clear captured callback");

            setOnSelected.invoke(combo, host2);
            final Object toRestore = TemporaryDeformComboBoxCallbackBridge.unregisterWrapper(combo, wrapper);
            assertEquals(host2, toRestore);
            TemporaryDeformComboBoxCallbackBridge.runRestoring(combo, () -> {
                try {
                    setOnSelected.invoke(combo, toRestore);
                } catch (final Exception failure) {
                    throw new AssertionError(failure);
                }
            });
            assertEquals(host2, field.get(combo), "restoring after unregister must reinstate host callback");
        } finally {
            TemporaryDeformComboBoxCallbackBridge.clearForTests();
        }
        assertFalse(
                HostSlotRegistry.containsKey(TemporaryDeformComboBoxCallbackBridge.ON_COMBO_SET_ON_SELECTED_PROPERTY),
                "closing combo callback bridge registration must remove the published host slot");
        setOnSelected.invoke(combo, hostAfterTeardown);
        assertEquals(
                hostAfterTeardown,
                field.get(combo),
                "woven combo setter must pass through cleanly after slot teardown");
    }

    private static byte[] syntheticComboBoxBytes(
            final String internalName, final String fieldName, final String setterName, final String setterDescriptor) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE, fieldName, "Lkotlin/jvm/functions/Function1;", null, null)
                .visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();

        final MethodVisitor setter = cw.visitMethod(Opcodes.ACC_PUBLIC, setterName, setterDescriptor, null, null);
        setter.visitCode();
        setter.visitVarInsn(Opcodes.ALOAD, 0);
        setter.visitVarInsn(Opcodes.ALOAD, 1);
        setter.visitFieldInsn(Opcodes.PUTFIELD, internalName, fieldName, "Lkotlin/jvm/functions/Function1;");
        setter.visitInsn(Opcodes.RETURN);
        setter.visitMaxs(2, 2);
        setter.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final class SyntheticComboLoader extends ClassLoader {
        SyntheticComboLoader() {
            super(TemporaryDeformNativeTransformerTest.class.getClassLoader());
        }

        Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }

    @Test
    void everyReviewedVersionResolvesTheRecordedHostNames() {
        final Map<String, String[]> expected = new LinkedHashMap<>();
        for (final String[] entry : RECORDED_HOST_NAMES) {
            expected.put(entry[0], entry);
        }
        assertEquals(ReviewedHostArtifacts.all().size(), expected.size());
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final String[] entry = expected.get(version);
            assertNotNull(entry, "no recorded host names for " + version);
            final TemporaryDeformHostProfile profile =
                    TemporaryDeformHostProfile.forVersion(version).orElseThrow();
            assertEquals(version, profile.editorVersion());
            assertEquals(entry[1], profile.managerInternalName(), version);
            assertEquals(entry[2], profile.handlerInterfaceInternalName(), version);
            assertEquals(entry[3], profile.snapshotInternalName(), version);
            assertEquals(entry[4], profile.enumInternalName(), version);
            assertEquals(entry[5], profile.toolDetailInternalName(), version);
            assertEquals(entry[6], profile.lockMethodName(), version);
            assertEquals(entry[7], profile.unlockMethodName(), version);
            assertEquals(entry[8], profile.pointShaderClassName(), version);
            assertEquals(entry[9], profile.pointShaderMethodName(), version);
            assertEquals(entry[10], profile.cursorClassName(), version);
            assertEquals(entry[11], profile.hoverCursorMethodName(), version);
            assertEquals(entry[12], profile.defaultCursorMethodName(), version);
            assertEquals(entry[13], profile.shiftMethodName(), version);
            assertEquals(entry[14], profile.ctrlMethodName(), version);
            assertEquals(entry[15], profile.hitRadiusMethodName(), version);
            assertEquals("true".equals(entry[16]), profile.hasHandlerTypeMethod(), version);
        }
    }

    private static String[] row(final String... values) {
        return values;
    }

    private static byte[] emptyClassBytes(final String internalName) throws IOException {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return new ClassReader(cw.toByteArray()).b;
    }
}
