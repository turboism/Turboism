package dev.turboism.sdk.cubism.owuserdata;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.ui.UserFileHandle;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Exposes native Cubism Original Workflow ({@code OWViewer}) UserData inspection and lifecycle
 * operations across reviewed Cubism Editor versions ({@code 5.0.00} through {@code 5.3.05}).
 *
 * <p>All operations fail closed with {@link IllegalStateException} when {@code OWViewer} is
 * closed or no OW project is loaded.</p>
 */
@CubismEditor(from = "5.0.00")
public interface OwUserDataService {

    /**
     * Reads the currently loaded {@code .userdata3.json} metadata and all entries returned by
     * {@code getUserDataList()} (v2) or {@code OWData_UserData} (v1).
     *
     * @return immutable UserData snapshot
     */
    UserDataSnapshot listUserData();

    /**
     * Imports a {@code .userdata3.json} file into the active Original Workflow project.
     *
     * @param sourceFile path to the {@code .userdata3.json} file
     * @return refreshed UserData snapshot after import
     */
    UserDataSnapshot importUserData(Path sourceFile);

    /**
     * Imports a {@code .userdata3.json} file into the active Original Workflow project using a
     * capability-scoped {@link UserFileHandle}.
     *
     * @param sourceFile read-mode user file handle for the {@code .userdata3.json} file
     * @return refreshed UserData snapshot after import
     */
    default UserDataSnapshot importUserData(final UserFileHandle sourceFile) {
        throw new IllegalStateException(
                "Original Workflow UserData service is unavailable (no active OWViewer session): importUserData");
    }

    /**
     * Unloads and detaches the active {@code .userdata3.json} entry from the Original Workflow
     * project.
     *
     * @return refreshed UserData snapshot with {@code loaded == false}
     */
    UserDataSnapshot unloadUserData();

    /**
     * Returns a fail-closed unavailable sentinel implementation.
     *
     * @return unavailable service instance
     */
    static OwUserDataService unavailable() {
        return UnavailableOwUserDataService.INSTANCE;
    }

    /**
     * Immutable snapshot of one UserData node entry inside {@code .userdata3.json}.
     *
     * @param targetType target kind (for example {@code ArtMesh})
     * @param targetId target object identifier
     * @param value custom string payload attached to the target
     */
    record UserDataEntrySnapshot(String targetType, String targetId, String value) {

        /**
         * Validates non-null entry fields.
         *
         * @param targetType target kind
         * @param targetId target identifier
         * @param value custom payload
         */
        public UserDataEntrySnapshot {
            Objects.requireNonNull(targetType, "targetType");
            Objects.requireNonNull(targetId, "targetId");
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Immutable snapshot of the active Original Workflow project's UserData attachment.
     *
     * @param loaded whether a {@code .userdata3.json} asset is currently attached
     * @param filePath backing file path, or empty string when unloaded
     * @param entries immutable list of UserData entries
     */
    record UserDataSnapshot(boolean loaded, String filePath, List<UserDataEntrySnapshot> entries) {

        /**
         * Validates and copies the entry list.
         *
         * @param loaded whether UserData is loaded
         * @param filePath backing file path
         * @param entries UserData entries
         */
        public UserDataSnapshot {
            filePath = filePath == null ? "" : filePath;
            entries = entries == null ? List.of() : List.copyOf(entries);
        }
    }
}

enum UnavailableOwUserDataService implements OwUserDataService {
    INSTANCE;

    private static IllegalStateException unavailableError(final String operation) {
        return new IllegalStateException(
                "Original Workflow UserData service is unavailable (no active OWViewer session): " + operation);
    }

    @Override
    public UserDataSnapshot listUserData() {
        throw unavailableError("listUserData");
    }

    @Override
    public UserDataSnapshot importUserData(final Path sourceFile) {
        throw unavailableError("importUserData");
    }

    @Override
    public UserDataSnapshot importUserData(final UserFileHandle sourceFile) {
        throw unavailableError("importUserData");
    }

    @Override
    public UserDataSnapshot unloadUserData() {
        throw unavailableError("unloadUserData");
    }
}
