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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class EffectParameterGroupsAndMotionSyncTest {

    @Test
    void effectParameterGroupsSpecRejectsDuplicatesAndNulls() {
        final ParameterId eyeL = new ParameterId("ParamEyeLOpen");
        final ParameterId mouth = new ParameterId("ParamMouthOpenY");
        final var spec = new EffectParameterGroups.DocumentSpec(List.of(eyeL), List.of(mouth));
        assertEquals(List.of(eyeL), spec.eyeBlinkParameterIds());
        assertEquals(List.of(mouth), spec.lipSyncParameterIds());

        assertThrows(
                IllegalArgumentException.class,
                () -> new EffectParameterGroups.DocumentSpec(List.of(eyeL, eyeL), List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EffectParameterGroups.DocumentSpec(List.of(), List.of(mouth, mouth)));
        assertThrows(NullPointerException.class, () -> new EffectParameterGroups.DocumentSpec(null, List.of()));
        assertThrows(NullPointerException.class, () -> new EffectParameterGroups.DocumentSpec(List.of(), null));
    }

    @Test
    void motionSyncSettingsValidatesRecordsAndRejectsMismatchedDetails() {
        final ParameterId mouth = new ParameterId("ParamMouthOpenY");
        final var pp = new MotionSyncSettings.PostProcessing(50.0f, 3, 44100.0f);
        final var cp = new MotionSyncSettings.CubismParameter(mouth, "Mouth Open", 0.0f, 1.0f, 0.5f, 2);
        final var ap = new MotionSyncSettings.AudioParameter(
                "MouthOpen", "Mouth Open", Optional.of(0.0f), Optional.of(1.0f), 1.0f, true);
        final var shapeDetail = new MotionSyncSettings.ShapeDetail("MouthOpen", 0.8f);
        final var infDetail = new MotionSyncSettings.InfluencyDetail("MouthOpen", 1.0f, 1.0f, false);

        final var shapeItem = new MotionSyncSettings.MappingItem(
                "MouthOpen", MotionSyncSettings.MappingType.SHAPE, Map.of(mouth, shapeDetail));
        final var mapping = new MotionSyncSettings.Mapping(
                MotionSyncSettings.SyncType.CRI,
                MotionSyncSettings.UseCaseType.MOUTH,
                List.of(cp),
                List.of(ap),
                Map.of("MouthOpen", shapeItem));
        final var setting = new MotionSyncSettings.Setting("Default", "Default Setting", true, pp, mapping);
        final var doc = new MotionSyncSettings.DocumentSpec(List.of(setting));
        assertEquals(1, doc.settings().size());

        // Mismatched detail type rejected
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.MappingItem(
                        "MouthOpen", MotionSyncSettings.MappingType.SHAPE, Map.of(mouth, infDetail)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.MappingItem(
                        "MouthOpen", MotionSyncSettings.MappingType.INFLUENCY, Map.of(mouth, shapeDetail)));

        // Duplicate setting IDs rejected
        assertThrows(
                IllegalArgumentException.class, () -> new MotionSyncSettings.DocumentSpec(List.of(setting, setting)));

        // Invalid PostProcessing / CubismParameter / BakeRequest rejected
        assertThrows(IllegalArgumentException.class, () -> new MotionSyncSettings.PostProcessing(Float.NaN, 0, 44100f));
        assertThrows(IllegalArgumentException.class, () -> new MotionSyncSettings.PostProcessing(0f, -1, 44100f));
        assertThrows(IllegalArgumentException.class, () -> new MotionSyncSettings.PostProcessing(0f, 0, 0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.CubismParameter(mouth, "x", 2.0f, 1.0f, 0.0f, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.BakeRequest(
                        "Default",
                        Path.of("test.wav"),
                        0.0,
                        0,
                        MotionSyncSettings.BakeOptions.defaults(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.BakeRequest(
                        "Default",
                        Path.of("test.wav"),
                        30.0,
                        -1,
                        MotionSyncSettings.BakeOptions.defaults(),
                        Optional.empty()));
    }

    @Test
    void mocExportSettingsAndBundleSupportOptionalMotionSyncJson() {
        final var legacySettings = new CubismMocExportSettings(
                0f, 0f, 100f, false, false, false, false, false, false, Optional.empty(), true, false);
        assertFalse(legacySettings.includeMotionSyncJson());

        final var withMotionSync = new CubismMocExportSettings(
                0f, 0f, 100f, false, false, false, false, false, false, Optional.empty(), true, false, true);
        assertTrue(withMotionSync.includeMotionSyncJson());

        final byte[] moc = new byte[64];
        moc[0] = 'M';
        moc[1] = 'O';
        moc[2] = 'C';
        moc[3] = '3';
        final var tex = new CubismExportTexture(1, 1, new int[] {0xFFFFFFFF});
        final var legacyBundle = new CubismMocExport(
                moc, List.of(tex), legacySettings, Optional.empty(), Optional.of("{}"), Optional.empty());
        assertEquals(Optional.empty(), legacyBundle.motionSyncJson());

        final var fullBundle = new CubismMocExport(
                moc,
                List.of(tex),
                withMotionSync,
                Optional.empty(),
                Optional.of("{\"Groups\":[]}"),
                Optional.empty(),
                Optional.of("{\"Version\":1}"));
        assertEquals(Optional.of("{\"Version\":1}"), fullBundle.motionSyncJson());
    }

    @Test
    void userFileBakeRequestValidatesHandleStateModeAndFields() {
        final UserFileHandle activeRead = new StubUserFileHandle(UserFileMode.READ, UserFileHandleState.ACTIVE);
        final UserFileHandle revokedRead = new StubUserFileHandle(UserFileMode.READ, UserFileHandleState.REVOKED);
        final UserFileHandle closedRead = new StubUserFileHandle(UserFileMode.READ, UserFileHandleState.CLOSED);
        final UserFileHandle activeWrite = new StubUserFileHandle(UserFileMode.WRITE, UserFileHandleState.ACTIVE);

        final var valid = new MotionSyncSettings.UserFileBakeRequest(
                "Default", activeRead, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty());
        assertEquals("Default", valid.settingId());
        assertEquals(activeRead, valid.audioFile());

        assertThrows(
                NullPointerException.class,
                () -> new MotionSyncSettings.UserFileBakeRequest(
                        "Default", null, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.UserFileBakeRequest(
                        "Default", revokedRead, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.UserFileBakeRequest(
                        "Default", closedRead, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.UserFileBakeRequest(
                        "Default", activeWrite, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.UserFileBakeRequest(
                        "   ", activeRead, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.UserFileBakeRequest(
                        "Default", activeRead, 0.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.UserFileBakeRequest(
                        "Default", activeRead, 30.0, -1, MotionSyncSettings.BakeOptions.defaults(), Optional.empty()));
        assertThrows(
                NullPointerException.class,
                () -> new MotionSyncSettings.UserFileBakeRequest(
                        "Default", activeRead, 30.0, 0, null, Optional.empty()));
        assertThrows(
                NullPointerException.class,
                () -> new MotionSyncSettings.UserFileBakeRequest(
                        "Default", activeRead, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), null));
    }

    @Test
    void defaultCubismModelBakeMotionSyncFailsClosed() {
        final CubismModel stub = (CubismModel) java.lang.reflect.Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final var bakeRequest = new MotionSyncSettings.BakeRequest(
                "Default", Path.of("speech.wav"), 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty());
        final var userFileRequest = new MotionSyncSettings.UserFileBakeRequest(
                "Default",
                new StubUserFileHandle(UserFileMode.READ, UserFileHandleState.ACTIVE),
                30.0,
                0,
                MotionSyncSettings.BakeOptions.defaults(),
                Optional.empty());

        assertThrows(UnsupportedOperationException.class, () -> stub.bakeMotionSync(bakeRequest));
        assertThrows(UnsupportedOperationException.class, () -> stub.bakeMotionSyncAsync(bakeRequest));
        assertThrows(UnsupportedOperationException.class, () -> stub.bakeMotionSync(userFileRequest));
        assertThrows(UnsupportedOperationException.class, () -> stub.bakeMotionSyncAsync(userFileRequest));
        assertThrows(NullPointerException.class, () -> stub.bakeMotionSync((MotionSyncSettings.BakeRequest) null));
        assertThrows(NullPointerException.class, () -> stub.bakeMotionSyncAsync((MotionSyncSettings.BakeRequest) null));
        assertThrows(
                NullPointerException.class, () -> stub.bakeMotionSync((MotionSyncSettings.UserFileBakeRequest) null));
        assertThrows(
                NullPointerException.class,
                () -> stub.bakeMotionSyncAsync((MotionSyncSettings.UserFileBakeRequest) null));
    }

    @Test
    void animationTrackMotionSyncStateAndTrackBakeRequestsValidateInvariants() {
        final ParameterId mouth = new ParameterId("ParamMouthOpenY");
        final var setting = new MotionSyncSettings.Setting(
                "Temp1",
                "Temporary Mouth",
                true,
                new MotionSyncSettings.PostProcessing(50.0f, 2, 44100.0f),
                new MotionSyncSettings.Mapping(
                        MotionSyncSettings.SyncType.CRI,
                        MotionSyncSettings.UseCaseType.MOUTH,
                        List.of(new MotionSyncSettings.CubismParameter(mouth, "Mouth", 0.0f, 1.0f, 0.5f, 1)),
                        List.of(new MotionSyncSettings.AudioParameter(
                                "MouthOpen", "Mouth Open", Optional.empty(), Optional.empty(), 1.0f, true)),
                        Map.of(
                                "MouthOpen",
                                new MotionSyncSettings.MappingItem(
                                        "MouthOpen",
                                        MotionSyncSettings.MappingType.SHAPE,
                                        Map.of(mouth, new MotionSyncSettings.ShapeDetail("MouthOpen", 0.9f))))));

        final var emptyState = new AnimationTrackMotionSyncState(Optional.empty(), false, List.of(), List.of());
        assertFalse(emptyState.hasTemporarySettings());

        final var activeTempState =
                new AnimationTrackMotionSyncState(Optional.of(setting), true, List.of(setting), List.of(setting));
        assertTrue(activeTempState.hasTemporarySettings());
        assertTrue(activeTempState.accessibleSettingTemporary());
        assertEquals(Optional.of(setting), activeTempState.accessibleSetting());

        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTrackMotionSyncState(Optional.empty(), true, List.of(), List.of()));
        assertThrows(
                NullPointerException.class, () -> new AnimationTrackMotionSyncState(null, false, List.of(), List.of()));

        final var trackBake = new MotionSyncSettings.TrackBakeRequest(
                Path.of("voice.wav"), 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), true);
        assertTrue(trackBake.commitToTrack());
        assertThrows(
                NullPointerException.class,
                () -> new MotionSyncSettings.TrackBakeRequest(
                        null, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.TrackBakeRequest(
                        Path.of("voice.wav"), 0.0, 0, MotionSyncSettings.BakeOptions.defaults(), true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.TrackBakeRequest(
                        Path.of("voice.wav"), 30.0, -1, MotionSyncSettings.BakeOptions.defaults(), true));

        final UserFileHandle activeRead = new StubUserFileHandle(UserFileMode.READ, UserFileHandleState.ACTIVE);
        final UserFileHandle revokedRead = new StubUserFileHandle(UserFileMode.READ, UserFileHandleState.REVOKED);
        final UserFileHandle activeWrite = new StubUserFileHandle(UserFileMode.WRITE, UserFileHandleState.ACTIVE);
        final var userTrackBake = new MotionSyncSettings.UserFileTrackBakeRequest(
                activeRead, 30.0, 5, MotionSyncSettings.BakeOptions.defaults(), false);
        assertFalse(userTrackBake.commitToTrack());
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.UserFileTrackBakeRequest(
                        revokedRead, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MotionSyncSettings.UserFileTrackBakeRequest(
                        activeWrite, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), true));

        // Default AnimationTrack methods: non-model tracks fail fast with IllegalArgumentException;
        // LIVE2D_MODEL and MOC3 tracks fail closed with UnsupportedOperationException.
        final AnimationTrack soundTrack = stubTrack(AnimationTrackKind.SOUND);
        final AnimationTrack modelTrack = stubTrack(AnimationTrackKind.LIVE2D_MODEL);
        final AnimationTrack moc3Track = stubTrack(AnimationTrackKind.MOC3);

        assertEquals(Optional.empty(), soundTrack.motionSyncState());
        assertThrows(UnsupportedOperationException.class, modelTrack::motionSyncState);
        assertThrows(UnsupportedOperationException.class, moc3Track::motionSyncState);
        assertThrows(
                IllegalArgumentException.class, () -> soundTrack.loadTemporaryMotionSyncSettings(List.of(setting)));
        assertThrows(IllegalArgumentException.class, () -> soundTrack.resetTemporaryMotionSyncTarget("Temp1"));
        assertThrows(IllegalArgumentException.class, soundTrack::clearTemporaryMotionSyncSettings);
        assertThrows(IllegalArgumentException.class, () -> soundTrack.bakeMotionSyncAsync(trackBake));
        assertThrows(IllegalArgumentException.class, () -> soundTrack.bakeMotionSyncAsync(userTrackBake));

        assertThrows(
                UnsupportedOperationException.class,
                () -> modelTrack.loadTemporaryMotionSyncSettings(List.of(setting)));
        assertThrows(UnsupportedOperationException.class, () -> modelTrack.resetTemporaryMotionSyncTarget("Temp1"));
        assertThrows(UnsupportedOperationException.class, modelTrack::clearTemporaryMotionSyncSettings);
        assertThrows(UnsupportedOperationException.class, () -> modelTrack.bakeMotionSyncAsync(trackBake));
        assertThrows(UnsupportedOperationException.class, () -> moc3Track.bakeMotionSyncAsync(userTrackBake));
        assertThrows(IllegalArgumentException.class, () -> modelTrack.loadTemporaryMotionSyncSettings(List.of()));
        assertThrows(IllegalArgumentException.class, () -> modelTrack.resetTemporaryMotionSyncTarget("  "));
    }

    private static AnimationTrack stubTrack(final AnimationTrackKind kind) {
        return (AnimationTrack) java.lang.reflect.Proxy.newProxyInstance(
                AnimationTrack.class.getClassLoader(), new Class<?>[] {AnimationTrack.class}, (proxy, method, args) -> {
                    if ("kind".equals(method.getName())) {
                        return kind;
                    }
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private record StubUserFileHandle(UserFileMode mode, UserFileHandleState state) implements UserFileHandle {
        @Override
        public String id() {
            return "stub-handle";
        }

        @Override
        public String displayName() {
            return "speech.wav";
        }

        @Override
        public UserFileLifetime lifetime() {
            return UserFileLifetime.UNTIL_DISABLE;
        }

        @Override
        public void revoke() {}

        @Override
        public void close() {}
    }
}
