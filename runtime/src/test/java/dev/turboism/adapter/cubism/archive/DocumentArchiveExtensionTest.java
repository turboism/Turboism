package dev.turboism.adapter.cubism.archive;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.SyntheticReferenceShapeExtension;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.archive.DocumentArchiveExtensionService;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettingsChangedEvent;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.testkit.RuntimeTestKit;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class DocumentArchiveExtensionTest {

    @TempDir
    Path tempDir;

    @Test
    void classifiesAllStandardAndStandaloneFormatsAndResolvesSavePaths() {
        assertEquals(Optional.of(DocumentArchiveFormat.CMO3), DocumentArchiveFormat.fromFileName("model.cmo3"));
        assertEquals(Optional.of(DocumentArchiveFormat.CAN3), DocumentArchiveFormat.fromFileName("anim.can3"));
        assertEquals(Optional.of(DocumentArchiveFormat.MOC3), DocumentArchiveFormat.fromFileName("model.moc3"));
        assertEquals(Optional.of(DocumentArchiveFormat.TCMO3), DocumentArchiveFormat.fromFileName("model.TCMO3"));
        assertEquals(Optional.of(DocumentArchiveFormat.TCAN3), DocumentArchiveFormat.fromFileName("anim.tcan3"));
        assertEquals(Optional.of(DocumentArchiveFormat.TMOC3), DocumentArchiveFormat.fromFileName("model.tmoc3"));

        final Path cmo3 = tempDir.resolve("hero.cmo3");
        final Path can3 = tempDir.resolve("walk.can3");
        final Path moc3 = tempDir.resolve("hero.moc3");

        assertEquals(cmo3, DocumentArchiveFormat.resolveSavePath(cmo3, false));
        assertEquals(can3, DocumentArchiveFormat.resolveSavePath(can3, false));
        assertEquals(moc3, DocumentArchiveFormat.resolveSavePath(moc3, false));

        assertEquals(tempDir.resolve("hero.tcmo3"), DocumentArchiveFormat.resolveSavePath(cmo3, true));
        assertEquals(tempDir.resolve("walk.tcan3"), DocumentArchiveFormat.resolveSavePath(can3, true));
        assertEquals(tempDir.resolve("hero.tmoc3"), DocumentArchiveFormat.resolveSavePath(moc3, true));
    }

    @Test
    void writesAndReadsExtensionsAcrossCmo3Can3Tcmo3Tcan3WithoutModifyingNativeMainXml() throws Exception {
        final byte[] nativeMainXml =
                "<main_xml version=\"5.3\"><model id=\"hero\"/></main_xml>".getBytes(StandardCharsets.UTF_8);
        final byte[] nativeTexture = new byte[] {0x10, 0x20, 0x30, 0x40};

        for (final String fileName : List.of("a.cmo3", "b.can3", "c.tcmo3", "d.tcan3")) {
            final Path archive = tempDir.resolve(fileName);
            createSyntheticNativeArchive(archive, nativeMainXml, nativeTexture);

            final RuntimeDocumentArchiveService service =
                    new RuntimeDocumentArchiveService(new DocumentArchiveSettings(true, false));
            service.writeUtf8("doc-1", "mirror-relation", "{\"schemaVersion\":1,\"relations\":[]}");
            service.writeUtf8("doc-1", "mirror-axis", "{\"schemaVersion\":1,\"angleDegrees\":22.5}");
            assertTrue(service.hasPendingArchivePersistence("doc-1"));

            assertTrue(service.onDocumentSaved("doc-1", archive));
            assertFalse(service.hasPendingArchivePersistence("doc-1"));

            // Native entries must remain untouched byte-for-byte.
            try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
                assertArrayEquals(nativeMainXml, readEntry(zip, "main_xml"));
                assertArrayEquals(nativeTexture, readEntry(zip, "textures/tex0.bin"));
                assertNotNull(zip.getEntry("turboism/mirror-relation.json"));
                assertNotNull(zip.getEntry("turboism/mirror-axis.json"));
            }

            // Reload into a fresh service instance.
            final RuntimeDocumentArchiveService reloaded = new RuntimeDocumentArchiveService();
            final Map<String, String> entries = reloaded.onDocumentOpened("doc-2", archive, null);
            assertEquals(2, entries.size());
            assertEquals(
                    Optional.of("{\"schemaVersion\":1,\"relations\":[]}"),
                    reloaded.readUtf8("doc-2", "mirror-relation"));
            assertEquals(
                    Optional.of("{\"schemaVersion\":1,\"angleDegrees\":22.5}"),
                    reloaded.readUtf8("doc-2", "mirror-axis"));
        }
    }

    @Test
    void writeConfigToProjectFileDefaultsFalseAndSupportsBidirectionalToggleWithVanillaCleanup() throws Exception {
        final byte[] nativeMainXml = "<main_xml/>".getBytes(StandardCharsets.UTF_8);
        final byte[] nativeTexture = new byte[] {1, 2};
        final Path archive = tempDir.resolve("toggle.cmo3");
        createSyntheticNativeArchive(archive, nativeMainXml, nativeTexture);

        final RuntimeScheduler scheduler =
                RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8, new CopyOnWriteArrayList<>());
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("archive-test-owner");
            owner.activate();
            final List<DocumentArchiveSettingsChangedEvent> busEvents = new CopyOnWriteArrayList<>();
            final CountDownLatch firstBusEvent = new CountDownLatch(1);
            final CountDownLatch secondBusEvent = new CountDownLatch(2);
            broker.subscribe(owner.key(), DocumentArchiveSettingsChangedEvent.class, event -> {
                busEvents.add(event);
                firstBusEvent.countDown();
                secondBusEvent.countDown();
            });

            final RuntimeDocumentArchiveService service = new RuntimeDocumentArchiveService();
            assertFalse(service.settings().writeConfigToProjectFile());
            assertFalse(service.settings().useStandaloneFormat());
            service.attachEventBroker(broker);
            final List<DocumentArchiveSettings> directEvents = new ArrayList<>();
            final Registration reg = service.onSettingsChanged(directEvents::add);

            // Default writeConfigToProjectFile=false skips embedding into vanilla archive.
            service.writeUtf8("doc-1", "mirror-relation", "{\"relations\":[]}");
            assertFalse(service.onDocumentSaved("doc-1", archive));
            try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
                assertArrayEquals(nativeMainXml, readEntry(zip, "main_xml"));
                assertEquals(null, zip.getEntry("turboism/mirror-relation.json"));
            }

            // Toggle false -> true: queues persistence and embeds turboism/*.json on save.
            service.applySettings(new DocumentArchiveSettings(true, false));
            assertEquals(1, directEvents.size());
            assertTrue(directEvents.get(0).writeConfigToProjectFile());
            assertTrue(firstBusEvent.await(3, TimeUnit.SECONDS));
            assertEquals(1, busEvents.size());
            assertFalse(busEvents.get(0).previous().writeConfigToProjectFile());
            assertTrue(busEvents.get(0).current().writeConfigToProjectFile());
            service.writeUtf8("doc-1", "mirror-relation", "{\"relations\":[\"r1\"]}");
            assertTrue(service.hasPendingArchivePersistence("doc-1"));

            assertTrue(service.onDocumentSaved("doc-1", archive));
            assertFalse(service.hasPendingArchivePersistence("doc-1"));
            try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
                assertArrayEquals(nativeMainXml, readEntry(zip, "main_xml"));
                assertArrayEquals(nativeTexture, readEntry(zip, "textures/tex0.bin"));
                assertNotNull(zip.getEntry("turboism/mirror-relation.json"));
            }

            // Toggle true -> false: queues cleanup and strips turboism/*.json on save back to clean vanilla archive.
            reg.close();
            service.applySettings(new DocumentArchiveSettings(false, false));
            assertEquals(1, directEvents.size(), "closed listener must not receive further updates");
            assertTrue(secondBusEvent.await(3, TimeUnit.SECONDS));
            assertEquals(2, busEvents.size());
            assertTrue(busEvents.get(1).previous().writeConfigToProjectFile());
            assertFalse(busEvents.get(1).current().writeConfigToProjectFile());
            assertTrue(service.hasPendingArchivePersistence("doc-1"));

            assertTrue(service.onDocumentSaved("doc-1", archive));
            assertFalse(service.hasPendingArchivePersistence("doc-1"));
            try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
                assertArrayEquals(nativeMainXml, readEntry(zip, "main_xml"));
                assertArrayEquals(nativeTexture, readEntry(zip, "textures/tex0.bin"));
                assertEquals(null, zip.getEntry("turboism/mirror-relation.json"));
            }
            // Subsequent save on already-clean vanilla archive is a no-op.
            assertFalse(service.onDocumentSaved("doc-1", archive));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void exportsAndReadsFormAStandaloneTmoc3AndRespectsStandaloneToggle() throws Exception {
        final byte[] moc3Bytes = new byte[] {'M', 'O', 'C', '3', 0x05, 0x00, 0x01, 0x02};
        final RuntimeDocumentArchiveService service = new RuntimeDocumentArchiveService();
        service.writeUtf8("doc-rt", "mirror-relation", "{\"schemaVersion\":1}");
        service.writeUtf8("doc-rt", "mirror-axis", "{\"angleDegrees\":15.0}");

        // Default useStandaloneFormat=false writes raw .moc3 bytes.
        final Path requested = tempDir.resolve("export/character.moc3");
        final Path standardOut = service.exportRuntimeModel("doc-rt", requested, moc3Bytes);
        assertEquals(requested, standardOut);
        assertArrayEquals(moc3Bytes, Files.readAllBytes(standardOut));

        // Flip useStandaloneFormat=true -> Form A self-contained .tmoc3 archive.
        service.applySettings(new DocumentArchiveSettings(true, true));
        final Path standaloneOut = service.exportRuntimeModel("doc-rt", requested, moc3Bytes);
        assertEquals(tempDir.resolve("export/character.tmoc3"), standaloneOut);

        final HostArchiveExtensionCodec.StandaloneRuntimePackage pkg =
                HostArchiveExtensionCodec.readStandaloneTmoc3(standaloneOut);
        assertArrayEquals(moc3Bytes, pkg.moc3Payload());
        assertEquals("{\"schemaVersion\":1}", pkg.extensions().get("mirror-relation"));
        assertEquals("{\"angleDegrees\":15.0}", pkg.extensions().get("mirror-axis"));

        // Re-opening .tmoc3 via onDocumentOpened loads its extensions.
        final RuntimeDocumentArchiveService reader = new RuntimeDocumentArchiveService();
        final Map<String, String> loaded = reader.onDocumentOpened("doc-loaded", standaloneOut, null);
        assertEquals(pkg.extensions(), loaded);
    }

    @Test
    void rejectsOversizedOrMalformedEntriesDuringReadAndWrite() throws Exception {
        final RuntimeDocumentArchiveService service = new RuntimeDocumentArchiveService();
        assertThrows(IllegalArgumentException.class, () -> service.writeUtf8("doc-1", "../bad", "{}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.writeUtf8(
                        "doc-1", "mirror-relation", "x".repeat(DocumentArchiveExtensionService.MAX_ENTRY_BYTES + 1)));

        final Path badTmoc3 = tempDir.resolve("broken.tmoc3");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(badTmoc3), StandardCharsets.UTF_8)) {
            out.putNextEntry(new ZipEntry("turboism/manifest.json"));
            out.write("{\"format\":\"wrong.format\"}".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        assertThrows(IOException.class, () -> HostArchiveExtensionCodec.readStandaloneTmoc3(badTmoc3));
    }

    @Test
    void hostProfileCoversBothLegacyAndCurrentFormatCheckOwners() {
        final DocumentArchiveHostProfile v5000 =
                DocumentArchiveHostProfile.forReviewedVersion("5.0.00").orElseThrow();
        final DocumentArchiveHostProfile v5006 =
                DocumentArchiveHostProfile.forReviewedVersion("5.0.06").orElseThrow();
        final DocumentArchiveHostProfile v5100 =
                DocumentArchiveHostProfile.forReviewedVersion("5.1.00").orElseThrow();
        final DocumentArchiveHostProfile v5305 =
                DocumentArchiveHostProfile.forReviewedVersion("5.3.05").orElseThrow();

        assertEquals("com/live2d/cubism/g", v5000.formatCheckOwner());
        assertEquals("com/live2d/cubism/g", v5006.formatCheckOwner());
        assertEquals("com/live2d/cubism/h", v5100.formatCheckOwner());
        assertEquals("com/live2d/cubism/h", v5305.formatCheckOwner());
        assertTrue(v5100.sameContract(v5305));
        assertFalse(v5000.sameContract(v5305));
    }

    @Test
    @ExtendWith(SyntheticReferenceShapeExtension.class)
    void formatCheckTransformerRecognizesTcmo3AndTcan3WithoutBreakingNativeChecks() throws Exception {
        final DocumentArchiveHostProfile profile =
                DocumentArchiveHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final String owner = profile.formatCheckOwner();
        final byte[] original = generateSyntheticFormatCheckerClass(owner);

        final List<String> diagnostics = new ArrayList<>();
        final DocumentFormatCheckTransformer transformer =
                new DocumentFormatCheckTransformer(profile, null, null, diagnostics::add);
        final byte[] transformed =
                transformer.transform(null, getClass().getClassLoader(), owner, null, null, original);
        assertNotNull(transformed, "expected transformed bytecode; diagnostics=" + diagnostics);

        final Class<?> loaded =
                new ByteArrayClassLoader(getClass().getClassLoader()).define(owner.replace('/', '.'), transformed);
        final Object instance = loaded.getDeclaredConstructor().newInstance();
        final Method isProject = loaded.getDeclaredMethod("a", File.class, boolean.class);
        final Method isModel = loaded.getDeclaredMethod("b", File.class, boolean.class);
        final Method isAnim = loaded.getDeclaredMethod("c", File.class, boolean.class);

        // Standalone formats now return true.
        assertTrue((boolean) isProject.invoke(instance, new File("hero.tcmo3"), false));
        assertTrue((boolean) isProject.invoke(instance, new File("walk.tcan3"), false));
        assertTrue((boolean) isModel.invoke(instance, new File("hero.tcmo3"), false));
        assertFalse((boolean) isModel.invoke(instance, new File("walk.tcan3"), false));
        assertTrue((boolean) isAnim.invoke(instance, new File("walk.tcan3"), false));
        assertFalse((boolean) isAnim.invoke(instance, new File("hero.tcmo3"), false));

        // Non-standalone files fall through to original host logic (false in this synthetic stub).
        assertFalse((boolean) isProject.invoke(instance, new File("notes.txt"), false));
        assertFalse((boolean) isModel.invoke(instance, new File("notes.txt"), false));
        assertFalse((boolean) isAnim.invoke(instance, new File("notes.txt"), false));
    }

    @Test
    void formatCheckTransformerFailsClosedOnContractShapeAccessLoaderAndDeactivation() {
        final DocumentArchiveHostProfile profile =
                DocumentArchiveHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final String owner = profile.formatCheckOwner();
        final ClassLoader expectedLoader = getClass().getClassLoader();

        // Without synthetic reference opt-in, synthetic stub shape does not match expectedShapeSha256.
        final List<String> shapeDiagnostics = new ArrayList<>();
        final DocumentFormatCheckTransformer strictTransformer =
                new DocumentFormatCheckTransformer(profile, expectedLoader, null, shapeDiagnostics::add);
        assertNull(strictTransformer.transform(
                null, expectedLoader, owner, null, null, generateSyntheticFormatCheckerClass(owner)));
        assertTrue(
                shapeDiagnostics.stream().anyMatch(d -> d.contains("DOCUMENT_ARCHIVE_FORMAT_CONTRACT_SHAPE_MISMATCH")),
                "expected contract shape mismatch diagnostic, got: " + shapeDiagnostics);

        // Wrong access flags (non-final) fail closed before shape verification.
        final List<String> accessDiagnostics = new ArrayList<>();
        final DocumentFormatCheckTransformer accessTransformer =
                new DocumentFormatCheckTransformer(profile, expectedLoader, null, accessDiagnostics::add);
        assertNull(accessTransformer.transform(
                null,
                expectedLoader,
                owner,
                null,
                null,
                generateSyntheticFormatCheckerClass(owner, Opcodes.ACC_PUBLIC)));
        assertTrue(
                accessDiagnostics.stream()
                        .anyMatch(d -> d.contains("DOCUMENT_ARCHIVE_FORMAT_CONTRACT_ACCESS_MISMATCH")),
                "expected contract access mismatch diagnostic, got: " + accessDiagnostics);

        // Wrong ClassLoader fails closed.
        final List<String> loaderDiagnostics = new ArrayList<>();
        final DocumentFormatCheckTransformer loaderTransformer =
                new DocumentFormatCheckTransformer(profile, expectedLoader, null, loaderDiagnostics::add);
        final ClassLoader wrongLoader = new ByteArrayClassLoader(expectedLoader);
        assertNull(loaderTransformer.transform(
                null, wrongLoader, owner, null, null, generateSyntheticFormatCheckerClass(owner)));
        assertTrue(
                loaderDiagnostics.stream().anyMatch(d -> d.contains("DOCUMENT_ARCHIVE_FORMAT_LOADER_MISMATCH")),
                "expected loader mismatch diagnostic, got: " + loaderDiagnostics);

        // Deactivated transformer skips transformation with no diagnostics.
        final List<String> deactivatedDiagnostics = new ArrayList<>();
        final DocumentFormatCheckTransformer deactivatedTransformer =
                new DocumentFormatCheckTransformer(profile, expectedLoader, null, deactivatedDiagnostics::add);
        deactivatedTransformer.deactivate();
        assertNull(deactivatedTransformer.transform(
                null, expectedLoader, owner, null, null, generateSyntheticFormatCheckerClass(owner)));
        assertTrue(deactivatedDiagnostics.isEmpty());
    }

    private static void createSyntheticNativeArchive(final Path archive, final byte[] mainXml, final byte[] texture)
            throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(archive), StandardCharsets.UTF_8)) {
            out.putNextEntry(new ZipEntry("main_xml"));
            out.write(mainXml);
            out.closeEntry();

            out.putNextEntry(new ZipEntry("textures/tex0.bin"));
            out.write(texture);
            out.closeEntry();
        }
    }

    private static byte[] readEntry(final ZipFile zip, final String name) throws IOException {
        final ZipEntry entry = zip.getEntry(name);
        assertNotNull(entry, "missing entry " + name);
        try (InputStream in = zip.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static byte[] generateSyntheticFormatCheckerClass(final String internalName) {
        return generateSyntheticFormatCheckerClass(internalName, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL);
    }

    private static byte[] generateSyntheticFormatCheckerClass(final String internalName, final int methodAccess) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, internalName, null, "java/lang/Object", null);
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(1, 1);
        ctor.visitEnd();

        for (final String methodName : List.of("a", "b", "c")) {
            final MethodVisitor mv = cw.visitMethod(methodAccess, methodName, "(Ljava/io/File;Z)Z", null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(1, 3);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final class ByteArrayClassLoader extends ClassLoader {
        ByteArrayClassLoader(final ClassLoader parent) {
            super(parent);
        }

        Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
