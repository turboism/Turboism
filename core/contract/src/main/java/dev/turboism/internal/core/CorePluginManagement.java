package dev.turboism.internal.core;

import java.util.List;
import java.util.Optional;

/** Runtime-supplied private management seam for the framework shell only. */
public interface CorePluginManagement extends AutoCloseable {
    String CORE_PLUGIN_ID = "turboism.core";

    /**
     * @return the catalog of plugins known to the runtime — live plugins, installed archives,
     *         and entries with pending operations — sorted with the core plugin first; desired
     *         state reflects configuration and never means a pending change already applied
     */
    List<PluginInfo> plugins();

    /**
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
     * Stages the removal of an installed plugin.
     *
     * @param pluginId the plugin to remove
     * @return the accepted/rejected outcome; acceptance means the uninstall is journalled for
     *         the next launch — the plugin stays live for this session
     */
    OperationResult uninstall(String pluginId);

    /**
     * Records the desired enabled state of an installed plugin.
     *
     * @param pluginId the plugin to enable or disable
     * @param enabled the desired state
     * @return the accepted/rejected outcome; acceptance means the change applies from the next
     *         launch, not immediately
     */
    OperationResult setEnabled(String pluginId, boolean enabled);

    /** Worker-thread snapshot for explicit review; contains no staging paths or executable authority. */
    default PendingChanges pendingChanges() {
        return new PendingChanges("", "PLUGIN_PENDING_UNAVAILABLE", List.of());
    }

    /** Cancels only the exact reviewed intent, never installed plugin bytes. Must run on a worker. */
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

    /** Opaque, root-bound staleness witness; it is not a signature or authorization token. */
    record PendingChanges(String snapshot, String code, List<PendingChange> changes) {
        public PendingChanges {
            snapshot = snapshot == null ? "" : snapshot;
            code = java.util.Objects.requireNonNull(code, "code");
            changes = List.copyOf(changes);
        }
    }

    @Override
    default void close() {}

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
            List<Author> authors) {
        /** Canonical runtime kind identifier for Java JAR plugins. */
        public static final String RUNTIME_JAVA = "java";
        /** Canonical runtime kind identifier for Python plugins. */
        public static final String RUNTIME_PYTHON = "python";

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
        }

        /** Returns {@code "python"} when this plugin runs on the Python SDK runtime, otherwise {@code "java"}. */
        public String runtimeKind() {
            return tags.stream().anyMatch(tag -> RUNTIME_PYTHON.equalsIgnoreCase(tag)) ? RUNTIME_PYTHON : RUNTIME_JAVA;
        }

        /** Returns {@code true} when this plugin runs on the Python SDK runtime. */
        public boolean isPython() {
            return RUNTIME_PYTHON.equals(runtimeKind());
        }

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
        public CubismCompatibility {
            supportedVersions = List.copyOf(supportedVersions);
            fullFeatureVersions = fullFeatureVersions.map(List::copyOf);
            if (fullFeatureVersions.isPresent() && !supportedVersions.containsAll(fullFeatureVersions.orElseThrow())) {
                throw new IllegalArgumentException("Full-feature versions must be a subset of supported versions");
            }
        }
    }

    /** One plugin author: display {@code name} and optional contact {@code email}. */
    record Author(String name, Optional<String> email) {
        public Author {
            if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
            email = email == null ? Optional.empty() : email;
        }
    }

    /** One declared plugin dependency: target {@code id}, {@code type}, {@code version} range, {@code ordering} hint, and optional {@code reason}. */
    record Dependency(String id, String type, String version, String ordering, Optional<String> reason) {
        public Dependency {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
            type = type == null ? "" : type;
            version = version == null ? "" : version;
            ordering = ordering == null ? "" : ordering;
            reason = reason == null ? Optional.empty() : reason;
        }
    }

    /** One declared permission requirement: permission {@code id}, {@code scope}, and optional {@code reason}. */
    record Permission(String id, String scope, Optional<String> reason) {
        public Permission {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
            scope = scope == null ? "" : scope;
            reason = reason == null ? Optional.empty() : reason;
        }
    }

    /** One event contract the plugin publishes: {@code id}, {@code contractVersion}, and {@code eventType}. */
    record EventExport(String id, String contractVersion, String eventType) {
        public EventExport {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
            contractVersion = contractVersion == null ? "" : contractVersion;
            eventType = eventType == null ? "" : eventType;
        }
    }

    /**
     * One event contract the plugin consumes: {@code providerId}/{@code eventId} identify the
     * export; {@code required} marks subscriptions the plugin cannot run without.
     */
    record EventImport(String providerId, String eventId, String contractVersion, String eventType, boolean required) {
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
     */
    record OperationResult(boolean accepted, String code, String message) {
        public OperationResult {
            if (code == null || code.isBlank()) throw new IllegalArgumentException("code must not be blank");
            if (message == null || message.isBlank()) throw new IllegalArgumentException("message must not be blank");
        }

        /**
         * @param code stable machine-readable outcome code; must not be blank
         * @param message human-readable detail; must not be blank
         * @return an accepted result — the runtime has taken the request on, which is not itself a
         *     promise that the operation has already finished
         */
        public static OperationResult accepted(String code, String message) {
            return new OperationResult(true, code, message);
        }

        /**
         * @param code stable machine-readable rejection code; must not be blank
         * @param message human-readable reason; must not be blank
         * @return a rejected result — nothing was done
         */
        public static OperationResult rejected(String code, String message) {
            return new OperationResult(false, code, message);
        }

        /**
         * @param message human-readable reason; must not be blank
         * @return a rejected result under the generic {@code PLUGIN_OPERATION_REJECTED} code, for
         *     refusals that need no more specific classification
         */
        public static OperationResult rejected(String message) {
            return rejected("PLUGIN_OPERATION_REJECTED", message);
        }
    }
}
