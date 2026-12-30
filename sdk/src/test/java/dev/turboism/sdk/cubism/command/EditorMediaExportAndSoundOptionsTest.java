package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class EditorMediaExportAndSoundOptionsTest {

    @Test
    void videoExportOptionsValidateAndMatchOnlyVideoCommand() {
        final EditorVideoExportOptions options = new EditorVideoExportOptions(
                1920, 1080, 30.0, 0, 120, false, 90, true, EditorVideoExportOptions.VideoFormat.MP4);
        assertTrue(options.supports(EditorFileCommand.EXPORT_VIDEO));
        assertFalse(options.supports(EditorFileCommand.EXPORT_ANIMATED_GIF));
        assertFalse(options.supports(EditorFileCommand.EXPORT_PNG_SEQUENCE));
        assertEquals(1920, options.width());
        assertEquals(1080, options.height());
        assertEquals(30.0, options.fps());
        assertEquals(0, options.startFrame());
        assertEquals(120, options.endFrame());
        assertEquals(EditorVideoExportOptions.VideoFormat.MP4, options.format());
        assertFalse(options.applyPhysicsAndMotionSync());
        assertFalse(EditorVideoExportOptions.defaults().applyPhysicsAndMotionSync());
        assertTrue(EditorVideoExportOptions.defaults().supports(EditorFileCommand.EXPORT_VIDEO));

        final EditorVideoExportOptions withPhysics = new EditorVideoExportOptions(
                1920, 1080, 30.0, 0, 120, false, 90, true, EditorVideoExportOptions.VideoFormat.MP4, true);
        assertTrue(withPhysics.applyPhysicsAndMotionSync());

        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorVideoExportOptions(
                        -1, 1080, 30.0, 0, 0, false, 90, true, EditorVideoExportOptions.VideoFormat.MP4));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorVideoExportOptions(
                        1920, 1080, Double.NaN, 0, 0, false, 90, true, EditorVideoExportOptions.VideoFormat.MP4));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorVideoExportOptions(
                        1920, 1080, 30.0, 50, 10, false, 90, true, EditorVideoExportOptions.VideoFormat.MP4));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorVideoExportOptions(
                        1920, 1080, 30.0, 0, 0, false, 0, true, EditorVideoExportOptions.VideoFormat.MP4));
    }

    @Test
    void animatedGifExportOptionsValidateAndMatchOnlyGifCommand() {
        final EditorAnimatedGifExportOptions legacy =
                new EditorAnimatedGifExportOptions(640, 480, 24.0, 0, 60, true, true, 85);
        assertTrue(legacy.supports(EditorFileCommand.EXPORT_ANIMATED_GIF));
        assertFalse(legacy.supports(EditorFileCommand.EXPORT_VIDEO));
        assertEquals(640, legacy.width());
        assertEquals(480, legacy.height());
        assertTrue(legacy.loop());
        assertTrue(legacy.transparentBackground());
        assertEquals(85, legacy.quality());
        assertEquals(218, legacy.colorCount());
        assertFalse(legacy.dither());
        assertFalse(legacy.supersampling());
        assertFalse(legacy.frameOptimization());
        assertFalse(legacy.applyPhysicsAndMotionSync());

        final EditorAnimatedGifExportOptions minLegacy =
                new EditorAnimatedGifExportOptions(0, 0, 0.0, 0, 0, false, true, 1);
        final EditorAnimatedGifExportOptions maxLegacy =
                new EditorAnimatedGifExportOptions(0, 0, 0.0, 0, 0, false, true, 100);
        assertEquals(2, minLegacy.colorCount());
        assertEquals(256, maxLegacy.colorCount());
        int previousColorCount = minLegacy.colorCount();
        for (int q = 2; q <= 100; q++) {
            final int mapped = new EditorAnimatedGifExportOptions(0, 0, 0.0, 0, 0, false, true, q).colorCount();
            assertTrue(mapped >= previousColorCount && mapped >= 2 && mapped <= 256);
            previousColorCount = mapped;
        }

        final EditorAnimatedGifExportOptions full =
                new EditorAnimatedGifExportOptions(640, 480, 24.0, 0, 60, true, false, 80, 128, true, true, true, true);
        assertEquals(128, full.colorCount());
        assertTrue(full.dither());
        assertTrue(full.supersampling());
        assertTrue(full.frameOptimization());
        assertTrue(full.applyPhysicsAndMotionSync());

        final EditorAnimatedGifExportOptions defaults = EditorAnimatedGifExportOptions.defaults();
        assertTrue(defaults.supports(EditorFileCommand.EXPORT_ANIMATED_GIF));
        assertEquals(80, defaults.quality());
        assertEquals(256, defaults.colorCount());
        assertTrue(defaults.loop());
        assertFalse(defaults.dither());
        assertFalse(defaults.supersampling());
        assertFalse(defaults.frameOptimization());
        assertFalse(defaults.applyPhysicsAndMotionSync());

        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorAnimatedGifExportOptions(-1, 480, 24.0, 0, 0, false, true, 80));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorAnimatedGifExportOptions(640, 480, Double.NaN, 0, 0, false, true, 80));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorAnimatedGifExportOptions(640, 480, 24.0, 0, 0, false, true, 101));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorAnimatedGifExportOptions(
                        640, 480, 24.0, 0, 0, false, true, 80, 1, false, false, false, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorAnimatedGifExportOptions(
                        640, 480, 24.0, 0, 0, false, true, 80, 257, false, false, false, false));
    }

    @Test
    void pngSequenceExportOptionsValidateAndMatchOnlyPngSequenceCommand() {
        final EditorPngSequenceExportOptions options =
                new EditorPngSequenceExportOptions(1280, 720, 60.0, 10, 90, true, 95, 4);
        assertTrue(options.supports(EditorFileCommand.EXPORT_PNG_SEQUENCE));
        assertFalse(options.supports(EditorFileCommand.EXPORT_VIDEO));
        assertEquals(4, options.zeroPadDigits());
        assertTrue(options.transparentBackground());
        assertFalse(options.applyPhysicsAndMotionSync());
        assertFalse(EditorPngSequenceExportOptions.defaults().applyPhysicsAndMotionSync());
        assertTrue(EditorPngSequenceExportOptions.defaults().supports(EditorFileCommand.EXPORT_PNG_SEQUENCE));

        final EditorPngSequenceExportOptions withPhysics =
                new EditorPngSequenceExportOptions(1280, 720, 60.0, 10, 90, true, 95, 4, true);
        assertTrue(withPhysics.applyPhysicsAndMotionSync());

        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorPngSequenceExportOptions(1280, -1, 60.0, 0, 0, false, 100, 4));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorPngSequenceExportOptions(1280, 720, 60.0, 20, 10, false, 100, 4));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorPngSequenceExportOptions(1280, 720, 60.0, 0, 0, false, 100, 9));
    }

    @Test
    void createSceneFromSoundsRequestIsTypedContractVerifiedAndDefensivelyCopiesHandles() {
        assertEquals(
                EditorParameterizedCommand.Availability.TYPED_CONTRACT_VERIFIED,
                EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS.availability());

        final UserFileHandle handle = new FakeFileHandle("g-1", "voice.wav", UserFileMode.READ);
        final List<UserFileHandle> mutable = new ArrayList<>(List.of(handle));
        final EditorCreateSceneFromSoundsRequest request = new EditorCreateSceneFromSoundsRequest(mutable);
        mutable.clear();

        assertEquals(EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS, request.command());
        assertEquals(1, request.soundFiles().size());
        assertEquals(handle, request.soundFiles().get(0));

        assertThrows(IllegalArgumentException.class, () -> new EditorCreateSceneFromSoundsRequest(List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorCreateSceneFromSoundsRequest(
                        List.of(new FakeFileHandle("g-2", "out.wav", UserFileMode.WRITE))));
    }

    private record FakeFileHandle(String id, String displayName, UserFileMode mode) implements UserFileHandle {
        @Override
        public UserFileLifetime lifetime() {
            return UserFileLifetime.UNTIL_DISABLE;
        }

        @Override
        public UserFileHandleState state() {
            return UserFileHandleState.ACTIVE;
        }

        @Override
        public void revoke() {}

        @Override
        public void close() {}
    }
}
