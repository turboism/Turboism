package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomainTest;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import dev.turboism.sdk.ui.UserFileWriteResult;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

final class McpMotionSyncDomainTest {

    private static final McpExecutionBridge DIRECT =
            new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
    private static final UserFileAccessService NOOP_FILES = UserFileAccessService.unavailable();

    @Test
    void versionSupportCoversEveryReviewedReleaseWithRuntimeVerifiedUndo() {
        final var grants = new McpFileGrantDomain(NOOP_FILES, DIRECT);
        final var domain = new McpMotionSyncDomain(NOOP_FILES, grants, DIRECT, () -> {
            throw new AssertionError("not invoked");
        });
        final McpToolCatalog catalog = domain.tools();
        final McpRegisteredTool readTool = catalog.registration(McpMotionSyncDomain.READ);
        final McpRegisteredTool applyTool = catalog.registration(McpMotionSyncDomain.APPLY);
        final List<String> reviewed =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();

        assertFalse(reviewed.isEmpty());
        assertEquals(McpOperationEffect.READ, readTool.effect());
        assertEquals(McpOperationEffect.UNDOABLE_WRITE, applyTool.effect());
        assertEquals(reviewed, readTool.versionSupport().supportedVersions());
        assertEquals(reviewed, applyTool.versionSupport().supportedVersions());
        for (final String version : List.of("5.0.00", "5.0.06", "5.1.00", "5.3.05")) {
            assertTrue(
                    readTool.versionSupport().supportedVersions().contains(version),
                    () -> "motion_sync.read must support " + version);
            assertTrue(
                    applyTool.versionSupport().supportedVersions().contains(version),
                    () -> "motion_sync.apply must support " + version);
        }
        assertEquals(2, applyTool.versionSupport().operations().size());
        for (final var op : applyTool.versionSupport().operations()) {
            assertEquals(McpVersionSupport.UndoVerification.RUNTIME_VERIFIED, op.undoVerification());
            assertEquals(reviewed, op.supportedVersions());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void applyBakeExposesOptionsSchemaAndForwardsCurveAndBoundsOptions() {
        final var grants = new McpFileGrantDomainTest.Fixture();
        final var store = new AtomicReference<List<MotionSyncSettings.Setting>>(List.of());
        final var revision = new AtomicLong(1L);
        final var captured = new ArrayList<MotionSyncSettings.BakeRequest>();
        final var userFiles =
                fakeUserFiles(new ByteArrayOutputStream(), "RIFF-bake-options".getBytes(StandardCharsets.UTF_8));
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if ("motionSyncSettings".equals(method.getName())) {
                        final var current = store.get();
                        return (MotionSyncSettings) () -> current;
                    }
                    if ("bakeMotionSync".equals(method.getName())) {
                        final var req = (MotionSyncSettings.BakeRequest) args[0];
                        captured.add(req);
                        return new MotionSyncSettings.BakeResult(
                                req.settingId(), req.framesPerSecond(), req.startFrame(), 10, 4, Map.of());
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final var domain =
                new McpMotionSyncDomain(userFiles, grants.domain, DIRECT, () -> context(model, revision.get()));
        final McpToolCatalog catalog = domain.tools();

        // Verify schema documents makingCurve, adjustTrackLength, and target fields
        final Map<String, Object> schema = (Map<String, Object>) catalog.registration(McpMotionSyncDomain.APPLY)
                .publicDefinition()
                .get("inputSchema");
        final Map<String, Object> props = (Map<String, Object>) schema.get("properties");
        final Map<String, Object> optionsProps =
                (Map<String, Object>) ((Map<String, Object>) props.get("options")).get("properties");
        assertTrue(optionsProps.containsKey("makingCurve"));
        assertTrue(optionsProps.containsKey("adjustTrackLength"));
        final Map<String, Object> targetProps =
                (Map<String, Object>) ((Map<String, Object>) props.get("target")).get("properties");
        assertTrue(targetProps.containsKey("animationName"));
        assertTrue(targetProps.containsKey("sceneGuid"));
        assertTrue(targetProps.containsKey("trackGuid"));

        final Map<String, Object> state = (Map<String, Object>)
                unwrap(catalog.call(McpMotionSyncDomain.READ, Map.of())).get("state");
        final String wavGrant = issueGrant(grants, "bake-opts", UserFileMode.READ, List.of("wav"));

        // 1. Default options: makingCurve=true, adjustTrackLength=false
        final Map<String, Object> defaultResp = unwrap(McpRequestRegistry.inSession(
                grants.session,
                () -> catalog.call(
                        McpMotionSyncDomain.APPLY,
                        Map.of(
                                "expectedState",
                                state,
                                "operation",
                                McpMotionSyncDomain.OP_BAKE,
                                "settingId",
                                "Default",
                                "audioGrantId",
                                wavGrant))));
        assertEquals(Boolean.TRUE, defaultResp.get("ok"));
        assertEquals(1, captured.size());
        assertTrue(captured.get(0).options().makingCurve());
        assertFalse(captured.get(0).options().adjustTrackLength());

        // 2. Explicit options: makingCurve=false, adjustTrackLength=true + target
        final String wavGrant2 = issueGrant(grants, "bake-opts-2", UserFileMode.READ, List.of("wav"));
        final Map<String, Object> explicitResp = unwrap(McpRequestRegistry.inSession(
                grants.session,
                () -> catalog.call(
                        McpMotionSyncDomain.APPLY,
                        Map.of(
                                "expectedState",
                                state,
                                "operation",
                                McpMotionSyncDomain.OP_BAKE,
                                "settingId",
                                "Default",
                                "audioGrantId",
                                wavGrant2,
                                "startFrame",
                                5,
                                "options",
                                Map.of("makingCurve", false, "adjustTrackLength", true),
                                "target",
                                Map.of("animationName", "AnimA", "sceneGuid", "scene-1", "trackGuid", "track-1")))));
        assertEquals(Boolean.TRUE, explicitResp.get("ok"), () -> "Unexpected response: " + explicitResp);
        assertEquals(2, captured.size());
        final MotionSyncSettings.BakeRequest explicitReq = captured.get(1);
        assertEquals(5, explicitReq.startFrame());
        assertFalse(explicitReq.options().makingCurve());
        assertTrue(explicitReq.options().adjustTrackLength());
        assertTrue(explicitReq.target().isPresent());
        assertEquals("track-1", explicitReq.target().get().trackGuid());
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

    @Test
    void hybridAffinityRegistrationKeepsPresetsAndOwPreviewDirectAndTransactionalToolsUiThread() {
        final var grants = new McpFileGrantDomain(NOOP_FILES, DIRECT);
        final var domain = new McpMotionSyncDomain(NOOP_FILES, grants, DIRECT, () -> {
            throw new AssertionError("not invoked");
        });
        final McpToolCatalog catalog = domain.tools();

        assertEquals(
                McpExecutionAffinity.UI_THREAD,
                catalog.registration(McpMotionSyncDomain.READ).affinity());
        assertTrue(catalog.registration(McpMotionSyncDomain.READ).transactionEligible());
        assertEquals(
                McpExecutionAffinity.UI_THREAD,
                catalog.registration(McpMotionSyncDomain.APPLY).affinity());
        assertTrue(catalog.registration(McpMotionSyncDomain.APPLY).transactionEligible());
        assertEquals(
                McpExecutionAffinity.UI_THREAD,
                catalog.registration(McpMotionSyncDomain.IO).affinity());
        assertTrue(catalog.registration(McpMotionSyncDomain.IO).transactionEligible());

        assertEquals(
                McpExecutionAffinity.DIRECT,
                catalog.registration(McpMotionSyncDomain.PRESETS).affinity());
        assertFalse(catalog.registration(McpMotionSyncDomain.PRESETS).transactionEligible());
        assertEquals(
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                catalog.registration(McpMotionSyncDomain.PRESETS).effect());

        assertEquals(
                McpExecutionAffinity.DIRECT,
                catalog.registration(McpMotionSyncDomain.OW_PREVIEW).affinity());
        assertFalse(catalog.registration(McpMotionSyncDomain.OW_PREVIEW).transactionEligible());
        assertEquals(
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                catalog.registration(McpMotionSyncDomain.OW_PREVIEW).effect());

        assertEquals(
                McpExecutionAffinity.DIRECT,
                catalog.registration(McpMotionSyncDomain.ANALYZE_HEADLESS).affinity());
        assertFalse(catalog.registration(McpMotionSyncDomain.ANALYZE_HEADLESS).transactionEligible());
        assertEquals(
                McpOperationEffect.READ,
                catalog.registration(McpMotionSyncDomain.ANALYZE_HEADLESS).effect());
    }

    @Test
    @SuppressWarnings("unchecked")
    void analyzeHeadlessSupportsEngineInfoWavGrantPcmAndValidation() throws Exception {
        final var store = new AtomicReference<List<MotionSyncSettings.Setting>>(List.of());
        final var revision = new AtomicLong(1L);
        final var grants = new McpFileGrantDomainTest.Fixture();
        final byte[] wavPayload = "RIFF-headless-wav".getBytes(StandardCharsets.UTF_8);
        final UserFileAccessService userFiles = (UserFileAccessService) Proxy.newProxyInstance(
                UserFileAccessService.class.getClassLoader(),
                new Class<?>[] {UserFileAccessService.class},
                (proxy, method, args) -> {
                    if ("readBytesBounded".equals(method.getName())) {
                        return CompletableFuture.completedFuture(
                                new UserFileReadResult<>(Optional.of(wavPayload), Optional.empty(), false));
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final var fakeService = new FakeMotionSyncService(store, revision, true);
        final var domain = new McpMotionSyncDomain(
                userFiles,
                grants.domain,
                DIRECT,
                () -> context(modelBackedBy(store, revision, null), revision.get()),
                () -> fakeService);
        final McpToolCatalog catalog = domain.tools();

        // 1. engine_info
        final Map<String, Object> infoResp = unwrap(catalog.call(
                McpMotionSyncDomain.ANALYZE_HEADLESS,
                Map.of("operation", McpMotionSyncDomain.OP_HEADLESS_ENGINE_INFO)));
        assertEquals(Boolean.TRUE, infoResp.get("ok"));
        assertEquals(Boolean.TRUE, infoResp.get("available"));
        assertEquals("CRI", infoResp.get("engineType"));
        final Map<String, Object> version = (Map<String, Object>) infoResp.get("engineVersion");
        assertEquals("1.3.2", version.get("displayString"));

        // 2. analyze via authorized WAV grant
        final String wavGrant = issueGrant(grants, "headless-wav", UserFileMode.READ, List.of("wav"));
        final Map<String, Object> wavResp = unwrap(McpRequestRegistry.inSession(
                grants.session,
                () -> catalog.call(
                        McpMotionSyncDomain.ANALYZE_HEADLESS,
                        Map.of(
                                "operation",
                                McpMotionSyncDomain.OP_HEADLESS_ANALYZE,
                                "audioGrantId",
                                wavGrant,
                                "framesPerSecond",
                                60.0,
                                "startFrame",
                                1,
                                "frameStep",
                                2))));
        assertEquals(Boolean.TRUE, wavResp.get("ok"));
        assertEquals(Boolean.TRUE, wavResp.get("available"));
        assertEquals(44100, ((Number) wavResp.get("sampleRate")).intValue());
        assertEquals(60.0, ((Number) wavResp.get("framesPerSecond")).doubleValue(), 1e-6);
        final List<Map<String, Object>> frames = (List<Map<String, Object>>) wavResp.get("frames");
        assertEquals(2, frames.size());
        assertEquals(1, ((Number) frames.get(0).get("frameIndex")).intValue());

        // 3. analyze via PCM samples
        final Map<String, Object> pcmResp = unwrap(catalog.call(
                McpMotionSyncDomain.ANALYZE_HEADLESS,
                Map.of(
                        "operation",
                        McpMotionSyncDomain.OP_HEADLESS_ANALYZE,
                        "pcmSamples",
                        List.of(0.1, -0.2, 0.3),
                        "sampleRate",
                        44100,
                        "settingId",
                        "Default")));
        assertEquals(Boolean.TRUE, pcmResp.get("ok"));
        assertEquals(Boolean.TRUE, pcmResp.get("available"));

        // 4. validation rejects missing audio source
        final Map<String, Object> badResp = unwrap(catalog.call(
                McpMotionSyncDomain.ANALYZE_HEADLESS, Map.of("operation", McpMotionSyncDomain.OP_HEADLESS_ANALYZE)));
        assertEquals(Boolean.FALSE, badResp.get("ok"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void fileIoAndAuthorizedGrantsRunOffEdtAcrossApplyPresetsIoAndOwPreview() throws Exception {
        final var edt = new MockEdtScheduler();
        try {
            final var execution = new McpExecutionBridge(edt, Duration.ofSeconds(10));
            final var grants = new McpFileGrantDomainTest.Fixture();
            final var store = new AtomicReference<List<MotionSyncSettings.Setting>>(List.of());
            final var revision = new AtomicLong(1L);
            final var anyUserFileOnEdt = new AtomicBoolean(false);
            final var userFileReadOffEdt = new AtomicInteger();
            final var userFileWriteOffEdt = new AtomicInteger();
            final var hostCallOffEdt = new AtomicBoolean(false);
            final var stagedPaths = new ArrayList<Path>();
            final var written = new ByteArrayOutputStream();
            final byte[] wavPayload = "RIFF-test-wav-payload".getBytes(StandardCharsets.UTF_8);
            final byte[] jsonPayload =
                    "{\"Version\":1,\"Settings\":[{\"Id\":\"Granted\"}]}".getBytes(StandardCharsets.UTF_8);

            final UserFileAccessService userFiles = (UserFileAccessService) Proxy.newProxyInstance(
                    UserFileAccessService.class.getClassLoader(),
                    new Class<?>[] {UserFileAccessService.class},
                    (proxy, method, args) -> {
                        if (edt.isOnEdt()) {
                            anyUserFileOnEdt.set(true);
                        }
                        if ("readBytesBounded".equals(method.getName())) {
                            userFileReadOffEdt.incrementAndGet();
                            final int maxBytes = ((Number) args[1]).intValue();
                            final byte[] payload = maxBytes > 8 * 1024 * 1024 ? wavPayload : jsonPayload;
                            return CompletableFuture.completedFuture(
                                    new UserFileReadResult<>(Optional.of(payload), Optional.empty(), false));
                        }
                        if ("writeBytesAtomicBounded".equals(method.getName())) {
                            userFileWriteOffEdt.incrementAndGet();
                            final byte[] data = (byte[]) args[1];
                            written.reset();
                            written.write(data);
                            return CompletableFuture.completedFuture(new UserFileWriteResult(true, Optional.empty()));
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });

            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                        if (!edt.isOnEdt()) {
                            hostCallOffEdt.set(true);
                        }
                        if ("motionSyncSettings".equals(method.getName())) {
                            final var current = store.get();
                            return (MotionSyncSettings) () -> current;
                        }
                        if ("replaceMotionSyncSettings".equals(method.getName())) {
                            final var spec = (MotionSyncSettings.DocumentSpec) args[0];
                            store.set(spec.settings());
                            revision.incrementAndGet();
                            return (MotionSyncSettings) spec::settings;
                        }
                        if ("bakeMotionSync".equals(method.getName())) {
                            final var req = (MotionSyncSettings.BakeRequest) args[0];
                            assertTrue(Files.isRegularFile(req.audioFile()));
                            stagedPaths.add(req.audioFile());
                            return new MotionSyncSettings.BakeResult(
                                    req.settingId(),
                                    req.framesPerSecond(),
                                    req.startFrame(),
                                    2,
                                    0,
                                    Map.of(
                                            new ParameterId("ParamMouthOpenY"),
                                            List.of(new MotionSyncSettings.BakedKeyframe(0, 0.5f))));
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });

            final var fakeService = new FakeMotionSyncService(store, revision, true) {
                @Override
                public MotionSyncJsonExportResult exportMotionSyncJson() {
                    if (!edt.isOnEdt()) hostCallOffEdt.set(true);
                    return super.exportMotionSyncJson();
                }

                @Override
                public MotionSyncJsonImportResult importMotionSyncJson(final Path inputPath) {
                    if (!edt.isOnEdt()) hostCallOffEdt.set(true);
                    assertTrue(Files.isRegularFile(inputPath));
                    stagedPaths.add(inputPath);
                    return super.importMotionSyncJson(inputPath);
                }

                @Override
                public OwAudioPreviewState loadOwAudio(final Path audioFile) {
                    if (!edt.isOnEdt()) hostCallOffEdt.set(true);
                    assertTrue(Files.isRegularFile(audioFile));
                    stagedPaths.add(audioFile);
                    return super.loadOwAudio(audioFile);
                }
            };

            final var domain = new McpMotionSyncDomain(
                    userFiles,
                    grants.domain,
                    execution,
                    () -> {
                        if (!edt.isOnEdt()) hostCallOffEdt.set(true);
                        return context(model, revision.get());
                    },
                    () -> fakeService);
            final McpToolCatalog catalog = domain.tools();

            final Map<String, Object> state1 = (Map<String, Object>)
                    unwrap(catalog.call(McpMotionSyncDomain.READ, Map.of())).get("state");

            // 1. apply(bake)
            final String bakeGrant = issueGrant(grants, "bake-wav", UserFileMode.READ, List.of("wav"));
            final Map<String, Object> bakeResp = unwrap(McpRequestRegistry.inSession(
                    grants.session,
                    () -> catalog.call(
                            McpMotionSyncDomain.APPLY,
                            Map.of(
                                    "expectedState",
                                    state1,
                                    "operation",
                                    McpMotionSyncDomain.OP_BAKE,
                                    "settingId",
                                    "Default",
                                    "audioGrantId",
                                    bakeGrant))));
            assertEquals(Boolean.TRUE, bakeResp.get("ok"));

            // 2. presets(export_xml)
            final String xmlGrant = issueGrant(grants, "presets-xml", UserFileMode.WRITE, List.of("xml"));
            final Map<String, Object> xmlResp = unwrap(McpRequestRegistry.inSession(
                    grants.session,
                    () -> catalog.call(
                            McpMotionSyncDomain.PRESETS,
                            Map.of(
                                    "operation",
                                    McpMotionSyncDomain.OP_PRESETS_EXPORT_XML,
                                    "outputGrantId",
                                    xmlGrant))));
            assertEquals(Boolean.TRUE, xmlResp.get("ok"));

            // 3. presets(export_json)
            final String presetJsonGrant = issueGrant(grants, "presets-json", UserFileMode.WRITE, List.of("json"));
            final Map<String, Object> presetJsonResp = unwrap(McpRequestRegistry.inSession(
                    grants.session,
                    () -> catalog.call(
                            McpMotionSyncDomain.PRESETS,
                            Map.of(
                                    "operation",
                                    McpMotionSyncDomain.OP_PRESETS_EXPORT_JSON,
                                    "settings",
                                    List.of(),
                                    "outputGrantId",
                                    presetJsonGrant))));
            assertEquals(Boolean.TRUE, presetJsonResp.get("ok"));

            // 4. io(export_json)
            final String ioExportGrant = issueGrant(grants, "io-export", UserFileMode.WRITE, List.of("json"));
            final Map<String, Object> ioExportResp = unwrap(McpRequestRegistry.inSession(
                    grants.session,
                    () -> catalog.call(
                            McpMotionSyncDomain.IO,
                            Map.of(
                                    "operation",
                                    McpMotionSyncDomain.OP_IO_EXPORT_JSON,
                                    "outputGrantId",
                                    ioExportGrant))));
            assertEquals(Boolean.TRUE, ioExportResp.get("ok"));

            // 5. io(import_json)
            final String ioImportGrant = issueGrant(grants, "io-import", UserFileMode.READ, List.of("json"));
            final Map<String, Object> ioImportResp = unwrap(McpRequestRegistry.inSession(
                    grants.session,
                    () -> catalog.call(
                            McpMotionSyncDomain.IO,
                            Map.of(
                                    "operation",
                                    McpMotionSyncDomain.OP_IO_IMPORT_JSON,
                                    "expectedState",
                                    state1,
                                    "inputGrantId",
                                    ioImportGrant))));
            assertEquals(Boolean.TRUE, ioImportResp.get("ok"));

            // 6. ow_preview(load_audio)
            final String owWavGrant = issueGrant(grants, "ow-wav", UserFileMode.READ, List.of("wav"));
            final Map<String, Object> owLoadResp = unwrap(McpRequestRegistry.inSession(
                    grants.session,
                    () -> catalog.call(
                            McpMotionSyncDomain.OW_PREVIEW,
                            Map.of("operation", McpMotionSyncDomain.OP_OW_LOAD_AUDIO, "audioGrantId", owWavGrant))));
            assertEquals(Boolean.TRUE, owLoadResp.get("ok"));

            assertFalse(anyUserFileOnEdt.get(), "UserFileAccessService must never be called on the EDT");
            assertFalse(hostCallOffEdt.get(), "Host model/service calls must execute on the EDT");
            assertEquals(3, userFileReadOffEdt.get());
            assertEquals(3, userFileWriteOffEdt.get());
            assertEquals(3, stagedPaths.size());
            for (final Path staged : stagedPaths) {
                assertFalse(Files.exists(staged), "Temp file must be deleted after call: " + staged);
            }
        } finally {
            edt.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void staleStateCleansUpStagedTempFilesForBakeAndIoImport() throws Exception {
        final var edt = new MockEdtScheduler();
        try {
            final var execution = new McpExecutionBridge(edt, Duration.ofSeconds(10));
            final var grants = new McpFileGrantDomainTest.Fixture();
            final var store = new AtomicReference<List<MotionSyncSettings.Setting>>(List.of());
            final var revision = new AtomicLong(1L);
            final var fakeService = new FakeMotionSyncService(store, revision, true);
            final var bakeInvoked = new AtomicBoolean(false);
            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                        if ("motionSyncSettings".equals(method.getName())) {
                            final var current = store.get();
                            return (MotionSyncSettings) () -> current;
                        }
                        if ("bakeMotionSync".equals(method.getName())) {
                            bakeInvoked.set(true);
                            throw new AssertionError("bakeMotionSync must not run on stale state");
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            final var userFiles = fakeUserFiles(
                    new ByteArrayOutputStream(), "{\"Version\":1,\"Settings\":[]}".getBytes(StandardCharsets.UTF_8));
            final var domain = new McpMotionSyncDomain(
                    userFiles, grants.domain, execution, () -> context(model, revision.get()), () -> fakeService);
            final McpToolCatalog catalog = domain.tools();

            final Map<String, Object> staleState = (Map<String, Object>)
                    unwrap(catalog.call(McpMotionSyncDomain.READ, Map.of())).get("state");
            revision.incrementAndGet(); // advance state so staleState is now stale

            final Path tmpDir = Path.of(System.getProperty("java.io.tmpdir"));
            final Set<Path> beforeWav = listMatchingTempFiles(tmpDir, "turboism-motionsync-", ".wav");
            final String wavGrant = issueGrant(grants, "stale-wav", UserFileMode.READ, List.of("wav"));
            final Map<String, Object> staleBake = unwrap(McpRequestRegistry.inSession(
                    grants.session,
                    () -> catalog.call(
                            McpMotionSyncDomain.APPLY,
                            Map.of(
                                    "expectedState",
                                    staleState,
                                    "operation",
                                    McpMotionSyncDomain.OP_BAKE,
                                    "settingId",
                                    "Default",
                                    "audioGrantId",
                                    wavGrant))));
            assertEquals(Boolean.FALSE, staleBake.get("ok"));
            assertEquals("STALE_STATE", staleBake.get("error"));
            assertFalse(bakeInvoked.get());
            assertEquals(beforeWav, listMatchingTempFiles(tmpDir, "turboism-motionsync-", ".wav"));

            final Set<Path> beforeJson =
                    listMatchingTempFiles(tmpDir, "turboism-motionsync-import-", ".motionsync3.json");
            final String jsonGrant = issueGrant(grants, "stale-json", UserFileMode.READ, List.of("json"));
            final Map<String, Object> staleImport = unwrap(McpRequestRegistry.inSession(
                    grants.session,
                    () -> catalog.call(
                            McpMotionSyncDomain.IO,
                            Map.of(
                                    "operation",
                                    McpMotionSyncDomain.OP_IO_IMPORT_JSON,
                                    "expectedState",
                                    staleState,
                                    "inputGrantId",
                                    jsonGrant))));
            assertEquals(Boolean.FALSE, staleImport.get("ok"));
            assertEquals("STALE_STATE", staleImport.get("error"));
            assertEquals(0, fakeService.importBytesCalls.get());
            assertEquals(beforeJson, listMatchingTempFiles(tmpDir, "turboism-motionsync-import-", ".motionsync3.json"));
        } finally {
            edt.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void inProcessTransactionStepsRunOnEdtWithoutDeadlock() throws Exception {
        final var edt = new MockEdtScheduler();
        try {
            final var execution = new McpExecutionBridge(edt, Duration.ofSeconds(5));
            final var grants = new McpFileGrantDomainTest.Fixture();
            final var store = new AtomicReference<List<MotionSyncSettings.Setting>>(List.of());
            final var revision = new AtomicLong(1L);
            final var fakeService = new FakeMotionSyncService(store, revision, true);
            final var model = modelBackedBy(store, revision, null);
            final var domain = new McpMotionSyncDomain(
                    NOOP_FILES, grants.domain, execution, () -> context(model, revision.get()), () -> fakeService);
            final McpToolCatalog catalog = domain.tools();

            // Simulate McpTransactionDomain invoking callRaw() sequentially on the single-threaded EDT.
            // Any re-entrant execution.ui(...) call here would deadlock the single-threaded mock EDT.
            final Future<Void> txFuture = edt.executor.submit(() -> {
                final Map<String, Object> read1 = unwrap(catalog.callRaw(McpMotionSyncDomain.READ, Map.of()));
                assertEquals(Boolean.TRUE, read1.get("ok"));
                final Map<String, Object> state1 = (Map<String, Object>) read1.get("state");

                final Map<String, Object> replaceResp = unwrap(catalog.callRaw(
                        McpMotionSyncDomain.APPLY,
                        Map.of(
                                "expectedState",
                                state1,
                                "operation",
                                McpMotionSyncDomain.OP_REPLACE,
                                "settings",
                                List.of())));
                assertEquals(Boolean.TRUE, replaceResp.get("ok"));
                final Map<String, Object> state2 = (Map<String, Object>) replaceResp.get("state");

                final Map<String, Object> importResp = unwrap(catalog.callRaw(
                        McpMotionSyncDomain.IO,
                        Map.of(
                                "operation",
                                McpMotionSyncDomain.OP_IO_IMPORT_JSON,
                                "expectedState",
                                state2,
                                "json",
                                "{\"Version\":1,\"Settings\":[]}")));
                assertEquals(Boolean.TRUE, importResp.get("ok"));
                return null;
            });
            txFuture.get(5, TimeUnit.SECONDS);
            assertEquals(1, fakeService.importBytesCalls.get());
        } finally {
            edt.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void largePayloadBenchmarkConfirmsZeroEdtBlockingForFileIo() throws Exception {
        final var edt = new MockEdtScheduler();
        try {
            final var execution = new McpExecutionBridge(edt, Duration.ofSeconds(15));
            final var grants = new McpFileGrantDomainTest.Fixture();
            final var store = new AtomicReference<List<MotionSyncSettings.Setting>>(List.of());
            final var revision = new AtomicLong(1L);
            final byte[] wav16MiB = new byte[16 * 1024 * 1024];
            Arrays.fill(wav16MiB, (byte) 0x55);
            final byte[] json8MiB = new byte[8 * 1024 * 1024];
            Arrays.fill(json8MiB, (byte) ' ');
            final byte[] jsonPrefix = "{\"Version\":1,\"Settings\":[]}".getBytes(StandardCharsets.UTF_8);
            System.arraycopy(jsonPrefix, 0, json8MiB, 0, jsonPrefix.length);

            final var edtFileIoNanos = new AtomicLong();
            final var workerFileIoNanos = new AtomicLong();
            final UserFileAccessService userFiles = (UserFileAccessService) Proxy.newProxyInstance(
                    UserFileAccessService.class.getClassLoader(),
                    new Class<?>[] {UserFileAccessService.class},
                    (proxy, method, args) -> {
                        final long start = System.nanoTime();
                        final boolean onEdt = edt.isOnEdt();
                        if ("readBytesBounded".equals(method.getName())) {
                            final int maxBytes = ((Number) args[1]).intValue();
                            final byte[] payload = maxBytes > 8 * 1024 * 1024 ? wav16MiB : json8MiB;
                            final long elapsed = System.nanoTime() - start;
                            (onEdt ? edtFileIoNanos : workerFileIoNanos).addAndGet(elapsed);
                            return CompletableFuture.completedFuture(
                                    new UserFileReadResult<>(Optional.of(payload), Optional.empty(), false));
                        }
                        if ("writeBytesAtomicBounded".equals(method.getName())) {
                            final long elapsed = System.nanoTime() - start;
                            (onEdt ? edtFileIoNanos : workerFileIoNanos).addAndGet(elapsed);
                            return CompletableFuture.completedFuture(new UserFileWriteResult(true, Optional.empty()));
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });

            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                        if ("motionSyncSettings".equals(method.getName())) {
                            final var current = store.get();
                            return (MotionSyncSettings) () -> current;
                        }
                        if ("bakeMotionSync".equals(method.getName())) {
                            final var req = (MotionSyncSettings.BakeRequest) args[0];
                            assertEquals(wav16MiB.length, Files.size(req.audioFile()));
                            return new MotionSyncSettings.BakeResult(
                                    req.settingId(), req.framesPerSecond(), req.startFrame(), 1, 0, Map.of());
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });

            final String largeJsonString = new String(json8MiB, StandardCharsets.UTF_8);
            final var fakeService = new FakeMotionSyncService(store, revision, true) {
                @Override
                public byte[] exportPresetsXml() {
                    return json8MiB;
                }

                @Override
                public MotionSyncJsonExportResult exportPresetsJson(final List<MotionSyncSettings.Setting> settings) {
                    return new MotionSyncJsonExportResult(true, settings.size(), largeJsonString);
                }

                @Override
                public MotionSyncJsonExportResult exportMotionSyncJson() {
                    return new MotionSyncJsonExportResult(true, 1, largeJsonString);
                }
            };

            final var domain = new McpMotionSyncDomain(
                    userFiles, grants.domain, execution, () -> context(model, revision.get()), () -> fakeService);
            final McpToolCatalog catalog = domain.tools();

            final Map<String, Object> state1 = (Map<String, Object>)
                    unwrap(catalog.call(McpMotionSyncDomain.READ, Map.of())).get("state");

            final String bakeGrant = issueGrant(grants, "bench-wav", UserFileMode.READ, List.of("wav"));
            assertEquals(
                    Boolean.TRUE,
                    unwrap(McpRequestRegistry.inSession(
                                    grants.session,
                                    () -> catalog.call(
                                            McpMotionSyncDomain.APPLY,
                                            Map.of(
                                                    "expectedState",
                                                    state1,
                                                    "operation",
                                                    McpMotionSyncDomain.OP_BAKE,
                                                    "settingId",
                                                    "Default",
                                                    "audioGrantId",
                                                    bakeGrant))))
                            .get("ok"));

            final String owGrant = issueGrant(grants, "bench-ow-wav", UserFileMode.READ, List.of("wav"));
            assertEquals(
                    Boolean.TRUE,
                    unwrap(McpRequestRegistry.inSession(
                                    grants.session,
                                    () -> catalog.call(
                                            McpMotionSyncDomain.OW_PREVIEW,
                                            Map.of(
                                                    "operation",
                                                    McpMotionSyncDomain.OP_OW_LOAD_AUDIO,
                                                    "audioGrantId",
                                                    owGrant))))
                            .get("ok"));

            final String xmlGrant = issueGrant(grants, "bench-xml", UserFileMode.WRITE, List.of("xml"));
            assertEquals(
                    Boolean.TRUE,
                    unwrap(McpRequestRegistry.inSession(
                                    grants.session,
                                    () -> catalog.call(
                                            McpMotionSyncDomain.PRESETS,
                                            Map.of(
                                                    "operation",
                                                    McpMotionSyncDomain.OP_PRESETS_EXPORT_XML,
                                                    "outputGrantId",
                                                    xmlGrant))))
                            .get("ok"));

            final String ioExportGrant = issueGrant(grants, "bench-io-exp", UserFileMode.WRITE, List.of("json"));
            assertEquals(
                    Boolean.TRUE,
                    unwrap(McpRequestRegistry.inSession(
                                    grants.session,
                                    () -> catalog.call(
                                            McpMotionSyncDomain.IO,
                                            Map.of(
                                                    "operation",
                                                    McpMotionSyncDomain.OP_IO_EXPORT_JSON,
                                                    "outputGrantId",
                                                    ioExportGrant))))
                            .get("ok"));

            final String ioImportGrant = issueGrant(grants, "bench-io-imp", UserFileMode.READ, List.of("json"));
            assertEquals(
                    Boolean.TRUE,
                    unwrap(McpRequestRegistry.inSession(
                                    grants.session,
                                    () -> catalog.call(
                                            McpMotionSyncDomain.IO,
                                            Map.of(
                                                    "operation",
                                                    McpMotionSyncDomain.OP_IO_IMPORT_JSON,
                                                    "expectedState",
                                                    state1,
                                                    "inputGrantId",
                                                    ioImportGrant))))
                            .get("ok"));

            assertEquals(0L, edtFileIoNanos.get(), "EDT must spend 0 ns in userFiles I/O");
            assertTrue(workerFileIoNanos.get() > 0L, "Worker thread must execute userFiles I/O");
        } finally {
            edt.close();
        }
    }

    private static Set<Path> listMatchingTempFiles(final Path dir, final String prefix, final String suffix)
            throws IOException {
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.filter(p -> {
                        final String name = p.getFileName().toString();
                        return name.startsWith(prefix) && name.endsWith(suffix);
                    })
                    .collect(java.util.stream.Collectors.toSet());
        }
    }

    private static final class MockEdtScheduler implements UiScheduler, AutoCloseable {
        final ExecutorService executor;
        private volatile Thread edtThread;

        MockEdtScheduler() {
            this.executor = Executors.newSingleThreadExecutor(r -> {
                final Thread t = new Thread(r, "mock-motion-sync-edt");
                t.setDaemon(true);
                this.edtThread = t;
                return t;
            });
        }

        boolean isOnEdt() {
            return Thread.currentThread() == edtThread;
        }

        @Override
        public Registration runOnUiThread(final Runnable task) {
            final Future<?> future = executor.submit(task);
            return () -> future.cancel(false);
        }

        @Override
        public Registration runOnUiThreadLater(final Runnable task, final Duration delay) {
            throw new UnsupportedOperationException("runOnUiThreadLater not used");
        }

        @Override
        public void close() {
            executor.shutdownNow();
        }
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

    private static class FakeMotionSyncService implements MotionSyncService {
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

        @Override
        public HeadlessEngineInfo headlessEngineInfo() {
            return new HeadlessEngineInfo(
                    true,
                    "CRI LipSync",
                    "CRI",
                    Optional.of(new EngineVersion(1, 3, 2, 10302, "1.3.2")),
                    true,
                    "Headless native CRI engine ready.");
        }

        @Override
        public HeadlessAnalysisResult analyzeAudioHeadless(final HeadlessAnalysisRequest request) {
            return new HeadlessAnalysisResult(
                    true,
                    Optional.of(new EngineVersion(1, 3, 2, 10302, "1.3.2")),
                    44100,
                    32,
                    request.framesPerSecond(),
                    10,
                    request.startFrame(),
                    request.frameStep(),
                    List.of("ParamMouthOpenY"),
                    List.of(
                            new AnalyzedFrame(request.startFrame(), Map.of("ParamMouthOpenY", 0.5f)),
                            new AnalyzedFrame(
                                    request.startFrame() + request.frameStep(), Map.of("ParamMouthOpenY", 0.8f))),
                    "Analyzed.");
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
