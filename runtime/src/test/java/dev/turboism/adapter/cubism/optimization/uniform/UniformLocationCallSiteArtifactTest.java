package dev.turboism.adapter.cubism.optimization.uniform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.weaving.ReviewedMethodShape;
import dev.turboism.mapping.verification.HostAppLibArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Read-only artifact verification. Does not initialize or launch the Editor. */
@HostAppLibArtifactTest(reason = "Requires bundled Cubism app/lib JOGL JAR for shader uniform-location verification.")
class UniformLocationCallSiteArtifactTest {
    @Test
    void transformsExactReviewedEditorWithoutChangingOtherMethods() throws Exception {
        String supplied = System.getenv("TURBOISM_UNIFORM_HOST_JAR");
        assumeTrue(supplied != null && !supplied.isBlank(), "explicit exact-host artifact not supplied");
        Path artifact = Path.of(supplied).toAbsolutePath();
        assertTrue(Files.isRegularFile(artifact), "explicit artifact must exist, not silently skip");
        assertTrue(
                UniformLocationLifecycleTransformer.supportedEditor(HostArtifactDigest.from(artifact)),
                "unreviewed official artifact");
        List<URL> dependencies = new ArrayList<>();
        try (var files = Files.walk(artifact.getParent(), 3)) {
            for (Path path :
                    files.filter(path -> path.toString().endsWith(".jar")).toList()) {
                dependencies.add(path.toUri().toURL());
            }
        }
        try (URLClassLoader loader = new URLClassLoader(
                        dependencies.toArray(URL[]::new), getClass().getClassLoader());
                JarFile jar = new JarFile(artifact.toFile())) {
            String owner = UniformLocationCallSiteTransformer.OWNER;
            byte[] original;
            try (var input = jar.getInputStream(jar.getJarEntry(owner + ".class"))) {
                original = input.readAllBytes();
            }
            UniformLocationCallSiteTransformer transformer =
                    new UniformLocationCallSiteTransformer(loader, artifact, original);
            ProtectionDomain domain =
                    new ProtectionDomain(new CodeSource(artifact.toUri().toURL(), (Certificate[]) null), null);
            byte[] changed = transformer.transform(null, loader, owner, null, domain, original);
            assertNotNull(changed, transformer.failure());
            assertEquals(1, transformer.matches());

            Map<String, String> methods = methods(original);
            assertEquals(methods, methods(changed), "no added, removed or renamed methods");
            int unchanged = 0;
            for (var method : methods.entrySet()) {
                if (method.getKey()
                        .equals(UniformLocationCallSiteTransformer.METHOD
                                + UniformLocationCallSiteTransformer.DESCRIPTOR)) continue;
                String name = method.getKey().substring(0, method.getKey().indexOf('('));
                assertEquals(
                        ReviewedMethodShape.read(original, owner, name, method.getValue()),
                        ReviewedMethodShape.read(changed, owner, name, method.getValue()),
                        method.getKey());
                unchanged++;
            }
            assertTrue(unchanged > 50, "must inspect the actual shader, not a synthetic stand-in");
            assertEquals(
                    calls(original),
                    calls(changed),
                    "all native GL query/draw/upload/state calls must remain in bytecode");
        }
    }

    @Test
    void transformsAllExactLifecycleBodiesAndResolvesBridgeAccessors() throws Exception {
        String supplied = System.getenv("TURBOISM_UNIFORM_HOST_JAR");
        assumeTrue(supplied != null && !supplied.isBlank(), "explicit exact-host artifact not supplied");
        Path artifact = Path.of(supplied).toAbsolutePath();
        HostArtifactDigest editor = HostArtifactDigest.from(artifact);
        assertTrue(UniformLocationLifecycleTransformer.supportedEditor(editor));
        Path jogl = artifact.getParent().resolve("jogl/jogl-all.jar");
        assertEquals(ReviewedHostArtifacts.CUBISM_5_3_03_JOGL, HostArtifactDigest.from(jogl));
        List<URL> urls = new ArrayList<>();
        try (var files = Files.walk(artifact.getParent(), 3)) {
            for (Path path :
                    files.filter(path -> path.toString().endsWith(".jar")).toList())
                urls.add(path.toUri().toURL());
        }
        try (URLClassLoader loader = new JoglFirstClassLoader(
                        urls.toArray(URL[]::new), getClass().getClassLoader());
                UniformLocationHookBridge bridge = new UniformLocationHookBridge(loader)) {
            assertEquals(0L, bridge.statistics().get("active"));
            for (var role : UniformLocationLifecycleTransformer.Role.values()) {
                String owner = role.owner(editor);
                Path source = role.programMutations() ? jogl : artifact;
                try (JarFile jar = new JarFile(source.toFile())) {
                    byte[] reference;
                    try (var input = jar.getInputStream(jar.getJarEntry(owner + ".class"))) {
                        reference = input.readAllBytes();
                    }
                    UniformLocationLifecycleTransformer transformer =
                            new UniformLocationLifecycleTransformer(loader, source, reference, role, editor);
                    ProtectionDomain domain =
                            new ProtectionDomain(new CodeSource(source.toUri().toURL(), (Certificate[]) null), null);
                    byte[] changed = transformer.transform(null, loader, owner, null, domain, reference);
                    assertNotNull(changed, transformer.failure());
                    assertEquals(methods(reference), methods(changed));
                    assertEquals(calls(reference), calls(changed), "native GL operations changed for " + role);
                    assertEquals(1, transformer.matches());
                }
            }
        }
    }

    private static Map<String, String> methods(byte[] bytes) {
        Map<String, String> result = new LinkedHashMap<>();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int access, String name, String descriptor, String signature, String[] exceptions) {
                                result.put(name + descriptor, descriptor);
                                return null;
                            }
                        },
                        ClassReader.SKIP_CODE);
        return result;
    }

    private static List<String> calls(byte[] bytes) {
        List<String> result = new ArrayList<>();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int access, String name, String descriptor, String signature, String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            int opcode, String owner, String method, String desc, boolean itf) {
                                        if (owner.startsWith("com/jogamp/opengl/") && method.startsWith("gl")) {
                                            result.add(name + descriptor + ":" + opcode + ":" + owner + "." + method
                                                    + desc);
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return result;
    }

    /** Loads JOGL classes child-first so test-only GL stubs never shadow bundled JOGL jars. */
    private static final class JoglFirstClassLoader extends URLClassLoader {

        private static final String JOGL_PUBLIC_PREFIX = "com.jogamp.";
        private static final String JOGL_INTERNAL_PREFIX = "jogamp.";

        private JoglFirstClassLoader(final URL[] urls, final ClassLoader parent) {
            super(urls, parent);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith(JOGL_PUBLIC_PREFIX) && !name.startsWith(JOGL_INTERNAL_PREFIX)) {
                return super.loadClass(name, resolve);
            }
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    try {
                        loaded = findClass(name);
                    } catch (final ClassNotFoundException ignored) {
                        return super.loadClass(name, resolve);
                    }
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }
    }
}
