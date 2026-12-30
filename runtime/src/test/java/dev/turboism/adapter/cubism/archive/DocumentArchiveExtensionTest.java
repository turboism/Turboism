package dev.turboism.adapter.cubism.archive;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.optimization.SyntheticReferenceShapeExtension;
import dev.turboism.core.event.DocumentArchiveExportVetoedException;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.archive.DocumentArchiveExtensionService;
import dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettingsChangedEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.testkit.RuntimeTestKit;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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
    void nativeSavePipelineWritesAndReadsExtensionsAcrossCmo3Can3Tcmo3Tcan3WithoutModifyingNativeMainXml()
            throws Exception {
        final byte[] nativeMainXml =
                "<main_xml version=\"5.3\"><model id=\"hero\"/></main_xml>".getBytes(StandardCharsets.UTF_8);
        final byte[] nativeTexture = new byte[] {0x10, 0x20, 0x30, 0x40};

        for (final String fileName : List.of("a.cmo3", "b.can3", "c.tcmo3", "d.tcan3")) {
            final Path archive = tempDir.resolve(fileName);
            final RuntimeDocumentArchiveService service =
                    new RuntimeDocumentArchiveService(new DocumentArchiveSettings(true, false));
            final ProjectFileLifecycleCoordinator coordinator = new ProjectFileLifecycleCoordinator();
            coordinator.registerBeforeListener(service::onBeforeProjectFileOperation);
            coordinator.registerCompletionListener(service::onProjectFileOperationCompleted);
            try {
                service.associateDocumentPath("doc-1", archive);
                service.writeUtf8("doc-1", "mirror-relation", "{\"schemaVersion\":1,\"relations\":[]}");
                service.writeUtf8("doc-1", "mirror-axis", "{\"schemaVersion\":1,\"angleDegrees\":22.5}");
                assertTrue(service.hasPendingArchivePersistence("doc-1"));

                final ProjectFileOperation saveOp = new ProjectFileOperation(
                        ProjectContentKind.MODEL,
                        ProjectFileOperationType.SAVE,
                        Optional.of("doc-1"),
                        "hero",
                        Optional.of(fileName));
                final ProjectFileLifecycleCoordinator.Invocation saveInv = coordinator.begin(saveOp);

                // Simulate Cubism UUSerialize.serializeToFile calling ArchiveWriter.write(File)
                // after the injected beforeHostArchiveWrite hook appends turboism/*.json entries.
                final SyntheticArchiveWriter writer = new SyntheticArchiveWriter();
                writer.putNative("main_xml", nativeMainXml);
                writer.putNative("textures/tex0.bin", nativeTexture);
                final int appended = service.beforeHostArchiveWrite(writer, archive);
                assertEquals(2, appended);
                writer.write(archive.toFile());

                final ProjectContentSnapshot snapshot = new ProjectContentSnapshot(
                        "doc-1", "hero", ProjectContentKind.MODEL, Optional.empty(), List.of("doc-1"), List.of());
                coordinator.complete(saveInv, snapshot, true, null);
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

                // Closing the document via lifecycle coordinator clears staged/cached state.
                final ProjectFileOperation closeOp = new ProjectFileOperation(
                        ProjectContentKind.MODEL,
                        ProjectFileOperationType.CLOSE,
                        Optional.of("doc-1"),
                        "hero",
                        Optional.of(fileName));
                final ProjectFileLifecycleCoordinator.Invocation closeInv = coordinator.begin(closeOp);
                coordinator.complete(closeInv, snapshot, true, null);
                assertEquals(Optional.empty(), service.readUtf8("doc-1", "mirror-relation"));
            } finally {
                coordinator.close();
            }
        }
    }

    @Test
    void writeConfigToProjectFileDefaultsFalseAndSupportsBidirectionalToggleWithVanillaCleanup() throws Exception {
        final byte[] nativeMainXml = "<main_xml/>".getBytes(StandardCharsets.UTF_8);
        final byte[] nativeTexture = new byte[] {1, 2};
        final Path archive = tempDir.resolve("toggle.cmo3");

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
            final List<DocumentArchiveSettings> directEvents = new CopyOnWriteArrayList<>();
            final CountDownLatch firstDirectEvent = new CountDownLatch(1);
            final Registration reg = service.onSettingsChanged(settings -> {
                directEvents.add(settings);
                firstDirectEvent.countDown();
            });

            // Default writeConfigToProjectFile=false skips embedding into vanilla archive.
            service.writeUtf8("doc-1", "mirror-relation", "{\"relations\":[]}");
            assertFalse(simulateNativeSave(service, "doc-1", archive, nativeMainXml, nativeTexture));
            try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
                assertArrayEquals(nativeMainXml, readEntry(zip, "main_xml"));
                assertNull(zip.getEntry("turboism/mirror-relation.json"));
            }

            // Toggle false -> true: queues persistence and embeds turboism/*.json on native save.
            service.applySettings(new DocumentArchiveSettings(true, false));
            assertTrue(firstDirectEvent.await(3, TimeUnit.SECONDS));
            assertEquals(1, directEvents.size());
            assertTrue(directEvents.get(0).writeConfigToProjectFile());
            assertTrue(firstBusEvent.await(3, TimeUnit.SECONDS));
            assertEquals(1, busEvents.size());
            assertFalse(busEvents.get(0).previous().writeConfigToProjectFile());
            assertTrue(busEvents.get(0).current().writeConfigToProjectFile());
            service.writeUtf8("doc-1", "mirror-relation", "{\"relations\":[\"r1\"]}");
            assertTrue(service.hasPendingArchivePersistence("doc-1"));

            assertTrue(simulateNativeSave(service, "doc-1", archive, nativeMainXml, nativeTexture));
            assertFalse(service.hasPendingArchivePersistence("doc-1"));
            try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
                assertArrayEquals(nativeMainXml, readEntry(zip, "main_xml"));
                assertArrayEquals(nativeTexture, readEntry(zip, "textures/tex0.bin"));
                assertNotNull(zip.getEntry("turboism/mirror-relation.json"));
            }

            // Toggle true -> false: queues cleanup and omits turboism/*.json on native save back to vanilla archive.
            reg.close();
            service.applySettings(new DocumentArchiveSettings(false, false));
            assertTrue(secondBusEvent.await(3, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(1, directEvents.size(), "closed listener must not receive further updates");
            assertEquals(2, busEvents.size());
            assertTrue(busEvents.get(1).previous().writeConfigToProjectFile());
            assertFalse(busEvents.get(1).current().writeConfigToProjectFile());
            assertTrue(service.hasPendingArchivePersistence("doc-1"));

            assertTrue(simulateNativeSave(service, "doc-1", archive, nativeMainXml, nativeTexture));
            assertFalse(service.hasPendingArchivePersistence("doc-1"));
            try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
                assertArrayEquals(nativeMainXml, readEntry(zip, "main_xml"));
                assertArrayEquals(nativeTexture, readEntry(zip, "textures/tex0.bin"));
                assertNull(zip.getEntry("turboism/mirror-relation.json"));
            }
            // Subsequent save on already-clean vanilla archive is a no-op.
            assertFalse(simulateNativeSave(service, "doc-1", archive, nativeMainXml, nativeTexture));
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
    void hostProfileCoversBothLegacyAndCurrentFormatCheckOwnersAndSerializeTargets() {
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
        assertEquals("com/live2d/serialize/UUSerialize", v5305.uuSerializeClass());
        assertEquals("serializeToFile", v5305.uuSerializeToFileMethod());
        assertEquals("com/live2d/serialize/archiver/ArchiveWriter", v5305.archiveWriterClass());
        assertEquals("write", v5305.archiveWriterWriteMethod());
        assertEquals("verifyAfterWrite", v5305.archiveWriterVerifyAfterWriteMethod());
        assertEquals(List.of("com/live2d/cubism/h", "com/live2d/serialize/UUSerialize"), v5305.targetClasses());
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
    void publishesFourPhaseLifecycleEventsAndAbortsOnBeforeVetoCancellation() throws Exception {
        final RuntimeScheduler scheduler =
                RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 16, new CopyOnWriteArrayList<>());
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("archive-lifecycle-test");
            owner.activate();

            final List<String> phases = new CopyOnWriteArrayList<>();
            final List<DocumentArchiveLifecycleEvent.Descriptor> descriptors = new CopyOnWriteArrayList<>();
            final CountDownLatch afterWrite = new CountDownLatch(1);
            final CountDownLatch afterRemove = new CountDownLatch(1);
            final CountDownLatch afterLoad = new CountDownLatch(1);
            final CountDownLatch afterPersist = new CountDownLatch(1);
            final CountDownLatch afterExport = new CountDownLatch(1);
            final CountDownLatch afterSettings = new CountDownLatch(1);

            final java.util.concurrent.atomic.AtomicBoolean cancelNext =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            broker.subscribe(owner.key(), DocumentArchiveLifecycleEvent.BeforeVeto.class, veto -> {
                phases.add("BeforeVeto:" + veto.descriptor().operation());
                descriptors.add(veto.descriptor());
                if (cancelNext.get()) {
                    veto.cancel("blocked by test");
                }
            });
            broker.subscribe(
                    owner.key(),
                    DocumentArchiveLifecycleEvent.Before.class,
                    before -> phases.add("Before:" + before.descriptor().operation()));
            broker.subscribe(
                    owner.key(),
                    DocumentArchiveLifecycleEvent.On.class,
                    on -> phases.add("On:" + on.descriptor().operation()));
            broker.subscribe(owner.key(), DocumentArchiveLifecycleEvent.After.class, after -> {
                phases.add("After:" + after.descriptor().operation());
                switch (after.descriptor().operation()) {
                    case WRITE -> afterWrite.countDown();
                    case REMOVE -> afterRemove.countDown();
                    case LOAD -> afterLoad.countDown();
                    case PERSIST -> afterPersist.countDown();
                    case EXPORT -> afterExport.countDown();
                    case APPLY_SETTINGS -> afterSettings.countDown();
                }
            });

            final RuntimeDocumentArchiveService service =
                    new RuntimeDocumentArchiveService(new DocumentArchiveSettings(true, false));
            service.attachEventBroker(broker);

            // 1. WRITE full 4 phases.
            service.writeUtf8("doc-lp", "mirror-relation", "{\"v\":1}");
            assertTrue(afterWrite.await(3, TimeUnit.SECONDS));

            // 2. PERSIST full 4 phases with sanitized base filename only.
            final Path archive = tempDir.resolve("nested/dir/model.cmo3");
            Files.createDirectories(archive.getParent());
            createSyntheticNativeArchive(
                    archive,
                    "<main_xml/>".getBytes(StandardCharsets.UTF_8),
                    new byte[] {1},
                    service.entriesForProjectSave("doc-lp"));
            assertTrue(service.onDocumentSaved("doc-lp", archive));
            assertTrue(afterPersist.await(3, TimeUnit.SECONDS));

            // 3. LOAD full 4 phases with sanitized base filename only.
            assertEquals(1, service.onDocumentOpened("doc-lp-2", archive, null).size());
            assertTrue(afterLoad.await(3, TimeUnit.SECONDS));

            // 4. EXPORT full 4 phases with sanitized base filename only.
            final Path moc3 = tempDir.resolve("nested/out/hero.moc3");
            service.exportRuntimeModel("doc-lp", moc3, new byte[] {'M', 'O', 'C', '3'});
            assertTrue(afterExport.await(3, TimeUnit.SECONDS));

            // 5. REMOVE full 4 phases.
            service.remove("doc-lp", "mirror-relation");
            assertTrue(afterRemove.await(3, TimeUnit.SECONDS));

            // 6. APPLY_SETTINGS full 4 phases.
            service.applySettings(new DocumentArchiveSettings(false, true));
            assertTrue(afterSettings.await(3, TimeUnit.SECONDS));

            for (final DocumentArchiveLifecycleEvent.Operation op : DocumentArchiveLifecycleEvent.Operation.values()) {
                assertTrue(phases.contains("BeforeVeto:" + op), "missing BeforeVeto for " + op);
                assertTrue(phases.contains("Before:" + op), "missing Before for " + op);
                assertTrue(phases.contains("On:" + op), "missing On for " + op);
                assertTrue(phases.contains("After:" + op), "missing After for " + op);
            }
            for (final DocumentArchiveLifecycleEvent.Descriptor desc : descriptors) {
                desc.targetName().ifPresent(name -> {
                    assertFalse(name.contains("/"), "targetName must not contain '/': " + name);
                    assertFalse(name.contains("\\"), "targetName must not contain '\\': " + name);
                });
            }

            // 7. Vetoed WRITE aborts before mutating cache and emits no Before/On/After.
            phases.clear();
            cancelNext.set(true);
            service.writeUtf8("doc-veto", "mirror-relation", "{\"blocked\":true}");
            assertEquals(Optional.empty(), service.readUtf8("doc-veto", "mirror-relation"));
            assertEquals(List.of("BeforeVeto:WRITE"), phases);

            // 8. Vetoed APPLY_SETTINGS leaves current settings untouched.
            phases.clear();
            final DocumentArchiveSettings beforeVetoSettings = service.settings();
            service.applySettings(new DocumentArchiveSettings(true, false));
            assertEquals(beforeVetoSettings, service.settings());
            assertEquals(List.of("BeforeVeto:APPLY_SETTINGS"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void applySettingsIsolatesThrowingDirectListenersAndStillPublishesEventBusUpdate() throws Exception {
        final RuntimeScheduler scheduler =
                RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8, new CopyOnWriteArrayList<>());
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("archive-settings-isolation");
            owner.activate();

            final CountDownLatch busDelivered = new CountDownLatch(1);
            broker.subscribe(owner.key(), DocumentArchiveSettingsChangedEvent.class, event -> busDelivered.countDown());

            final RuntimeDocumentArchiveService service = new RuntimeDocumentArchiveService();
            service.attachEventBroker(broker);

            final List<DocumentArchiveSettings> healthyNotifications = new CopyOnWriteArrayList<>();
            final CountDownLatch healthyDelivered = new CountDownLatch(1);
            service.onSettingsChanged(settings -> {
                throw new IllegalStateException("boom from failing listener");
            });
            service.onSettingsChanged(settings -> {
                healthyNotifications.add(settings);
                healthyDelivered.countDown();
            });

            // Must not throw out of applySettings (protects RuntimeSettingsFileService post-commit callback).
            service.applySettings(new DocumentArchiveSettings(true, false));

            assertTrue(service.settings().writeConfigToProjectFile());
            assertTrue(healthyDelivered.await(3, TimeUnit.SECONDS), "subsequent listener must still be notified");
            assertEquals(1, healthyNotifications.size(), "subsequent listener must still be notified");
            assertTrue(busDelivered.await(3, TimeUnit.SECONDS), "EventBus update must still be published");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void pluginOwnedOnSettingsChangedRunsAsynchronouslyOffApplySettingsThread() throws Exception {
        final RuntimeScheduler scheduler =
                RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8, new CopyOnWriteArrayList<>());
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner pluginOwner = broker.admit("dev.example.archive.async");
            final RuntimeDocumentArchiveService service = new RuntimeDocumentArchiveService();
            service.attachEventBroker(broker);

            final Thread callerThread = Thread.currentThread();
            final AtomicReference<Thread> callbackThread = new AtomicReference<>();
            final CountDownLatch applyReturned = new CountDownLatch(1);
            final CountDownLatch callbackDone = new CountDownLatch(1);
            service.onSettingsChanged(pluginOwner.key(), settings -> {
                callbackThread.set(Thread.currentThread());
                try {
                    // Proves applySettings returns without waiting for the plugin callback.
                    if (applyReturned.await(3, TimeUnit.SECONDS) && settings.writeConfigToProjectFile()) {
                        callbackDone.countDown();
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            pluginOwner.activate();

            service.applySettings(new DocumentArchiveSettings(true, false));
            applyReturned.countDown();

            assertTrue(callbackDone.await(3, TimeUnit.SECONDS), "plugin callback must run asynchronously");
            assertNotNull(callbackThread.get());
            assertFalse(
                    callerThread == callbackThread.get(),
                    "plugin settings listener must not execute inline on the applySettings caller thread");

            pluginOwner.beginClosing();
            assertTrue(pluginOwner.awaitQuiescence(Duration.ofSeconds(2)));
            pluginOwner.close();
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void pluginOwnedOnSettingsChangedRecordsSubscriberFailuresAndQuarantinesWithoutAffectingHealthyListeners()
            throws Exception {
        final RuntimeScheduler scheduler =
                RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8, new CopyOnWriteArrayList<>());
        try {
            final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
            final List<RuntimeEventBroker.SubscriberFailure> failures = new CopyOnWriteArrayList<>();
            final CountDownLatch quarantined = new CountDownLatch(1);
            final RuntimeEventBroker broker = new RuntimeEventBroker(
                    scheduler,
                    64,
                    diag -> {
                        diagnostics.add(diag);
                        if (diag.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_QUARANTINED
                                && "dev.example.archive.faulty"
                                        .equals(diag.owner().pluginId())) {
                            quarantined.countDown();
                        }
                    },
                    failures::add,
                    Duration.ofNanos(1));

            final RuntimeDocumentArchiveService service = new RuntimeDocumentArchiveService();
            service.attachEventBroker(broker);

            final RuntimeEventBroker.Owner faultyOwner = broker.admit("dev.example.archive.faulty");
            final RuntimeEventBroker.Owner healthyOwner = broker.admit("dev.example.archive.healthy");
            final AtomicInteger faultyCalls = new AtomicInteger();
            final CountDownLatch healthyCalls = new CountDownLatch(3);
            service.onSettingsChanged(faultyOwner.key(), settings -> {
                faultyCalls.incrementAndGet();
                throw new IllegalStateException("faulty archive settings listener");
            });
            service.onSettingsChanged(healthyOwner.key(), settings -> healthyCalls.countDown());
            faultyOwner.activate();
            healthyOwner.activate();

            service.applySettings(new DocumentArchiveSettings(true, false));
            service.applySettings(new DocumentArchiveSettings(true, true));
            service.applySettings(new DocumentArchiveSettings(false, true));

            assertTrue(healthyCalls.await(3, TimeUnit.SECONDS), "healthy plugin must keep receiving updates");
            assertTrue(quarantined.await(3, TimeUnit.SECONDS), "repeated failing plugin must be quarantined");
            assertEquals(3, faultyCalls.get());
            assertTrue(
                    failures.stream()
                            .anyMatch(f -> "dev.example.archive.faulty"
                                            .equals(f.owner().pluginId())
                                    && "cubism.archive.extension.settings.observe".equals(f.operationId())
                                    && "java.lang.IllegalStateException".equals(f.exceptionType())),
                    "subscriberFailureSink must record failure under cubism.archive.extension.settings.observe: "
                            + failures);
            assertTrue(
                    diagnostics.stream()
                            .anyMatch(d -> d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED
                                    && "dev.example.archive.faulty"
                                            .equals(d.owner().pluginId())),
                    "deliveryDiagnostics must record SUBSCRIBER_FAILED for faulty plugin");

            final CountDownLatch postQuarantineHealthy = new CountDownLatch(1);
            service.onSettingsChanged(healthyOwner.key(), settings -> postQuarantineHealthy.countDown());
            service.applySettings(new DocumentArchiveSettings(false, false));
            assertTrue(postQuarantineHealthy.await(3, TimeUnit.SECONDS));
            assertEquals(3, faultyCalls.get(), "quarantined plugin must not receive further settings updates");

            faultyOwner.beginClosing();
            assertTrue(faultyOwner.awaitQuiescence(Duration.ofSeconds(2)));
            faultyOwner.close();
            healthyOwner.beginClosing();
            assertTrue(healthyOwner.awaitQuiescence(Duration.ofSeconds(2)));
            healthyOwner.close();
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void closingRegistrationOrBrokerOwnerStopsPluginSettingsDeliveries() throws Exception {
        final RuntimeScheduler scheduler =
                RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8, new CopyOnWriteArrayList<>());
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeDocumentArchiveService service = new RuntimeDocumentArchiveService();
            service.attachEventBroker(broker);

            final RuntimeEventBroker.Owner regCloseOwner = broker.admit("dev.example.archive.reg-close");
            final RuntimeEventBroker.Owner ownerCloseOwner = broker.admit("dev.example.archive.owner-close");
            final RuntimeEventBroker.Owner sentinelOwner = broker.admit("dev.example.archive.sentinel");
            final AtomicInteger regCloseCalls = new AtomicInteger();
            final AtomicInteger ownerCloseCalls = new AtomicInteger();
            final CountDownLatch firstRound = new CountDownLatch(2);
            final CountDownLatch secondSentinel = new CountDownLatch(2);

            final Registration reg = service.onSettingsChanged(regCloseOwner.key(), settings -> {
                regCloseCalls.incrementAndGet();
                firstRound.countDown();
            });
            // Intentionally do not close this registration; closing the broker owner must stop deliveries.
            service.onSettingsChanged(ownerCloseOwner.key(), settings -> {
                ownerCloseCalls.incrementAndGet();
                firstRound.countDown();
            });
            service.onSettingsChanged(sentinelOwner.key(), settings -> secondSentinel.countDown());

            regCloseOwner.activate();
            ownerCloseOwner.activate();
            sentinelOwner.activate();

            service.applySettings(new DocumentArchiveSettings(true, false));
            assertTrue(firstRound.await(3, TimeUnit.SECONDS));
            assertEquals(1, regCloseCalls.get());
            assertEquals(1, ownerCloseCalls.get());

            reg.close();
            ownerCloseOwner.beginClosing();
            assertTrue(ownerCloseOwner.awaitQuiescence(Duration.ofSeconds(2)));
            ownerCloseOwner.close();

            service.applySettings(new DocumentArchiveSettings(false, true));
            assertTrue(secondSentinel.await(3, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(1, regCloseCalls.get(), "closed registration must stop receiving settings updates");
            assertEquals(1, ownerCloseCalls.get(), "closed broker owner must stop receiving settings updates");

            regCloseOwner.beginClosing();
            assertTrue(regCloseOwner.awaitQuiescence(Duration.ofSeconds(2)));
            regCloseOwner.close();
            sentinelOwner.beginClosing();
            assertTrue(sentinelOwner.awaitQuiescence(Duration.ofSeconds(2)));
            sentinelOwner.close();
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void standaloneServiceUsesSynchronousFallbackAndMigratesInternalListenersAcrossAttachDetach() throws Exception {
        final RuntimeDocumentArchiveService service = new RuntimeDocumentArchiveService();
        assertNull(service.attachedEventBroker(), "standalone service must report null attachedEventBroker");

        final List<DocumentArchiveSettings> observed = new CopyOnWriteArrayList<>();
        final AtomicReference<CountDownLatch> nextLatch = new AtomicReference<>();
        final Registration reg = service.onSettingsChanged(settings -> {
            observed.add(settings);
            final CountDownLatch latch = nextLatch.get();
            if (latch != null) {
                latch.countDown();
            }
        });

        // 1. Standalone synchronousOnly() delivery before any session broker is attached.
        service.applySettings(new DocumentArchiveSettings(true, false));
        assertEquals(1, observed.size());
        assertTrue(observed.get(0).writeConfigToProjectFile());
        assertNull(service.attachedEventBroker());

        // 2. Attaching a session broker migrates the internal listener onto the session broker.
        final RuntimeScheduler scheduler =
                RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8, new CopyOnWriteArrayList<>());
        try {
            final RuntimeEventBroker sessionBroker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker otherBroker = new RuntimeEventBroker(scheduler);
            service.attachEventBroker(sessionBroker);
            assertEquals(sessionBroker, service.attachedEventBroker());

            final CountDownLatch migratedDelivery = new CountDownLatch(1);
            nextLatch.set(migratedDelivery);
            service.applySettings(new DocumentArchiveSettings(true, true));
            assertTrue(migratedDelivery.await(3, TimeUnit.SECONDS), "migrated internal listener must receive update");
            assertEquals(2, observed.size());
            assertTrue(observed.get(1).useStandaloneFormat());

            // 3. CAS safety on detachEventBroker: mismatched broker returns false and leaves attached broker intact.
            assertFalse(service.detachEventBroker(otherBroker));
            assertEquals(sessionBroker, service.attachedEventBroker());

            // 4. Matching detach clears attachedEventBroker to null and restores synchronous fallback delivery.
            assertTrue(service.detachEventBroker(sessionBroker));
            assertNull(service.attachedEventBroker());
            nextLatch.set(null);
            service.applySettings(new DocumentArchiveSettings(false, false));
            assertEquals(3, observed.size());
            assertFalse(observed.get(2).writeConfigToProjectFile());

            reg.close();
            service.applySettings(new DocumentArchiveSettings(true, false));
            assertEquals(3, observed.size(), "closed internal listener must not receive further updates");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void wiresProjectFileAndExportLifecycleCoordinatorsToArchiveServiceWithoutLeakingPaths() throws Exception {
        final RuntimeScheduler scheduler =
                RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8, new CopyOnWriteArrayList<>());
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("archive-coordinator-wiring");
            owner.activate();

            final List<ProjectFileLifecycleEvent.On> projectOnEvents = new CopyOnWriteArrayList<>();
            final CountDownLatch savedEventLatch = new CountDownLatch(2);
            broker.subscribe(owner.key(), ProjectFileLifecycleEvent.On.class, event -> {
                projectOnEvents.add(event);
                savedEventLatch.countDown();
            });

            final RuntimeDocumentArchiveService archiveService =
                    new RuntimeDocumentArchiveService(new DocumentArchiveSettings(true, true));
            final ProjectFileLifecycleCoordinator projectCoordinator = new ProjectFileLifecycleCoordinator();
            projectCoordinator.attachEventBroker(broker);
            projectCoordinator.registerInternalArchiveListener(
                    new ProjectFileLifecycleCoordinator.InternalArchiveLifecycleListener() {
                        @Override
                        public void onDocumentOpened(
                                final String documentId, final Path archivePath, final ClassLoader hostLoader) {
                            try {
                                archiveService.onDocumentOpened(documentId, archivePath, hostLoader);
                            } catch (IOException ex) {
                                throw new RuntimeException(ex);
                            }
                        }

                        @Override
                        public void onDocumentSaved(final String documentId, final Path archivePath) {
                            archiveService.onDocumentSaved(documentId, archivePath);
                        }

                        @Override
                        public void onDocumentClosed(final String documentId) {
                            archiveService.onDocumentClosed(documentId);
                        }
                    });

            final Path projectPath = tempDir.resolve("secret-folder/hero.cmo3");
            Files.createDirectories(projectPath.getParent());
            createSyntheticNativeArchive(projectPath, "<main_xml/>".getBytes(StandardCharsets.UTF_8), new byte[] {7});
            final ProjectContentSnapshot snapshot = new ProjectContentSnapshot(
                    "hero.cmo3",
                    "hero.cmo3",
                    ProjectContentKind.MODEL,
                    Optional.empty(),
                    List.of("hero.cmo3"),
                    List.of());

            archiveService.writeUtf8("hero.cmo3", "mirror-relation", "{\"pairs\":1}");
            createSyntheticNativeArchive(
                    projectPath,
                    "<main_xml/>".getBytes(StandardCharsets.UTF_8),
                    new byte[] {7},
                    archiveService.entriesForProjectSave("hero.cmo3"));
            final ProjectFileLifecycleCoordinator.Invocation savePending =
                    projectCoordinator.begin(new ProjectFileOperation(
                            ProjectContentKind.MODEL,
                            ProjectFileOperationType.SAVE,
                            Optional.of("hero.cmo3"),
                            "hero.cmo3",
                            Optional.of("hero.cmo3")));
            projectCoordinator.complete(savePending, snapshot, true, null, projectPath, null);

            final ProjectFileLifecycleCoordinator.Invocation closePending =
                    projectCoordinator.begin(new ProjectFileOperation(
                            ProjectContentKind.MODEL,
                            ProjectFileOperationType.CLOSE,
                            Optional.of("hero.cmo3"),
                            "hero.cmo3",
                            Optional.of("hero.cmo3")));
            projectCoordinator.complete(closePending, snapshot, true, null, projectPath, null);
            assertEquals(Optional.empty(), archiveService.readUtf8("hero.cmo3", "mirror-relation"));

            final ProjectFileLifecycleCoordinator.Invocation openPending =
                    projectCoordinator.begin(new ProjectFileOperation(
                            ProjectContentKind.MODEL,
                            ProjectFileOperationType.OPEN,
                            Optional.of("hero.cmo3"),
                            "hero.cmo3",
                            Optional.of("hero.cmo3")));
            projectCoordinator.complete(openPending, snapshot, true, null, projectPath, null);
            assertEquals(Optional.of("{\"pairs\":1}"), archiveService.readUtf8("hero.cmo3", "mirror-relation"));

            assertTrue(savedEventLatch.await(3, TimeUnit.SECONDS));
            for (final ProjectFileLifecycleEvent.On event : projectOnEvents) {
                event.operation().fileName().ifPresent(name -> assertFalse(name.contains("secret-folder")));
                assertEquals(Optional.empty(), event.content().filePath());
            }

            // ExportLifecycleCoordinator wiring for standalone .tmoc3 path resolution & export.
            final ExportLifecycleCoordinator exportCoordinator = new ExportLifecycleCoordinator(broker);
            exportCoordinator.bindInternalArchiveHook(
                    new ExportLifecycleCoordinator.InternalRuntimeExportArchiveHook() {
                        @Override
                        public Path resolveTargetSavePath(final Path requestedPath) {
                            return archiveService.resolveTargetSavePath(requestedPath);
                        }

                        @Override
                        public Path exportRuntimeModel(
                                final String documentId, final Path requestedMoc3Path, final byte[] moc3Payload)
                                throws IOException {
                            return archiveService.exportRuntimeModel(documentId, requestedMoc3Path, moc3Payload);
                        }
                    });

            final Path requestedMoc3 = tempDir.resolve("export/hero.moc3");
            assertEquals(
                    tempDir.resolve("export/hero.tmoc3"), exportCoordinator.resolveRuntimeExportPath(requestedMoc3));
            final Path exported = exportCoordinator.exportRuntimeModel(
                    "hero.cmo3", requestedMoc3, new byte[] {'M', 'O', 'C', '3', 1, 2});
            assertEquals(tempDir.resolve("export/hero.tmoc3"), exported);
            assertTrue(Files.isRegularFile(exported));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void formatCheckTransformerFailsClosedOnContractViolations() {
        final DocumentArchiveHostProfile profile =
                DocumentArchiveHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final String owner = profile.formatCheckOwner();

        // 1. Static method violates ACC_PUBLIC non-static BytecodeContract requirement -> fail closed.
        final ClassWriter staticCw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        staticCw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        for (final String m : List.of("a", "b", "c")) {
            final MethodVisitor mv =
                    staticCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, m, "(Ljava/io/File;Z)Z", null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(1, 2);
            mv.visitEnd();
        }
        staticCw.visitEnd();

        final DocumentFormatCheckTransformer staticTransformer =
                new DocumentFormatCheckTransformer(profile, null, null, msg -> {});
        assertEquals(
                null,
                staticTransformer.transform(
                        null, getClass().getClassLoader(), owner, null, null, staticCw.toByteArray()));
        assertEquals(DocumentFormatCheckTransformer.Outcome.METHOD_SHAPE_MISMATCH, staticTransformer.outcome());

        // 2. Missing one of the 3 required methods -> fail closed.
        final ClassWriter incompleteCw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        incompleteCw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        for (final String m : List.of("a", "b")) {
            final MethodVisitor mv = incompleteCw.visitMethod(Opcodes.ACC_PUBLIC, m, "(Ljava/io/File;Z)Z", null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(1, 3);
            mv.visitEnd();
        }
        incompleteCw.visitEnd();

        final DocumentFormatCheckTransformer incompleteTransformer =
                new DocumentFormatCheckTransformer(profile, null, null, msg -> {});
        assertEquals(
                null,
                incompleteTransformer.transform(
                        null, getClass().getClassLoader(), owner, null, null, incompleteCw.toByteArray()));
        assertEquals(DocumentFormatCheckTransformer.Outcome.METHOD_SHAPE_MISMATCH, incompleteTransformer.outcome());
    }

    private static void createSyntheticNativeArchive(
            final Path archive, final byte[] mainXml, final byte[] texture, final Map<String, String> extensions)
            throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(archive), StandardCharsets.UTF_8)) {
            out.putNextEntry(new ZipEntry("main_xml"));
            out.write(mainXml);
            out.closeEntry();
            out.putNextEntry(new ZipEntry("texture_00.png"));
            out.write(texture);
            out.closeEntry();
            for (final Map.Entry<String, String> entry : extensions.entrySet()) {
                out.putNextEntry(new ZipEntry("turboism/" + entry.getKey() + ".json"));
                out.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
    }

    private static void createSyntheticNativeArchive(final Path archive, final byte[] mainXml, final byte[] texture)
            throws IOException {
        createSyntheticNativeArchive(archive, mainXml, texture, Map.of());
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

    @Test
    void saveTransformerInjectsPreWriteHookIdempotentlyAndDeactivatesCleanly() throws Exception {
        final DocumentArchiveHostProfile profile =
                DocumentArchiveHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final byte[] writerBytes = generateSyntheticArchiveWriterClass(profile.archiveWriterClass());
        final byte[] serializeBytes = generateSyntheticUuSerializeClass(profile);

        final List<String> diagnostics = new ArrayList<>();
        final DocumentArchiveSaveTransformer transformer =
                new DocumentArchiveSaveTransformer(profile, null, null, diagnostics::add);
        final byte[] transformed = transformer.transform(
                null, getClass().getClassLoader(), profile.uuSerializeClass(), null, null, serializeBytes);
        assertNotNull(transformed, "expected transformed UUSerialize; diagnostics=" + diagnostics);
        assertEquals(1, transformer.matches());

        // Re-transforming already-instrumented bytecode must be a safe idempotent no-op.
        assertNull(transformer.transform(
                null, getClass().getClassLoader(), profile.uuSerializeClass(), null, null, transformed));
        assertEquals(1, transformer.matches());

        // Deactivated transformer must not transform anything further.
        transformer.deactivate();
        assertNull(transformer.transform(
                null, getClass().getClassLoader(), profile.uuSerializeClass(), null, null, serializeBytes));

        // Load synthetic ArchiveWriter and transformed UUSerialize and execute serializeToFile.
        final ByteArrayClassLoader loader = new ByteArrayClassLoader(getClass().getClassLoader());
        loader.define(
                "com.live2d.serialize.CompressOption", generateEmptyStubClass("com/live2d/serialize/CompressOption"));
        loader.define(
                "com.live2d.graphics.CWritableImage", generateEmptyStubClass("com/live2d/graphics/CWritableImage"));
        final Class<?> writerClass = loader.define(profile.archiveWriterClass().replace('/', '.'), writerBytes);
        final Class<?> serializeClass = loader.define(profile.uuSerializeClass().replace('/', '.'), transformed);

        final RuntimeDocumentArchiveService globalService = NativeDocumentArchiveBridge.service();
        final DocumentArchiveSettings previousSettings = globalService.settings();
        final Path targetFile = tempDir.resolve("woven-save.cmo3");
        try {
            globalService.applySettings(new DocumentArchiveSettings(true, false));
            globalService.writeUtf8("woven-doc", "mirror-relation", "{\"woven\":true}");
            globalService.beginProjectSave("woven-doc", targetFile);

            final Object serializer = serializeClass.getDeclaredConstructor().newInstance();
            final Method serializeToFile = serializeClass.getDeclaredMethod("invokeSave", File.class);
            final Object writerInstance = serializeToFile.invoke(serializer, targetFile.toFile());
            assertNotNull(writerInstance);

            final Method entriesMethod = writerClass.getDeclaredMethod("recordedEntries");
            @SuppressWarnings("unchecked")
            final Map<String, byte[]> writtenEntries = (Map<String, byte[]>) entriesMethod.invoke(writerInstance);
            assertEquals(
                    "{\"woven\":true}",
                    new String(writtenEntries.get("turboism/mirror-relation.json"), StandardCharsets.UTF_8));
            assertTrue(globalService.completeProjectSave("woven-doc", targetFile, true));
        } finally {
            globalService.onDocumentClosed("woven-doc");
            globalService.applySettings(previousSettings);
        }
    }

    @Test
    void productionSavePathPublishesFourPhasePersistWithoutDuplicatesAndHonorsVeto() throws Exception {
        final RuntimeScheduler scheduler =
                RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 16, new CopyOnWriteArrayList<>());
        final dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator projectCoordinator =
                new dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator();
        final dev.turboism.adapter.cubism.lifecycle.EditorLifecycleCoordinator editorCoordinator =
                new dev.turboism.adapter.cubism.lifecycle.EditorLifecycleCoordinator();
        final dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge bridge =
                new dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge(
                        projectCoordinator, editorCoordinator, "5.3.05");
        final RuntimeDocumentArchiveService service =
                new RuntimeDocumentArchiveService(new DocumentArchiveSettings(true, false));
        final dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.ArchiveLifecycleSink sink =
                new dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.ArchiveLifecycleSink() {
                    @Override
                    public void associateDocumentPath(final String documentId, final Path archivePath) {
                        service.associateDocumentPath(documentId, archivePath);
                    }

                    @Override
                    public void enrichActiveSaveContext(
                            final List<String> candidateDocumentIds, final Path targetPath) {
                        service.enrichActiveSaveContext(candidateDocumentIds, targetPath);
                    }

                    @Override
                    public void onDocumentOpened(
                            final String documentId, final Path archivePath, final ClassLoader hostLoader)
                            throws IOException {
                        service.onDocumentOpened(documentId, archivePath, hostLoader);
                    }
                };
        dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.install(bridge);
        dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.setArchiveLifecycleSink(sink);
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("persist-production-save-test");
            owner.activate();

            projectCoordinator.attachEventBroker(broker);
            service.attachEventBroker(broker);
            projectCoordinator.registerBeforeListener(service::onBeforeProjectFileOperation);
            projectCoordinator.registerCompletionListener(service::onProjectFileOperationCompleted);
            final Registration internalReg = projectCoordinator.registerInternalArchiveListener(
                    new ProjectFileLifecycleCoordinator.InternalArchiveLifecycleListener() {
                        @Override
                        public void onDocumentOpened(
                                final String documentId, final Path archivePath, final ClassLoader hostLoader) {
                            try {
                                service.onDocumentOpened(documentId, archivePath, hostLoader);
                            } catch (IOException ex) {
                                throw new RuntimeException(ex);
                            }
                        }

                        @Override
                        public void onDocumentSaved(final String documentId, final Path savedArchivePath) {
                            service.onDocumentSaved(documentId, savedArchivePath);
                        }

                        @Override
                        public void onDocumentClosed(final String documentId) {
                            service.onDocumentClosed(documentId);
                        }
                    });

            final List<String> persistPhases = new CopyOnWriteArrayList<>();
            final java.util.concurrent.atomic.AtomicBoolean vetoPersist =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            final java.util.concurrent.atomic.AtomicReference<CountDownLatch> afterPersistLatch =
                    new java.util.concurrent.atomic.AtomicReference<>(new CountDownLatch(1));

            broker.subscribe(owner.key(), DocumentArchiveLifecycleEvent.BeforeVeto.class, veto -> {
                if (veto.descriptor().operation() == DocumentArchiveLifecycleEvent.Operation.PERSIST) {
                    persistPhases.add("BeforeVeto");
                    if (vetoPersist.get()) {
                        veto.cancel("policy blocked persist");
                    }
                }
            });
            broker.subscribe(owner.key(), DocumentArchiveLifecycleEvent.Before.class, before -> {
                if (before.descriptor().operation() == DocumentArchiveLifecycleEvent.Operation.PERSIST) {
                    persistPhases.add("Before");
                }
            });
            broker.subscribe(owner.key(), DocumentArchiveLifecycleEvent.On.class, on -> {
                if (on.descriptor().operation() == DocumentArchiveLifecycleEvent.Operation.PERSIST) {
                    persistPhases.add("On");
                }
            });
            broker.subscribe(owner.key(), DocumentArchiveLifecycleEvent.After.class, after -> {
                if (after.descriptor().operation() == DocumentArchiveLifecycleEvent.Operation.PERSIST) {
                    persistPhases.add("After");
                    afterPersistLatch.get().countDown();
                }
            });

            final Path archive = tempDir.resolve("prod-save.cmo3");
            final SyntheticHostModelContent hostModel = new SyntheticHostModelContent("doc-prod", "hero", archive);
            service.writeUtf8("doc-prod", "mirror-relation", "{\"pairs\":[[\"L\",\"R\"]]}");
            assertTrue(service.hasPendingArchivePersistence("doc-prod"));

            // 1. Normal production save: exact 4-phase PERSIST without duplicates.
            assertTrue(dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.beginContent(
                    hostModel, ProjectContentKind.MODEL.ordinal(), ProjectFileOperationType.SAVE.ordinal()));
            final SyntheticArchiveWriter writer = new SyntheticArchiveWriter();
            writer.putNative("main_xml", "<main_xml/>".getBytes(StandardCharsets.UTF_8));
            assertEquals(1, service.beforeHostArchiveWrite(writer, archive));
            writer.write(archive.toFile());
            dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.completeBoolean(true);

            assertTrue(afterPersistLatch.get().await(3, TimeUnit.SECONDS));
            assertEquals(List.of("BeforeVeto", "Before", "On", "After"), persistPhases);
            assertFalse(service.hasPendingArchivePersistence("doc-prod"));
            try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
                assertNotNull(zip.getEntry("main_xml"));
                assertNotNull(zip.getEntry("turboism/mirror-relation.json"));
            }

            // 2. Vetoed PERSIST: beforeHostArchiveWrite returns 0, skips extension entry, native CAFF save proceeds,
            //    and no Before/On/After phases are published.
            persistPhases.clear();
            vetoPersist.set(true);
            service.writeUtf8("doc-prod", "mirror-relation", "{\"pairs\":[[\"A\",\"B\"]]}");
            assertTrue(service.hasPendingArchivePersistence("doc-prod"));

            final Path vetoArchive = tempDir.resolve("prod-save-vetoed.cmo3");
            final SyntheticHostModelContent vetoModel = new SyntheticHostModelContent("doc-prod", "hero", vetoArchive);
            assertTrue(dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.beginContent(
                    vetoModel, ProjectContentKind.MODEL.ordinal(), ProjectFileOperationType.SAVE.ordinal()));
            final SyntheticArchiveWriter vetoWriter = new SyntheticArchiveWriter();
            vetoWriter.putNative("main_xml", "<main_xml/>".getBytes(StandardCharsets.UTF_8));
            assertEquals(0, service.beforeHostArchiveWrite(vetoWriter, vetoArchive));
            vetoWriter.write(vetoArchive.toFile());
            dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.completeBoolean(true);

            // Drain async event queue via an unrelated barrier event to ensure no late On/After arrive.
            final CountDownLatch barrier = new CountDownLatch(1);
            broker.subscribe(owner.key(), DocumentArchiveSettingsChangedEvent.class, e -> barrier.countDown());
            service.applySettings(new DocumentArchiveSettings(true, true));
            assertTrue(barrier.await(3, TimeUnit.SECONDS));

            assertEquals(List.of("BeforeVeto"), persistPhases);
            assertTrue(service.hasPendingArchivePersistence("doc-prod"));
            try (ZipFile zip = new ZipFile(vetoArchive.toFile(), StandardCharsets.UTF_8)) {
                assertNotNull(zip.getEntry("main_xml"));
                assertNull(zip.getEntry("turboism/mirror-relation.json"));
            }

            internalReg.close();
        } finally {
            dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.clearArchiveLifecycleSink(sink);
            dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.uninstall(bridge);
            projectCoordinator.close();
            editorCoordinator.close();
            scheduler.shutdown();
        }
    }

    @Test
    void exportVetoAbortsPrimaryAndCompanionOutputsInWriteExportBundle() throws Exception {
        final RuntimeScheduler scheduler =
                RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8, new CopyOnWriteArrayList<>());
        final dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.Hook previousHook =
                dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.active();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("export-veto-bundle-test");
            owner.activate();

            final List<String> exportPhases = new CopyOnWriteArrayList<>();
            broker.subscribe(owner.key(), DocumentArchiveLifecycleEvent.BeforeVeto.class, veto -> {
                if (veto.descriptor().operation() == DocumentArchiveLifecycleEvent.Operation.EXPORT) {
                    exportPhases.add("BeforeVeto");
                    veto.cancel("export blocked by policy");
                }
            });
            broker.subscribe(owner.key(), DocumentArchiveLifecycleEvent.Before.class, before -> {
                if (before.descriptor().operation() == DocumentArchiveLifecycleEvent.Operation.EXPORT) {
                    exportPhases.add("Before");
                }
            });
            broker.subscribe(owner.key(), DocumentArchiveLifecycleEvent.On.class, on -> {
                if (on.descriptor().operation() == DocumentArchiveLifecycleEvent.Operation.EXPORT) {
                    exportPhases.add("On");
                }
            });
            broker.subscribe(owner.key(), DocumentArchiveLifecycleEvent.After.class, after -> {
                if (after.descriptor().operation() == DocumentArchiveLifecycleEvent.Operation.EXPORT) {
                    exportPhases.add("After");
                }
            });

            final RuntimeDocumentArchiveService service =
                    new RuntimeDocumentArchiveService(new DocumentArchiveSettings(true, true));
            service.attachEventBroker(broker);
            final ExportLifecycleCoordinator exportCoordinator = new ExportLifecycleCoordinator(broker);
            final Registration hookReg = exportCoordinator.bindInternalArchiveHook(
                    new ExportLifecycleCoordinator.InternalRuntimeExportArchiveHook() {
                        @Override
                        public Path resolveTargetSavePath(final Path requestedPath) {
                            return service.resolveTargetSavePath(requestedPath);
                        }

                        @Override
                        public Path exportRuntimeModel(
                                final String documentId, final Path requestedMoc3Path, final byte[] moc3Payload)
                                throws IOException {
                            return service.exportRuntimeModel(documentId, requestedMoc3Path, moc3Payload);
                        }
                    });
            final dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.Hook exportHook =
                    new dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.Hook() {
                        @Override
                        public Path resolveTargetSavePath(final Path requestedPath) {
                            return exportCoordinator.resolveRuntimeExportPath(requestedPath);
                        }

                        @Override
                        public Path exportRuntimeModel(
                                final String documentId, final Path requestedMoc3Path, final byte[] moc3Payload)
                                throws IOException {
                            return exportCoordinator.exportRuntimeModel(documentId, requestedMoc3Path, moc3Payload);
                        }
                    };
            dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.set(exportHook);
            try {
                final Path outDir = tempDir.resolve("vetoed-bundle");
                final Path requestedMoc = outDir.resolve("hero.moc3");
                final Path effectiveMoc =
                        dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.resolveEffectivePath(
                                requestedMoc);
                final Path modelJson = outDir.resolve("hero.model3.json");
                final Path texturePng = outDir.resolve("hero.2048/texture_00.png");
                final Map<Path, byte[]> companions = new LinkedHashMap<>();
                companions.put(modelJson, "{\"Version\":3}".getBytes(StandardCharsets.UTF_8));
                companions.put(texturePng, new byte[] {1, 2, 3, 4});

                // Direct exportCoordinator call throws DocumentArchiveExportVetoedException.
                final DocumentArchiveExportVetoedException thrown = assertThrows(
                        DocumentArchiveExportVetoedException.class,
                        () -> exportCoordinator.exportRuntimeModel(
                                "doc-veto", requestedMoc, new byte[] {'M', 'O', 'C', '3'}));
                assertEquals("export blocked by policy", thrown.vetoReason());
                assertFalse(Files.exists(effectiveMoc));

                // writeExportBundle returns false and writes neither primary model nor companion outputs.
                exportPhases.clear();
                final boolean written =
                        dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.writeExportBundle(
                                "doc-veto",
                                requestedMoc,
                                effectiveMoc,
                                new byte[] {'M', 'O', 'C', '3'},
                                companions,
                                ignored -> true);
                assertFalse(written);
                assertFalse(Files.exists(requestedMoc));
                assertFalse(Files.exists(effectiveMoc));
                assertFalse(Files.exists(modelJson));
                assertFalse(Files.exists(texturePng));
                assertEquals(List.of("BeforeVeto"), exportPhases);
            } finally {
                dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.clear(exportHook);
                hookReg.close();
                exportCoordinator.close();
            }
        } finally {
            dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.set(previousHook);
            scheduler.shutdown();
        }
    }

    /** Minimal reflective stand-in for a Cubism host model content object. */
    public static final class SyntheticHostModelContent {
        private final String uid;
        private final String modelName;
        private final File file;

        SyntheticHostModelContent(final String uid, final String modelName, final Path path) {
            this.uid = uid;
            this.modelName = modelName;
            this.file = path.toFile();
        }

        @SuppressWarnings("unused")
        public String getDocumentUID() {
            return uid;
        }

        @SuppressWarnings("unused")
        public String getModelName() {
            return modelName;
        }

        @SuppressWarnings("unused")
        public File getFile() {
            return file;
        }
    }

    private static boolean simulateNativeSave(
            final RuntimeDocumentArchiveService service,
            final String docId,
            final Path archive,
            final byte[] mainXml,
            final byte[] texture)
            throws IOException {
        service.beginProjectSave(docId, archive);
        final SyntheticArchiveWriter writer = new SyntheticArchiveWriter();
        writer.putNative("main_xml", mainXml);
        writer.putNative("textures/tex0.bin", texture);
        service.beforeHostArchiveWrite(writer, archive);
        writer.write(archive.toFile());
        return service.completeProjectSave(docId, archive, true);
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

    private static byte[] generateSyntheticArchiveWriterClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "entries", "Ljava/util/Map;", null, null)
                .visitEnd();
        cw.visitField(Opcodes.ACC_PRIVATE, "written", "Z", null, null).visitEnd();

        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitTypeInsn(Opcodes.NEW, "java/util/LinkedHashMap");
        ctor.visitInsn(Opcodes.DUP);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/util/LinkedHashMap", "<init>", "()V", false);
        ctor.visitFieldInsn(Opcodes.PUTFIELD, internalName, "entries", "Ljava/util/Map;");
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(3, 1);
        ctor.visitEnd();

        // turboism$addEntryBytes(String, byte[], boolean) — picked up by HostArchiveExtensionCodec fast path
        final MethodVisitor add =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "turboism$addEntryBytes", "(Ljava/lang/String;[BZ)V", null, null);
        add.visitCode();
        add.visitVarInsn(Opcodes.ALOAD, 0);
        add.visitFieldInsn(Opcodes.GETFIELD, internalName, "entries", "Ljava/util/Map;");
        add.visitVarInsn(Opcodes.ALOAD, 1);
        add.visitVarInsn(Opcodes.ALOAD, 2);
        add.visitMethodInsn(
                Opcodes.INVOKEINTERFACE,
                "java/util/Map",
                "put",
                "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                true);
        add.visitInsn(Opcodes.POP);
        add.visitInsn(Opcodes.RETURN);
        add.visitMaxs(3, 4);
        add.visitEnd();

        final MethodVisitor write = cw.visitMethod(Opcodes.ACC_PUBLIC, "write", "(Ljava/io/File;)V", null, null);
        write.visitCode();
        write.visitVarInsn(Opcodes.ALOAD, 0);
        write.visitInsn(Opcodes.ICONST_1);
        write.visitFieldInsn(Opcodes.PUTFIELD, internalName, "written", "Z");
        write.visitInsn(Opcodes.RETURN);
        write.visitMaxs(2, 2);
        write.visitEnd();

        final MethodVisitor recorded =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "recordedEntries", "()Ljava/util/Map;", null, null);
        recorded.visitCode();
        recorded.visitVarInsn(Opcodes.ALOAD, 0);
        recorded.visitFieldInsn(Opcodes.GETFIELD, internalName, "entries", "Ljava/util/Map;");
        recorded.visitInsn(Opcodes.ARETURN);
        recorded.visitMaxs(1, 1);
        recorded.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateSyntheticUuSerializeClass(final DocumentArchiveHostProfile profile) {
        final String owner = profile.uuSerializeClass();
        final String writerOwner = profile.archiveWriterClass();
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE, "lastWriter", "L" + writerOwner + ";", null, null)
                .visitEnd();

        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(1, 1);
        ctor.visitEnd();

        // serializeToFile with exact host descriptor calling ArchiveWriter.write(File) once.
        final MethodVisitor serializeToFile = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                profile.uuSerializeToFileMethod(),
                profile.uuSerializeToFileDescriptor(),
                null,
                null);
        serializeToFile.visitCode();
        serializeToFile.visitTypeInsn(Opcodes.NEW, writerOwner);
        serializeToFile.visitInsn(Opcodes.DUP);
        serializeToFile.visitMethodInsn(Opcodes.INVOKESPECIAL, writerOwner, "<init>", "()V", false);
        serializeToFile.visitVarInsn(Opcodes.ASTORE, 9);
        serializeToFile.visitVarInsn(Opcodes.ALOAD, 0);
        serializeToFile.visitVarInsn(Opcodes.ALOAD, 9);
        serializeToFile.visitFieldInsn(Opcodes.PUTFIELD, owner, "lastWriter", "L" + writerOwner + ";");
        serializeToFile.visitVarInsn(Opcodes.ALOAD, 9);
        serializeToFile.visitVarInsn(Opcodes.ALOAD, 1);
        serializeToFile.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                writerOwner,
                profile.archiveWriterWriteMethod(),
                profile.archiveWriterWriteDescriptor(),
                false);
        serializeToFile.visitInsn(Opcodes.ICONST_1);
        serializeToFile.visitInsn(Opcodes.IRETURN);
        serializeToFile.visitMaxs(3, 10);
        serializeToFile.visitEnd();

        // Helper method to invoke serializeToFile(File, null, false, null, null, null, false, 0) without needing Cubism
        // classes.
        final MethodVisitor helper =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "invokeSave", "(Ljava/io/File;)Ljava/lang/Object;", null, null);
        helper.visitCode();
        helper.visitVarInsn(Opcodes.ALOAD, 0);
        helper.visitVarInsn(Opcodes.ALOAD, 1);
        helper.visitInsn(Opcodes.ACONST_NULL);
        helper.visitInsn(Opcodes.ICONST_0);
        helper.visitInsn(Opcodes.ACONST_NULL);
        helper.visitInsn(Opcodes.ACONST_NULL);
        helper.visitInsn(Opcodes.ACONST_NULL);
        helper.visitInsn(Opcodes.ICONST_0);
        helper.visitInsn(Opcodes.ICONST_0);
        helper.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                owner,
                profile.uuSerializeToFileMethod(),
                profile.uuSerializeToFileDescriptor(),
                false);
        helper.visitInsn(Opcodes.POP);
        helper.visitVarInsn(Opcodes.ALOAD, 0);
        helper.visitFieldInsn(Opcodes.GETFIELD, owner, "lastWriter", "L" + writerOwner + ";");
        helper.visitInsn(Opcodes.ARETURN);
        helper.visitMaxs(10, 2);
        helper.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Minimal stand-in for Cubism's ArchiveWriter exposing {@code turboism$addEntryBytes} and {@code write(File)}. */
    public static final class SyntheticArchiveWriter {
        private final Map<String, byte[]> entries = new LinkedHashMap<>();

        void putNative(final String name, final byte[] bytes) {
            entries.put(name, bytes);
        }

        @SuppressWarnings("unused")
        public void turboism$addEntryBytes(final String name, final byte[] bytes, final boolean compress) {
            entries.put(name, bytes);
        }

        void write(final File file) throws IOException {
            final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try (ZipOutputStream out = new ZipOutputStream(buffer, StandardCharsets.UTF_8)) {
                for (final Map.Entry<String, byte[]> entry : entries.entrySet()) {
                    out.putNextEntry(new ZipEntry(entry.getKey()));
                    out.write(entry.getValue());
                    out.closeEntry();
                }
            }
            Files.write(file.toPath(), buffer.toByteArray());
        }
    }

    private static byte[] generateEmptyStubClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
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
