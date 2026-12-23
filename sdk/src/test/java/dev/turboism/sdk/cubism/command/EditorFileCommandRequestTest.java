package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import org.junit.jupiter.api.Test;

class EditorFileCommandRequestTest {
    @Test
    void openRequiresAnActiveReadableOpaqueGrant() {
        UserFileHandle readable = handle(UserFileMode.READ, UserFileHandleState.ACTIVE);

        EditorFileCommandRequest request =
                new EditorFileCommandRequest(EditorFileCommand.OPEN, readable, EditorOverwritePolicy.REJECT_EXISTING);

        assertEquals("open", request.commandId());
        assertEquals(readable, request.file());
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.OPEN,
                        handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE),
                        EditorOverwritePolicy.REJECT_EXISTING));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.OPEN,
                        handle(UserFileMode.READ, UserFileHandleState.REVOKED),
                        EditorOverwritePolicy.REJECT_EXISTING));
    }

    @Test
    void writeCommandsRequireWritableGrantsAndExplicitOverwritePolicy() {
        UserFileHandle writable = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE);

        EditorFileCommandRequest request = new EditorFileCommandRequest(
                EditorFileCommand.SAVE_AS, writable, EditorOverwritePolicy.REPLACE_EXISTING);

        assertEquals("save.as", request.commandId());
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.SAVE_AS,
                        handle(UserFileMode.READ, UserFileHandleState.ACTIVE),
                        EditorOverwritePolicy.REPLACE_EXISTING));
        assertThrows(
                NullPointerException.class,
                () -> new EditorFileCommandRequest(EditorFileCommand.SAVE_AS, writable, null));

        assertEquals(UserFileMode.READ, EditorFileCommand.CSV_IMPORT_MODEL_IDS.mode());
        assertEquals(UserFileMode.WRITE, EditorFileCommand.CSV_EXPORT_MODEL_IDS.mode());
        assertEquals(UserFileMode.READ, EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION.mode());
        assertEquals(UserFileMode.WRITE, EditorFileCommand.EXPORT_PHYSICS_SETTINGS.mode());
        assertEquals(UserFileMode.WRITE, EditorFileCommand.EXPORT_MOTION.mode());
        assertEquals(true, EditorFileCommand.EXPORT_MOTION.supports("5.0.00"));
        assertEquals(true, EditorFileCommand.EXPORT_MOTION.supports("5.3.05"));
    }

    @Test
    void embeddedModelExportRequiresBundleScopedWriteGrantAndSingleFileCommandsRejectIt() {
        UserFileHandle regularWrite = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false);
        UserFileHandle bundleWrite = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, true);

        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_EMBEDDED_MODEL, regularWrite, EditorOverwritePolicy.REPLACE_EXISTING));
        EditorFileCommandRequest accepted = new EditorFileCommandRequest(
                EditorFileCommand.EXPORT_EMBEDDED_MODEL, bundleWrite, EditorOverwritePolicy.REJECT_EXISTING);
        assertEquals("export.embedded.model", accepted.commandId());

        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.SAVE_AS, bundleWrite, EditorOverwritePolicy.REPLACE_EXISTING));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_MOTION, bundleWrite, EditorOverwritePolicy.REPLACE_EXISTING));
    }

    private static UserFileHandle handle(final UserFileMode mode, final UserFileHandleState state) {
        return handle(mode, state, false);
    }

    private static UserFileHandle handle(
            final UserFileMode mode, final UserFileHandleState state, final boolean bundleGrant) {
        return new UserFileHandle() {
            @Override
            public String id() {
                return "grant";
            }

            @Override
            public String displayName() {
                return "fixture.cmo3";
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
                return bundleGrant;
            }

            @Override
            public void revoke() {}

            @Override
            public void close() {}
        };
    }
}
