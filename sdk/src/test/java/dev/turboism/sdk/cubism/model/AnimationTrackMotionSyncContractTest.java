package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class AnimationTrackMotionSyncContractTest {

    private static MotionSyncSettings.Setting sampleSetting(final String id) {
        final ParameterId mouth = new ParameterId("ParamMouthOpenY");
        return new MotionSyncSettings.Setting(
                id,
                "Mouth " + id,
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
    }

    private static AnimationTrack unbackedTrack() {
        return new AnimationTrack() {
            @Override
            public String guid() {
                return "track-1";
            }

            @Override
            public String name() {
                return "ModelTrack";
            }

            @Override
            public AnimationTrackKind kind() {
                return AnimationTrackKind.LIVE2D_MODEL;
            }

            @Override
            public int startFrame() {
                return 0;
            }

            @Override
            public int durationFrames() {
                return 60;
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
                return Optional.empty();
            }
        };
    }

    @Test
    void motionSyncStateDefensivelyCopiesListsAndValidatesNonNull() {
        final MotionSyncSettings.Setting s1 = sampleSetting("Default");
        final List<MotionSyncSettings.Setting> referred = new ArrayList<>(List.of(s1));
        final List<MotionSyncSettings.Setting> temp = new ArrayList<>(List.of(s1));

        final AnimationTrackMotionSyncState state =
                new AnimationTrackMotionSyncState(Optional.of(s1), referred, temp, true);

        referred.clear();
        temp.clear();

        assertTrue(state.temporary());
        assertEquals(Optional.of(s1), state.accessibleSetting());
        assertEquals(List.of(s1), state.referredSettings());
        assertEquals(List.of(s1), state.temporarySettings());
        assertThrows(
                UnsupportedOperationException.class,
                () -> state.referredSettings().add(s1));
        assertThrows(
                UnsupportedOperationException.class,
                () -> state.temporarySettings().add(s1));

        assertThrows(
                NullPointerException.class, () -> new AnimationTrackMotionSyncState(null, List.of(), List.of(), false));
        assertThrows(
                NullPointerException.class,
                () -> new AnimationTrackMotionSyncState(Optional.empty(), null, List.of(), false));
        assertThrows(
                NullPointerException.class,
                () -> new AnimationTrackMotionSyncState(Optional.empty(), List.of(), null, false));
    }

    @Test
    void defaultTrackMethodsValidateArgumentsAndFailClosedWhenUnbacked() {
        final AnimationTrack track = unbackedTrack();
        final MotionSyncSettings.Setting s1 = sampleSetting("Default");

        assertThrows(UnsupportedOperationException.class, track::motionSyncState);

        assertThrows(NullPointerException.class, () -> track.loadTemporaryMotionSyncSettings(null));
        assertThrows(IllegalArgumentException.class, () -> track.loadTemporaryMotionSyncSettings(List.of()));
        final List<MotionSyncSettings.Setting> withNull = new ArrayList<>();
        withNull.add(null);
        assertThrows(NullPointerException.class, () -> track.loadTemporaryMotionSyncSettings(withNull));
        assertThrows(UnsupportedOperationException.class, () -> track.loadTemporaryMotionSyncSettings(List.of(s1)));

        assertThrows(IllegalArgumentException.class, () -> track.selectMotionSyncSetting(null));
        assertThrows(IllegalArgumentException.class, () -> track.selectMotionSyncSetting("   "));
        assertThrows(UnsupportedOperationException.class, () -> track.selectMotionSyncSetting("Default"));

        assertThrows(UnsupportedOperationException.class, track::clearTemporaryMotionSyncSettings);

        final Path audio = Path.of("/tmp/voice.wav");
        final MotionSyncSettings.BakeOptions options = MotionSyncSettings.BakeOptions.defaults();
        assertThrows(NullPointerException.class, () -> track.bakeMotionSyncAsync((Path) null, 30.0, 0, options));
        assertThrows(NullPointerException.class, () -> track.bakeMotionSyncAsync(audio, 30.0, 0, null));
        assertThrows(IllegalArgumentException.class, () -> track.bakeMotionSyncAsync(audio, 0.0, 0, options));
        assertThrows(IllegalArgumentException.class, () -> track.bakeMotionSyncAsync(audio, Double.NaN, 0, options));
        assertThrows(IllegalArgumentException.class, () -> track.bakeMotionSyncAsync(audio, 30.0, -1, options));
        assertThrows(UnsupportedOperationException.class, () -> track.bakeMotionSyncAsync(audio, 30.0, 0, options));

        final UserFileHandle handle = new UserFileHandle() {
            @Override
            public String id() {
                return "grant-1";
            }

            @Override
            public String displayName() {
                return "voice.wav";
            }

            @Override
            public UserFileMode mode() {
                return UserFileMode.READ;
            }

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
        };
        assertThrows(
                NullPointerException.class, () -> track.bakeMotionSyncAsync((UserFileHandle) null, 30.0, 0, options));
        assertThrows(NullPointerException.class, () -> track.bakeMotionSyncAsync(handle, 30.0, 0, null));
        assertThrows(IllegalArgumentException.class, () -> track.bakeMotionSyncAsync(handle, -30.0, 0, options));
        assertThrows(IllegalArgumentException.class, () -> track.bakeMotionSyncAsync(handle, 30.0, -5, options));
        assertThrows(UnsupportedOperationException.class, () -> track.bakeMotionSyncAsync(handle, 30.0, 0, options));
        assertFalse(handle.isBundleGrant());
    }
}
