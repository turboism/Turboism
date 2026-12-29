package dev.turboism.adapter.cubism.archive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.OptimizationTransformers;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;

/**
 * Static verification, transformer composition, and real Cubism CAFF {@code ArchiveWriter} /
 * {@code ArchiveReader} round-trip tests across all 21 reviewed Cubism Editor JARs (5.0.00–5.3.05).
 */
final class DocumentArchiveReviewedArtifactTest {

    @TempDir
    Path tempDir;

    @Test
    void allReviewedCubismJarsSatisfyDocumentArchiveContractAndComposeWithAccelerationTransformers() throws Exception {
        final Map<String, Path> jars = discoverReviewedJars();
        Assumptions.assumeFalse(jars.isEmpty(), "TURBOISM_CUBISM_REF not available; skipping 21-JAR verification");
        assertEquals(
                ReviewedHostArtifacts.all().size(),
                jars.size(),
                "expected all 21 reviewed Cubism Editor JARs");

        for (final Map.Entry<String, Path> entry : jars.entrySet()) {
            final String version = entry.getKey();
            final Path jarPath = entry.getValue();
            final HostArtifactDigest digest = HostArtifactDigest.cached(jarPath);
            final DocumentArchiveHostProfile profile = DocumentArchiveHostProfile.forArtifact(digest)
                    .orElseThrow(() -> new AssertionError("Missing profile for reviewed Cubism " + version));
            assertEquals(version, profile.editorVersion());

            try (JarFile jar = new JarFile(jarPath.toFile());
                    URLClassLoader hostLoader =
                            new URLClassLoader(new URL[] {jarPath.toUri().toURL()}, getClass().getClassLoader())) {
                final byte[] formatCheckBytes = readClassBytes(jar, profile.formatCheckOwner());
                final byte[] uuSerializeBytes = readClassBytes(jar, profile.uuSerializeClass());
                assertNotNull(formatCheckBytes, "Missing formatCheckOwner in " + version);
                assertNotNull(uuSerializeBytes, "Missing uuSerializeClass in " + version);

                // Verify format-check transformer on real host bytecode.
                final List<String> formatDiagnostics = new ArrayList<>();
                final DocumentFormatCheckTransformer formatTransformer =
                        new DocumentFormatCheckTransformer(profile, hostLoader, null, formatDiagnostics::add);
                final byte[] wovenFormat = formatTransformer.transform(
                        null, hostLoader, profile.formatCheckOwner(), null, null, formatCheckBytes);
                assertNotNull(
                        wovenFormat,
                        "DocumentFormatCheckTransformer failed for " + version + ": " + formatDiagnostics);
                assertTrue(formatDiagnostics.isEmpty(), "Unexpected format diagnostics for " + version);

                // Verify save transformer on real host bytecode + idempotency.
                final List<String> saveDiagnostics = new ArrayList<>();
                final DocumentArchiveSaveTransformer saveTransformer =
                        new DocumentArchiveSaveTransformer(profile, hostLoader, null, saveDiagnostics::add);
                final byte[] wovenSave = saveTransformer.transform(
                        null, hostLoader, profile.uuSerializeClass(), null, null, uuSerializeBytes);
                assertNotNull(
                        wovenSave, "DocumentArchiveSaveTransformer failed for " + version + ": " + saveDiagnostics);
                assertTrue(saveDiagnostics.isEmpty(), "Unexpected save diagnostics for " + version);
                assertEquals(1, saveTransformer.matches());
                assertTrue(HostClassWriters.callsOwner(
                        new ClassReader(wovenSave), "dev/turboism/adapter/cubism/archive/NativeDocumentArchiveBridge"));
                assertNull(
                        saveTransformer.transform(
                                null, hostLoader, profile.uuSerializeClass(), null, null, wovenSave),
                        "Second pass on already-woven UUSerialize must be idempotent for " + version);

                // Verify composition with ModelOpenAcceleration and RuntimeExportAcceleration in both orders.
                final ClassFileTransformer modelOpen =
                        OptimizationTransformers.createModelOpenAccelerationTransformer();
                final ClassFileTransformer runtimeExport =
                        OptimizationTransformers.createRuntimeExportAccelerationTransformer();
                final DocumentArchiveSaveTransformer saveAfterAccel =
                        new DocumentArchiveSaveTransformer(profile, hostLoader, null, saveDiagnostics::add);

                byte[] composedA = applyOrKeep(modelOpen, hostLoader, profile.uuSerializeClass(), uuSerializeBytes);
                composedA = applyOrKeep(runtimeExport, hostLoader, profile.uuSerializeClass(), composedA);
                final byte[] composedAWithSave = saveAfterAccel.transform(
                        null, hostLoader, profile.uuSerializeClass(), null, null, composedA);
                assertNotNull(
                        composedAWithSave,
                        "DocumentArchiveSaveTransformer must compose after acceleration transformers on " + version);
                assertTrue(HostClassWriters.callsOwner(
                        new ClassReader(composedAWithSave),
                        "dev/turboism/adapter/cubism/archive/NativeDocumentArchiveBridge"));

                byte[] composedB = wovenSave;
                composedB = applyOrKeep(modelOpen, hostLoader, profile.uuSerializeClass(), composedB);
                composedB = applyOrKeep(runtimeExport, hostLoader, profile.uuSerializeClass(), composedB);
                assertTrue(
                        HostClassWriters.callsOwner(
                                new ClassReader(composedB),
                                "dev/turboism/adapter/cubism/archive/NativeDocumentArchiveBridge"),
                        "Acceleration transformers must preserve archive save hook on " + version);
            }
        }
    }

    @Test
    void realCubismArchiveWriterAndArchiveReaderRoundTripCmo3Can3Tcmo3Tcan3AndVerifyAfterWrite() throws Exception {
        final Map<String, Path> jars = discoverReviewedJars();
        Assumptions.assumeFalse(jars.isEmpty(), "TURBOISM_CUBISM_REF not available; skipping real CAFF round-trip");
        final Path jarPath = jars.getOrDefault("5.3.05", jars.values().iterator().next());

        try (URLClassLoader cubismLoader = new ChildFirstCubismClassLoader(
                new URL[] {jarPath.toUri().toURL()}, getClass().getClassLoader())) {
            final Class<?> archiveWriterClass =
                    cubismLoader.loadClass("com.live2d.serialize.archiver.ArchiveWriter");
            final Class<?> defaultMarkerClass =
                    cubismLoader.loadClass("kotlin.jvm.internal.DefaultConstructorMarker");
            final Constructor<?> writerCtor = archiveWriterClass.getConstructor(
                    boolean.class, char[].class, int[].class, int.class, defaultMarkerClass);
            final Method writeMethod = archiveWriterClass.getMethod("write", File.class);
            final Method verifyMethod = archiveWriterClass.getMethod("verifyAfterWrite", File.class);

            final RuntimeDocumentArchiveService service =
                    new RuntimeDocumentArchiveService(new DocumentArchiveSettings(true, false));
            service.writeUtf8("real-doc", "mirror-relation", "{\"schemaVersion\":1,\"pairs\":[[\"L\",\"R\"]]}");
            service.writeUtf8("real-doc", "mirror-axis", "{\"axisX\":0.0,\"angle\":0.0}");

            for (final String name : List.of("real.cmo3", "real.can3", "real.tcmo3", "real.tcan3")) {
                final Path out = tempDir.resolve(name);
                final Object writer = writerCtor.newInstance(false, null, null, 7, null);
                // Write native main_xml through the same ArchiveWriter.addFileEntry_exe path.
                final int nativeAdded = HostArchiveExtensionCodec.appendEntriesToHostArchiveWriter(
                        writer, Map.of("native-marker", "{\"native\":true}"));
                assertEquals(1, nativeAdded);

                service.beginProjectSave("real-doc", out);
                final int embedded = service.beforeHostArchiveWrite(writer, out);
                assertEquals(2, embedded);
                writeMethod.invoke(writer, out.toFile());
                final boolean verified = (boolean) verifyMethod.invoke(writer, out.toFile());
                assertTrue(verified, "Cubism ArchiveWriter.verifyAfterWrite must succeed for " + name);
                assertTrue(service.completeProjectSave("real-doc", out, true));
                assertFalse(service.hasPendingArchivePersistence("real-doc"));

                // Read back using real Cubism ArchiveReader via HostArchiveExtensionCodec.readExtensions.
                final RuntimeDocumentArchiveService readerService = new RuntimeDocumentArchiveService();
                final Map<String, String> loaded = readerService.onDocumentOpened("opened-doc", out, cubismLoader);
                assertEquals(
                        "{\"schemaVersion\":1,\"pairs\":[[\"L\",\"R\"]]}", loaded.get("mirror-relation"));
                assertEquals("{\"axisX\":0.0,\"angle\":0.0}", loaded.get("mirror-axis"));
            }

            // Toggle writeConfigToProjectFile=false and verify real ArchiveWriter writes a clean CAFF archive.
            service.applySettings(new DocumentArchiveSettings(false, false));
            final Path cleanOut = tempDir.resolve("clean-vanilla.cmo3");
            final Object cleanWriter = writerCtor.newInstance(false, null, null, 7, null);
            service.beginProjectSave("real-doc", cleanOut);
            assertEquals(0, service.beforeHostArchiveWrite(cleanWriter, cleanOut));
            writeMethod.invoke(cleanWriter, cleanOut.toFile());
            assertTrue((boolean) verifyMethod.invoke(cleanWriter, cleanOut.toFile()));
            assertTrue(service.completeProjectSave("real-doc", cleanOut, true));

            final Map<String, String> cleanLoaded = HostArchiveExtensionCodec.readExtensions(cleanOut, cubismLoader);
            assertTrue(cleanLoaded.isEmpty(), "Clean vanilla CAFF archive must contain zero turboism/* entries");
        }
    }

    private static byte[] applyOrKeep(
            final ClassFileTransformer transformer,
            final ClassLoader loader,
            final String className,
            final byte[] bytes)
            throws Exception {
        final byte[] result = transformer.transform(null, loader, className, null, null, bytes);
        return result != null ? result : bytes;
    }

    private static byte[] readClassBytes(final JarFile jar, final String internalName) throws IOException {
        final JarEntry entry = jar.getJarEntry(internalName + ".class");
        if (entry == null) {
            return null;
        }
        try (InputStream in = jar.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static Map<String, Path> discoverReviewedJars() {
        final String env = System.getenv("TURBOISM_CUBISM_REF");
        if (env == null || env.isBlank()) {
            return Map.of();
        }
        final Path root = Path.of(env);
        if (!Files.isDirectory(root)) {
            return Map.of();
        }
        final Map<String, Path> jars = new LinkedHashMap<>();
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version = ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            Path candidate = root.resolve(version).resolve("Live2D_Cubism.jar");
            if (!Files.isRegularFile(candidate)) {
                candidate = root.resolve("cubism-" + version).resolve("Live2D_Cubism.jar");
            }
            if (Files.isRegularFile(candidate)) {
                jars.put(version, candidate);
            }
        }
        return jars;
    }

    private static final class ChildFirstCubismClassLoader extends URLClassLoader {
        ChildFirstCubismClassLoader(final URL[] urls, final ClassLoader parent) {
            super(urls, parent);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null && name.startsWith("com.live2d.")) {
                    try {
                        loaded = findClass(name);
                    } catch (ClassNotFoundException ignored) {
                        // Fall back to parent.
                    }
                }
                if (loaded == null) {
                    return super.loadClass(name, resolve);
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }
    }
}
