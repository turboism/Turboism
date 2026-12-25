package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class AnimationSceneTrackContractTest {

    @Test
    void sceneTrackSettingsValidateInputs() {
        final var size = new AnimationSceneTrackSettings.SceneSize(1920, 1080);
        assertEquals(1920, size.width());
        assertEquals(1080, size.height());
        assertThrows(IllegalArgumentException.class, () -> new AnimationSceneTrackSettings.SceneSize(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> new AnimationSceneTrackSettings.SceneSize(0, -1));

        final var settings = new AnimationSceneTrackSettings(
                true, true, 10, 109, 100, 0.0, 100.0, size, Optional.of("sceneFrameNo"));
        assertTrue(settings.workAreaReferenced());
        assertTrue(settings.timeRemapped());
        assertEquals(10, settings.resourceSceneStartFrame());
        assertEquals(109, settings.resourceSceneEndFrame());
        assertEquals(100, settings.resourceSceneDuration());
        assertEquals(0.0, settings.timeRemapRangeMin());
        assertEquals(100.0, settings.timeRemapRangeMax());
        assertEquals(size, settings.resourceSceneSize());
        assertEquals(Optional.of("sceneFrameNo"), settings.timeRemapAttributeId());

        assertThrows(
                NullPointerException.class,
                () -> new AnimationSceneTrackSettings(false, false, 0, 0, 0, 0.0, 0.0, null, Optional.empty()));
        assertThrows(
                NullPointerException.class,
                () -> new AnimationSceneTrackSettings(false, false, 0, 0, 0, 0.0, 0.0, size, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationSceneTrackSettings(false, false, 0, 0, -1, 0.0, 0.0, size, Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationSceneTrackSettings(false, false, 0, 0, 0, Double.NaN, 0.0, size, Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationSceneTrackSettings(
                        false, false, 0, 0, 0, 0.0, Double.POSITIVE_INFINITY, size, Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationSceneTrackSettings(false, false, 0, 0, 0, 0.0, 0.0, size, Optional.of(" ")));
    }

    @Test
    void sceneTrackWritesFallBackToUnsupportedWithoutHostEvidence() {
        final AnimationTrack track = stubTrack();
        assertTrue(track.sceneTrackSettings().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> track.setWorkAreaReferenced(true));
        assertThrows(UnsupportedOperationException.class, () -> track.setTimeRemapped(true));
    }

    @Test
    void sceneReferenceResetsEffectsByDefaultAndKeepsThemWhenDisabled() {
        final AnimationTrackAssetBinding.SceneReference legacy = AnimationTrackAssetBinding.ofScene("scene-guid-2");
        assertTrue(legacy.resetEffects());
        assertEquals("scene-guid-2", legacy.sceneGuid());

        final AnimationTrackAssetBinding.SceneReference preserving =
                AnimationTrackAssetBinding.ofScene("scene-guid-2", false);
        assertFalse(preserving.resetEffects());
        assertEquals("scene-guid-2", preserving.sceneGuid());

        assertFalse(new AnimationTrackAssetBinding.SceneReference("scene-guid-2", false).resetEffects());
        assertThrows(IllegalArgumentException.class, () -> AnimationTrackAssetBinding.ofScene("  "));
        assertThrows(IllegalArgumentException.class, () -> new AnimationTrackAssetBinding.SceneReference(null, true));
    }

    private static AnimationTrack stubTrack() {
        return new AnimationTrack() {
            @Override
            public String guid() {
                return "track-guid";
            }

            @Override
            public String name() {
                return "Scene Ref";
            }

            @Override
            public AnimationTrackKind kind() {
                return AnimationTrackKind.SCENE;
            }

            @Override
            public int startFrame() {
                return 0;
            }

            @Override
            public int durationFrames() {
                return 120;
            }

            @Override
            public List<Integer> keyframeFrames() {
                return List.of();
            }

            @Override
            public boolean visible() {
                return true;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public boolean muted() {
                return false;
            }

            @Override
            public boolean repeat() {
                return false;
            }

            @Override
            public List<AnimationTrack> children() {
                return List.of();
            }

            @Override
            public List<AnimationAttribute> attributes() {
                return List.of();
            }

            @Override
            public Optional<String> linkedModelGuid() {
                return Optional.empty();
            }

            @Override
            public Optional<String> linkedSceneGuid() {
                return Optional.of("scene-guid-2");
            }

            @Override
            public Map<Integer, String> userDataEvents() {
                return Map.of();
            }
        };
    }
}
