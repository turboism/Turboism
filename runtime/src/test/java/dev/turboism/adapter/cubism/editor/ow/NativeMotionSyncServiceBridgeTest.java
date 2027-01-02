package dev.turboism.adapter.cubism.editor.ow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.CreatePresetRequest;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.DeletePresetsResult;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.MotionSyncJsonExportResult;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.MotionSyncJsonImportResult;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAnalyzedResult;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAudioControlAction;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAudioControlRequest;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAudioPreviewState;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.PresetCatalog;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.PresetEntry;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeMotionSyncServiceBridgeTest {

    @Test
    void hostProfileCoversAllTwentyOneReviewedVersionsWithExactVersionGating() {
        final Set<String> reviewed = ReviewedHostArtifacts.reviewedCubismVersions();
        assertTrue(!reviewed.isEmpty());
        assertEquals(reviewed, MotionSyncPresetsOwHostProfile.reviewedVersions());

        int pre52Count = 0;
        int post52LegacyParseCount = 0;
        int loggerParseCount = 0;
        for (final String version : reviewed) {
            final MotionSyncPresetsOwHostProfile profile = MotionSyncPresetsOwHostProfile.requireVersion(version);
            assertEquals(version, profile.version());
            assertNotNull(profile.presetManagerClass());
            assertNotNull(profile.jsonCodecClass());
            assertNotNull(profile.owMotionSyncClass());

            if (!profile.analyzedResultSupported()) {
                pre52Count++;
                assertEquals(null, profile.owProjectAppProjectGetter());
                assertFalse(profile.usesParseLogger());
                assertEquals(null, profile.owMotionSyncAnalyzedResultGetter());
            } else if (!profile.usesParseLogger()) {
                post52LegacyParseCount++;
                assertNotNull(profile.owProjectAppProjectGetter());
                assertNotNull(profile.owMotionSyncAnalyzedResultGetter());
                assertNotNull(profile.owAnalyzedResultClass());
            } else {
                loggerParseCount++;
                assertNotNull(profile.owProjectAppProjectGetter());
                assertNotNull(profile.owMotionSyncAnalyzedResultGetter());
                assertNotNull(profile.jsonParseLoggerType());
                assertNotNull(profile.jsonParseLoggerHolderClass());
            }
        }
        assertEquals(11, pre52Count);
        assertEquals(8, post52LegacyParseCount);
        assertEquals(2, loggerParseCount);
    }

    @Test
    void presetCrudExportSaveAndResetAvoidModalDialogsAndPreserveDefaults() {
        final MotionSyncPresetsOwHostProfile profile = MotionSyncPresetsOwHostProfile.requireVersion("5.3.05");
        final FakePresetManager manager = new FakePresetManager();
        manager.addDefault(new FakePreset(new FakePresetId("default-mouth"), "Default Mouth"));
        manager.addUser(new FakePreset(new FakePresetId("user-1"), "User One"));

        final ClassLoader loader = mappingClassLoader(Map.of(
                profile.presetClass(), FakePreset.class,
                profile.presetIdClass(), FakePresetId.class));
        final MotionSyncService service = NativeMotionSyncServiceBridge.forTesting(
                        profile,
                        () -> loader,
                        () -> manager,
                        () -> null,
                        () -> null,
                        settings -> List.of("native-source"),
                        sources -> List.of(),
                        raw -> Optional.empty(),
                        mapping -> mapping)
                .asService();

        final PresetCatalog initial = service.listPresets();
        assertTrue(initial.available());
        assertTrue(initial.hasCustomizedPresets());
        assertEquals(2, initial.presets().size());
        assertTrue(initial.presets().get(0).builtIn());
        assertFalse(initial.presets().get(1).builtIn());

        assertTrue(service.preset("Default Mouth").isPresent());
        assertEquals("default-mouth", service.preset("Default Mouth").get().id());

        final PresetEntry created =
                service.createPreset(new CreatePresetRequest("user-2", "User Two", Optional.empty()));
        assertEquals("user-2", created.id());
        assertEquals("User Two", created.name());
        assertFalse(created.builtIn());
        assertEquals(1, manager.saveCalls);

        final PresetEntry renamed = service.renamePreset("user-2", "User Two Renamed");
        assertEquals("User Two Renamed", renamed.name());
        assertEquals(2, manager.saveCalls);

        final DeletePresetsResult deleted = service.deletePresets(List.of("default-mouth", "user-2", "missing"));
        assertEquals(List.of("user-2"), deleted.deletedIds());
        assertEquals(List.of("default-mouth"), deleted.skippedDefaultIds());
        assertTrue(manager.lastDeleteSkipConfirm);
        assertEquals(3, manager.saveCalls);

        final byte[] xml = service.exportPresetsXml();
        assertTrue(new String(xml, StandardCharsets.UTF_8).contains("<MotionSyncPresets/>"));

        final MotionSyncJsonExportResult presetJson = service.exportPresetsJson(List.of(sampleSetting("s1", "Mouth")));
        assertTrue(presetJson.available());
        assertEquals(1, presetJson.settingCount());
        assertTrue(presetJson.json().contains("\"Version\": 3"));

        service.savePresets();
        assertEquals(4, manager.saveCalls);

        final PresetCatalog reset = service.resetPresets();
        assertTrue(reset.available());
        assertFalse(reset.hasCustomizedPresets());
        assertEquals(1, reset.presets().size());
        assertEquals("default-mouth", reset.presets().get(0).id());
    }

    @Test
    void standaloneJsonExportAndImportSupportBothLegacyAndLoggerCodecs(@TempDir final Path tempDir) throws IOException {
        for (final String version : List.of("5.1.03", "5.3.05")) {
            final MotionSyncPresetsOwHostProfile profile = MotionSyncPresetsOwHostProfile.requireVersion(version);
            final AtomicReference<MotionSyncSettings> modelSettings =
                    new AtomicReference<>(() -> List.of(sampleSetting("s1", "Voice")));
            final CubismModel model = fakeCubismModel(modelSettings);
            final Map<String, Class<?>> classMap = new LinkedHashMap<>();
            classMap.put(profile.jsonCodecClass(), FakeJsonCodec.class);
            if (profile.usesParseLogger()) {
                classMap.put(profile.jsonParseLoggerHolderClass(), FakeLoggerHolder.class);
                classMap.put(profile.jsonParseLoggerType(), FakeLogger.class);
            }
            final ClassLoader loader = mappingClassLoader(classMap);
            FakeJsonCodec.lastShowDialog = true;
            FakeJsonCodec.lastUsedLogger = false;

            final MotionSyncService service = NativeMotionSyncServiceBridge.forTesting(
                            profile,
                            () -> loader,
                            () -> null,
                            () -> null,
                            () -> model,
                            settings -> List.of("native:" + settings.size()),
                            sources -> List.of(sampleSetting("imported-" + version, "Imported")),
                            raw -> Optional.empty(),
                            mapping -> mapping)
                    .asService();

            final Path exportedFile = tempDir.resolve("out-" + version + ".motionsync3.json");
            final MotionSyncJsonExportResult exported = service.exportMotionSyncJson(exportedFile);
            assertTrue(exported.available());
            assertEquals(1, exported.settingCount());
            assertTrue(Files.isRegularFile(exportedFile));
            assertEquals(exported.json(), Files.readString(exportedFile, StandardCharsets.UTF_8));

            final MotionSyncJsonImportResult importedFromBytes = service.importMotionSyncJson(exported.utf8Bytes());
            assertTrue(importedFromBytes.available());
            assertEquals(1, importedFromBytes.importedSettingCount());
            assertEquals(
                    "imported-" + version, modelSettings.get().settings().get(0).id());
            assertFalse(FakeJsonCodec.lastShowDialog);
            assertEquals(profile.usesParseLogger(), FakeJsonCodec.lastUsedLogger);

            final MotionSyncJsonImportResult importedFromPath = service.importMotionSyncJson(exportedFile);
            assertTrue(importedFromPath.available());
            assertEquals(1, importedFromPath.importedSettingCount());
            assertFalse(FakeJsonCodec.lastShowDialog);
        }
    }

    @Test
    void owViewerAudioPreviewAndVersionGatedAnalyzedResultAcrossGenerations(@TempDir final Path tempDir)
            throws IOException {
        final Path wavFile = tempDir.resolve("sample.wav");
        Files.writeString(wavFile, "RIFF", StandardCharsets.UTF_8);

        // 1. Pre-5.2.00 (5.1.03): OWData_Project#getMotionSync(), getAnalyzedResult() unsupported
        final MotionSyncPresetsOwHostProfile profile51 = MotionSyncPresetsOwHostProfile.requireVersion("5.1.03");
        final FakeOwMotionSync owMs51 = new FakeOwMotionSync(null);
        final FakeV1OwProject project51 = new FakeV1OwProject(owMs51);
        final NativeOwWindowController.LiveOwSession session51 =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), project51, null, null, null);
        final MotionSyncService service51 = NativeMotionSyncServiceBridge.forTesting(
                        profile51,
                        NativeMotionSyncServiceBridgeTest.class::getClassLoader,
                        () -> null,
                        () -> session51,
                        () -> null,
                        settings -> List.of(),
                        sources -> List.of(),
                        raw -> Optional.empty(),
                        mapping -> mapping)
                .asService();

        final OwAudioPreviewState initial51 = service51.owAudioState();
        assertTrue(initial51.available());
        assertTrue(initial51.viewerOpen());
        assertFalse(initial51.audioLoaded());
        assertFalse(initial51.analyzedResultSupported());
        assertTrue(initial51.capabilityNote().contains("5.2.00"));
        assertTrue(initial51.analyzedResult().isEmpty());
        assertTrue(service51.owAnalyzedResult().isEmpty());

        final OwAudioPreviewState loaded51 = service51.loadOwAudio(wavFile);
        assertTrue(loaded51.audioLoaded());
        assertEquals("sample.wav", loaded51.audioFileName());

        final OwAudioPreviewState controlled51 =
                service51.controlOwAudio(new OwAudioControlRequest(OwAudioControlAction.RESTART, true, "setting-a"));
        assertTrue(controlled51.playing());
        assertTrue(controlled51.repeat());
        assertEquals("setting-a", controlled51.selectedSettingId());

        // 2. 5.3.05: OWData_Project#getOwProject().f(), getAnalyzedResult() supported
        final MotionSyncPresetsOwHostProfile profile53 = MotionSyncPresetsOwHostProfile.requireVersion("5.3.05");
        final FakeOwAnalyzedResult analyzed53 = new FakeOwAnalyzedResult(
                10,
                Map.of(
                        "ParamMouthOpenY", 0.75f,
                        "ParamMouthForm", 0.25f));
        final FakeOwMotionSync owMs53 = new FakeOwMotionSync(analyzed53);
        final FakeV2OwProject project53 = new FakeV2OwProject(new FakeAppProject5305(owMs53));
        final NativeOwWindowController.LiveOwSession session53 =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), project53, null, null, null);
        final MotionSyncService service53 = NativeMotionSyncServiceBridge.forTesting(
                        profile53,
                        NativeMotionSyncServiceBridgeTest.class::getClassLoader,
                        () -> null,
                        () -> session53,
                        () -> null,
                        settings -> List.of(),
                        sources -> List.of(),
                        raw -> Optional.empty(),
                        mapping -> mapping)
                .asService();

        final OwAudioPreviewState state53 = service53.owAudioState();
        assertTrue(state53.available());
        assertTrue(state53.viewerOpen());
        assertTrue(state53.analyzedResultSupported());
        assertEquals("", state53.capabilityNote());
        assertTrue(state53.analyzedResult().isPresent());

        final Optional<OwAnalyzedResult> analyzedOpt = service53.owAnalyzedResult();
        assertTrue(analyzedOpt.isPresent());
        final OwAnalyzedResult analyzed = analyzedOpt.get();
        assertEquals(10, analyzed.frameCount());
        assertFalse(analyzed.empty());
        assertTrue(analyzed.parameterIds().contains("ParamMouthOpenY"));
        assertEquals(5, analyzed.samples().size());
        assertEquals(0, analyzed.samples().get(0).frameIndex());
        assertEquals(9, analyzed.samples().get(4).frameIndex());
        assertEquals(0.75f, analyzed.samples().get(0).parameterValues().get("ParamMouthOpenY"));

        // 3. Closed viewer fails closed on mutations and reports closed state cleanly
        final MotionSyncService closedService = NativeMotionSyncServiceBridge.forTesting(
                        profile53,
                        NativeMotionSyncServiceBridgeTest.class::getClassLoader,
                        () -> null,
                        () -> null,
                        () -> null,
                        settings -> List.of(),
                        sources -> List.of(),
                        raw -> Optional.empty(),
                        mapping -> mapping)
                .asService();
        assertFalse(closedService.owAudioState().viewerOpen());
        assertThrows(IllegalStateException.class, () -> closedService.loadOwAudio(wavFile));
        assertThrows(
                IllegalStateException.class,
                () -> closedService.controlOwAudio(new OwAudioControlRequest(OwAudioControlAction.STOP, null, null)));
        assertThrows(IllegalStateException.class, closedService::owAnalyzedResult);
    }

    @Test
    void tempFileStagingAndCleanupRunOffSwingEdtWhileHostReflectionRunsOnEdt(@TempDir final Path tempDir)
            throws IOException {
        assertFalse(SwingUtilities.isEventDispatchThread(), "Test must run on a non-EDT worker thread");

        for (final String version : List.of("5.1.03", "5.3.05")) {
            final MotionSyncPresetsOwHostProfile profile = MotionSyncPresetsOwHostProfile.requireVersion(version);
            final AtomicReference<MotionSyncSettings> modelSettings =
                    new AtomicReference<>(() -> List.of(sampleSetting("s1", "Voice")));
            final CubismModel model = fakeCubismModel(modelSettings);
            final AtomicBoolean toNativeOnEdt = new AtomicBoolean(false);
            final AtomicBoolean fromNativeOnEdt = new AtomicBoolean(false);
            final AtomicInteger hostLoaderLookups = new AtomicInteger();

            final ThreadRecordingPresetManager manager = new ThreadRecordingPresetManager();
            final Map<String, Class<?>> classMap = new LinkedHashMap<>();
            classMap.put(profile.jsonCodecClass(), ThreadRecordingJsonCodec.class);
            if (profile.usesParseLogger()) {
                classMap.put(profile.jsonParseLoggerHolderClass(), FakeLoggerHolder.class);
                classMap.put(profile.jsonParseLoggerType(), FakeLogger.class);
            }
            final ClassLoader loader = mappingClassLoader(classMap);
            ThreadRecordingJsonCodec.reset();

            final MotionSyncService service = NativeMotionSyncServiceBridge.forTesting(
                            profile,
                            () -> {
                                hostLoaderLookups.incrementAndGet();
                                return loader;
                            },
                            () -> manager,
                            () -> null,
                            () -> model,
                            settings -> {
                                toNativeOnEdt.set(SwingUtilities.isEventDispatchThread());
                                return List.of("native:" + settings.size());
                            },
                            sources -> {
                                fromNativeOnEdt.set(SwingUtilities.isEventDispatchThread());
                                return List.of(sampleSetting("imported-" + version, "Imported"));
                            },
                            raw -> Optional.empty(),
                            mapping -> mapping)
                    .asService();

            // 1. exportPresetsXml: temp file created/read/deleted off-EDT; exportToXml runs on EDT
            final byte[] xmlBytes = service.exportPresetsXml();
            assertTrue(new String(xmlBytes, StandardCharsets.UTF_8).contains("<MotionSyncPresets/>"));
            assertTrue(manager.exportXmlOnEdt, "exportToXml must run on Swing EDT");
            assertNotNull(manager.lastXmlFile);
            assertFalse(
                    Files.exists(manager.lastXmlFile),
                    "exportPresetsXml temp file must be deleted after returning to worker thread");

            // 2. exportPresetsJson: temp file created/read/validated/deleted off-EDT; toNativeSources + exportToJson on
            // EDT
            final MotionSyncJsonExportResult presetJson =
                    service.exportPresetsJson(List.of(sampleSetting("s1", "Mouth")));
            assertTrue(presetJson.available());
            assertTrue(toNativeOnEdt.get(), "toNativeSources must run on Swing EDT");
            assertTrue(manager.exportJsonOnEdt, "exportToJson must run on Swing EDT");
            assertNotNull(manager.lastJsonFile);
            assertFalse(
                    Files.exists(manager.lastJsonFile),
                    "exportPresetsJson temp file must be deleted after returning to worker thread");

            // 3. importMotionSyncJson(byte[]) with large 8 MiB JSON payload:
            // temp file staged/deleted off-EDT; codec parse + fromNativeSources on EDT
            final int payloadSize = 8 * 1024 * 1024;
            final byte[] largeJson = new byte[payloadSize];
            java.util.Arrays.fill(largeJson, (byte) ' ');
            final byte[] prefix = "{\"Version\":3,\"Settings\":[]}".getBytes(StandardCharsets.UTF_8);
            System.arraycopy(prefix, 0, largeJson, 0, prefix.length);

            final MotionSyncJsonImportResult imported = service.importMotionSyncJson(largeJson);
            assertTrue(imported.available());
            assertTrue(ThreadRecordingJsonCodec.parseOnEdt, "host JSON parse must run on Swing EDT");
            assertTrue(fromNativeOnEdt.get(), "fromNativeSources must run on Swing EDT");
            assertEquals(payloadSize, ThreadRecordingJsonCodec.observedFileSize);
            assertNotNull(ThreadRecordingJsonCodec.lastParsedFile);
            assertFalse(
                    Files.exists(ThreadRecordingJsonCodec.lastParsedFile),
                    "importMotionSyncJson(byte[]) temp file must be deleted after returning to worker thread");

            // 4. importMotionSyncJson(Path) fails fast off-EDT when file does not exist
            final int lookupsBeforeMissing = hostLoaderLookups.get();
            final Path missing = tempDir.resolve("does-not-exist-" + version + ".motionsync3.json");
            assertThrows(IllegalArgumentException.class, () -> service.importMotionSyncJson(missing));
            assertEquals(
                    lookupsBeforeMissing,
                    hostLoaderLookups.get(),
                    "Missing inputPath must fail before dispatching to EDT");
        }
    }

    public static final class ThreadRecordingPresetManager {
        boolean exportXmlOnEdt;
        boolean exportJsonOnEdt;
        Path lastXmlFile;
        Path lastJsonFile;

        public void exportToXml(final File file) throws IOException {
            exportXmlOnEdt = SwingUtilities.isEventDispatchThread();
            lastXmlFile = file.toPath();
            assertTrue(Files.exists(lastXmlFile), "Temp XML file must be created before EDT dispatch");
            Files.writeString(lastXmlFile, "<MotionSyncPresets/>", StandardCharsets.UTF_8);
        }

        public void exportToJson(final File file, final List<?> sources) throws IOException {
            exportJsonOnEdt = SwingUtilities.isEventDispatchThread();
            lastJsonFile = file.toPath();
            assertTrue(Files.exists(lastJsonFile), "Temp JSON file must be created before EDT dispatch");
            Files.writeString(
                    lastJsonFile, "{\"Version\": 3, \"Count\": " + sources.size() + "}", StandardCharsets.UTF_8);
        }
    }

    public static final class ThreadRecordingJsonCodec {
        public static final ThreadRecordingJsonCodec a = new ThreadRecordingJsonCodec();
        static boolean parseOnEdt;
        static long observedFileSize;
        static Path lastParsedFile;

        static void reset() {
            parseOnEdt = false;
            observedFileSize = -1L;
            lastParsedFile = null;
        }

        public List<?> a(final File file, final boolean showDialog) throws IOException {
            record(file);
            return List.of("parsed-legacy");
        }

        public List<?> a(final File file, final FakeLogger logger, final boolean showDialog) throws IOException {
            record(file);
            return List.of("parsed-logger");
        }

        private static void record(final File file) throws IOException {
            parseOnEdt = SwingUtilities.isEventDispatchThread();
            lastParsedFile = file.toPath();
            observedFileSize = Files.size(lastParsedFile);
        }
    }

    private static MotionSyncSettings.Setting sampleSetting(final String id, final String name) {
        return new MotionSyncSettings.Setting(
                id,
                name,
                true,
                new MotionSyncSettings.PostProcessing(100.0f, 3, 60.0f),
                new MotionSyncSettings.Mapping(
                        MotionSyncSettings.SyncType.CRI,
                        MotionSyncSettings.UseCaseType.MOUTH,
                        List.of(new MotionSyncSettings.CubismParameter(
                                new ParameterId("ParamMouthOpenY"), "Mouth Open", 0f, 1f, 0.5f, 1)),
                        List.of(),
                        Map.of()));
    }

    private static ClassLoader mappingClassLoader(final Map<String, Class<?>> mapping) {
        final Map<String, Class<?>> normalized = new LinkedHashMap<>();
        for (final Map.Entry<String, Class<?>> entry : mapping.entrySet()) {
            normalized.put(entry.getKey().replace('/', '.'), entry.getValue());
        }
        return new ClassLoader(NativeMotionSyncServiceBridgeTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                final Class<?> mapped = normalized.get(name);
                if (mapped != null) {
                    return mapped;
                }
                return super.loadClass(name, resolve);
            }
        };
    }

    // -------------------------------------------------------------------------
    // Fake host classes for reflective verification
    // -------------------------------------------------------------------------

    public static final class FakePresetId {
        private final String id;

        public FakePresetId(final String id) {
            this.id = id;
        }

        public String getIdString() {
            return id;
        }
    }

    public static final class FakePreset {
        private final FakePresetId id;
        private String name;
        private Object mapping;

        public FakePreset(final FakePresetId id, final String name) {
            this.id = id;
            this.name = name;
        }

        public FakePresetId getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public void setName(final String name) {
            this.name = name;
        }

        public String getGuid() {
            return "guid-" + id.getIdString();
        }

        public Object getMapping() {
            return mapping;
        }

        public void setMapping(final Object mapping) {
            this.mapping = mapping;
        }
    }

    public static final class FakePresetManager {
        private final Map<String, FakePreset> defaults = new LinkedHashMap<>();
        private final Map<String, FakePreset> users = new LinkedHashMap<>();
        int saveCalls;
        boolean lastDeleteSkipConfirm;

        void addDefault(final FakePreset preset) {
            defaults.put(preset.getId().getIdString(), preset);
        }

        void addUser(final FakePreset preset) {
            users.put(preset.getId().getIdString(), preset);
        }

        public List<String> getExistedPresetIDs() {
            final List<String> ids = new ArrayList<>(defaults.keySet());
            for (final String id : users.keySet()) {
                if (!ids.contains(id)) {
                    ids.add(id);
                }
            }
            return ids;
        }

        public List<String> getExistedPresetNames() {
            final List<String> names = new ArrayList<>();
            for (final String id : getExistedPresetIDs()) {
                names.add(getPresetById(id).getName());
            }
            return names;
        }

        public boolean hasCustomizedPresets() {
            return !users.isEmpty();
        }

        public List<String> filterDefaultIds$cubism(final List<String> ids) {
            return ids.stream().filter(defaults::containsKey).toList();
        }

        public FakePreset getPresetById(final String id) {
            final FakePreset user = users.get(id);
            return user != null ? user : defaults.get(id);
        }

        public FakePreset getPresetByName(final String name) {
            for (final String id : getExistedPresetIDs()) {
                final FakePreset preset = getPresetById(id);
                if (name.equals(preset.getName())) {
                    return preset;
                }
            }
            return null;
        }

        public void addPreset(final FakePreset preset) {
            users.put(preset.getId().getIdString(), preset);
        }

        public void renamePreset$cubism(final String id, final String newName) {
            final FakePreset preset = getPresetById(id);
            if (preset != null) {
                preset.setName(newName);
            }
        }

        public void deletePresets(final List<String> ids, final boolean skipConfirm) {
            this.lastDeleteSkipConfirm = skipConfirm;
            for (final String id : ids) {
                if (!defaults.containsKey(id)) {
                    users.remove(id);
                }
            }
        }

        public void exportToXml(final File file) throws IOException {
            Files.writeString(file.toPath(), "<MotionSyncPresets/>", StandardCharsets.UTF_8);
        }

        public void exportToJson(final File file, final List<?> sources) throws IOException {
            Files.writeString(
                    file.toPath(), "{\"Version\": 3, \"Count\": " + sources.size() + "}", StandardCharsets.UTF_8);
        }

        public void saveToFile() {
            saveCalls++;
        }

        public void initializePresets$cubism() {
            users.clear();
        }
    }

    public static final class FakeLogger {}

    public static final class FakeLoggerHolder {
        public static final FakeLoggerHolder a = new FakeLoggerHolder();

        public FakeLogger c() {
            return new FakeLogger();
        }
    }

    public static final class FakeJsonCodec {
        public static final FakeJsonCodec a = new FakeJsonCodec();
        static boolean lastShowDialog;
        static boolean lastUsedLogger;

        public String a(final List<?> sources) {
            return "{\"Version\": 3, \"Settings\": [" + sources.size() + "]}";
        }

        public List<?> a(final File file, final boolean showDialog) {
            lastShowDialog = showDialog;
            lastUsedLogger = false;
            return List.of("parsed-legacy");
        }

        public List<?> a(final File file, final FakeLogger logger, final boolean showDialog) {
            lastShowDialog = showDialog;
            lastUsedLogger = logger != null;
            return List.of("parsed-logger");
        }
    }

    public static final class FakeV1OwProject {
        private final FakeOwMotionSync motionSync;

        FakeV1OwProject(final FakeOwMotionSync motionSync) {
            this.motionSync = motionSync;
        }

        public FakeOwMotionSync getMotionSync() {
            return motionSync;
        }
    }

    public static final class FakeAppProject5305 {
        private final FakeOwMotionSync motionSync;

        FakeAppProject5305(final FakeOwMotionSync motionSync) {
            this.motionSync = motionSync;
        }

        public FakeOwMotionSync f() {
            return motionSync;
        }
    }

    public static final class FakeV2OwProject {
        private final FakeAppProject5305 appProject;

        FakeV2OwProject(final FakeAppProject5305 appProject) {
            this.appProject = appProject;
        }

        public FakeAppProject5305 getOwProject() {
            return appProject;
        }
    }

    public static final class FakeOwAnalyzedResult {
        private final int frames;
        private final Map<String, Float> values;

        FakeOwAnalyzedResult(final int frames, final Map<String, Float> values) {
            this.frames = frames;
            this.values = values;
        }

        public int a() {
            return frames;
        }

        public boolean b() {
            return frames == 0;
        }

        public Set<String> a(final int frameIndex) {
            return values.keySet();
        }

        public Float a(final int frameIndex, final String paramId) {
            return values.get(paramId);
        }
    }

    public static final class FakeOwMotionSync {
        private File audioFile;
        private String msFilePath = "/tmp/model.motionsync3.json";
        private String selectedSetting = "default";
        private boolean playing;
        private boolean repeat;
        private long posMicros;
        private final FakeOwAnalyzedResult analyzedResult;

        FakeOwMotionSync(final FakeOwAnalyzedResult analyzedResult) {
            this.analyzedResult = analyzedResult;
        }

        public String getFilePath() {
            return msFilePath;
        }

        public File getAudioFile() {
            return audioFile;
        }

        public long getSoundPlayingPosMicroSec() {
            return posMicros;
        }

        public boolean isAudioRepeatPressed() {
            return repeat;
        }

        public void setAudioRepeatPressed(final boolean repeat) {
            this.repeat = repeat;
        }

        public boolean isAudioPlayingPressed() {
            return playing;
        }

        public void setAudioPlayingPressed(final boolean playing) {
            this.playing = playing;
        }

        public String getSelectedMotionSyncSetting() {
            return selectedSetting;
        }

        public boolean updateAudio(final File file) {
            this.audioFile = file;
            return true;
        }

        public void clearAudioAndAnalyzedParameterValues() {
            this.audioFile = null;
            this.playing = false;
            this.posMicros = 0L;
        }

        public void updateAudioClipState() {}

        public void updateSelectedMotionSyncSetting(final String id) {
            this.selectedSetting = id;
        }

        public void stopClip() {
            this.playing = false;
        }

        public void closeClip() {
            this.playing = false;
        }

        public void restartClip() {
            this.playing = true;
            this.posMicros = 0L;
        }

        public void resumeClip() {
            this.playing = true;
        }

        public void resetClipPos0() {
            this.posMicros = 0L;
        }

        public FakeOwAnalyzedResult getAnalyzedResult() {
            return analyzedResult;
        }
    }

    private static CubismModel fakeCubismModel(final AtomicReference<MotionSyncSettings> settingsRef) {
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if ("motionSyncSettings".equals(method.getName())) {
                        return settingsRef.get();
                    }
                    if ("replaceMotionSyncSettings".equals(method.getName())) {
                        final MotionSyncSettings.DocumentSpec spec = (MotionSyncSettings.DocumentSpec) args[0];
                        final MotionSyncSettings next = () -> List.copyOf(spec.settings());
                        settingsRef.set(next);
                        return next;
                    }
                    throw new UnsupportedOperationException("Unexpected call: " + method.getName());
                });
    }
}
