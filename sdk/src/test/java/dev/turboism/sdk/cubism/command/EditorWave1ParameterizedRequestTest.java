package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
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
