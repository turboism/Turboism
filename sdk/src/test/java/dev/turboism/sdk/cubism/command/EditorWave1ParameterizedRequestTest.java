package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class EditorWave1ParameterizedRequestTest {
    @Test
    void modelingReflectionValidatesNonNullAxis() {
        var request = new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.HORIZONTAL);
        assertEquals(EditorParameterizedCommand.MODELING_REFLECTION, request.command());
        assertEquals("modeling.reflection", request.commandId());
        assertThrows(NullPointerException.class, () -> new EditorModelingReflectionRequest(null));
    }

    @Test
    void newAnimationValidatesHostVerifiedBounds() {
        var request = new EditorNewAnimationRequest("  Intro Scene  ");
        assertEquals("Intro Scene", request.name());
        assertEquals(EditorParameterizedCommand.NEW_ANIMATION, request.command());
        assertEquals("new.animation", request.commandId());
        assertThrows(NullPointerException.class, () -> new EditorNewAnimationRequest(null));
        assertThrows(IllegalArgumentException.class, () -> new EditorNewAnimationRequest("   "));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorNewAnimationRequest("a".repeat(EditorNewAnimationRequest.MAX_NAME_LENGTH + 1)));
        assertThrows(IllegalArgumentException.class, () -> new EditorNewAnimationRequest("line1\nline2"));
    }

    @Test
    void exportModelAsPngValidatesDimensionsAndHandle() {
        var request = new EditorExportModelAsPngRequest(
                handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false),
                EditorOverwritePolicy.REJECT_EXISTING,
                1024,
                1024);
        assertEquals(EditorParameterizedCommand.EXPORT_MODEL_AS_PNG, request.command());
        assertEquals("export.model.as.png", request.commandId());
        assertEquals(Optional.empty(), request.backgroundColor());
        var colored = new EditorExportModelAsPngRequest(
                handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false),
                EditorOverwritePolicy.REJECT_EXISTING,
                1024,
                1024,
                Optional.of(new Color(0.25f, 0.5f, 0.75f, 1.0f)));
        assertEquals(Optional.of(new Color(0.25f, 0.5f, 0.75f, 1.0f)), colored.backgroundColor());
        assertThrows(
                NullPointerException.class,
                () -> new EditorExportModelAsPngRequest(
                        handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false),
                        EditorOverwritePolicy.REJECT_EXISTING,
                        1024,
                        1024,
                        null));
        for (Color invalid : List.of(
                new Color(-0.01f, 0.0f, 0.0f, 1.0f),
                new Color(1.01f, 0.0f, 0.0f, 1.0f),
                new Color(0.0f, -0.5f, 0.0f, 1.0f),
                new Color(0.0f, 0.0f, 1.5f, 1.0f),
                new Color(0.0f, 0.0f, 0.0f, -0.1f),
                new Color(0.0f, 0.0f, 0.0f, 1.1f))) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new EditorExportModelAsPngRequest(
                            handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false),
                            EditorOverwritePolicy.REJECT_EXISTING,
                            1024,
                            1024,
                            Optional.of(invalid)));
        }
        assertThrows(IllegalArgumentException.class, () -> new Color(Float.NaN, 0.0f, 0.0f, 1.0f));
        assertThrows(IllegalArgumentException.class, () -> new Color(0.0f, Float.POSITIVE_INFINITY, 0.0f, 1.0f));
        assertThrows(
                NullPointerException.class,
                () -> new EditorExportModelAsPngRequest(null, EditorOverwritePolicy.REJECT_EXISTING, 1024, 1024));
        assertThrows(
                NullPointerException.class,
                () -> new EditorExportModelAsPngRequest(
                        handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false), null, 1024, 1024));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorExportModelAsPngRequest(
                        handle(UserFileMode.READ, UserFileHandleState.ACTIVE, false),
                        EditorOverwritePolicy.REJECT_EXISTING,
                        1024,
                        1024));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorExportModelAsPngRequest(
                        handle(UserFileMode.WRITE, UserFileHandleState.REVOKED, false),
                        EditorOverwritePolicy.REJECT_EXISTING,
                        1024,
                        1024));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorExportModelAsPngRequest(
                        handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, true),
                        EditorOverwritePolicy.REJECT_EXISTING,
                        1024,
                        1024));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorExportModelAsPngRequest(
                        handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false),
                        EditorOverwritePolicy.REJECT_EXISTING,
                        15,
                        1024));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorExportModelAsPngRequest(
                        handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false),
                        EditorOverwritePolicy.REJECT_EXISTING,
                        1024,
                        EditorExportModelAsPngRequest.MAX_DIMENSION_PIXELS + 1));
    }

    @Test
    void exportModelAsPsdValidatesDimensionsAndHandle() {
        var request = new EditorExportModelAsPsdRequest(
                handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false),
                EditorOverwritePolicy.REPLACE_EXISTING,
                2048,
                2048);
        assertEquals(EditorParameterizedCommand.EXPORT_MODEL_AS_PSD, request.command());
        assertEquals("export.model.as.psd", request.commandId());
        assertEquals(Optional.empty(), request.backgroundColor());
        var colored = new EditorExportModelAsPsdRequest(
                handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false),
                EditorOverwritePolicy.REPLACE_EXISTING,
                2048,
                2048,
                Optional.of(new Color(1.0f, 0.5f, 0.0f, 0.8f)));
        assertEquals(Optional.of(new Color(1.0f, 0.5f, 0.0f, 0.8f)), colored.backgroundColor());
        assertThrows(
                NullPointerException.class,
                () -> new EditorExportModelAsPsdRequest(
                        handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        2048,
                        2048,
                        null));
        for (Color invalid : List.of(
                new Color(-0.01f, 0.0f, 0.0f, 1.0f),
                new Color(1.01f, 0.0f, 0.0f, 1.0f),
                new Color(0.0f, -0.5f, 0.0f, 1.0f),
                new Color(0.0f, 0.0f, 1.5f, 1.0f),
                new Color(0.0f, 0.0f, 0.0f, -0.1f),
                new Color(0.0f, 0.0f, 0.0f, 1.1f))) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new EditorExportModelAsPsdRequest(
                            handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false),
                            EditorOverwritePolicy.REPLACE_EXISTING,
                            2048,
                            2048,
                            Optional.of(invalid)));
        }
        assertThrows(
                NullPointerException.class,
                () -> new EditorExportModelAsPsdRequest(null, EditorOverwritePolicy.REPLACE_EXISTING, 2048, 2048));
        assertThrows(
                NullPointerException.class,
                () -> new EditorExportModelAsPsdRequest(
                        handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false), null, 2048, 2048));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorExportModelAsPsdRequest(
                        handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, true),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        2048,
                        2048));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorExportModelAsPsdRequest(
                        handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        10,
                        2048));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorExportModelAsPsdRequest(
                        handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        EditorExportModelAsPsdRequest.MAX_DIMENSION_PIXELS + 1,
                        2048));
    }

    @Test
    void lipSyncRequestValidatesConstructorsAndOptionalRanges() {
        var req3 = new EditorLipSyncRequest("  HeroModel  ", true, false);
        assertEquals("HeroModel", req3.modelTrackName());
        assertEquals(List.of(), req3.parameterIds());
        assertEquals(Optional.empty(), req3.soundTrackName());
        assertEquals(Optional.empty(), req3.effectLevel());
        assertEquals(Optional.empty(), req3.lipSyncBase());
        assertEquals(Optional.empty(), req3.lipSyncScale());
        assertEquals(Optional.empty(), req3.soundLevel());

        var req4 = new EditorLipSyncRequest("HeroModel", false, true, List.of(" ParamMouthOpenY "));
        assertEquals(List.of("ParamMouthOpenY"), req4.parameterIds());
        assertEquals(Optional.empty(), req4.soundTrackName());

        var req9 = new EditorLipSyncRequest(
                "HeroModel",
                true,
                false,
                List.of("ParamMouthOpenY"),
                Optional.of("  voice.wav  "),
                Optional.of(75.0),
                Optional.of(0.5),
                Optional.of(-2.5),
                Optional.of(1.0));
        assertEquals(Optional.of("voice.wav"), req9.soundTrackName());
        assertEquals(Optional.of(75.0), req9.effectLevel());
        assertEquals(Optional.of(0.5), req9.lipSyncBase());
        assertEquals(Optional.of(-2.5), req9.lipSyncScale());
        assertEquals(Optional.of(1.0), req9.soundLevel());

        // Null optionals normalize to Optional.empty(); blank soundTrackName is rejected.
        var reqNullOptionals = new EditorLipSyncRequest("HeroModel", false, false, null, null, null, null, null, null);
        assertEquals(Optional.empty(), reqNullOptionals.soundTrackName());
        assertEquals(Optional.empty(), reqNullOptionals.effectLevel());
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorLipSyncRequest(
                        "HeroModel",
                        false,
                        false,
                        List.of(),
                        Optional.of("   "),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));

        // Out-of-range and non-finite optional values are rejected.
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorLipSyncRequest(
                        "HeroModel",
                        false,
                        false,
                        List.of(),
                        Optional.empty(),
                        Optional.of(-0.1),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorLipSyncRequest(
                        "HeroModel",
                        false,
                        false,
                        List.of(),
                        Optional.empty(),
                        Optional.of(100.1),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorLipSyncRequest(
                        "HeroModel",
                        false,
                        false,
                        List.of(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(1.1),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorLipSyncRequest(
                        "HeroModel",
                        false,
                        false,
                        List.of(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(-4.1),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorLipSyncRequest(
                        "HeroModel",
                        false,
                        false,
                        List.of(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(Double.NaN),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorLipSyncRequest(
                        "HeroModel",
                        false,
                        false,
                        List.of(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(Double.POSITIVE_INFINITY)));
    }

    private static UserFileHandle handle(
            final UserFileMode mode, final UserFileHandleState state, final boolean bundle) {
        return new UserFileHandle() {
            @Override
            public String id() {
                return "grant-id";
            }

            @Override
            public String displayName() {
                return "export.out";
            }

            @Override
            public UserFileMode mode() {
                return mode;
            }

            @Override
            public UserFileLifetime lifetime() {
                return UserFileLifetime.UNTIL_DISABLE;
            }

            @Override
            public UserFileHandleState state() {
                return state;
            }

            @Override
            public boolean isBundleGrant() {
                return bundle;
            }

            @Override
            public void revoke() {}

            @Override
            public void close() {}
        };
    }
}
