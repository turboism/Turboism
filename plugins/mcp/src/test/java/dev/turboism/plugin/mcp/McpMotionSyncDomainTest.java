package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import dev.turboism.sdk.ui.UserFileWriteResult;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class McpMotionSyncDomainTest {

    private static final McpExecutionBridge DIRECT =
            new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
    private static final UserFileAccessService NOOP_FILES = UserFileAccessService.unavailable();

    @Test
    void versionSupportCoversExact51Through53WithRuntimeVerifiedUndo() {
        final var grants = new McpFileGrantDomain(NOOP_FILES, DIRECT);
        final var domain = new McpMotionSyncDomain(NOOP_FILES, grants, DIRECT, () -> {
            throw new AssertionError("not invoked");
        });
        final McpToolCatalog catalog = domain.tools();
        final McpRegisteredTool readTool = catalog.registration(McpMotionSyncDomain.READ);
        final McpRegisteredTool applyTool = catalog.registration(McpMotionSyncDomain.APPLY);

        assertEquals(McpOperationEffect.READ, readTool.effect());
        assertEquals(McpOperationEffect.UNDOABLE_WRITE, applyTool.effect());
        assertFalse(readTool.versionSupport().supportedVersions().contains("5.0.06"));
        assertTrue(readTool.versionSupport().supportedVersions().contains("5.1.00"));
        assertTrue(readTool.versionSupport().supportedVersions().contains("5.3.05"));
        assertFalse(applyTool.versionSupport().supportedVersions().contains("5.0.06"));
        assertTrue(applyTool.versionSupport().supportedVersions().contains("5.1.00"));
        assertTrue(applyTool.versionSupport().supportedVersions().contains("5.3.05"));
        assertEquals(2, applyTool.versionSupport().operations().size());
        for (final var op : applyTool.versionSupport().operations()) {
            assertEquals(McpVersionSupport.UndoVerification.RUNTIME_VERIFIED, op.undoVerification());
        }
    }

    @Test
    void readAndReplaceRoundTripRejectsStaleState() {
        final AtomicReference<List<MotionSyncSettings.Setting>> store = new AtomicReference<>(List.of());
        final AtomicLong revision = new AtomicLong(1L);
        final CubismModel model = modelBackedBy(store, revision, null);
        final var grants = new McpFileGrantDomain(NOOP_FILES, DIRECT);
        final var domain = new McpMotionSyncDomain(NOOP_FILES, grants, DIRECT, () -> context(model, revision.get()));
        final McpToolCatalog catalog = domain.tools();

        final Map<String, Object> read1 = unwrap(catalog.call(McpMotionSyncDomain.READ, Map.of()));
        assertEquals(Boolean.TRUE, read1.get("ok"));
        assertEquals(0, ((Number) read1.get("settingCount")).intValue());
        @SuppressWarnings("unchecked")
        final Map<String, Object> state1 = (Map<String, Object>) read1.get("state");
        assertNotNull(state1);

        final Map<String, Object> settingInput = Map.of(
                "id",
                "Default",
                "name",
                "Default Mouth",
                "postProcessing",
                Map.of("blendPercentage", 50.0, "smoothAmount", 2, "sampleRate", 44100.0),
                "mapping",
                Map.of(
                        "syncType",
                        "CRI",
                        "useCase",
                        "MOUTH",
                        "cubismParameters",
                        List.of(Map.of(
                                "parameterId",
                                "ParamMouthOpenY",
                                "name",
                                "Mouth Open",
                                "min",
                                0.0,
                                "max",
                                1.0,
                                "damper",
                                0.5,
                                "smooth",
                                1)),
                        "audioParameters",
                        List.of(Map.of("audioId", "MouthOpen", "name", "Mouth Open", "scale", 1.0, "enabled", true)),
                        "mappingItems",
                        List.of(Map.of(
                                "audioId",
                                "MouthOpen",
                                "type",
                                "SHAPE",
                                "details",
                                List.of(Map.of(
                                        "parameterId", "ParamMouthOpenY", "audioId", "MouthOpen", "target", 1.0))))));

        final Map<String, Object> replaceResp = unwrap(catalog.call(
                McpMotionSyncDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "operation",
                        McpMotionSyncDomain.OP_REPLACE,
                        "settings",
                        List.of(settingInput))));
        assertEquals(Boolean.TRUE, replaceResp.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", replaceResp.get("undoEnvelope"));
        assertEquals(1, ((Number) replaceResp.get("settingCount")).intValue());

        // Stale state must fail closed with STALE_STATE
        final Map<String, Object> staleResp = unwrap(catalog.call(
                McpMotionSyncDomain.APPLY,
                Map.of("expectedState", state1, "operation", McpMotionSyncDomain.OP_REPLACE, "settings", List.of())));
        assertEquals(Boolean.FALSE, staleResp.get("ok"));
        assertEquals("STALE_STATE", staleResp.get("error"));
        assertEquals(1, store.get().size());
    }

    @Test
    void mapsUnsupportedAndPermissionDenied() {
        final var grants = new McpFileGrantDomain(NOOP_FILES, DIRECT);
        final CubismModel unsupported = modelBackedBy(
                new AtomicReference<>(List.of()), new AtomicLong(1L), new UnsupportedOperationException("5.0"));
        final var unsupportedDomain =
                new McpMotionSyncDomain(NOOP_FILES, grants, DIRECT, () -> context(unsupported, 1L));
        final Map<String, Object> resp = unwrap(unsupportedDomain.tools().call(McpMotionSyncDomain.READ, Map.of()));
        assertEquals(Boolean.FALSE, resp.get("ok"));
        assertEquals("UNSUPPORTED", resp.get("error"));

        final CubismModel denied = modelBackedBy(
                new AtomicReference<>(List.of()), new AtomicLong(1L), new CubismPermissionException("denied"));
        final var deniedDomain = new McpMotionSyncDomain(NOOP_FILES, grants, DIRECT, () -> context(denied, 1L));
        final Map<String, Object> deniedResp = unwrap(deniedDomain.tools().call(McpMotionSyncDomain.READ, Map.of()));
        assertEquals(Boolean.FALSE, deniedResp.get("ok"));
        assertEquals("PERMISSION_DENIED", deniedResp.get("error"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void presetsToolLifecycleAndAuthorizedExport() {
        final var grants = new McpFileGrantDomainTest.Fixture();
        final var fakeService = new FakeMotionSyncService(new AtomicReference<>(List.of()), new AtomicLong(1L), true);
        final var written = new ByteArrayOutputStream();
        final var userFiles = userFileAccessRecordingWrites(written);
        final var model = modelBackedBy(fakeService.store, fakeService.revision, null);
        final var domain = new McpMotionSyncDomain(
                userFiles, grants.domain, DIRECT, () -> context(model, fakeService.revision.get()), () -> fakeService);
        final McpToolCatalog catalog = domain.tools();

        // list
        final Map<String, Object> listResp = unwrap(
                catalog.call(McpMotionSyncDomain.PRESETS, Map.of("operation", McpMotionSyncDomain.OP_PRESETS_LIST)));
        assertEquals(Boolean.TRUE, listResp.get("ok"));
        assertEquals(1, ((List<?>) listResp.get("presets")).size());

        // create
        final Map<String, Object> createResp = unwrap(catalog.call(
                McpMotionSyncDomain.PRESETS,
                Map.of("operation", McpMotionSyncDomain.OP_PRESETS_CREATE, "id", "user_mouth", "name", "User Mouth")));
        assertEquals(Boolean.TRUE, createResp.get("ok"));
        assertEquals("user_mouth", ((Map<String, Object>) createResp.get("preset")).get("id"));

        // get
        final Map<String, Object> getResp = unwrap(catalog.call(
                McpMotionSyncDomain.PRESETS,
                Map.of("operation", McpMotionSyncDomain.OP_PRESETS_GET, "idOrName", "user_mouth")));
        assertEquals(Boolean.TRUE, getResp.get("ok"));
        assertEquals(Boolean.TRUE, getResp.get("found"));

        // rename
        final Map<String, Object> renameResp = unwrap(catalog.call(
                McpMotionSyncDomain.PRESETS,
                Map.of(
                        "operation",
                        McpMotionSyncDomain.OP_PRESETS_RENAME,
                        "presetId",
                        "user_mouth",
                        "newName",
                        "Renamed Mouth")));
        assertEquals(Boolean.TRUE, renameResp.get("ok"));
        assertEquals("Renamed Mouth", ((Map<String, Object>) renameResp.get("preset")).get("name"));

        // export_xml inline
        final Map<String, Object> xmlInline = unwrap(catalog.call(
                McpMotionSyncDomain.PRESETS, Map.of("operation", McpMotionSyncDomain.OP_PRESETS_EXPORT_XML)));
        assertEquals(Boolean.TRUE, xmlInline.get("ok"));
        assertTrue(((String) xmlInline.get("xml")).contains("<MotionSyncPresets"));

        // export_xml via authorized write grant
        final String xmlGrantId = issueGrant(grants, "xml-out", UserFileMode.WRITE, List.of("xml"));
        final Map<String, Object> xmlGrantResp = unwrap(McpRequestRegistry.inSession(
                grants.session,
                () -> catalog.call(
                        McpMotionSyncDomain.PRESETS,
                        Map.of("operation", McpMotionSyncDomain.OP_PRESETS_EXPORT_XML, "outputGrantId", xmlGrantId))));
        assertEquals(Boolean.TRUE, xmlGrantResp.get("ok"));
        assertEquals(Boolean.TRUE, xmlGrantResp.get("writtenToGrant"));
        assertTrue(written.toString(StandardCharsets.UTF_8).contains("<MotionSyncPresets"));

        // delete (built-in skipped, user deleted)
        final Map<String, Object> delResp = unwrap(catalog.call(
                McpMotionSyncDomain.PRESETS,
                Map.of(
                        "operation",
                        McpMotionSyncDomain.OP_PRESETS_DELETE,
                        "presetIds",
                        List.of("default_mouth", "user_mouth"))));
        assertEquals(Boolean.TRUE, delResp.get("ok"));
        assertEquals(List.of("user_mouth"), delResp.get("deletedIds"));
        assertEquals(List.of("default_mouth"), delResp.get("skippedDefaultIds"));

        // save & reset
        final Map<String, Object> saveResp = unwrap(
                catalog.call(McpMotionSyncDomain.PRESETS, Map.of("operation", McpMotionSyncDomain.OP_PRESETS_SAVE)));
        assertEquals(Boolean.TRUE, saveResp.get("ok"));
        assertEquals(1, fakeService.saveCalls.get());

        final Map<String, Object> resetResp = unwrap(
                catalog.call(McpMotionSyncDomain.PRESETS, Map.of("operation", McpMotionSyncDomain.OP_PRESETS_RESET)));
        assertEquals(Boolean.TRUE, resetResp.get("ok"));
        assertEquals(Boolean.FALSE, resetResp.get("hasCustomizedPresets"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void ioToolExportImportInlineAndAuthorizedGrants() {
        final var grants = new McpFileGrantDomainTest.Fixture();
        final var fakeService = new FakeMotionSyncService(new AtomicReference<>(List.of()), new AtomicLong(1L), true);
        final var written = new ByteArrayOutputStream();
        final var userFiles = fakeUserFiles(
                written, "{\"Version\":1,\"Settings\":[{\"Id\":\"Granted\"}]}".getBytes(StandardCharsets.UTF_8));
        final var model = modelBackedBy(fakeService.store, fakeService.revision, null);
        final var domain = new McpMotionSyncDomain(
                userFiles, grants.domain, DIRECT, () -> context(model, fakeService.revision.get()), () -> fakeService);
        final McpToolCatalog catalog = domain.tools();

        final Map<String, Object> read1 = unwrap(catalog.call(McpMotionSyncDomain.READ, Map.of()));
        final Map<String, Object> state1 = (Map<String, Object>) read1.get("state");

        // export_json inline
        final Map<String, Object> exportInline = unwrap(
                catalog.call(McpMotionSyncDomain.IO, Map.of("operation", McpMotionSyncDomain.OP_IO_EXPORT_JSON)));
        assertEquals(Boolean.TRUE, exportInline.get("ok"));
        assertFalse(Boolean.TRUE.equals(exportInline.get("writtenToGrant")));
        assertTrue(((String) exportInline.get("json")).contains("\"Settings\""));

        // export_json via authorized write grant
        final String exportGrantId = issueGrant(grants, "json-out", UserFileMode.WRITE, List.of("json"));
        final Map<String, Object> exportGrant = unwrap(McpRequestRegistry.inSession(
                grants.session,
                () -> catalog.call(
                        McpMotionSyncDomain.IO,
                        Map.of("operation", McpMotionSyncDomain.OP_IO_EXPORT_JSON, "outputGrantId", exportGrantId))));
        assertEquals(Boolean.TRUE, exportGrant.get("ok"));
        assertEquals(Boolean.TRUE, exportGrant.get("writtenToGrant"));
        assertTrue(written.toString(StandardCharsets.UTF_8).contains("\"Settings\""));

        // import_json inline
        final Map<String, Object> importInline = unwrap(catalog.call(
                McpMotionSyncDomain.IO,
                Map.of(
                        "operation",
                        McpMotionSyncDomain.OP_IO_IMPORT_JSON,
                        "expectedState",
                        state1,
                        "json",
                        "{\"Version\":1,\"Settings\":[{\"Id\":\"Default\"}]}")));
        assertEquals(Boolean.TRUE, importInline.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", importInline.get("undoEnvelope"));
        assertEquals(1, ((Number) importInline.get("importedSettingCount")).intValue());

        // stale state rejected
        final Map<String, Object> staleImport = unwrap(catalog.call(
                McpMotionSyncDomain.IO,
                Map.of(
                        "operation",
                        McpMotionSyncDomain.OP_IO_IMPORT_JSON,
                        "expectedState",
                        state1,
                        "json",
                        "{\"Version\":1,\"Settings\":[]}")));
        assertEquals(Boolean.FALSE, staleImport.get("ok"));
        assertEquals("STALE_STATE", staleImport.get("error"));

        // import_json via authorized read grant with fresh state
        final Map<String, Object> state2 = (Map<String, Object>)
                unwrap(catalog.call(McpMotionSyncDomain.READ, Map.of())).get("state");
        final String importGrantId = issueGrant(grants, "json-in", UserFileMode.READ, List.of("json"));
        final Map<String, Object> importGrant = unwrap(McpRequestRegistry.inSession(
                grants.session,
                () -> catalog.call(
                        McpMotionSyncDomain.IO,
                        Map.of(
                                "operation",
                                McpMotionSyncDomain.OP_IO_IMPORT_JSON,
                                "expectedState",
                                state2,
                                "inputGrantId",
                                importGrantId))));
        assertEquals(Boolean.TRUE, importGrant.get("ok"));
        assertEquals(2, fakeService.importBytesCalls.get());
    }

    @Test
    @SuppressWarnings("unchecked")
    void owPreviewToolAudioGrantControlAndVersionGating() {
        final var grants = new McpFileGrantDomainTest.Fixture();
        final var fake52 = new FakeMotionSyncService(new AtomicReference<>(List.of()), new AtomicLong(1L), true);
        final var userFiles =
                fakeUserFiles(new ByteArrayOutputStream(), "RIFFfakewav".getBytes(StandardCharsets.UTF_8));
        final var model = modelBackedBy(fake52.store, fake52.revision, null);
        final var domain52 = new McpMotionSyncDomain(
                userFiles, grants.domain, DIRECT, () -> context(model, fake52.revision.get()), () -> fake52);
        final McpToolCatalog catalog52 = domain52.tools();

        // state
        final Map<String, Object> stateResp = unwrap(
                catalog52.call(McpMotionSyncDomain.OW_PREVIEW, Map.of("operation", McpMotionSyncDomain.OP_OW_STATE)));
        assertEquals(Boolean.TRUE, stateResp.get("ok"));
        assertEquals(Boolean.TRUE, stateResp.get("analyzedResultSupported"));

        // load_audio via authorized WAV read grant
        final String wavGrantId = issueGrant(grants, "wav-in", UserFileMode.READ, List.of("wav"));
        final Map<String, Object> loadResp = unwrap(McpRequestRegistry.inSession(
                grants.session,
                () -> catalog52.call(
                        McpMotionSyncDomain.OW_PREVIEW,
                        Map.of("operation", McpMotionSyncDomain.OP_OW_LOAD_AUDIO, "audioGrantId", wavGrantId))));
        assertEquals(Boolean.TRUE, loadResp.get("ok"));
        assertEquals(Boolean.TRUE, loadResp.get("audioLoaded"));
        assertEquals(1, fake52.loadAudioPathCalls.get());

        // control
        final Map<String, Object> ctrlResp = unwrap(catalog52.call(
                McpMotionSyncDomain.OW_PREVIEW,
                Map.of(
                        "operation",
                        McpMotionSyncDomain.OP_OW_CONTROL,
                        "action",
                        "RESTART",
                        "repeat",
                        true,
                        "selectedSettingId",
                        "Default")));
        assertEquals(Boolean.TRUE, ctrlResp.get("ok"));
        assertEquals(Boolean.TRUE, ctrlResp.get("playing"));
        assertEquals(Boolean.TRUE, ctrlResp.get("repeat"));
        assertEquals("Default", ctrlResp.get("selectedSettingId"));

        // analyzed_result on 5.2.00+
        final Map<String, Object> analyzed52 = unwrap(catalog52.call(
                McpMotionSyncDomain.OW_PREVIEW, Map.of("operation", McpMotionSyncDomain.OP_OW_ANALYZED_RESULT)));
        assertEquals(Boolean.TRUE, analyzed52.get("ok"));
        assertEquals(Boolean.TRUE, analyzed52.get("available"));
        assertEquals(Boolean.TRUE, analyzed52.get("analyzedResultSupported"));
        assertNotNull(analyzed52.get("analyzedResult"));

        // analyzed_result on 5.0–5.1 (version-gated graceful fallback)
        final var fake51 = new FakeMotionSyncService(new AtomicReference<>(List.of()), new AtomicLong(1L), false);
        final var domain51 = new McpMotionSyncDomain(
                userFiles, grants.domain, DIRECT, () -> context(model, fake51.revision.get()), () -> fake51);
        final Map<String, Object> analyzed51 = unwrap(domain51.tools()
                .call(McpMotionSyncDomain.OW_PREVIEW, Map.of("operation", McpMotionSyncDomain.OP_OW_ANALYZED_RESULT)));
        assertEquals(Boolean.TRUE, analyzed51.get("ok"));
        assertEquals(Boolean.FALSE, analyzed51.get("analyzedResultSupported"));
        assertFalse(analyzed51.containsKey("analyzedResult"));
        assertTrue(((String) analyzed51.get("capabilityNote")).contains("5.2.00"));
    }

    private static String issueGrant(
            final McpFileGrantDomainTest.Fixture grants,
            final String operationId,
            final UserFileMode mode,
            final List<String> extensions) {
        final Map<String, Object> args = new LinkedHashMap<>();
        args.put("operationId", operationId);
        args.put("mode", mode.name());
        args.put("allowedExtensions", extensions);
        args.put("purpose", "test grant");
        grants.call(McpFileGrantDomain.REQUEST, args);
        final var handle = new McpFileGrantDomainTest.Handle();
        handle.mode = mode;
        grants.grant(handle);
        return (String) grants.status(operationId).get("grantId");
    }

    private static UserFileAccessService userFileAccessRecordingWrites(final ByteArrayOutputStream sink) {
        return fakeUserFiles(sink, new byte[0]);
    }

    private static UserFileAccessService fakeUserFiles(final ByteArrayOutputStream sink, final byte[] readPayload) {
        return (UserFileAccessService) Proxy.newProxyInstance(
                UserFileAccessService.class.getClassLoader(),
                new Class<?>[] {UserFileAccessService.class},
                (proxy, method, args) -> {
                    if ("writeBytesAtomicBounded".equals(method.getName())) {
                        final byte[] data = (byte[]) args[1];
                        sink.reset();
                        sink.write(data);
                        return CompletableFuture.completedFuture(new UserFileWriteResult(true, Optional.empty()));
                    }
                    if ("readBytesBounded".equals(method.getName())) {
                        return CompletableFuture.completedFuture(
                                new UserFileReadResult<>(Optional.of(readPayload), Optional.empty(), false));
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static final class FakeMotionSyncService implements MotionSyncService {
        final AtomicReference<List<MotionSyncSettings.Setting>> store;
        final AtomicLong revision;
        final boolean analyzedSupported;
        final List<PresetEntry> presets = new ArrayList<>();
        final AtomicInteger saveCalls = new AtomicInteger();
        final AtomicInteger importBytesCalls = new AtomicInteger();
        final AtomicInteger loadAudioPathCalls = new AtomicInteger();
        final AtomicBoolean audioLoaded = new AtomicBoolean();
        final AtomicBoolean playing = new AtomicBoolean();
        final AtomicBoolean repeat = new AtomicBoolean();
        final AtomicReference<String> selectedSettingId = new AtomicReference<>("Default");

        FakeMotionSyncService(
                final AtomicReference<List<MotionSyncSettings.Setting>> store,
                final AtomicLong revision,
                final boolean analyzedSupported) {
            this.store = store;
            this.revision = revision;
            this.analyzedSupported = analyzedSupported;
            this.presets.add(new PresetEntry("default_mouth", "Default Mouth", "guid-default", true, Optional.empty()));
        }

        @Override
        public PresetCatalog listPresets() {
            return new PresetCatalog(true, presets.stream().anyMatch(p -> !p.builtIn()), List.copyOf(presets));
        }

        @Override
        public Optional<PresetEntry> preset(final String idOrName) {
            return presets.stream()
                    .filter(p -> p.id().equals(idOrName) || p.name().equals(idOrName))
                    .findFirst();
        }

        @Override
        public PresetEntry createPreset(final CreatePresetRequest request) {
            final var created =
                    new PresetEntry(request.id(), request.name(), "guid-" + request.id(), false, request.mapping());
            presets.add(created);
            return created;
        }

        @Override
        public PresetEntry renamePreset(final String presetId, final String newName) {
            for (int i = 0; i < presets.size(); i++) {
                final var current = presets.get(i);
                if (current.id().equals(presetId)) {
                    final var updated = new PresetEntry(
                            current.id(), newName, current.guid(), current.builtIn(), current.mapping());
                    presets.set(i, updated);
                    return updated;
                }
            }
            throw new IllegalArgumentException("not found: " + presetId);
        }

        @Override
        public DeletePresetsResult deletePresets(final List<String> presetIds) {
            final var deleted = new ArrayList<String>();
            final var skipped = new ArrayList<String>();
            for (final String id : presetIds) {
                final var match =
                        presets.stream().filter(p -> p.id().equals(id)).findFirst();
                if (match.isPresent()) {
                    if (match.get().builtIn()) {
                        skipped.add(id);
                    } else {
                        presets.remove(match.get());
                        deleted.add(id);
                    }
                }
            }
            return new DeletePresetsResult(deleted, skipped);
        }

        @Override
        public byte[] exportPresetsXml() {
            return "<MotionSyncPresets/>".getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public MotionSyncJsonExportResult exportPresetsJson(final List<MotionSyncSettings.Setting> settings) {
            return new MotionSyncJsonExportResult(true, settings.size(), "{\"Version\":1,\"Settings\":[]}");
        }

        @Override
        public void savePresets() {
            saveCalls.incrementAndGet();
        }

        @Override
        public PresetCatalog resetPresets() {
            presets.removeIf(p -> !p.builtIn());
            return listPresets();
        }

        @Override
        public MotionSyncJsonExportResult exportMotionSyncJson() {
            return new MotionSyncJsonExportResult(true, store.get().size(), "{\"Version\":1,\"Settings\":[]}");
        }

        @Override
        public MotionSyncJsonExportResult exportMotionSyncJson(final Path outputPath) {
            return exportMotionSyncJson();
        }

        @Override
        public MotionSyncJsonExportResult exportMotionSyncJson(final UserFileHandle outputFile) {
            return exportMotionSyncJson();
        }

        @Override
        public MotionSyncJsonImportResult importMotionSyncJson(final byte[] jsonBytes) {
            importBytesCalls.incrementAndGet();
            revision.incrementAndGet();
            return new MotionSyncJsonImportResult(true, 1, store::get);
        }

        @Override
        public MotionSyncJsonImportResult importMotionSyncJson(final Path inputPath) {
            return importMotionSyncJson(new byte[0]);
        }

        @Override
        public MotionSyncJsonImportResult importMotionSyncJson(final UserFileHandle inputFile) {
            return importMotionSyncJson(new byte[0]);
        }

        @Override
        public OwAudioPreviewState owAudioState() {
            final Optional<OwAnalyzedResult> analyzed = owAnalyzedResult();
            return new OwAudioPreviewState(
                    true,
                    true,
                    audioLoaded.get(),
                    audioLoaded.get() ? "voice.wav" : "",
                    playing.get(),
                    repeat.get(),
                    playing.get() ? 250_000L : 0L,
                    selectedSettingId.get(),
                    analyzedSupported,
                    analyzedSupported ? "" : "Requires Cubism Editor 5.2.00 or later.",
                    analyzed);
        }

        @Override
        public OwAudioPreviewState loadOwAudio(final Path audioFile) {
            loadAudioPathCalls.incrementAndGet();
            audioLoaded.set(true);
            return owAudioState();
        }

        @Override
        public OwAudioPreviewState loadOwAudio(final UserFileHandle audioFile) {
            audioLoaded.set(true);
            return owAudioState();
        }

        @Override
        public OwAudioPreviewState controlOwAudio(final OwAudioControlRequest request) {
            if (request.repeat() != null) repeat.set(request.repeat());
            if (request.selectedSettingId() != null) selectedSettingId.set(request.selectedSettingId());
            if (request.action() == OwAudioControlAction.RESTART || request.action() == OwAudioControlAction.RESUME) {
                playing.set(true);
            } else if (request.action() == OwAudioControlAction.STOP) {
                playing.set(false);
            } else if (request.action() == OwAudioControlAction.CLEAR) {
                playing.set(false);
                audioLoaded.set(false);
            }
            return owAudioState();
        }

        @Override
        public Optional<OwAnalyzedResult> owAnalyzedResult() {
            if (!analyzedSupported) return Optional.empty();
            return Optional.of(new OwAnalyzedResult(
                    2,
                    false,
                    List.of("ParamMouthOpenY"),
                    List.of(new OwAnalyzedFrameSample(0, Map.of("ParamMouthOpenY", 0.75f)))));
        }
    }

    private static CubismModel modelBackedBy(
            final AtomicReference<List<MotionSyncSettings.Setting>> store,
            final AtomicLong revision,
            final RuntimeException failure) {
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if ("motionSyncSettings".equals(method.getName())) {
                        if (failure != null) throw failure;
                        final var current = store.get();
                        return (MotionSyncSettings) () -> current;
                    }
                    if ("replaceMotionSyncSettings".equals(method.getName())) {
                        if (failure != null) throw failure;
                        final var spec = (MotionSyncSettings.DocumentSpec) args[0];
                        store.set(spec.settings());
                        revision.incrementAndGet();
                        return (MotionSyncSettings) spec::settings;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static McpStoredAuthoringDomain.Context context(final CubismModel model, final long revision) {
        final Map<String, Object> binding = new LinkedHashMap<>();
        binding.put("documentId", "doc-1");
        binding.put("modelId", "model-1");
        binding.put("historyGeneration", 1L);
        binding.put("historyRevision", revision);
        return new McpStoredAuthoringDomain.Context(model, binding);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> unwrap(final Map<String, Object> result) {
        final Object structured = result.get("structuredContent");
        if (structured instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        final List<Map<String, Object>> content = (List<Map<String, Object>>) result.get("content");
        return (Map<String, Object>) Json.parseObject((String) content.get(0).get("text"));
    }
}
