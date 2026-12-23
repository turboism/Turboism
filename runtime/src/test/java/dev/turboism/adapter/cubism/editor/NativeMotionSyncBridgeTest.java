package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class NativeMotionSyncBridgeTest {

    @Test
    void replaceFailsClosedWithoutAuthoringRuntime() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeMotionSyncBridge.replace(
                        null,
                        (id, m) -> {},
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        new MotionSyncSettings.DocumentSpec(List.of())));
    }

    @Test
    void bakeRejectsMissingAudioFileBeforeDispatch() {
        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                Path.of("/nonexistent/turboism-test-audio.wav"),
                30.0,
                0,
                MotionSyncSettings.BakeOptions.defaults(),
                Optional.empty());
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeMotionSyncBridge.bake(
                        null, (id, m) -> {}, "model-1", new Object(), new Object(), null, request));
    }

    @Test
    void animationBakingBridgeTracksMotionSyncSessionLifecycle() {
        assertFalse(AnimationBakingBridge.isBakingActive());
        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession("motionsync-test", AnimationBakingBridge.BakeKind.MOTION_SYNC);
        try {
            assertTrue(AnimationBakingBridge.isBakingActive());
            assertEquals(AnimationBakingBridge.BakeKind.MOTION_SYNC, token.kind());
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }
        assertFalse(AnimationBakingBridge.isBakingActive());
    }

    @Test
    void documentSpecAndMappingItemsPreserveOrderAndValidate() {
        final ParameterId mouth = new ParameterId("ParamMouthOpenY");
        final var setting = new MotionSyncSettings.Setting(
                "Default",
                "Mouth",
                true,
                new MotionSyncSettings.PostProcessing(50f, 2, 44100f),
                new MotionSyncSettings.Mapping(
                        MotionSyncSettings.SyncType.CRI,
                        MotionSyncSettings.UseCaseType.MOUTH,
                        List.of(new MotionSyncSettings.CubismParameter(mouth, "Mouth", 0f, 1f, 0.5f, 1)),
                        List.of(new MotionSyncSettings.AudioParameter(
                                "MouthOpen", "Mouth Open", Optional.empty(), Optional.empty(), 1f, true)),
                        Map.of(
                                "MouthOpen",
                                new MotionSyncSettings.MappingItem(
                                        "MouthOpen",
                                        MotionSyncSettings.MappingType.INFLUENCY,
                                        Map.of(
                                                mouth,
                                                new MotionSyncSettings.InfluencyDetail("MouthOpen", 1f, 1f, false))))));
        final var doc = new MotionSyncSettings.DocumentSpec(List.of(setting));
        assertEquals(1, doc.settings().size());
        assertEquals("Default", doc.settings().get(0).id());
    }
}
