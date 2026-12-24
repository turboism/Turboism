package dev.turboism.internal.core;

import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/**
 * Runtime-owned update handoff consumed by the framework shell.
 *
 * <p>This is deliberately not part of the public SDK. The runtime owns network
 * transport, validation, persistence, scheduling, and cancellation; core only
 * receives immutable presentation state and invokes the explicitly user-driven
 * operations.</p>
 */
public interface CoreUpdateService extends AutoCloseable {

    /** Constant for manual check action ID. */
    String MANUAL_CHECK_ACTION_ID = "turboism.core.update.check";
    /** Constant for download action ID. */
    String DOWNLOAD_ACTION_ID = "turboism.core.update.download";
    /** Constant for channel stable. */
    String CHANNEL_STABLE = "stable";
    /** Constant for channel beta. */
    String CHANNEL_BETA = "beta";
    /** Constant for selectable channels. */
    List<String> SELECTABLE_CHANNELS = List.of(CHANNEL_STABLE, CHANNEL_BETA);

    /**
     * Checks whether {@code channel} is selectable for framework updates.
     *
     * @param channel wire channel name
     * @return {@code true} when the channel supports signed self-update selection
     */
    static boolean isSelectableChannel(final String channel) {
        return SELECTABLE_CHANNELS.contains(channel);
    }

    /** Lifecycle state of the update handoff surfaced to the shell. */
    enum Status {
        /** No check has run or the result was dismissed. */
        IDLE,
        /** A check is in flight. */
        CHECKING,
        /** A newer framework build is available. */
        UPDATE_AVAILABLE,
        /** The latest check found nothing newer. */
        UP_TO_DATE,
        /** No update implementation is present. */
        UNAVAILABLE,
        /** Automatic checks are turned off. */
        DISABLED,
        /** The service has been closed. */
        CLOSED
    }

    /**
     * Immutable state safe to hand to UI code.
     *
     * @param status the status
     * @param localVersion the local version
     * @param availableVersion the available version
     * @param availableBuildNumber the available build number
     * @param userInitiated the user initiated
     * @param reminder the reminder
     * @param downloadUrl the download URL
     * @param assetName the asset name
     * @param releaseNotes the release notes
     */
    record Snapshot(
            Status status,
            String localVersion,
            Optional<String> availableVersion,
            OptionalLong availableBuildNumber,
            boolean userInitiated,
            boolean reminder,
            Optional<String> downloadUrl,
            Optional<String> assetName,
            Map<String, String> releaseNotes) {
        /**
         * Creates a discovery snapshot without optional release notes, for legacy callers.
         *
         * @param status the status
         * @param localVersion the local version
         * @param availableVersion the available version
         * @param availableBuildNumber the available build number
         * @param userInitiated the user initiated
         * @param reminder the reminder
         * @param downloadUrl the download URL
         * @param assetName the asset name
         */
        public Snapshot(
                final Status status,
                final String localVersion,
                final Optional<String> availableVersion,
                final OptionalLong availableBuildNumber,
                final boolean userInitiated,
                final boolean reminder,
                final Optional<String> downloadUrl,
                final Optional<String> assetName) {
            this(
                    status,
                    localVersion,
                    availableVersion,
                    availableBuildNumber,
                    userInitiated,
                    reminder,
                    downloadUrl,
                    assetName,
                    Map.of());
        }

        /**
         * Creates a new {@code Snapshot} instance.
         *
         * @param status the status
         * @param localVersion the local version
         * @param availableVersion the available version
         * @param availableBuildNumber the available build number
         * @param userInitiated the user initiated
         * @param reminder the reminder
         */
        public Snapshot(
                final Status status,
                final String localVersion,
                final Optional<String> availableVersion,
                final OptionalLong availableBuildNumber,
                final boolean userInitiated,
                final boolean reminder) {
            this(
                    status,
                    localVersion,
                    availableVersion,
                    availableBuildNumber,
                    userInitiated,
                    reminder,
                    Optional.empty(),
                    Optional.empty());
        }

        /**
         * Creates a new {@code Snapshot} instance.
         *
         * @param status the status
         * @param localVersion the local version
         * @param availableVersion the available version
         * @param availableBuildNumber the available build number
         * @param userInitiated the user initiated
         * @param reminder the reminder
         * @param downloadUrl the download URL
         * @param assetName the asset name
         * @param releaseNotes the release notes
         */
        public Snapshot {
            status = Objects.requireNonNull(status, "status");
            localVersion = Objects.requireNonNull(localVersion, "localVersion");
            availableVersion = Objects.requireNonNull(availableVersion, "availableVersion");
            availableBuildNumber = Objects.requireNonNull(availableBuildNumber, "availableBuildNumber");
            downloadUrl = Objects.requireNonNull(downloadUrl, "downloadUrl");
            assetName = Objects.requireNonNull(assetName, "assetName");
            releaseNotes = Map.copyOf(Objects.requireNonNull(releaseNotes, "releaseNotes"));
            if (availableVersion.isPresent() && availableVersion.orElseThrow().isBlank()) {
                throw new IllegalArgumentException("availableVersion must not be blank");
            }
            if (status != Status.UPDATE_AVAILABLE
                    && (availableVersion.isPresent() || availableBuildNumber.isPresent())) {
                throw new IllegalArgumentException("an available candidate is only valid for UPDATE_AVAILABLE");
            }
            if (availableBuildNumber.isPresent() && availableBuildNumber.getAsLong() <= 0) {
                throw new IllegalArgumentException("availableBuildNumber must be positive");
            }
            if (reminder && status != Status.UPDATE_AVAILABLE) {
                throw new IllegalArgumentException("reminder requires UPDATE_AVAILABLE");
            }
        }

        /**
         * Creates an idle snapshot for a local framework identity.
         *
         * @param localVersion the local version
         * @return the idle
         */
        public static Snapshot idle(final String localVersion) {
            return new Snapshot(
                    Status.IDLE,
                    localVersion,
                    Optional.empty(),
                    OptionalLong.empty(),
                    false,
                    false,
                    Optional.empty(),
                    Optional.empty());
        }

        /**
         * Returns the advertised candidate identity for display, e.g. {@code 0.43.11 (Build 5)}.
         *
         * @return an optional available identity
         */
        public Optional<String> availableIdentity() {
            if (availableVersion.isEmpty()) return Optional.empty();
            if (availableBuildNumber.isEmpty()) return availableVersion;
            return Optional.of(availableVersion.orElseThrow() + " (Build " + availableBuildNumber.getAsLong() + ")");
        }

        /**
         * Returns notes in the UI language, falling back to English or an empty string when absent.
         *
         * @param locale the locale
         * @return the notes for
         */
        public String notesFor(final Locale locale) {
            return releaseNotes.getOrDefault(
                    Objects.requireNonNull(locale, "locale").getLanguage(), releaseNotes.getOrDefault("en", ""));
        }
    }

    /**
     * Optional in-application installation path. Legacy services remain read-only discovery.
     *
     * @return the framework updates
     */
    default CoreFrameworkUpdates frameworkUpdates() {
        return CoreFrameworkUpdates.unavailable();
    }

    /**
     * One in-place installable release of the active update channel.
     *
     * @param version published version text, for example {@code 0.70.2}
     * @param buildNumber authoritative build number of that release
     */
    record VersionOption(String version, long buildNumber) {
        /**
         * Creates a new {@code VersionOption} instance.
         *
         * @param version the version
         * @param buildNumber the build number
         */
        public VersionOption {
            Objects.requireNonNull(version, "version");
            if (version.isBlank()) throw new IllegalArgumentException("version must not be blank");
            if (buildNumber <= 0) throw new IllegalArgumentException("buildNumber must be positive");
        }
    }

    /**
     * Returns releases of the active channel newer than the installed build, newest first.
     *
     * <p>The first option is the channel's latest release. An empty list means no in-place
     * update is available, including when the latest release has no signed framework manifest.</p>
     *
     * @return immutable ordered installable versions
     */
    default List<VersionOption> installableVersions() {
        return List.of();
    }

    /**
     * Persisted update preferences exposed to the shell: automatic checks and target channel.
     *
     * @param automaticChecksEnabled the automatic checks enabled
     * @param selectedChannel the selected channel
     */
    record Preferences(boolean automaticChecksEnabled, Optional<String> selectedChannel) {
        /**
         * Validates the optional selectable update channel wire name.
         *
         * @param automaticChecksEnabled the automatic checks enabled
         * @param selectedChannel the selected channel
         */
        public Preferences {
            selectedChannel = Objects.requireNonNull(selectedChannel, "selectedChannel");
            if (selectedChannel.isPresent() && !isSelectableChannel(selectedChannel.get())) {
                throw new IllegalArgumentException("unsupported update channel: " + selectedChannel.get());
            }
        }

        /**
         * Creates preferences without overriding any stored update channel.
         *
         * @param automaticChecksEnabled the automatic checks enabled
         */
        public Preferences(final boolean automaticChecksEnabled) {
            this(automaticChecksEnabled, Optional.empty());
        }

        /**
         * Creates preferences with an explicit selectable update channel.
         *
         * @param automaticChecksEnabled the automatic checks enabled
         * @param updateChannel the update channel
         */
        public Preferences(final boolean automaticChecksEnabled, final String updateChannel) {
            this(automaticChecksEnabled, Optional.of(Objects.requireNonNull(updateChannel, "updateChannel")));
        }

        /**
         * Returns the selected channel wire name, falling back to {@link #CHANNEL_STABLE}.
         *
         * @return {@link #CHANNEL_STABLE} or {@link #CHANNEL_BETA}
         */
        public String updateChannel() {
            return selectedChannel.orElse(CHANNEL_STABLE);
        }
    }

    /**
     * Result of a preference write; false never claims that the value was saved.
     *
     * @param saved the saved
     * @param message the detail message
     */
    record PreferenceSaveResult(boolean saved, String message) {
        /**
         * Creates a new {@code PreferenceSaveResult} instance.
         *
         * @param saved the saved
         * @param message the detail message
         */
        public PreferenceSaveResult {
            message = Objects.requireNonNull(message, "message");
        }

        /**
         * Returns a successful preference-save result.
         *
         * @return the success
         */
        public static PreferenceSaveResult success() {
            return new PreferenceSaveResult(true, "Automatic update checks saved.");
        }

        /**
         * Returns a failed preference-save result with an actionable message.
         *
         * @param message the detail message
         * @return the failed
         */
        public static PreferenceSaveResult failed(final String message) {
            return new PreferenceSaveResult(false, Objects.requireNonNull(message, "message"));
        }
    }

    /**
     * Whether the runtime supplied a real update implementation.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean available();

    /**
     * @return the current immutable update state
     */
    Snapshot snapshot();

    /**
     * @return the persisted update preferences; {@code selectedChannel} is the stored override, if any
     */
    Preferences preferences();

    /** Starts the delayed automatic-check lifecycle after UI contributions are ready. */
    void start();

    /**
     * Starts or joins one non-blocking user-requested check.
     *
     * @return the check manual
     */
    CompletionStage<Snapshot> checkManual();

    /**
     * Persists the independent Turboism automatic-check preference.
     *
     * @param preferences the preferences
     * @return the save preferences
     */
    PreferenceSaveResult savePreferences(Preferences preferences);

    /**
     * Registers a listener owned by the caller's disposable scope.
     *
     * @param listener the listener
     * @return the subscribe
     */
    Registration subscribe(Consumer<Snapshot> listener);

    @Override
    void close();

    /**
     * Source-compatible alias for callers that prefer verb-first terminology.
     *
     * @return the manual check
     */
    default CompletionStage<Snapshot> manualCheck() {
        return checkManual();
    }

    /**
     * Source-compatible convenience for the single preference exposed by this seam.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean automaticChecksEnabled() {
        return preferences().automaticChecksEnabled();
    }

    /**
     * Returns the selected framework update channel wire name.
     *
     * @return {@link #CHANNEL_STABLE} or {@link #CHANNEL_BETA}
     */
    default String updateChannel() {
        return preferences().updateChannel();
    }
    /**
     * Saves the selected framework update channel while keeping automatic check preference unchanged.
     *
     * @param channel target channel wire name
     * @return persistence outcome
     */
    default PreferenceSaveResult saveUpdateChannel(final String channel) {
        return savePreferences(new Preferences(automaticChecksEnabled(), channel));
    }

    /**
     * Source-compatible convenience for toggling the independent preference.
     *
     * @param enabled the enabled
     * @return the save automatic checks enabled
     */
    default PreferenceSaveResult saveAutomaticChecksEnabled(final boolean enabled) {
        return savePreferences(new Preferences(enabled, preferences().selectedChannel()));
    }

    /**
     * Compatibility implementation for existing core-only tests and constructors.
     *
     * @return the unavailable
     */
    static CoreUpdateService unavailable() {
        return Unavailable.INSTANCE;
    }

    /**
     * Always-unavailable implementation: a fixed {@link Status#UNAVAILABLE} snapshot, no-op
     * lifecycle, a completed manual-check stage, and preference saves that always fail.
     */
    final class Unavailable implements CoreUpdateService {
        private static final Unavailable INSTANCE = new Unavailable();
        private static final Snapshot SNAPSHOT = new Snapshot(
                Status.UNAVAILABLE,
                "unknown",
                Optional.empty(),
                OptionalLong.empty(),
                false,
                false,
                Optional.empty(),
                Optional.empty());
        private static final Preferences PREFERENCES = new Preferences(true, CHANNEL_STABLE);

        private Unavailable() {}

        @Override
        public boolean available() {
            return false;
        }

        @Override
        public Snapshot snapshot() {
            return SNAPSHOT;
        }

        @Override
        public Preferences preferences() {
            return PREFERENCES;
        }

        @Override
        public void start() {}

        @Override
        public CompletionStage<Snapshot> checkManual() {
            return CompletableFuture.completedFuture(SNAPSHOT);
        }

        @Override
        public PreferenceSaveResult savePreferences(final Preferences preferences) {
            Objects.requireNonNull(preferences, "preferences");
            return PreferenceSaveResult.failed("Automatic update checks are unavailable.");
        }

        @Override
        public Registration subscribe(final Consumer<Snapshot> listener) {
            Objects.requireNonNull(listener, "listener");
            return () -> {};
        }

        @Override
        public void close() {}
    }
}
