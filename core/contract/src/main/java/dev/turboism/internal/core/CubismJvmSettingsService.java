package dev.turboism.internal.core;

import java.net.URI;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * Runtime-owned launcher preference exposed only to the framework shell.
 *
 * <p>The setting selects the executable used on the next managed Cubism launch;
 * it cannot replace the JVM of the current Cubism process. Keeping this service
 * outside {@code PluginContext} prevents third-party plugins from changing the
 * host executable.</p>
 */
public interface CubismJvmSettingsService {

    /**
     * One page field's persisted selection, startup request, and separately observed current result.
     *
     * @param key the key
     * @param saved the saved
     * @param requested the requested
     * @param source the source
     * @param actual the actual
     * @param pendingRestart the pending restart
     */
    record PerformanceStatus(
            String key, String saved, String requested, String source, String actual, boolean pendingRestart) {}

    /**
     * All fifteen performance fields, with no inferred success for unobserved application.
     *
     * @return the performance statuses
     */
    default java.util.List<PerformanceStatus> performanceStatuses() {
        return java.util.List.of();
    }

    /**
     * The canonical global file edited by the settings page, when available.
     *
     * @return the global config path
     */
    default String globalConfigPath() {
        return "";
    }

    /** Constant for graalvm download URI. */
    URI GRAALVM_DOWNLOAD_URI = URI.create("https://www.graalvm.org/downloads/");
    /** Constant for managed graal version. */
    String MANAGED_GRAAL_VERSION = "25.2.4";
    /** Constant for managed java version. */
    String MANAGED_JAVA_VERSION = "25.0.4";

    /**
     * Reads the persisted JVM selection for the next managed launch.
     *
     * @return the persisted JVM selection for the next managed launch
     */
    CubismJvm read();

    /**
     * Persists the JVM selection for the next managed launch.
     *
     * @param value the JVM mode to persist
     * @return the persisted value
     */
    CubismJvm save(CubismJvm value);

    /**
     * Returns the optional user-configured GraalVM home or Java executable path.
     *
     * @return the optional user-configured GraalVM home or Java executable path
     */
    default String graalVmPath() {
        return "";
    }

    /**
     * Persists an optional user-configured GraalVM home or Java executable path.
     *
     * @param value the value
     * @return the save graal vm path
     */
    default String saveGraalVmPath(final String value) {
        throw new IllegalStateException("Cubism JVM settings are unavailable");
    }

    /**
     * True when the proposed custom path resolves to a GraalVM executable.
     *
     * @param value the value
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean graalVmPathCompatible(final String value) {
        return value == null || value.isBlank();
    }

    /**
     * Detects the GraalVM executable the managed launcher can use.
     *
     * @return an optional graal vm java
     */
    default Optional<Path> graalVmJava() {
        return Optional.empty();
    }

    /**
     * Opt-in session preference: when true the session start disables the
     * host's periodic auto-backup via the verified updateSettings path
     * (crash-recovery trades for no mid-edit backup stalls). Off by default.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean reduceAutoBackup() {
        return false;
    }

    /**
     * The immutable auto-backup request captured for this session, before any edits in Settings.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean startupReduceAutoBackup() {
        return reduceAutoBackup();
    }

    /**
     * Persists the next session auto-backup reduction preference.
     *
     * @param value the value
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean saveReduceAutoBackup(final boolean value) {
        throw new IllegalStateException("Cubism JVM settings are unavailable");
    }

    /**
     * Launcher preference: the garbage collector applied to the next managed
     * Cubism launch. {@link GcMode#G1} is the default and emits no extra GC
     * flag so HotSpot uses its default G1GC. {@link GcMode#ZGC} appends
     * {@code -XX:+UseZGC} with {@code -XX:ZUncommitDelay=15},
     * {@code -XX:ZCollectionInterval=30}, and (under {@link MemoryProfile#SYSTEM})
     * a physical-RAM-derived {@code -XX:SoftMaxHeapSize}. {@link GcMode#SHENANDOAH}
     * appends {@code -XX:+UseShenandoahGC} and the same soft heap bound under
     * {@link MemoryProfile#SYSTEM}. Launch-time setting — takes effect on the
     * next launch only.
     *
     * @return the GC mode
     */
    default GcMode gcMode() {
        return GcMode.G1;
    }

    /**
     * Persists the garbage collector launcher preference.
     *
     * @param value the value
     * @return the save GC mode
     */
    default GcMode saveGcMode(final GcMode value) {
        throw new IllegalStateException("Cubism JVM settings are unavailable");
    }

    /**
     * Launcher preference: the memory tier applied to the next managed Cubism
     * launch. {@link MemoryProfile#SYSTEM} is the default and keeps the official
     * BAT's {@code -XX:MaxRAMPercentage=100} untouched; the capped tiers append
     * an explicit {@code -Xmx} (and, for the fast-soft variant,
     * {@code -XX:SoftRefLRUPolicyMSPerMB}) to the managed JVM options. An
     * explicit {@code -Xmx} already present in the launch command always wins
     * over the profile. A persisted value the runtime does not recognize reads
     * back as {@link MemoryProfile#SYSTEM}. Launch-time setting — takes effect
     * on the next launch only.
     *
     * @return the memory profile
     */
    default MemoryProfile memoryProfile() {
        return MemoryProfile.SYSTEM;
    }

    /**
     * Persists the memory-profile launcher preference.
     *
     * @param value the value
     * @return the save memory profile
     */
    default MemoryProfile saveMemoryProfile(final MemoryProfile value) {
        throw new IllegalStateException("Cubism JVM settings are unavailable");
    }

    /**
     * Reports whether a GraalVM executable is currently available for managed launches.
     *
     * @return whether {@link #graalVmJava()} currently resolves an executable
     */
    default boolean graalVmAvailable() {
        return graalVmJava().isPresent();
    }

    /**
     * Returns the state of the Turboism-managed runtime, excluding external installations.
     *
     * @return the state of the Turboism-managed runtime, excluding external installations
     */
    default ManagedRuntimeStatus managedRuntimeStatus() {
        return ManagedRuntimeStatus.unavailable();
    }

    /**
     * Starts one explicit managed-runtime installation.
     *
     * @return the install managed runtime
     */
    default ManagedRuntimeOperation installManagedRuntime() {
        throw new IllegalStateException("managed GraalVM installation is unavailable");
    }

    /**
     * Revalidates the installed managed runtime and its isolated host.
     *
     * @return the verify managed runtime
     */
    default ManagedRuntimeStatus verifyManagedRuntime() {
        return managedRuntimeStatus();
    }

    /**
     * Removes only the Turboism-managed runtime.
     *
     * @return the remove managed runtime
     */
    default ManagedRuntimeStatus removeManagedRuntime() {
        throw new IllegalStateException("managed GraalVM removal is unavailable");
    }

    /**
     * Returns a fail-closed sentinel service when Cubism JVM settings cannot be persisted.
     *
     * @return a service reporting the GraalVM default on {@link #read()} and refusing
     *         {@link #save(CubismJvm)} with {@link IllegalStateException}
     */
    static CubismJvmSettingsService unavailable() {
        return new CubismJvmSettingsService() {
            @Override
            public CubismJvm read() {
                return CubismJvm.GRAALVM;
            }

            @Override
            public CubismJvm save(final CubismJvm value) {
                throw new IllegalStateException("Cubism JVM settings are unavailable");
            }
        };
    }

    /** Lifecycle state of the Turboism-managed GraalVM runtime. */
    enum ManagedRuntimeState {
        /** Nothing is installed. */
        ABSENT,
        /** An install operation is in flight. */
        INSTALLING,
        /** The managed runtime is installed and verified. */
        READY,
        /** The last operation failed. */
        FAILED,
        /** The last operation was cancelled. */
        CANCELLED,
        /** Managed installation is not supported on this runtime. */
        UNSUPPORTED
    }

    /**
     * Point-in-time view of the managed runtime: {@code state}, detected versions and
     * executable, transfer progress in bytes, and a stable diagnostic {@code code} with a
     * human-readable {@code message}. Progress must satisfy
     * {@code 0 <= completedBytes <= totalBytes}.
     *
     * @param state the state
     * @param version the version
     * @param javaVersion the java version
     * @param javaExecutable the java executable
     * @param completedBytes the completed bytes
     * @param totalBytes the total bytes
     * @param code the code
     * @param message the detail message
     */
    record ManagedRuntimeStatus(
            ManagedRuntimeState state,
            String version,
            String javaVersion,
            Optional<Path> javaExecutable,
            long completedBytes,
            long totalBytes,
            String code,
            String message) {
        /**
         * Creates a new {@code ManagedRuntimeStatus} instance.
         *
         * @param state the state
         * @param version the version
         * @param javaVersion the java version
         * @param javaExecutable the java executable
         * @param completedBytes the completed bytes
         * @param totalBytes the total bytes
         * @param code the code
         * @param message the detail message
         */
        public ManagedRuntimeStatus {
            state = java.util.Objects.requireNonNull(state, "state");
            version = java.util.Objects.requireNonNullElse(version, "");
            javaVersion = java.util.Objects.requireNonNullElse(javaVersion, "");
            javaExecutable = java.util.Objects.requireNonNull(javaExecutable, "javaExecutable");
            code = java.util.Objects.requireNonNullElse(code, "");
            message = java.util.Objects.requireNonNullElse(message, "");
            if (completedBytes < 0L || totalBytes < 0L || completedBytes > totalBytes) {
                throw new IllegalArgumentException("managed runtime progress is invalid");
            }
        }

        static ManagedRuntimeStatus unavailable() {
            return new ManagedRuntimeStatus(
                    ManagedRuntimeState.UNSUPPORTED,
                    "",
                    "",
                    Optional.empty(),
                    0L,
                    0L,
                    "GRAAL_RUNTIME_UNAVAILABLE",
                    "Managed GraalVM installation is unavailable.");
        }
    }

    /** Handle for one in-flight managed-runtime operation. */
    interface ManagedRuntimeOperation {
        /**
         * Returns the latest observed managed-runtime status.
         *
         * @return the latest observed status
         */
        ManagedRuntimeStatus status();

        /**
         * Registers a listener notified when the managed-runtime status changes.
         *
         * <p>The default implementation is a no-op so existing implementations remain binary- and
         * source-compatible.</p>
         *
         * @param listener status consumer notified on updates
         * @return a runnable that detaches {@code listener}
         */
        default Runnable onStatus(final java.util.function.Consumer<ManagedRuntimeStatus> listener) {
            java.util.Objects.requireNonNull(listener, "listener");
            return () -> {};
        }

        /**
         * Returns a completion stage that resolves with the terminal operation status.
         *
         * @return a stage completing with the terminal status
         */
        CompletionStage<ManagedRuntimeStatus> completion();

        /**
         * Requests cancellation of this in-flight managed-runtime operation.
         *
         * @return whether this call requested cancellation before terminal completion
         */
        boolean cancel();
    }

    /** Which JVM the managed launcher should start Cubism on. */
    enum CubismJvm {
        /** Graalvm option. */
        GRAALVM("graalvm"),
        /** Bundled option. */
        BUNDLED("bundled");

        private final String configValue;

        CubismJvm(final String configValue) {
            this.configValue = configValue;
        }

        /**
         * Returns the normalized persisted configuration value for this JVM mode.
         *
         * @return the normalized persisted configuration value
         */
        public String configValue() {
            return configValue;
        }

        /**
         * Resolves a Cubism JVM mode from persisted configuration.
         *
         * @param value persisted value
         * @return the matching JVM mode
         * @throws IllegalArgumentException when the value is unsupported
         */
        public static CubismJvm fromConfig(final String value) {
            final String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
            for (CubismJvm candidate : values()) {
                if (candidate.configValue.equals(normalized)) return candidate;
            }
            throw new IllegalArgumentException("unsupported Cubism JVM: " + value);
        }
    }

    /**
     * Which garbage collector the managed launcher configures for the next
     * Cubism start. {@link #G1} emits no collector flag and relies on HotSpot's
     * default G1GC. {@link #ZGC} enables ZGC with prompt heap uncommit and soft
     * heap bounds. {@link #SHENANDOAH} enables Shenandoah GC with the same soft
     * heap bound under {@link MemoryProfile#SYSTEM}.
     */
    enum GcMode {
        /** G 1 option. */
        G1("g1"),
        /** Zgc option. */
        ZGC("zgc"),
        /** Shenandoah option. */
        SHENANDOAH("shenandoah");

        private final String configValue;

        GcMode(final String configValue) {
            this.configValue = configValue;
        }

        /**
         * Returns the normalized persisted configuration value for this GC mode.
         *
         * @return the normalized persisted configuration value
         */
        public String configValue() {
            return configValue;
        }

        /**
         * Resolves a GC mode from persisted configuration.
         *
         * @param value persisted value
         * @return the matching GC mode
         * @throws IllegalArgumentException when the value is unsupported
         */
        public static GcMode fromConfig(final String value) {
            final String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
            for (GcMode candidate : values()) {
                if (candidate.configValue.equals(normalized)) return candidate;
            }
            throw new IllegalArgumentException("unsupported GC mode: " + value);
        }

        /**
         * Fail-closed resolution for reads: an absent, blank, or unrecognized
         * persisted value yields {@link #G1}.
         *
         * @param value the value
         * @return the resulting {@code GcMode}
         */
        public static GcMode fromConfigOrG1(final String value) {
            try {
                return fromConfig(value);
            } catch (IllegalArgumentException unsupported) {
                return G1;
            }
        }
    }

    /**
     * Which heap/soft-cache tier the managed launcher applies to the next
     * Cubism start. {@link #SYSTEM} emits no extra option, so the official BAT
     * keeps sizing the heap with {@code -XX:MaxRAMPercentage=100}.
     * {@link #BALANCED_4G} sets an explicit {@code -Xmx4g}; under a bounded heap
     * the collector can finally trigger the host's existing soft-reference
     * cache release. {@link #BALANCED_4G_FAST_SOFT} additionally shortens the
     * soft-reference LRU clock via {@code -XX:SoftRefLRUPolicyMSPerMB=100}.
     * The tiers compose with the ZGC toggle and never override an explicit
     * {@code -Xmx} already present in the launch command.
     */
    enum MemoryProfile {
        /** System option. */
        SYSTEM("system"),
        /** Balanced 4g option. */
        BALANCED_4G("balanced4g"),
        /** Balanced 4g fast soft option. */
        BALANCED_4G_FAST_SOFT("balanced4gFastSoft");

        private final String configValue;

        MemoryProfile(final String configValue) {
            this.configValue = configValue;
        }

        /**
         * Returns the normalized persisted configuration value for this memory profile.
         *
         * @return the normalized persisted configuration value
         */
        public String configValue() {
            return configValue;
        }

        /**
         * Resolves a memory profile from persisted configuration.
         *
         * @param value persisted value
         * @return the matching profile
         * @throws IllegalArgumentException when the value is unsupported
         */
        public static MemoryProfile fromConfig(final String value) {
            final String normalized = value == null ? "" : value.trim();
            for (MemoryProfile candidate : values()) {
                if (candidate.configValue.equals(normalized)) return candidate;
            }
            throw new IllegalArgumentException("unsupported memory profile: " + value);
        }

        /**
         * Fail-closed resolution for reads: an absent, blank, or unrecognized
         * persisted value yields {@link #SYSTEM} rather than an exception, so a
         * corrupt preference can never widen the heap policy beyond stock.
         *
         * @param value the value
         * @return the resulting {@code MemoryProfile}
         */
        public static MemoryProfile fromConfigOrSystem(final String value) {
            try {
                return fromConfig(value);
            } catch (IllegalArgumentException unsupported) {
                return SYSTEM;
            }
        }
    }
}
