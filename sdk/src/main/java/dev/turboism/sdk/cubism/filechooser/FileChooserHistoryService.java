package dev.turboism.sdk.cubism.filechooser;

import dev.turboism.sdk.CubismEditor;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Read/write access to the recent save directories remembered per file-chooser
 * context (project save vs. export output save).
 *
 * <p>The export context gets its own recent directory (applied to the save
 * dialog when the dialog is opened from an export flow) and the project
 * context keeps its own, so project saves and export saves no longer share
 * one history. Both are applied/captured by the framework host hook when
 * {@link #exportSeparationEnabled()} is on.
 *
 * <p>Persistence is owned by the plugin side: a single {@link Provider}
 * registered by the framework shell stores both directories under the
 * shell's reserved config directory ({@code <home>/config/turboism.core/}).
 * The runtime service delegates reads/writes to the registered provider and
 * is fail-closed without one (reads empty, writes no-op).
 *
 * <p><strong>Write contract:</strong> the persisted history belongs to the
 * framework shell. A plugin context therefore receives a read-only view:
 * {@link #projectRecentDirectory()}, {@link #exportRecentDirectory()},
 * {@link #exportSeparationEnabled()} and {@link #isAvailable()} work, while
 * {@link #setProjectRecentDirectory(Path)}, {@link #setExportRecentDirectory(Path)}
 * and {@link #registerProvider(Provider)} fail closed with
 * {@link UnsupportedOperationException}. There is no plugin-facing write to
 * grant, so this boundary carries no permission id.
 */
@CubismEditor
public interface FileChooserHistoryService {

    /**
     * Returns the recent directory remembered for project saves, if any.
     *
     * @return an optional project recent directory
     */
    @CubismEditor(from = "5.0.00")
    Optional<Path> projectRecentDirectory();

    /**
     * Returns the recent directory remembered for export-output saves, if any.
     *
     * @return an optional export recent directory
     */
    @CubismEditor(from = "5.0.00")
    Optional<Path> exportRecentDirectory();

    /**
     * Persists the recent directory for project saves.
     *
     * @throws UnsupportedOperationException when this instance is the read-only view a
     *     plugin context receives; writes are reserved for the framework shell
     * @param dir the dir
     */
    @CubismEditor(from = "5.0.00")
    void setProjectRecentDirectory(Path dir);

    /**
     * Persists the recent directory for export-output saves.
     *
     * @throws UnsupportedOperationException when this instance is the read-only view a
     *     plugin context receives; writes are reserved for the framework shell
     * @param dir the dir
     */
    @CubismEditor(from = "5.0.00")
    void setExportRecentDirectory(Path dir);

    /**
     * Whether export save directories are separated from project save
     * directories. Backed by {@code RuntimeSettings.separateExportSaveDirectory}
     * ({@code hooks.startup.separateExportSaveDirectory} in config.json).
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    @CubismEditor(from = "5.0.00")
    boolean exportSeparationEnabled();

    /**
     * Registers the single persistence provider. At most one provider may be
     * active; registering while one is still registered throws
     * {@link IllegalStateException}.
     *
     * @param provider the provider
     * @return the register provider
     */
    Registration registerProvider(Provider provider);

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} when the backend backing this instance is
     *         unavailable, including the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Safe-mode instance: reads are empty and writes fail closed.
     *
     * @return the unavailable
     */
    static FileChooserHistoryService unavailable() {
        return Unavailable.INSTANCE;
    }

    /**
     * Persistence backend for the two recent-directory slots. Implementations
     * must tolerate a missing or partially corrupt store (missing data loads
     * as {@link Optional#empty()}).
     */
    interface Provider {

        /**
         * Loads the recent directory remembered for project saves, if any.
         *
         * @return an optional load project directory
         */
        Optional<Path> loadProjectDirectory();

        /**
         * Loads the recent directory remembered for export-output saves, if any.
         *
         * @return an optional load export directory
         */
        Optional<Path> loadExportDirectory();

        /**
         * Persists the recent directory for project saves.
         *
         * @param dir the dir
         */
        void saveProjectDirectory(Path dir);

        /**
         * Persists the recent directory for export-output saves.
         *
         * @param dir the dir
         */
        void saveExportDirectory(Path dir);
    }

    /** Handle for a provider registration; {@link #unregister()} is idempotent. */
    interface Registration extends AutoCloseable {

        /** Removes the registered provider; idempotent and safe to call more than once. */
        void unregister();

        @Override
        default void close() {
            unregister();
        }
    }

    /** Singleton fail-closed implementation returned by {@link #unavailable()}. */
    enum Unavailable implements FileChooserHistoryService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Optional<Path> projectRecentDirectory() {
            return Optional.empty();
        }

        @Override
        public Optional<Path> exportRecentDirectory() {
            return Optional.empty();
        }

        @Override
        public void setProjectRecentDirectory(final Path dir) {
            throw new UnsupportedOperationException("file chooser history is unavailable in safe mode");
        }

        @Override
        public void setExportRecentDirectory(final Path dir) {
            throw new UnsupportedOperationException("file chooser history is unavailable in safe mode");
        }

        @Override
        public boolean exportSeparationEnabled() {
            return false;
        }

        @Override
        public Registration registerProvider(final Provider provider) {
            throw new UnsupportedOperationException("file chooser history is unavailable in safe mode");
        }
    }
}
