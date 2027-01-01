package dev.turboism.adapter.cubism.optimization.psd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.optimization.SyntheticReferenceShapeExtension;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.HashMap;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

@ExtendWith(SyntheticReferenceShapeExtension.class)
class PsdPassThroughBlendTransformerTest {

    private static final String AC_BLEND = "com/live2d/graphics/psd/blend/ACBlend";
    private static final String AC_BLEND_COMPANION = PsdPassThroughBlendTransformer.OWNER;
    private static final String PASS_THROUGH = "com/live2d/graphics/psd/blend/CBlend_PassThrough";
    private static final String NOT_SUPPORTED = "com/live2d/graphics/psd/blend/CBlend_NotSupported";
    private static final String NORMAL = "com/live2d/graphics/psd/blend/CBlend_Normal";
    private static final String ENV_REF_ROOT = "TURBOISM_CUBISM_REF_ROOT";
    private static final String CUBISM_JAR_NAME = "Live2D_Cubism.jar";
    private static final String PASS_KEY = "pass";
    private static final String NORMAL_KEY = "norm";
    private static final String UNKNOWN_KEY = "xxxx";

    @TempDir
    Path tempDir;

    @Test
    void resolvesPassThroughWithoutLoggingErrorWhilePreservingOtherBlends() throws Exception {
        final Path fakeJar = tempDir.resolve(CUBISM_JAR_NAME);
        Files.write(fakeJar, new byte[0]);
        final byte[] acBlendBytes = buildBaseBlendClass();
        final byte[] normalBytes = buildBlendSubclass(NORMAL, false);
        final byte[] passThroughBytes = buildBlendSubclass(PASS_THROUGH, false);
        final byte[] notSupportedBytes = buildBlendSubclass(NOT_SUPPORTED, true);
        final byte[] companionBytes = buildCompanionClass(false);

        final Map<String, byte[]> initialClasses = Map.of(
                AC_BLEND, acBlendBytes,
                NORMAL, normalBytes,
                PASS_THROUGH, passThroughBytes,
                NOT_SUPPORTED, notSupportedBytes);
        final SyntheticLoader loader = new SyntheticLoader(initialClasses);
        final PsdPassThroughBlendTransformer transformer =
                new PsdPassThroughBlendTransformer(loader, fakeJar, companionBytes);
        final ProtectionDomain domain =
                new ProtectionDomain(new CodeSource(fakeJar.toUri().toURL(), (Certificate[]) null), null);

        final byte[] rewritten = transformer.transform(null, loader, AC_BLEND_COMPANION, null, domain, companionBytes);
        assertNotNull(rewritten);
        assertEquals(1, transformer.matches());
        assertNull(transformer.failure());

        final Class<?> companionClass = loader.define(AC_BLEND_COMPANION, rewritten);
        final Object companion = companionClass.getDeclaredConstructor().newInstance();
        final Method lookup = companionClass.getDeclaredMethod("a", String.class);

        final PrintStream originalErr = System.err;
        final ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try {
            System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));

            final Object normalResult = lookup.invoke(companion, NORMAL_KEY);
            assertEquals(
                    "com.live2d.graphics.psd.blend.CBlend_Normal",
                    normalResult.getClass().getName());

            final Object passResult = lookup.invoke(companion, PASS_KEY);
            assertEquals(
                    "com.live2d.graphics.psd.blend.CBlend_PassThrough",
                    passResult.getClass().getName());
            assertEquals("", captured.toString(StandardCharsets.UTF_8));

            final Object unknownResult = lookup.invoke(companion, UNKNOWN_KEY);
            assertEquals(
                    "com.live2d.graphics.psd.blend.CBlend_NotSupported",
                    unknownResult.getClass().getName());
            assertTrue(captured.toString(StandardCharsets.UTF_8).contains("getBlend() not supported : xxxx"));
        } finally {
            System.setErr(originalErr);
        }
    }

    @Test
    void failsClosedWhenReferenceAlreadyHandlesPassThroughOrSourceDiffers() throws Exception {
        final Path fakeJar = tempDir.resolve(CUBISM_JAR_NAME);
        final Path otherJar = tempDir.resolve("other.jar");
        Files.write(fakeJar, new byte[0]);
        Files.write(otherJar, new byte[0]);
        final SyntheticLoader loader = new SyntheticLoader(Map.of());

        assertThrows(
                IllegalArgumentException.class,
                () -> new PsdPassThroughBlendTransformer(loader, fakeJar, buildCompanionClass(true)));

        final byte[] validCompanion = buildCompanionClass(false);
        final PsdPassThroughBlendTransformer transformer =
                new PsdPassThroughBlendTransformer(loader, fakeJar, validCompanion);
        final ProtectionDomain wrongDomain =
                new ProtectionDomain(new CodeSource(otherJar.toUri().toURL(), (Certificate[]) null), null);
        assertNull(transformer.transform(null, loader, AC_BLEND_COMPANION, null, wrongDomain, validCompanion));
        assertEquals("psd blend source mismatch", transformer.failure());
        assertEquals(0, transformer.matches());
    }

    @Test
    @ReviewedCubismArtifactTest
    void transformsRealReviewedCubismArtifactsCleanly() throws Exception {
        final String refRootEnv = System.getenv(ENV_REF_ROOT);
        assumeTrue(refRootEnv != null && !refRootEnv.isBlank(), ENV_REF_ROOT + " is not set");
        final Path refRoot = Path.of(refRootEnv);
        int verified = 0;

        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final Path jarPath = refRoot.resolve(version).resolve(CUBISM_JAR_NAME);
            if (!Files.isRegularFile(jarPath)) {
                continue;
            }
            try (JarFile jar = new JarFile(jarPath.toFile());
                    URLClassLoader hostLoader =
                            new URLClassLoader(new URL[] {jarPath.toUri().toURL()}, null)) {
                final JarEntry entry = jar.getJarEntry(AC_BLEND_COMPANION + ".class");
                assertNotNull(entry, "missing ACBlend$a in " + version);
                final byte[] bytes;
                try (InputStream stream = jar.getInputStream(entry)) {
                    bytes = stream.readAllBytes();
                }
                final PsdPassThroughBlendTransformer transformer =
                        new PsdPassThroughBlendTransformer(hostLoader, jarPath, bytes);
                final ProtectionDomain domain =
                        new ProtectionDomain(new CodeSource(jarPath.toUri().toURL(), (Certificate[]) null), null);
                final byte[] rewritten =
                        transformer.transform(null, hostLoader, AC_BLEND_COMPANION, null, domain, bytes);
                assertNotNull(rewritten, "rewrite failed for " + version + ": " + transformer.failure());
                assertEquals(1, transformer.matches(), version);
                assertNull(transformer.failure(), version);
                assertFalse(rewritten.length == bytes.length, version);
                verified++;
            }
        }
        assumeTrue(verified > 0, "no reviewed Cubism JARs found under " + refRoot);
    }

    private static byte[] buildBaseBlendClass() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, AC_BLEND, null, "java/lang/Object", null);
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildBlendSubclass(final String internalName, final boolean stringConstructor) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, internalName, null, AC_BLEND, null);
        final String desc = stringConstructor ? "(Ljava/lang/String;)V" : "()V";
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", desc, null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, AC_BLEND, "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildCompanionClass(final boolean alreadyReferencesPassThrough) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                AC_BLEND_COMPANION,
                null,
                "java/lang/Object",
                null);
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "map", "Ljava/util/HashMap;", null, null);

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitTypeInsn(Opcodes.NEW, "java/util/HashMap");
        init.visitInsn(Opcodes.DUP);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/util/HashMap", "<init>", "()V", false);
        init.visitFieldInsn(Opcodes.PUTFIELD, AC_BLEND_COMPANION, "map", "Ljava/util/HashMap;");
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitFieldInsn(Opcodes.GETFIELD, AC_BLEND_COMPANION, "map", "Ljava/util/HashMap;");
        init.visitLdcInsn(NORMAL_KEY);
        init.visitTypeInsn(Opcodes.NEW, NORMAL);
        init.visitInsn(Opcodes.DUP);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, NORMAL, "<init>", "()V", false);
        init.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "java/util/HashMap",
                "put",
                "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                false);
        init.visitInsn(Opcodes.POP);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor getter = cw.visitMethod(Opcodes.ACC_PUBLIC, "a", "()Ljava/util/HashMap;", null, null);
        getter.visitCode();
        getter.visitVarInsn(Opcodes.ALOAD, 0);
        getter.visitFieldInsn(Opcodes.GETFIELD, AC_BLEND_COMPANION, "map", "Ljava/util/HashMap;");
        getter.visitInsn(Opcodes.ARETURN);
        getter.visitMaxs(0, 0);
        getter.visitEnd();

        final MethodVisitor lookup = cw.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                PsdPassThroughBlendTransformer.METHOD,
                PsdPassThroughBlendTransformer.DESCRIPTOR,
                null,
                null);
        lookup.visitCode();
        lookup.visitVarInsn(Opcodes.ALOAD, 0);
        lookup.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_BLEND_COMPANION, "a", "()Ljava/util/HashMap;", false);
        lookup.visitVarInsn(Opcodes.ALOAD, 1);
        lookup.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, "java/util/HashMap", "get", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
        lookup.visitTypeInsn(Opcodes.CHECKCAST, AC_BLEND);
        lookup.visitVarInsn(Opcodes.ASTORE, 2);
        final Label fallback = new Label();
        lookup.visitVarInsn(Opcodes.ALOAD, 2);
        lookup.visitJumpInsn(Opcodes.IFNULL, fallback);
        lookup.visitVarInsn(Opcodes.ALOAD, 2);
        lookup.visitInsn(Opcodes.ARETURN);
        lookup.visitLabel(fallback);
        if (alreadyReferencesPassThrough) {
            final Label notPass = new Label();
            lookup.visitLdcInsn(PASS_KEY);
            lookup.visitVarInsn(Opcodes.ALOAD, 1);
            lookup.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false);
            lookup.visitJumpInsn(Opcodes.IFEQ, notPass);
            lookup.visitTypeInsn(Opcodes.NEW, PASS_THROUGH);
            lookup.visitInsn(Opcodes.DUP);
            lookup.visitMethodInsn(Opcodes.INVOKESPECIAL, PASS_THROUGH, "<init>", "()V", false);
            lookup.visitInsn(Opcodes.ARETURN);
            lookup.visitLabel(notPass);
        }
        lookup.visitFieldInsn(Opcodes.GETSTATIC, "java/lang/System", "err", "Ljava/io/PrintStream;");
        lookup.visitLdcInsn("getBlend() not supported : %s\t\t\t\t\t@@IBlend\n");
        lookup.visitInsn(Opcodes.ICONST_1);
        lookup.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object");
        lookup.visitInsn(Opcodes.DUP);
        lookup.visitInsn(Opcodes.ICONST_0);
        lookup.visitVarInsn(Opcodes.ALOAD, 1);
        lookup.visitInsn(Opcodes.AASTORE);
        lookup.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "java/io/PrintStream",
                "printf",
                "(Ljava/lang/String;[Ljava/lang/Object;)Ljava/io/PrintStream;",
                false);
        lookup.visitInsn(Opcodes.POP);
        lookup.visitTypeInsn(Opcodes.NEW, NOT_SUPPORTED);
        lookup.visitInsn(Opcodes.DUP);
        lookup.visitVarInsn(Opcodes.ALOAD, 1);
        lookup.visitMethodInsn(Opcodes.INVOKESPECIAL, NOT_SUPPORTED, "<init>", "(Ljava/lang/String;)V", false);
        lookup.visitInsn(Opcodes.ARETURN);
        lookup.visitMaxs(0, 0);
        lookup.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final class SyntheticLoader extends ClassLoader {
        private final Map<String, byte[]> definitions;

        SyntheticLoader(final Map<String, byte[]> definitions) {
            super(PsdPassThroughBlendTransformerTest.class.getClassLoader());
            this.definitions = new HashMap<>(definitions);
        }

        Class<?> define(final String internalName, final byte[] bytes) {
            return defineClass(internalName.replace('/', '.'), bytes, 0, bytes.length);
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final byte[] bytes = definitions.get(name.replace('.', '/'));
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
