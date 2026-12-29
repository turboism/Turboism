package dev.turboism.internal.core;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Runtime-supplied private management seam for the framework shell only. */
public interface CorePluginManagement extends AutoCloseable {
    /** Constant for core plugin ID. */
    String CORE_PLUGIN_ID = "turboism.core";

    /**
     * Returns the catalog of plugins known to the runtime.
     *
     * @return the catalog of plugins known to the runtime — live plugins, installed archives,
     *         and entries with pending operations — sorted with the core plugin first; desired
     *         state reflects configuration and never means a pending change already applied
     */
    List<PluginInfo> plugins();

    /**
     * Returns the startup window timing summary from the most recent plugin load pass, if available.
     *
     * @return the startup timing summary, or empty when no startup load summary has been recorded
     */
    default Optional<StartupSummary> startupSummary() {
        return Optional.empty();
    }

    /**
     * Returns detailed metadata for a known plugin.
     *
     * @param pluginId the plugin to describe
     * @return the plugin's details, or empty when the id is unknown; this default exposes only
     *         the plugin-list metadata, so extended fields are empty — implementations may
     *         return richer detail from the installed archive
     */
    default Optional<PluginDetails> details(final String pluginId) {
        return plugins().stream()
                .filter(plugin -> plugin.id().equals(pluginId))
                .findFirst()
                .map(PluginDetails::summary);
    }
    /**
     * Runs the interactive package-pick-and-stage flow on the calling thread.
     *
     * @return the accepted/rejected outcome; acceptance means the install is journalled for the
     *         next launch, not that the plugin is already installed
     */
    OperationResult install();

    /**
     * Starts the install flow and delivers its outcome to {@code completion}.
     *
     * <p>This default runs {@link #install()} synchronously on the calling thread;
     * implementations may dispatch the pick and staging asynchronously.</p>
     *
     * @param completion receives exactly one outcome
     */
    default void requestInstall(final java.util.function.Consumer<OperationResult> completion) {
        completion.accept(install());
    }

    /**
     * Installs one local plugin package ({@code .jar} or {@code .zip}) directly from the given
     * filesystem path without opening a modal file chooser.
     *
     * @param packagePath local plugin package path
     * @param completion receives exactly one outcome
     */
    default void requestInstallPath(
            final java.nio.file.Path packagePath, final java.util.function.Consumer<OperationResult> completion) {
        java.util.Objects.requireNonNull(completion, "completion");
        completion.accept(OperationResult.rejected(
                "PLUGIN_OPERATION_UNAVAILABLE", "Direct local package installation is unavailable."));
    }

    /**
     * Installs one or more local plugin packages ({@code .jar} or {@code .zip}) sequentially from
     * the given filesystem paths without opening a modal file chooser.
     *
     * @param packagePaths ordered local plugin package paths
     * @param completion receives the aggregated outcome once all paths have been processed
     */
    default void requestInstallPaths(
            final List<java.nio.file.Path> packagePaths,
            final java.util.function.Consumer<OperationResult> completion) {
        java.util.Objects.requireNonNull(completion, "completion");
        if (packagePaths == null || packagePaths.isEmpty()) {
            completion.accept(
                    OperationResult.rejected("PLUGIN_INSTALL_CANCELLED", "No plugin packages were provided."));
            return;
        }
        if (packagePaths.size() == 1) {
            requestInstallPath(packagePaths.get(0), completion);
            return;
        }
        completion.accept(OperationResult.rejected(
                "PLUGIN_OPERATION_UNAVAILABLE", "Direct local package installation is unavailable."));
    }

    /**
     * Stages the removal of an installed plugin.
     *
     * @param pluginId the plugin to remove
     * @return the accepted/rejected outcome; acceptance means the uninstall is journalled for
     *         the next launch — the plugin stays live for this session
     */
    OperationResult uninstall(String pluginId);

    /**
     * Stages or hot-applies the removal of multiple installed non-core plugins.
     *
     * @param pluginIds the plugin IDs to remove; core plugin IDs are ignored when mixed with
     *     third-party plugins
     * @return the aggregated accepted/rejected outcome summarizing immediately applied, pending
     *     restart, and failed items
     */
    default OperationResult uninstallBatch(final Collection<String> pluginIds) {
        return OperationResult.rejected("PLUGIN_OPERATION_UNAVAILABLE", "Bulk plugin uninstall is unavailable.");
    }

    /**
     * Records the desired enabled state of an installed plugin.
     *
     * @param pluginId the plugin to enable or disable
     * @param enabled the desired state
     * @return the accepted/rejected outcome; acceptance means the change applies from the next
     *         launch, not immediately
     */
    OperationResult setEnabled(String pluginId, boolean enabled);

    /**
     * Records the desired enabled state for multiple installed non-core plugins in one atomic
     * configuration update and hot-loads or hot-unloads plugins where supported.
     *
     * @param pluginIds the plugin IDs to enable or disable; core plugin IDs are ignored when
     *     mixed with third-party plugins
     * @param enabled the desired enabled state for all specified non-core plugins
     * @return the aggregated accepted/rejected outcome summarizing immediately applied, pending
     *     restart, and failed items
     */
    default OperationResult setEnabledBatch(final Collection<String> pluginIds, final boolean enabled) {
        return OperationResult.rejected("PLUGIN_OPERATION_UNAVAILABLE", "Bulk plugin state update is unavailable.");
    }

    /**
     * Disables every installed non-core plugin in one atomic configuration update and hot-unloads
     * active plugins where supported.
     *
     * @return the accepted/rejected outcome
     */
    default OperationResult disableAll() {
        return OperationResult.rejected("PLUGIN_OPERATION_UNAVAILABLE", "Bulk plugin disable is unavailable.");
    }

    /**
     * Returns the current non-destructive restricted mode (Safe Mode) status.
     *
     * @return the current restricted mode status, distinguishing persisted Safe Mode, session-only
     *     Safe Mode overrides, paused third-party plugins, and plugins requiring a restart
     */
    default RestrictedModeStatus restrictedModeStatus() {
        return RestrictedModeStatus.inactive();
    }

    /**
     * Enables or disables non-destructive restricted mode without modifying {@code disabledPlugins}.
     *
     * <p>Entering restricted mode persists {@code safeMode=true} and hot-unloads active
     * hot-reload-safe third-party plugins in reverse dependency order. Exiting restricted mode
     * persists {@code safeMode=false} (leaving {@code config.json} untouched when only a
     * session-only Safe Mode override is active) and hot-loads installed, configured-enabled
     * hot-reload-safe third-party plugins in dependency order.</p>
     *
     * @param enabled {@code true} to enter restricted mode, {@code false} to exit restricted mode
     *     and restore enabled third-party plugins
     * @return the accepted/rejected outcome summarizing immediate hot-applied and restart-required
     *     plugins
     */
    default OperationResult setRestrictedMode(final boolean enabled) {
        return OperationResult.rejected("PLUGIN_OPERATION_UNAVAILABLE", "Restricted mode is unavailable.");
    }

    /**
     * Snapshot of non-destructive restricted mode (Safe Mode) state for the plugin manager.
     *
     * @param persistedSafeMode whether {@code safeMode} is persisted as {@code true} in
     *     {@code config.json}
     * @param sessionSafeMode whether this session was launched with a session-only Safe Mode
     *     override
     * @param active whether restricted mode is currently isolating third-party plugins in this
     *     session
     * @param pausedCount number of installed, configured-enabled third-party plugins currently
     *     paused by restricted mode
     * @param restartRequiredCount number of installed third-party plugins whose isolation or
     *     restoration still requires restarting Cubism
     */
    record RestrictedModeStatus(
            boolean persistedSafeMode,
            boolean sessionSafeMode,
            boolean active,
            int pausedCount,
            int restartRequiredCount) {
        /**
         * Creates a new {@code RestrictedModeStatus} instance.
         *
         * @param persistedSafeMode whether {@code safeMode} is persisted as {@code true}
         * @param sessionSafeMode whether a session-only Safe Mode override is active
         * @param active whether restricted mode is currently isolating third-party plugins
         * @param pausedCount number of paused enabled third-party plugins, non-negative
         * @param restartRequiredCount number of plugins requiring restart, non-negative
         */
        public RestrictedModeStatus {
            if (pausedCount < 0) throw new IllegalArgumentException("pausedCount must not be negative");
            if (restartRequiredCount < 0) {
                throw new IllegalArgumentException("restartRequiredCount must not be negative");
            }
        }

        /**
         * Returns an inactive restricted mode status with zero paused and restart-required plugins.
         *
         * @return inactive restricted mode status
         */
        public static RestrictedModeStatus inactive() {
            return new RestrictedModeStatus(false, false, false, 0, 0);
        }
    }

    /**
     * Resets quarantined event subscriber routes for a currently loaded plugin so normal delivery
     * can resume without restarting the host session.
     *
     * @param pluginId the plugin whose quarantined event routes should be cleared
     * @return the accepted/rejected outcome
     */
    default OperationResult resetQuarantinedEventRoutes(final String pluginId) {
        return OperationResult.rejected("PLUGIN_OPERATION_UNAVAILABLE", "Event route recovery is unavailable.");
    }

    /**
     * Worker-thread snapshot for explicit review; contains no staging paths or executable authority.
     *
     * @return the pending changes
     */
    default PendingChanges pendingChanges() {
        return new PendingChanges("", "PLUGIN_PENDING_UNAVAILABLE", List.of());
    }

    /**
     * Cancels only the exact reviewed intent, never installed plugin bytes. Must run on a worker.
     *
     * @param expectedSnapshot the expected snapshot
     * @return the discard pending changes
     */
    default OperationResult discardPendingChanges(final String expectedSnapshot) {
        return OperationResult.rejected("PLUGIN_PENDING_UNAVAILABLE", "Pending changes are unavailable.");
    }

    /**
     * Display-only description of one journalled plugin change, without executable paths.
     *
     * @param pluginId plugin whose next-launch state would change
     * @param operation pending operation name
     * @param version version associated with the pending change, empty when no version is recorded
     */
    record PendingChange(String pluginId, String operation, String version) {}

    /**
     * Opaque, root-bound staleness witness; it is not a signature or authorization token.
     *
     * @param snapshot the snapshot
     * @param code the code
     * @param changes the changes
     */
    record PendingChanges(String snapshot, String code, List<PendingChange> changes) {
        /**
         * Creates a new {@code PendingChanges} instance.
         *
         * @param snapshot the snapshot
         * @param code the code
         * @param changes the changes
         */
        public PendingChanges {
            snapshot = snapshot == null ? "" : snapshot;
            code = java.util.Objects.requireNonNull(code, "code");
            changes = List.copyOf(changes);
        }
    }

    @Override
    default void close() {}

    /**
     * Single-plugin startup timing metrics captured during plugin loading.
     *
     * @param loadMillis total plugin load duration in milliseconds, non-negative
     * @param edtCalls number of EDT dispatches performed on the loader worker thread, non-negative
     * @param edtWaitMillis total milliseconds spent waiting on the EDT during load, non-negative
     * @param phaseTimeline trimmed per-phase timing breakdown string, empty when unavailable
     */
    record StartupMetrics(long loadMillis, long edtCalls, long edtWaitMillis, String phaseTimeline) {
        /**
         * Creates a new {@code StartupMetrics} instance.
         *
         * @param loadMillis total plugin load duration in milliseconds
         * @param edtCalls number of EDT dispatches performed during load
         * @param edtWaitMillis total milliseconds spent waiting on the EDT during load
         * @param phaseTimeline per-phase timing breakdown string
         */
        public StartupMetrics {
            if (loadMillis < 0L) throw new IllegalArgumentException("loadMillis must not be negative");
            if (edtCalls < 0L) throw new IllegalArgumentException("edtCalls must not be negative");
            if (edtWaitMillis < 0L) throw new IllegalArgumentException("edtWaitMillis must not be negative");
            phaseTimeline = phaseTimeline == null ? "" : phaseTimeline.trim();
        }
    }

    /**
     * Aggregated startup timing summary for a full plugin load pass.
     *
     * @param loadWindowMillis wall-clock duration of the plugin load pass in milliseconds, non-negative
     * @param workerBusyMillis cumulative worker-thread busy time across loaded plugins in milliseconds, non-negative
     * @param edtWaitMillis total milliseconds spent waiting on the EDT during the load pass, non-negative
     */
    record StartupSummary(long loadWindowMillis, long workerBusyMillis, long edtWaitMillis) {
        /**
         * Creates a new {@code StartupSummary} instance.
         *
         * @param loadWindowMillis wall-clock duration of the plugin load pass in milliseconds
         * @param workerBusyMillis cumulative worker-thread busy time in milliseconds
         * @param edtWaitMillis total EDT wait time in milliseconds
         */
        public StartupSummary {
            if (loadWindowMillis < 0L) throw new IllegalArgumentException("loadWindowMillis must not be negative");
            if (workerBusyMillis < 0L) throw new IllegalArgumentException("workerBusyMillis must not be negative");
            if (edtWaitMillis < 0L) throw new IllegalArgumentException("edtWaitMillis must not be negative");
        }
    }

    /**
     * Structured failure diagnostic captured for a plugin that failed during startup or crashed at runtime.
     *
     * @param code machine-readable failure code (for example {@code "DEPENDENCY_FAILED"} or {@code "WORKER_CRASHED"}),
     *     not blank
     * @param summary single-line human-readable summary of the failure; defaults to {@code code} when blank
     * @param detail optional full diagnostic text (such as stack trace or worker stderr summary)
     */
    record FailureDiagnostic(String code, String summary, Optional<String> detail) {
        /**
         * Creates a new {@code FailureDiagnostic} instance.
         *
         * @param code machine-readable failure code, not blank
         * @param summary single-line human-readable failure summary
         * @param detail optional full diagnostic detail
         */
        public FailureDiagnostic {
            if (code == null || code.isBlank()) {
                throw new IllegalArgumentException("code must not be blank");
            }
            code = code.strip();
            summary = summary == null || summary.isBlank() ? code : summary.strip();
            detail = detail == null
                    ? Optional.empty()
                    : detail.map(String::strip).filter(value -> !value.isBlank());
        }

        /**
         * Creates a new {@code FailureDiagnostic} instance without additional multi-line detail.
         *
         * @param code machine-readable failure code, not blank
         * @param summary single-line human-readable failure summary
         */
        public FailureDiagnostic(final String code, final String summary) {
            this(code, summary, Optional.empty());
        }

        /**
         * Builds a {@code FailureDiagnostic} from a failure code and optional raw multi-line detail text.
         *
         * <p>The single-line summary is extracted from the first non-blank line of {@code rawDetail}, falling back to
         * {@code code} when no detail text is provided.</p>
         *
         * @param code machine-readable failure code, not blank
         * @param rawDetail optional raw failure detail text
         * @return structured failure diagnostic
         */
        public static FailureDiagnostic from(final String code, final String rawDetail) {
            if (rawDetail == null || rawDetail.isBlank()) {
                return new FailureDiagnostic(code, code, Optional.empty());
            }
            final String normalizedDetail = rawDetail.strip();
            final String firstLine = normalizedDetail
                    .lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty())
                    .findFirst()
                    .orElse(code);
            return new FailureDiagnostic(code, firstLine, Optional.of(normalizedDetail));
        }
    }

    /**
     * One plugin catalog row.
     *
     * @param id unique plugin id, not blank
     * @param name display name, not blank
     * @param version plugin version, not blank
     * @param description display description, empty when absent
     * @param effectiveState lifecycle state in this session, {@code "DISCOVERED"} when unset
     * @param desiredState the configured state for the next launch; defaults to
     *     {@code effectiveState}
     * @param core whether this row is the built-in framework component
     * @param pendingOperation the journalled {@code "INSTALL"}/{@code "UNINSTALL"} awaiting the
     *     next launch
     * @param category presentation category, {@code "other"} when unset
     * @param tags descriptor tags, defensively copied
     * @param authors descriptor authors, defensively copied
     * @param startupMetrics startup timing metrics captured when this plugin was loaded, if available
     * @param failureDiagnostic structured failure diagnostic when this plugin failed to load or crashed at runtime
     */
    record PluginInfo(
            String id,
            String name,
            String version,
            String description,
            String effectiveState,
            String desiredState,
            boolean core,
            Optional<String> pendingOperation,
            String category,
            List<String> tags,
            List<Author> authors,
            Optional<StartupMetrics> startupMetrics,
            Optional<FailureDiagnostic> failureDiagnostic) {
        /** Canonical runtime kind identifier for Java JAR plugins. */
        public static final String RUNTIME_JAVA = "java";
        /** Canonical runtime kind identifier for Python plugins. */
        public static final String RUNTIME_PYTHON = "python";

        /**
         * Creates a new {@code PluginInfo} instance.
         *
         * @param id the ID
         * @param name the name
         * @param version the version
         * @param description the description
         * @param effectiveState the effective state
         * @param desiredState the desired state
         * @param core the core
         * @param pendingOperation the pending operation
         * @param category the category
         * @param tags the tags
         * @param authors the authors
         * @param startupMetrics the startup timing metrics
         * @param failureDiagnostic the structured failure diagnostic
         */
        public PluginInfo {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
            if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
            if (version == null || version.isBlank()) throw new IllegalArgumentException("version must not be blank");
            description = description == null ? "" : description;
            effectiveState = effectiveState == null ? "DISCOVERED" : effectiveState;
            desiredState = desiredState == null ? effectiveState : desiredState;
            pendingOperation = pendingOperation == null ? Optional.empty() : pendingOperation;
            category = category == null || category.isBlank() ? "other" : category;
            tags = tags == null ? List.of() : List.copyOf(tags);
            authors = authors == null ? List.of() : List.copyOf(authors);
            startupMetrics = startupMetrics == null ? Optional.empty() : startupMetrics;
            failureDiagnostic = failureDiagnostic == null ? Optional.empty() : failureDiagnostic;
        }

        /**
         * Creates a new {@code PluginInfo} instance without a failure diagnostic.
         *
         * @param id the ID
         * @param name the name
         * @param version the version
         * @param description the description
         * @param effectiveState the effective state
         * @param desiredState the desired state
         * @param core the core
         * @param pendingOperation the pending operation
         * @param category the category
         * @param tags the tags
         * @param authors the authors
         * @param startupMetrics the startup timing metrics
         */
        public PluginInfo(
                final String id,
                final String name,
                final String version,
                final String description,
                final String effectiveState,
                final String desiredState,
                final boolean core,
                final Optional<String> pendingOperation,
                final String category,
                final List<String> tags,
                final List<Author> authors,
                final Optional<StartupMetrics> startupMetrics) {
            this(
                    id,
                    name,
                    version,
                    description,
                    effectiveState,
                    desiredState,
                    core,
                    pendingOperation,
                    category,
                    tags,
                    authors,
                    startupMetrics,
                    Optional.empty());
        }

        /**
         * Creates a new {@code PluginInfo} instance without startup timing metrics.
         *
         * @param id the ID
         * @param name the name
         * @param version the version
         * @param description the description
         * @param effectiveState the effective state
         * @param desiredState the desired state
         * @param core the core
         * @param pendingOperation the pending operation
         * @param category the category
         * @param tags the tags
         * @param authors the authors
         */
        public PluginInfo(
                final String id,
                final String name,
                final String version,
                final String description,
                final String effectiveState,
                final String desiredState,
                final boolean core,
                final Optional<String> pendingOperation,
                final String category,
                final List<String> tags,
                final List<Author> authors) {
            this(
                    id,
                    name,
                    version,
                    description,
                    effectiveState,
                    desiredState,
                    core,
                    pendingOperation,
                    category,
                    tags,
                    authors,
                    Optional.empty());
        }

        /**
         * Returns {@code "python"} when this plugin runs on the Python SDK runtime, otherwise {@code "java"}.
         *
         * @return the runtime kind
         */
        public String runtimeKind() {
            return tags.stream().anyMatch(tag -> RUNTIME_PYTHON.equalsIgnoreCase(tag)) ? RUNTIME_PYTHON : RUNTIME_JAVA;
        }

        /**
         * Returns {@code true} when this plugin runs on the Python SDK runtime.
         *
         * @return {@code true} if is python, otherwise {@code false}
         */
        public boolean isPython() {
            return RUNTIME_PYTHON.equals(runtimeKind());
        }

        /**
         * Creates a new {@code PluginInfo} instance.
         *
         * @param id the ID
         * @param name the name
         * @param version the version
         * @param description the description
         * @param effectiveState the effective state
         * @param desiredState the desired state
         * @param core the core
         * @param pendingOperation the pending operation
         * @param category the category
         * @param tags the tags
         */
        public PluginInfo(
                final String id,
                final String name,
                final String version,
                final String description,
                final String effectiveState,
                final String desiredState,
                final boolean core,
                final Optional<String> pendingOperation,
                final String category,
                final List<String> tags) {
            this(
                    id,
                    name,
                    version,
                    description,
                    effectiveState,
                    desiredState,
                    core,
                    pendingOperation,
                    category,
                    tags,
                    List.of());
        }
    }

    /**
     * Full plugin metadata for a details view; every collection is defensively copied and
     * optional metadata that is null falls back to an empty value. The {@code plugin}
     * component is required and a null value is rejected.
     *
     * @param plugin the plugin
     * @param turboismApi the turboism API
     * @param authors the authors
     * @param license the license
     * @param website the website
     * @param dependencies the dependencies
     * @param permissions the permissions
     * @param capabilities the capabilities
     * @param requiresCubism the requires cubism
     * @param ui the UI
     * @param entrypoints the entrypoints
     * @param resources the resources
     * @param i18nBaseName the i 18 n base name
     * @param locales the locales
     * @param eventExports the event exports
     * @param eventImports the event imports
     * @param readme the readme
     * @param hotReload the hot reload
     * @param cubismCompatibility the cubism compatibility
     */
    record PluginDetails(
            PluginInfo plugin,
            String turboismApi,
            List<Author> authors,
            String license,
            Optional<String> website,
            List<Dependency> dependencies,
            List<Permission> permissions,
            List<String> capabilities,
            boolean requiresCubism,
            String ui,
            List<String> entrypoints,
            List<String> resources,
            String i18nBaseName,
            List<String> locales,
            List<EventExport> eventExports,
            List<EventImport> eventImports,
            Optional<String> readme,
            boolean hotReload,
            Optional<CubismCompatibility> cubismCompatibility) {
        /**
         * Creates a new {@code PluginDetails} instance.
         *
         * @param plugin the plugin
         * @param turboismApi the turboism API
         * @param authors the authors
         * @param license the license
         * @param website the website
         * @param dependencies the dependencies
         * @param permissions the permissions
         * @param capabilities the capabilities
         * @param requiresCubism the requires cubism
         * @param ui the UI
         * @param entrypoints the entrypoints
         * @param resources the resources
         * @param i18nBaseName the i 18 n base name
         * @param locales the locales
         * @param eventExports the event exports
         * @param eventImports the event imports
         * @param readme the readme
         * @param hotReload the hot reload
         * @param cubismCompatibility the cubism compatibility
         */
        public PluginDetails {
            if (plugin == null) throw new IllegalArgumentException("plugin must not be null");
            turboismApi = textOr(turboismApi, "");
            authors = authors == null ? List.of() : List.copyOf(authors);
            license = textOr(license, "");
            website = website == null ? Optional.empty() : website;
            dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
            permissions = permissions == null ? List.of() : List.copyOf(permissions);
            capabilities = capabilities == null ? List.of() : List.copyOf(capabilities);
            ui = textOr(ui, "none");
            entrypoints = entrypoints == null ? List.of() : List.copyOf(entrypoints);
            resources = resources == null ? List.of() : List.copyOf(resources);
            i18nBaseName = textOr(i18nBaseName, "");
            locales = locales == null ? List.of() : List.copyOf(locales);
            eventExports = eventExports == null ? List.of() : List.copyOf(eventExports);
            eventImports = eventImports == null ? List.of() : List.copyOf(eventImports);
            readme = readme == null ? Optional.empty() : readme;
            cubismCompatibility = cubismCompatibility == null ? Optional.empty() : cubismCompatibility;
        }

        /**
         * Creates a new {@code PluginDetails} instance.
         *
         * @param plugin the plugin
         * @param turboismApi the turboism API
         * @param authors the authors
         * @param license the license
         * @param website the website
         * @param dependencies the dependencies
         * @param permissions the permissions
         * @param capabilities the capabilities
         * @param requiresCubism the requires cubism
         * @param ui the UI
         * @param entrypoints the entrypoints
         * @param resources the resources
         * @param i18nBaseName the i 18 n base name
         * @param locales the locales
         * @param eventExports the event exports
         * @param eventImports the event imports
         * @param readme the readme
         * @param hotReload the hot reload
         */
        public PluginDetails(
                final PluginInfo plugin,
                final String turboismApi,
                final List<Author> authors,
                final String license,
                final Optional<String> website,
                final List<Dependency> dependencies,
                final List<Permission> permissions,
                final List<String> capabilities,
                final boolean requiresCubism,
                final String ui,
                final List<String> entrypoints,
                final List<String> resources,
                final String i18nBaseName,
                final List<String> locales,
                final List<EventExport> eventExports,
                final List<EventImport> eventImports,
                final Optional<String> readme,
                final boolean hotReload) {
            this(
                    plugin,
                    turboismApi,
                    authors,
                    license,
                    website,
                    dependencies,
                    permissions,
                    capabilities,
                    requiresCubism,
                    ui,
                    entrypoints,
                    resources,
                    i18nBaseName,
                    locales,
                    eventExports,
                    eventImports,
                    readme,
                    hotReload,
                    Optional.empty());
        }

        /**
         * Creates a new {@code PluginDetails} instance.
         *
         * @param plugin the plugin
         * @param turboismApi the turboism API
         * @param authors the authors
         * @param license the license
         * @param website the website
         * @param dependencies the dependencies
         * @param permissions the permissions
         * @param capabilities the capabilities
         * @param requiresCubism the requires cubism
         * @param ui the UI
         * @param entrypoints the entrypoints
         * @param resources the resources
         * @param i18nBaseName the i 18 n base name
         * @param locales the locales
         * @param eventExports the event exports
         * @param eventImports the event imports
         * @param readme the readme
         */
        public PluginDetails(
                final PluginInfo plugin,
                final String turboismApi,
                final List<Author> authors,
                final String license,
                final Optional<String> website,
                final List<Dependency> dependencies,
                final List<Permission> permissions,
                final List<String> capabilities,
                final boolean requiresCubism,
                final String ui,
                final List<String> entrypoints,
                final List<String> resources,
                final String i18nBaseName,
                final List<String> locales,
                final List<EventExport> eventExports,
                final List<EventImport> eventImports,
                final Optional<String> readme) {
            this(
                    plugin,
                    turboismApi,
                    authors,
                    license,
                    website,
                    dependencies,
                    permissions,
                    capabilities,
                    requiresCubism,
                    ui,
                    entrypoints,
                    resources,
                    i18nBaseName,
                    locales,
                    eventExports,
                    eventImports,
                    readme,
                    false);
        }

        /**
         * Creates details containing only the already available plugin-list metadata.
         *
         * @param plugin the plugin-list row to expose
         * @return immutable summary details with extended metadata left empty
         */
        public static PluginDetails summary(final PluginInfo plugin) {
            return new PluginDetails(
                    plugin,
                    "",
                    List.of(),
                    "",
                    Optional.empty(),
                    List.of(),
                    List.of(),
                    List.of(),
                    false,
                    "none",
                    List.of(),
                    List.of(),
                    "",
                    List.of(),
                    List.of(),
                    List.of(),
                    Optional.empty());
        }

        private static String textOr(final String value, final String fallback) {
            return value == null ? fallback : value;
        }
    }

    /**
     * Exact declared Cubism versions; absent full-feature metadata makes no completeness claim.
     *
     * @param supportedVersions exact versions with available plugin functionality
     * @param fullFeatureVersions exact versions with all features, or absent when not declared
     */
    record CubismCompatibility(List<String> supportedVersions, Optional<List<String>> fullFeatureVersions) {
        /**
         * Creates a new {@code CubismCompatibility} instance.
         *
         * @param supportedVersions the supported versions
         * @param fullFeatureVersions the full feature versions
         */
        public CubismCompatibility {
            supportedVersions = List.copyOf(supportedVersions);
            fullFeatureVersions = fullFeatureVersions.map(List::copyOf);
            if (fullFeatureVersions.isPresent() && !supportedVersions.containsAll(fullFeatureVersions.orElseThrow())) {
                throw new IllegalArgumentException("Full-feature versions must be a subset of supported versions");
            }
        }
    }

    /**
     * One plugin author: display {@code name} and optional contact {@code email}.
     *
     * @param name the name
     * @param email the email
     */
    record Author(String name, Optional<String> email) {
        /**
         * Creates a new {@code Author} instance.
         *
         * @param name the name
         * @param email the email
         */
        public Author {
            if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
            email = email == null ? Optional.empty() : email;
        }
    }

    /**
     * One declared plugin dependency: target {@code id}, {@code type}, {@code version} range, {@code ordering} hint, and optional {@code reason}.
     *
     * @param id the ID
     * @param type the type
     * @param version the version
     * @param ordering the ordering
     * @param reason the reason
     */
    record Dependency(String id, String type, String version, String ordering, Optional<String> reason) {
        /**
         * Creates a new {@code Dependency} instance.
         *
         * @param id the ID
         * @param type the type
         * @param version the version
         * @param ordering the ordering
         * @param reason the reason
         */
        public Dependency {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
            type = type == null ? "" : type;
            version = version == null ? "" : version;
            ordering = ordering == null ? "" : ordering;
            reason = reason == null ? Optional.empty() : reason;
        }
    }

    /**
     * One declared permission requirement: permission {@code id}, {@code scope}, and optional {@code reason}.
     *
     * @param id the ID
     * @param scope the scope
     * @param reason the reason
     */
    record Permission(String id, String scope, Optional<String> reason) {
        /**
         * Creates a new {@code Permission} instance.
         *
         * @param id the ID
         * @param scope the scope
         * @param reason the reason
         */
        public Permission {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
            scope = scope == null ? "" : scope;
            reason = reason == null ? Optional.empty() : reason;
        }
    }

    /**
     * One event contract the plugin publishes: {@code id}, {@code contractVersion}, and {@code eventType}.
     *
     * @param id the ID
     * @param contractVersion the contract version
     * @param eventType the event type
     */
    record EventExport(String id, String contractVersion, String eventType) {
        /**
         * Creates a new {@code EventExport} instance.
         *
         * @param id the ID
         * @param contractVersion the contract version
         * @param eventType the event type
         */
        public EventExport {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
            contractVersion = contractVersion == null ? "" : contractVersion;
            eventType = eventType == null ? "" : eventType;
        }
    }

    /**
     * One event contract the plugin consumes: {@code providerId}/{@code eventId} identify the
     * export; {@code required} marks subscriptions the plugin cannot run without.
     *
     * @param providerId the provider ID
     * @param eventId the event ID
     * @param contractVersion the contract version
     * @param eventType the event type
     * @param required the required
     */
    record EventImport(String providerId, String eventId, String contractVersion, String eventType, boolean required) {
        /**
         * Creates a new {@code EventImport} instance.
         *
         * @param providerId the provider ID
         * @param eventId the event ID
         * @param contractVersion the contract version
         * @param eventType the event type
         * @param required the required
         */
        public EventImport {
            if (providerId == null || providerId.isBlank()) {
                throw new IllegalArgumentException("providerId must not be blank");
            }
            if (eventId == null || eventId.isBlank()) throw new IllegalArgumentException("eventId must not be blank");
            contractVersion = contractVersion == null ? "" : contractVersion;
            eventType = eventType == null ? "" : eventType;
        }
    }

    /**
     * Outcome of one management operation: {@code accepted} plus a stable machine-readable
     * {@code code} and a human-readable {@code message}; neither may be blank.
     *
     * @param accepted the accepted
     * @param code the code
     * @param message the detail message
     */
    record OperationResult(boolean accepted, String code, String message) {
        /**
         * Creates a new {@code OperationResult} instance.
         *
         * @param accepted the accepted
         * @param code the code
         * @param message the detail message
         */
        public OperationResult {
            if (code == null || code.isBlank()) throw new IllegalArgumentException("code must not be blank");
            if (message == null || message.isBlank()) throw new IllegalArgumentException("message must not be blank");
        }

        /**
         * Creates an accepted operation result.
         *
         * @param code stable machine-readable outcome code; must not be blank
         * @param message human-readable detail; must not be blank
         * @return an accepted result — the runtime has taken the request on, which is not itself a
         *     promise that the operation has already finished
         */
        public static OperationResult accepted(String code, String message) {
            return new OperationResult(true, code, message);
        }

        /**
         * Creates a rejected operation result with an explicit rejection code.
         *
         * @param code stable machine-readable rejection code; must not be blank
         * @param message human-readable reason; must not be blank
         * @return a rejected result — nothing was done
         */
        public static OperationResult rejected(String code, String message) {
            return new OperationResult(false, code, message);
        }

        /**
         * Creates a rejected operation result with the generic rejection code.
         *
         * @param message human-readable reason; must not be blank
         * @return a rejected result under the generic {@code PLUGIN_OPERATION_REJECTED} code, for
         *     refusals that need no more specific classification
         */
        public static OperationResult rejected(String message) {
            return rejected("PLUGIN_OPERATION_REJECTED", message);
        }
    }
}
