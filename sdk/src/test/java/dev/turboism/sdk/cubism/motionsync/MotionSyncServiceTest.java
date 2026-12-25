package dev.turboism.sdk.cubism.motionsync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.CreatePresetRequest;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.DeletePresetsResult;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.MotionSyncJsonExportResult;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAnalyzedFrameSample;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAnalyzedResult;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAudioControlAction;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAudioControlRequest;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.OwAudioPreviewState;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.PresetCatalog;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.PresetEntry;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
}
