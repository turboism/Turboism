package dev.turboism.sdk.cubism.motionsync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.AnalyzedFrame;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.CreatePresetRequest;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.DeletePresetsResult;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.EngineVersion;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.HeadlessAnalysisRequest;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.HeadlessAnalysisResult;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.HeadlessEngineInfo;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.MotionSyncJsonExportResult;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAnalyzedFrameSample;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAnalyzedResult;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAudioControlAction;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAudioControlRequest;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAudioPreviewState;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.PcmAudioBuffer;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.PresetCatalog;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.PresetEntry;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;

final class MotionSyncServiceTest {

    @Test
    void unavailableSentinelFailsClosed() {
        final MotionSyncService service = MotionSyncService.unavailable();
        final PresetCatalog catalog = service.listPresets();
        assertFalse(catalog.available());
        assertFalse(catalog.hasCustomizedPresets());
        assertTrue(catalog.presets().isEmpty());
        assertTrue(service.preset("Default").isEmpty());
        assertFalse(service.exportMotionSyncJson().available());
        assertFalse(service.exportPresetsJson(List.of()).available());
        assertFalse(service.owAudioState().available());
        assertFalse(service.owAudioState().viewerOpen());
        assertFalse(service.owAudioState().analyzedResultSupported());
        assertTrue(service.owAnalyzedResult().isEmpty());
        assertFalse(service.headlessEngineInfo().available());
        assertFalse(service.headlessEngineInfo().engineLoaded());

        assertThrows(
                UnsupportedOperationException.class,
                () -> service.createPreset(new CreatePresetRequest("user_1", "Custom", Optional.empty())));
        assertThrows(UnsupportedOperationException.class, () -> service.renamePreset("user_1", "Renamed"));
        assertThrows(UnsupportedOperationException.class, () -> service.deletePresets(List.of("user_1")));
        assertThrows(UnsupportedOperationException.class, service::exportPresetsXml);
        assertThrows(UnsupportedOperationException.class, service::savePresets);
        assertThrows(UnsupportedOperationException.class, service::resetPresets);
        assertThrows(UnsupportedOperationException.class, () -> service.exportMotionSyncJson(Path.of("/tmp/out.json")));
        assertThrows(
                UnsupportedOperationException.class,
                () -> service.importMotionSyncJson("{}".getBytes(StandardCharsets.UTF_8)));
        assertThrows(UnsupportedOperationException.class, () -> service.loadOwAudio(Path.of("/tmp/test.wav")));
        assertThrows(
                UnsupportedOperationException.class,
                () -> service.controlOwAudio(new OwAudioControlRequest(OwAudioControlAction.STOP, null, null)));

        final HeadlessAnalysisRequest request =
                HeadlessAnalysisRequest.forWavPath(Path.of("/tmp/test.wav"), null, 30.0);
        assertThrows(UnsupportedOperationException.class, () -> service.analyzeAudioHeadless(request));
        final CompletionException asyncFailure = assertThrows(
                CompletionException.class,
                () -> service.analyzeAudioHeadlessAsync(request)
                        .toCompletableFuture()
                        .join());
        assertTrue(asyncFailure.getCause() instanceof UnsupportedOperationException);
    }

    @Test
    void recordValidationAndAnnotationsEnforceContracts() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new PresetEntry(" ", "Name", "", false, Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new CreatePresetRequest(" ", "Name", Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new CreatePresetRequest("id", " ", Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new MotionSyncJsonExportResult(true, -1, ""));
        assertThrows(IllegalArgumentException.class, () -> new OwAudioControlRequest(null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new OwAudioControlRequest(null, null, " "));
        assertThrows(IllegalArgumentException.class, () -> new OwAnalyzedFrameSample(-1, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new OwAnalyzedResult(-1, true, List.of(), List.of()));

        final DeletePresetsResult deleted = new DeletePresetsResult(List.of("u1"), List.of("d1"));
        assertEquals(List.of("u1"), deleted.deletedIds());
        assertEquals(List.of("d1"), deleted.skippedDefaultIds());

        final OwAudioPreviewState closed = OwAudioPreviewState.closed(true, false, "Requires 5.2.00+");
        assertTrue(closed.available());
        assertFalse(closed.viewerOpen());
        assertFalse(closed.analyzedResultSupported());
        assertEquals("Requires 5.2.00+", closed.capabilityNote());

        final Method analyzedMethod = MotionSyncService.class.getMethod("owAnalyzedResult");
        final CubismEditor annotation = analyzedMethod.getAnnotation(CubismEditor.class);
        assertNotNull(annotation);
        assertEquals("5.2.00", annotation.from());
    }

    @Test
    void headlessRecordsValidationAndAnnotationsEnforceContracts() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new EngineVersion(-1, 0, 0, 0, "0.0.0"));
        final EngineVersion version = new EngineVersion(1, 2, 3, 10203, "");
        assertEquals("1.2.3", version.displayString());

        final HeadlessEngineInfo unavailableInfo = HeadlessEngineInfo.unavailable("Missing JAR");
        assertFalse(unavailableInfo.available());
        assertEquals("Missing JAR", unavailableInfo.capabilityNote());

        assertThrows(IllegalArgumentException.class, () -> new PcmAudioBuffer(new float[0], 44100));
        assertThrows(IllegalArgumentException.class, () -> new PcmAudioBuffer(new float[] {0.1f}, 8000));
        assertThrows(IllegalArgumentException.class, () -> new PcmAudioBuffer(new float[] {0.1f}, 192000));
        final float[] raw = new float[] {0.25f, -0.5f};
        final PcmAudioBuffer pcm = new PcmAudioBuffer(raw, 44100);
        raw[0] = 0.99f;
        assertEquals(0.25f, pcm.samples()[0]);
        assertEquals(2, pcm.sampleCount());
        assertEquals(new PcmAudioBuffer(new float[] {0.25f, -0.5f}, 44100), pcm);

        assertThrows(
                IllegalArgumentException.class,
                () -> new HeadlessAnalysisRequest(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        30.0,
                        0,
                        Optional.empty(),
                        1,
                        0.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HeadlessAnalysisRequest(
                        Optional.of(Path.of("/tmp/a.wav")),
                        Optional.empty(),
                        Optional.of(pcm),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        30.0,
                        0,
                        Optional.empty(),
                        1,
                        0.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HeadlessAnalysisRequest(
                        Optional.of(Path.of("/tmp/a.wav")),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(" "),
                        Optional.empty(),
                        Optional.empty(),
                        30.0,
                        0,
                        Optional.empty(),
                        1,
                        0.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HeadlessAnalysisRequest(
                        Optional.of(Path.of("/tmp/a.wav")),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        0.0,
                        0,
                        Optional.empty(),
                        1,
                        0.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HeadlessAnalysisRequest(
                        Optional.of(Path.of("/tmp/a.wav")),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        30.0,
                        5,
                        Optional.of(4),
                        1,
                        0.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HeadlessAnalysisRequest(
                        Optional.of(Path.of("/tmp/a.wav")),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        30.0,
                        0,
                        Optional.empty(),
                        0,
                        0.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HeadlessAnalysisRequest(
                        Optional.of(Path.of("/tmp/a.wav")),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        30.0,
                        0,
                        Optional.empty(),
                        1,
                        1.5f));

        final MotionSyncSettings.Mapping mapping = new MotionSyncSettings.Mapping(
                MotionSyncSettings.SyncType.CRI, MotionSyncSettings.UseCaseType.MOUTH, List.of(), List.of(), Map.of());
        final HeadlessAnalysisRequest pcmReq = HeadlessAnalysisRequest.forPcmAudio(pcm, mapping, 60.0);
        assertEquals(60.0, pcmReq.framesPerSecond());
        assertEquals(1, pcmReq.frameStep());

        assertThrows(IllegalArgumentException.class, () -> new AnalyzedFrame(-1, Map.of()));
        final AnalyzedFrame frame = new AnalyzedFrame(0, Map.of("ParamMouthOpenY", 0.75f));
        assertEquals(0.75f, frame.parameterValues().get("ParamMouthOpenY"));

        final HeadlessAnalysisResult unavailableRes = HeadlessAnalysisResult.unavailable("Unavailable");
        assertFalse(unavailableRes.available());
        assertEquals("Unavailable", unavailableRes.capabilityNote());

        for (final Method method : List.of(
                MotionSyncService.class.getMethod("headlessEngineInfo"),
                MotionSyncService.class.getMethod("analyzeAudioHeadless", HeadlessAnalysisRequest.class),
                MotionSyncService.class.getMethod("analyzeAudioHeadlessAsync", HeadlessAnalysisRequest.class))) {
            final CubismEditor annotation = method.getAnnotation(CubismEditor.class);
            assertNotNull(annotation, method.getName());
            assertEquals("5.0.00", annotation.from(), method.getName());
        }
    }
}
