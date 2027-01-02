package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.mapping.verification.contract.HostArtifactFingerprint;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.contract.StaticVerificationRecordLoader;
import dev.turboism.mapping.verification.jar.ArtifactJarSession;
import dev.turboism.mapping.verification.jar.HostClassSourceAttestor;
import dev.turboism.mapping.verification.resolver.SliceResolverFactory;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.Permissions;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

class VerifiedMemberResolverFactoryAttestationTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void rejectsRuntimeClassLoaderWhoseOwnerBytesDifferFromVerifiedJar() throws Exception {
        CompiledHost verified = compileHost("verified");
        CompiledHost runtime = compileHost("runtime-different");
        Path record = recordFor(verified.jar());
        try (URLClassLoader runtimeLoader =
                new URLClassLoader(new URL[] {runtime.jar().toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> factoryFor(record).create(record, verified.jar(), runtimeLoader));
        }
    }

    @Test
    void acceptsRuntimeClassLoaderWhoseOwnerBytesMatchVerifiedJar() throws Exception {
        CompiledHost verified = compileHost("verified");
        Path record = recordFor(verified.jar());
        try (URLClassLoader runtimeLoader =
                new URLClassLoader(new URL[] {verified.jar().toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            VerifiedMemberResolver resolver = factoryFor(record).create(record, verified.jar(), runtimeLoader);
            Object host =
                    runtimeLoader.loadClass("attested.Host").getConstructor().newInstance();
            assertEquals("verified", resolver.invoke("host.value", host));
        }
    }

    private static SliceResolverFactory factoryFor(final Path record) throws Exception {
        final var loaded = new StaticVerificationRecordLoader().load(record);
        final var data = loaded.record();
        final var manifest = new PinnedVerifiedResolverWorkflow.Manifest(
                data.verificationId(),
                data.cubismVersion(),
                data.profileId(),
                data.artifact().size(),
                data.artifact().sha256(),
                data.adapterSliceId(),
                Set.copyOf(data.capabilityIds()),
                Set.of("host.value"));
        return new SliceDescriptor(data.adapterSliceId(), ignored -> manifest).resolverFactory();
    }

    @Test
    void rejectsSelectorChangesBeforeResolvingMembers() throws Exception {
        final var host = compileHost("verified");
        final Path record = recordFor(host.jar());
        final var factory = factoryFor(record);
        final var tree = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(record.toFile());
        ((com.fasterxml.jackson.databind.node.ObjectNode)
                        tree.withArray("selectors").get(0))
                .put("descriptor", "()I");
        mapper.writeValue(record.toFile(), tree);
        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {host.jar().toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            assertThrows(IllegalArgumentException.class, () -> factory.create(record, host.jar(), loader));
        }
    }

    @Test
    void standardSystemClassLoaderFastPathSkipsJarByteStreamDecompression() throws Exception {
        final Class<?> systemJarClass = org.objectweb.asm.ClassWriter.class;
        final ClassLoader systemLoader = ClassLoader.getSystemClassLoader();
        assertEquals(systemLoader, systemJarClass.getClassLoader());
        assertTrue(
                HostClassSourceAttestor.isStandardSystemClassLoader(systemLoader),
                "JDK 17/21 test JVM must use built-in AppClassLoader as system ClassLoader");
        final Path asmJar = Path.of(systemJarClass
                        .getProtectionDomain()
                        .getCodeSource()
                        .getLocation()
                        .toURI())
                .toRealPath();
        assertTrue(Files.isRegularFile(asmJar), "ASM dependency must be backed by a JAR file");

        final String internalName = systemJarClass.getName().replace('.', '/');
        final List<StaticSelector> selectors = List.of(StaticSelector.classSelector("asm.classWriter", internalName));
        try (ArtifactJarSession session = ArtifactJarSession.open()) {
            new HostClassSourceAttestor().attest(asmJar, systemLoader, selectors);
            assertTrue(ArtifactJarSession.isOwnerAttested(asmJar, systemLoader, internalName));
            assertEquals(
                    0,
                    ArtifactJarSession.classByteStreamReads(asmJar),
                    "standard system ClassLoader fast path must not decompress JAR class bytes");
        }
    }

    @Test
    void resourceMatchesVerifiedArchiveValidatesProtocolEntryAndRealPath() throws Exception {
        final CompiledHost verified = compileHost("verified");
        final CompiledHost other = compileHost("other");
        final Path verifiedReal = verified.jar().toRealPath();
        final String entryName = "attested/Host.class";
        final Map<String, Path> cache = new ConcurrentHashMap<>();

        final URL matching = new URL("jar:" + verifiedReal.toUri().toURL() + "!/" + entryName);
        final URL differentJar =
                new URL("jar:" + other.jar().toRealPath().toUri().toURL() + "!/" + entryName);
        final URL differentEntry = new URL("jar:" + verifiedReal.toUri().toURL() + "!/attested/Other.class");
        final URL plainFile = verifiedReal.toUri().toURL();

        assertTrue(HostClassSourceAttestor.resourceMatchesVerifiedArchive(matching, entryName, verifiedReal, cache));
        assertFalse(
                HostClassSourceAttestor.resourceMatchesVerifiedArchive(differentJar, entryName, verifiedReal, cache));
        assertFalse(
                HostClassSourceAttestor.resourceMatchesVerifiedArchive(differentEntry, entryName, verifiedReal, cache));
        assertFalse(HostClassSourceAttestor.resourceMatchesVerifiedArchive(plainFile, entryName, verifiedReal, cache));
        assertFalse(HostClassSourceAttestor.resourceMatchesVerifiedArchive(null, entryName, verifiedReal, cache));
    }

    @Test
    void rejectsCustomClassLoaderWithForgedCodeSourceAndTamperedBytes() throws Exception {
        final CompiledHost verified = compileHost("verified");
        final CompiledHost tampered = compileHost("tampered");
        final Path record = recordFor(verified.jar());
        final byte[] verifiedBytes = readJarEntry(verified.jar(), "attested/Host.class");
        final byte[] tamperedBytes = readJarEntry(tampered.jar(), "attested/Host.class");
        final ProtectionDomain forgedDomain = new ProtectionDomain(
                new CodeSource(verified.jar().toUri().toURL(), (Certificate[]) null), new Permissions());

        final ClassLoader maliciousLoader = new ClassLoader(ClassLoader.getPlatformClassLoader()) {
            @Override
            protected Class<?> findClass(final String name) throws ClassNotFoundException {
                if ("attested.Host".equals(name)) {
                    return defineClass(name, verifiedBytes, 0, verifiedBytes.length, forgedDomain);
                }
                throw new ClassNotFoundException(name);
            }

            @Override
            public InputStream getResourceAsStream(final String name) {
                if ("attested/Host.class".equals(name)) {
                    return new ByteArrayInputStream(tamperedBytes);
                }
                return super.getResourceAsStream(name);
            }
        };

        assertFalse(HostClassSourceAttestor.isStandardSystemClassLoader(maliciousLoader));
        assertThrows(
                IllegalArgumentException.class,
                () -> factoryFor(record).create(record, verified.jar(), maliciousLoader));
    }

    @Test
    void rejectsCustomClassLoaderWithShadowedResourceFromDifferentArchive() throws Exception {
        final CompiledHost verified = compileHost("verified");
        final Path shadowJar = verified.jar().resolveSibling("shadow-host.jar");
        Files.copy(verified.jar(), shadowJar);
        final Path record = recordFor(verified.jar());
        final byte[] verifiedBytes = readJarEntry(verified.jar(), "attested/Host.class");
        final ProtectionDomain forgedDomain = new ProtectionDomain(
                new CodeSource(verified.jar().toUri().toURL(), (Certificate[]) null), new Permissions());
        final URL shadowedResource = new URL("jar:" + shadowJar.toUri().toURL() + "!/attested/Host.class");

        final ClassLoader shadowingLoader = new ClassLoader(ClassLoader.getPlatformClassLoader()) {
            @Override
            protected Class<?> findClass(final String name) throws ClassNotFoundException {
                if ("attested.Host".equals(name)) {
                    return defineClass(name, verifiedBytes, 0, verifiedBytes.length, forgedDomain);
                }
                throw new ClassNotFoundException(name);
            }

            @Override
            public URL getResource(final String name) {
                if ("attested/Host.class".equals(name)) {
                    return shadowedResource;
                }
                return super.getResource(name);
            }
        };

        assertThrows(
                IllegalArgumentException.class,
                () -> factoryFor(record).create(record, verified.jar(), shadowingLoader));
    }

    @Test
    void rejectsUrlClassLoaderSubclassServingTamperedBytes() throws Exception {
        final CompiledHost verified = compileHost("verified");
        final CompiledHost tampered = compileHost("tampered");
        final Path record = recordFor(verified.jar());
        final byte[] tamperedBytes = readJarEntry(tampered.jar(), "attested/Host.class");

        try (URLClassLoader customSubclass =
                new URLClassLoader(new URL[] {verified.jar().toUri().toURL()}, ClassLoader.getPlatformClassLoader()) {
                    @Override
                    public InputStream getResourceAsStream(final String name) {
                        if ("attested/Host.class".equals(name)) {
                            return new ByteArrayInputStream(tamperedBytes);
                        }
                        return super.getResourceAsStream(name);
                    }
                }) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> factoryFor(record).create(record, verified.jar(), customSubclass));
        }
    }

    private static byte[] readJarEntry(final Path jarPath, final String entryName) throws Exception {
        try (JarFile jar = new JarFile(jarPath.toFile(), false)) {
            final JarEntry entry = jar.getJarEntry(entryName);
            try (InputStream input = jar.getInputStream(entry)) {
                return input.readAllBytes();
            }
        }
    }

    private Path recordFor(final Path artifact) throws Exception {
        HostArtifactFingerprint fingerprint = HostArtifactFingerprint.from("5.3.02", artifact);
        Path record = Files.createTempFile("turboism-attestation-record", ".json");
        mapper.writeValue(record.toFile(), mapper.readTree("""
            {
              "format":"turboism.static.verification.record",
              "schemaVersion":1,
              "verificationId":"fixture.attested",
              "adapterSliceId":"adapter.test",
              "capabilityIds":["test.capability"],
              "capabilityConditions":{"test.capability":["structure"]},
              "cubismVersion":"5.3.02",
              "profileId":"fixture",
              "artifact":{"name":"host.jar","size":%d,"sha256":"%s"},
              "evidenceType":"JAR_METADATA",
              "evidencePath":"docs/migration/verification/static/fixture.json",
              "owner":"runtime-adapter",
              "verifiedBy":"test",
              "verifiedAt":"2026-07-10T00:00:00Z",
              "safeMode":"Fail closed.",
              "status":"VERIFIED_STATIC",
              "selectors":[
                {"mappingId":"fixture.host.value","alias":"host.value","kind":"method","ownerInternalName":"attested/Host","memberName":"value","descriptor":"()Ljava/lang/String;","requiredAccessFlags":1,"forbiddenAccessFlags":8,"status":"VERIFIED_STATIC"}
              ]
            }
            """.formatted(fingerprint.size(), fingerprint.sha256())));
        return record;
    }

    private static CompiledHost compileHost(final String value) throws Exception {
        Path root = Files.createTempDirectory("turboism-attested-host");
        Path source = root.resolve("src/attested/Host.java");
        Path classes = root.resolve("classes");
        Files.createDirectories(source.getParent());
        Files.createDirectories(classes);
        Files.writeString(source, """
            package attested;
            public final class Host {
                public String value() { return "%s"; }
            }
            """.formatted(value));
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int result = compiler.run(null, null, null, "-d", classes.toString(), source.toString());
        if (result != 0) {
            throw new IllegalStateException("synthetic host compilation failed");
        }
        Path jar = root.resolve("host.jar");
        Path classFile = classes.resolve("attested/Host.class");
        try (InputStream input = Files.newInputStream(classFile);
                JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar))) {
            output.putNextEntry(new JarEntry("attested/Host.class"));
            input.transferTo(output);
            output.closeEntry();
        }
        return new CompiledHost(jar);
    }

    private record CompiledHost(Path jar) {}
}
