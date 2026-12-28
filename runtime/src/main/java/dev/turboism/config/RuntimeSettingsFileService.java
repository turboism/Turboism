package dev.turboism.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Canonical global runtime settings backed only by {@code <turboism.home>/config.json}. */
public final class RuntimeSettingsFileService implements RuntimeSettingsService {
    private final RuntimeConfigRepository config;
    private final Runnable emptyDockCleaner;
    private final Consumer<String> logLevelChanged;
    private final IntConsumer logStorageLimitChanged;
    private final Consumer<DocumentArchiveSettings> documentArchiveSettingsChanged;
    private final Object stateLock = new Object();
    /** Immutable fallback baseline; initialized once by the first successful read/save. */
    private RuntimeSettings baseline;
    /** Last successful read/save; preserved across rejected/invalid reloads. */
    private RuntimeSettings active;

    /**
     * Creates a new {@code RuntimeSettingsFileService} instance.
     *
     * @param turboismHome the turboism home
     * @param emptyDockCleaner the empty dock cleaner
     */
    public RuntimeSettingsFileService(final Path turboismHome, final Runnable emptyDockCleaner) {
        this(turboismHome, emptyDockCleaner, ignored -> {}, ignored -> {}, ignored -> {});
    }

    /**
     * Creates a new {@code RuntimeSettingsFileService} instance.
     *
     * @param turboismHome the turboism home
     * @param emptyDockCleaner the empty dock cleaner
     * @param logLevelChanged the log level changed
     */
    public RuntimeSettingsFileService(
            final Path turboismHome, final Runnable emptyDockCleaner, final Consumer<String> logLevelChanged) {
        this(turboismHome, emptyDockCleaner, logLevelChanged, ignored -> {}, ignored -> {});
    }

    /**
     * Creates a new {@code RuntimeSettingsFileService} instance.
     *
     * @param turboismHome the turboism home
     * @param emptyDockCleaner the empty dock cleaner
     * @param logLevelChanged the log level changed
     * @param logStorageLimitChanged the log storage limit changed
     */
    public RuntimeSettingsFileService(
            final Path turboismHome,
            final Runnable emptyDockCleaner,
            final Consumer<String> logLevelChanged,
            final IntConsumer logStorageLimitChanged) {
        this(turboismHome, emptyDockCleaner, logLevelChanged, logStorageLimitChanged, ignored -> {});
    }

    /**
     * Creates a new {@code RuntimeSettingsFileService} instance.
     *
     * @param turboismHome the turboism home
     * @param emptyDockCleaner the empty dock cleaner
     * @param logLevelChanged the log level changed
     * @param logStorageLimitChanged the log storage limit changed
     * @param configDiagnostic the config diagnostic
     */
    public RuntimeSettingsFileService(
            final Path turboismHome,
            final Runnable emptyDockCleaner,
            final Consumer<String> logLevelChanged,
            final IntConsumer logStorageLimitChanged,
            final Consumer<String> configDiagnostic) {
        this(
                new RuntimeConfigRepository(turboismHome, configDiagnostic),
                emptyDockCleaner,
                logLevelChanged,
                logStorageLimitChanged,
                ignored -> {});
    }

    /**
     * Creates a runtime settings service with an immediate post-commit callback for document archive settings.
     *
     * @param turboismHome Turboism home directory
     * @param emptyDockCleaner callback cleaning empty docks on save
     * @param logLevelChanged callback notified when log level changes
     * @param logStorageLimitChanged callback notified when log storage limit changes
     * @param configDiagnostic sink for config diagnostics
     * @param documentArchiveSettingsChanged callback notified immediately when archive settings are saved
     */
    public RuntimeSettingsFileService(
            final Path turboismHome,
            final Runnable emptyDockCleaner,
            final Consumer<String> logLevelChanged,
            final IntConsumer logStorageLimitChanged,
            final Consumer<String> configDiagnostic,
            final Consumer<DocumentArchiveSettings> documentArchiveSettingsChanged) {
        this(
                new RuntimeConfigRepository(turboismHome, configDiagnostic),
                emptyDockCleaner,
                logLevelChanged,
                logStorageLimitChanged,
                documentArchiveSettingsChanged);
    }

    /**
     * Creates a new {@code RuntimeSettingsFileService} instance.
     *
     * @param config the config
     * @param emptyDockCleaner the empty dock cleaner
     */
    public RuntimeSettingsFileService(final RuntimeConfigRepository config, final Runnable emptyDockCleaner) {
        this(config, emptyDockCleaner, ignored -> {}, ignored -> {}, ignored -> {});
    }

    RuntimeSettingsFileService(
            final RuntimeConfigRepository config,
            final Runnable emptyDockCleaner,
            final Consumer<String> logLevelChanged) {
        this(config, emptyDockCleaner, logLevelChanged, ignored -> {}, ignored -> {});
    }

    RuntimeSettingsFileService(
            final RuntimeConfigRepository config,
            final Runnable emptyDockCleaner,
            final Consumer<String> logLevelChanged,
            final IntConsumer logStorageLimitChanged) {
        this(config, emptyDockCleaner, logLevelChanged, logStorageLimitChanged, ignored -> {});
    }

    RuntimeSettingsFileService(
            final RuntimeConfigRepository config,
            final Runnable emptyDockCleaner,
            final Consumer<String> logLevelChanged,
            final IntConsumer logStorageLimitChanged,
            final Consumer<DocumentArchiveSettings> documentArchiveSettingsChanged) {
        this.config = Objects.requireNonNull(config, "config");
        this.emptyDockCleaner = Objects.requireNonNull(emptyDockCleaner, "emptyDockCleaner");
        this.logLevelChanged = Objects.requireNonNull(logLevelChanged, "logLevelChanged");
        this.logStorageLimitChanged = Objects.requireNonNull(logStorageLimitChanged, "logStorageLimitChanged");
        this.documentArchiveSettingsChanged =
                Objects.requireNonNull(documentArchiveSettingsChanged, "documentArchiveSettingsChanged");
    }

    @Override
    public RuntimeSettings read() {
        synchronized (stateLock) {
            final RuntimeSettings loaded;
            try {
                loaded = readFromConfig();
            } catch (RuntimeException failure) {
                // A rejected/invalid reload after an active value exists preserves that active
                // value and changes neither active nor baseline.
                if (active != null) return active;
                throw failure;
            }
            initializeBaseline(loaded);
            active = loaded;
            return active;
        }
    }

    private RuntimeSettings readFromConfig() {
        final JsonNode root = config.read();
        final JsonNode startup = root.path("hooks").path("startup");
        return new RuntimeSettings(
                root.path("safeMode").asBoolean(false),
                root.path("logLevel").asText("INFO"),
                root.path("maxLogStorageMiB").asInt(RuntimeSettings.DEFAULT_MAX_LOG_STORAGE_MIB),
                startup.path("skipUpdateCheck").asBoolean(true),
                startup.path("skipSplash").asBoolean(true),
                startup.path("skipInformation").asBoolean(true),
                startup.path("separateExportSaveDirectory").asBoolean(false),
                root.path("locale").asText(RuntimeSettings.DEFAULT_LOCALE),
                root.path("useTextIcon").asBoolean(false),
                root.path(RuntimeConfigKeys.WRITE_CONFIG_TO_PROJECT_FILE)
                        .asBoolean(RuntimeSettings.DEFAULT_WRITE_CONFIG_TO_PROJECT_FILE),
                root.path(RuntimeConfigKeys.USE_STANDALONE_FORMAT)
                        .asBoolean(RuntimeSettings.DEFAULT_USE_STANDALONE_FORMAT));
    }

    @Override
    public RuntimeSettings save(final RuntimeSettings settings) {
        final RuntimeSettings requested = Objects.requireNonNull(settings, "settings");
        synchronized (stateLock) {
            // A rejected save throws and changes neither active nor baseline.
            config.update(root -> {
                root.put("safeMode", requested.safeMode());
                root.put("logLevel", requested.logLevel());
                root.put("maxLogStorageMiB", requested.maxLogStorageMiB());
                root.put("locale", requested.locale());
                root.put("useTextIcon", requested.useTextIcon());
                root.put(RuntimeConfigKeys.WRITE_CONFIG_TO_PROJECT_FILE, requested.writeConfigToProjectFile());
                root.put(RuntimeConfigKeys.USE_STANDALONE_FORMAT, requested.useStandaloneFormat());
                final ObjectNode startup = root.withObject("hooks").withObject("startup");
                startup.put("skipUpdateCheck", requested.skipStartupUpdateCheck());
                startup.put("skipSplash", requested.skipStartupSplash());
                startup.put("skipInformation", requested.skipStartupInformation());
                startup.put("separateExportSaveDirectory", requested.separateExportSaveDirectory());
                return root;
            });
            initializeBaseline(requested);
            active = requested;
            notifyAfterCommit(requested);
            return requested;
        }
    }

    /** Callbacks observe committed state; failures are reported without rollback fiction. */
    private void notifyAfterCommit(final RuntimeSettings settings) {
        PostCommitCallbackFailure failure = null;
        try {
            logLevelChanged.accept(settings.logLevel());
        } catch (RuntimeException levelFailure) {
            failure = new PostCommitCallbackFailure(levelFailure);
        }
        try {
            logStorageLimitChanged.accept(settings.maxLogStorageMiB());
        } catch (RuntimeException storageFailure) {
            if (failure == null) {
                failure = new PostCommitCallbackFailure(storageFailure);
            } else {
                failure.addSuppressed(storageFailure);
            }
        }
        try {
            documentArchiveSettingsChanged.accept(
                    new DocumentArchiveSettings(settings.writeConfigToProjectFile(), settings.useStandaloneFormat()));
        } catch (RuntimeException archiveFailure) {
            if (failure == null) {
                failure = new PostCommitCallbackFailure(archiveFailure);
            } else {
                failure.addSuppressed(archiveFailure);
            }
        }
        if (failure != null) throw failure;
    }

    /** The first successful read/save initializes the immutable fallback baseline once. */
    private void initializeBaseline(final RuntimeSettings value) {
        if (baseline == null) baseline = value;
    }

    /** Minimal package-private test seam: the immutable fallback baseline. */
    RuntimeSettings baselineForTest() {
        synchronized (stateLock) {
            return baseline;
        }
    }

    /** Minimal package-private test seam: the last successful active settings. */
    RuntimeSettings activeForTest() {
        synchronized (stateLock) {
            return active;
        }
    }

    static final class PostCommitCallbackFailure extends IllegalStateException {
        PostCommitCallbackFailure(final Throwable cause) {
            super("Runtime settings committed but post-commit callbacks failed", cause);
        }
    }

    @Override
    public DockCleanupResult cleanEmptyDocks() {
        emptyDockCleaner.run();
        return new DockCleanupResult("Empty dock cleanup completed.");
    }
}
