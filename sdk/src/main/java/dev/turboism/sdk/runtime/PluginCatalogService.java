package dev.turboism.sdk.runtime;

import dev.turboism.sdk.ui.UserFileHandle;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Permission-gated, read-only observation of known plugins, the host plugin development contract,
 * and zero-execution offline package preflight inspection.
 *
 * <p>Catalog, detail, and contract queries require the {@code turboism.plugin.catalog.read}
 * permission. Offline package inspection requires {@code turboism.plugin.package.inspect} and
 * accepts only an explicit user-granted {@link UserFileHandle}; raw filesystem paths are never
 * accepted or exposed in returned payloads.</p>
 */
public interface PluginCatalogService {

    /**
     * Lists every plugin known to the runtime (live, installed, or pending) without exposing
     * host filesystem paths.
     *
     * @return immutable list of plugin summaries sorted with the core component first
     */
    List<PluginSummary> listPlugins();

    /**
     * Returns detailed descriptor metadata for one known plugin.
     *
     * @param pluginId unique plugin identifier
     * @return plugin details, or empty when {@code pluginId} is unknown
     */
    Optional<PluginDetail> pluginDetails(String pluginId);

    /**
     * Returns the machine-readable host plugin development contract for the active runtime.
     *
     * @return immutable host development contract snapshot
     */
    PluginDevContract devContract();

    /**
     * Performs a zero-execution, in-memory preflight inspection of a user-authorized local
     * plugin package ({@code .jar} or {@code .zip}) without extracting to disk or executing code.
     *
     * @param packageHandle active {@code READ} user-file grant pointing to the package artifact
     * @return structured inspection verdict including descriptor summary, errors, dependency checks,
     *     and hot-reload safety verdict
     */
    PackageInspectionResult inspectPackage(UserFileHandle packageHandle);

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} only for the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns this service's fail-closed {@code Unavailable} sentinel.
     *
     * @return the shared singleton; {@link #isAvailable()} is {@code false} only for it
     */
    static PluginCatalogService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Fail-closed sentinel returned by {@link #unavailable()}. */
    enum Unavailable implements PluginCatalogService {
        /** Shared unavailable instance. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public List<PluginSummary> listPlugins() {
            throw unavailable();
        }

        @Override
        public Optional<PluginDetail> pluginDetails(final String pluginId) {
            throw unavailable();
        }

        @Override
        public PluginDevContract devContract() {
            throw unavailable();
        }

        @Override
        public PackageInspectionResult inspectPackage(final UserFileHandle packageHandle) {
            throw unavailable();
        }

        private static UnsupportedOperationException unavailable() {
            return new UnsupportedOperationException("plugin catalog service is not available");
        }
    }

    /**
     * Path-free summary of one known plugin.
     *
     * @param id unique plugin identifier
     * @param name display name
     * @param version plugin version
     * @param description display description, empty when absent
     * @param runtimeKind runtime kind ({@code "java"} or {@code "python"})
     * @param effectiveState lifecycle state in the current session
     * @param desiredState configured state for the next launch
     * @param core whether this entry represents the built-in framework component
     * @param pendingOperation pending journalled operation awaiting restart, if any
     * @param hotReloadSupported whether this plugin declares hot-reload support
     * @param generation active generation number, or {@code -1} when not currently loaded
     * @param category presentation category
     * @param tags descriptor tags
     */
    record PluginSummary(
            String id,
            String name,
            String version,
            String description,
            String runtimeKind,
            String effectiveState,
            String desiredState,
            boolean core,
            Optional<String> pendingOperation,
            boolean hotReloadSupported,
            long generation,
            String category,
            List<String> tags) {
        /**
         * Creates a validated {@code PluginSummary}.
         *
         * @param id unique plugin identifier
         * @param name display name
         * @param version plugin version
         * @param description display description
         * @param runtimeKind runtime kind
         * @param effectiveState effective lifecycle state
         * @param desiredState desired configured state
         * @param core whether this entry is core
         * @param pendingOperation pending operation
         * @param hotReloadSupported whether hot reload is supported
         * @param generation active generation or {@code -1}
         * @param category presentation category
         * @param tags descriptor tags
         */
        public PluginSummary {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
            if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
            if (version == null || version.isBlank()) throw new IllegalArgumentException("version must not be blank");
            description = description == null ? "" : description;
            runtimeKind = runtimeKind == null || runtimeKind.isBlank() ? "java" : runtimeKind;
            effectiveState = effectiveState == null || effectiveState.isBlank() ? "DISCOVERED" : effectiveState;
            desiredState = desiredState == null || desiredState.isBlank() ? effectiveState : desiredState;
            pendingOperation = pendingOperation == null ? Optional.empty() : pendingOperation;
            if (generation < -1L) throw new IllegalArgumentException("generation must be >= -1");
            category = category == null || category.isBlank() ? "other" : category;
            tags = tags == null ? List.of() : List.copyOf(tags);
        }
    }

    /**
     * Detailed metadata for one known plugin, excluding host filesystem paths.
     *
     * @param summary summary row
     * @param turboismApi declared Turboism API version range
     * @param authors declared authors
     * @param license license string
     * @param website optional website URL
     * @param dependencies declared dependencies
     * @param permissions declared permissions
     * @param capabilities declared capabilities
     * @param requiresCubism whether Cubism host is required
     * @param ui UI environment type
     * @param entrypoints declared entrypoint class or module names
     * @param resources declared resource roots
     * @param i18nBaseName i18n bundle base name
     * @param locales declared locales
     * @param eventExports declared event exports
     * @param eventImports declared event imports
     * @param hotReload whether {@code lifecycle.hotReload} is enabled
     * @param cubismCompatibility optional Cubism compatibility declaration
     * @param startupMetrics optional startup timing metrics
     */
    record PluginDetail(
            PluginSummary summary,
            String turboismApi,
            List<Author> authors,
            String license,
            Optional<String> website,
            List<Dependency> dependencies,
            List<PermissionDeclaration> permissions,
            List<String> capabilities,
            boolean requiresCubism,
            String ui,
            List<String> entrypoints,
            List<String> resources,
            String i18nBaseName,
            List<String> locales,
            List<EventExport> eventExports,
            List<EventImport> eventImports,
            boolean hotReload,
            Optional<CubismCompatibility> cubismCompatibility,
            Optional<StartupMetrics> startupMetrics) {
        /**
         * Creates a validated {@code PluginDetail}.
         *
         * @param summary summary row
         * @param turboismApi declared Turboism API range
         * @param authors declared authors
         * @param license license string
         * @param website optional website
         * @param dependencies declared dependencies
         * @param permissions declared permissions
         * @param capabilities declared capabilities
         * @param requiresCubism whether Cubism is required
         * @param ui UI environment
         * @param entrypoints declared entrypoints
         * @param resources declared resource roots
         * @param i18nBaseName i18n base name
         * @param locales declared locales
         * @param eventExports declared event exports
         * @param eventImports declared event imports
         * @param hotReload hot-reload declaration
         * @param cubismCompatibility optional Cubism compatibility
         * @param startupMetrics optional startup timing metrics
         */
        public PluginDetail {
            summary = Objects.requireNonNull(summary, "summary");
            turboismApi = turboismApi == null ? "" : turboismApi;
            authors = authors == null ? List.of() : List.copyOf(authors);
            license = license == null ? "" : license;
            website = website == null ? Optional.empty() : website;
            dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
            permissions = permissions == null ? List.of() : List.copyOf(permissions);
            capabilities = capabilities == null ? List.of() : List.copyOf(capabilities);
            ui = ui == null || ui.isBlank() ? "none" : ui;
            entrypoints = entrypoints == null ? List.of() : List.copyOf(entrypoints);
            resources = resources == null ? List.of() : List.copyOf(resources);
            i18nBaseName = i18nBaseName == null ? "" : i18nBaseName;
            locales = locales == null ? List.of() : List.copyOf(locales);
            eventExports = eventExports == null ? List.of() : List.copyOf(eventExports);
            eventImports = eventImports == null ? List.of() : List.copyOf(eventImports);
            cubismCompatibility = cubismCompatibility == null ? Optional.empty() : cubismCompatibility;
            startupMetrics = startupMetrics == null ? Optional.empty() : startupMetrics;
        }
    }

    /**
     * One plugin author entry.
     *
     * @param name author display name
     * @param email optional contact email
     */
    record Author(String name, Optional<String> email) {
        /**
         * Creates a validated {@code Author}.
         *
         * @param name author display name
         * @param email optional email
         */
        public Author {
            if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
            email = email == null ? Optional.empty() : email;
        }
    }

    /**
     * One declared plugin dependency.
     *
     * @param id target plugin id
     * @param type dependency type ({@code "required"} or {@code "optional"})
     * @param version version range constraint
     * @param ordering load ordering hint
     * @param reason optional human-readable rationale
     */
    record Dependency(String id, String type, String version, String ordering, Optional<String> reason) {
        /**
         * Creates a validated {@code Dependency}.
         *
         * @param id target plugin id
         * @param type dependency type
         * @param version version range
         * @param ordering ordering hint
         * @param reason optional reason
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
     * One declared permission requirement.
     *
     * @param id canonical permission id
     * @param scope permission scope
     * @param reason optional human-readable rationale
     */
    record PermissionDeclaration(String id, String scope, Optional<String> reason) {
        /**
         * Creates a validated {@code PermissionDeclaration}.
         *
         * @param id canonical permission id
         * @param scope permission scope
         * @param reason optional rationale
         */
        public PermissionDeclaration {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
            scope = scope == null ? "" : scope;
            reason = reason == null ? Optional.empty() : reason;
        }
    }

    /**
     * One exported event contract.
     *
     * @param id event identifier
     * @param contractVersion contract version
     * @param eventType event type name
     */
    record EventExport(String id, String contractVersion, String eventType) {
        /**
         * Creates a validated {@code EventExport}.
         *
         * @param id event identifier
         * @param contractVersion contract version
         * @param eventType event type name
         */
        public EventExport {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
            contractVersion = contractVersion == null ? "" : contractVersion;
            eventType = eventType == null ? "" : eventType;
        }
    }

    /**
     * One imported event contract.
     *
     * @param providerId exporting plugin id
     * @param eventId event identifier
     * @param contractVersion contract version
     * @param eventType event type name
     * @param required whether the import is required
     */
    record EventImport(String providerId, String eventId, String contractVersion, String eventType, boolean required) {
        /**
         * Creates a validated {@code EventImport}.
         *
         * @param providerId exporting plugin id
         * @param eventId event identifier
         * @param contractVersion contract version
         * @param eventType event type name
         * @param required whether required
         */
        public EventImport {
            if (providerId == null || providerId.isBlank())
                throw new IllegalArgumentException("providerId must not be blank");
            if (eventId == null || eventId.isBlank()) throw new IllegalArgumentException("eventId must not be blank");
            contractVersion = contractVersion == null ? "" : contractVersion;
            eventType = eventType == null ? "" : eventType;
        }
    }

    /**
     * Declared Cubism Editor version compatibility.
     *
     * @param supportedVersions exact supported Cubism versions
     * @param fullFeatureVersions optional subset with full features
     */
    record CubismCompatibility(List<String> supportedVersions, Optional<List<String>> fullFeatureVersions) {
        /**
         * Creates a validated {@code CubismCompatibility}.
         *
         * @param supportedVersions supported versions
         * @param fullFeatureVersions optional full-feature versions
         */
        public CubismCompatibility {
            supportedVersions = supportedVersions == null ? List.of() : List.copyOf(supportedVersions);
            fullFeatureVersions =
                    fullFeatureVersions == null ? Optional.empty() : fullFeatureVersions.map(List::copyOf);
        }
    }

    /**
     * Single-plugin startup timing summary.
     *
     * @param loadMillis total plugin load duration in milliseconds
     * @param edtCalls number of EDT dispatches during load
     * @param edtWaitMillis total EDT wait time in milliseconds
     * @param phaseTimeline trimmed per-phase timing breakdown
     */
    record StartupMetrics(long loadMillis, long edtCalls, long edtWaitMillis, String phaseTimeline) {
        /**
         * Creates a validated {@code StartupMetrics}.
         *
         * @param loadMillis total load duration in ms
         * @param edtCalls EDT call count
         * @param edtWaitMillis EDT wait time in ms
         * @param phaseTimeline phase timeline string
         */
        public StartupMetrics {
            if (loadMillis < 0L) throw new IllegalArgumentException("loadMillis must not be negative");
            if (edtCalls < 0L) throw new IllegalArgumentException("edtCalls must not be negative");
            if (edtWaitMillis < 0L) throw new IllegalArgumentException("edtWaitMillis must not be negative");
            phaseTimeline = phaseTimeline == null ? "" : phaseTimeline.trim();
        }
    }

    /**
     * Machine-readable host plugin development contract.
     *
     * @param frameworkVersion active Turboism framework version
     * @param apiVersion active Turboism SDK API version
     * @param manifestFormat canonical plugin manifest format identifier
     * @param manifestSchemaVersion supported plugin manifest schema version
     * @param knownPermissions sorted canonical permission vocabulary
     * @param unsafeHotReloadCapabilities capabilities that disqualify hot reload
     * @param supportedPackageExtensions supported package file extensions (without leading dot)
     * @param maxJarBytes maximum admitted Java JAR size in bytes
     * @param maxPythonZipBytes maximum admitted Python ZIP size in bytes
     * @param hotReloadAvailable whether the live runtime has an active hot-reload coordinator
     * @param pythonRuntimeReady whether a compatible Python runtime is configured and ready
     * @param pythonRuntimeVersion optional detected Python runtime version string
     * @param cubismVersion optional active Cubism Editor version string
     * @param hotReloadRulesSummary concise human-readable summary of hot-reload admission rules
     */
    record PluginDevContract(
            String frameworkVersion,
            String apiVersion,
            String manifestFormat,
            int manifestSchemaVersion,
            List<String> knownPermissions,
            List<String> unsafeHotReloadCapabilities,
            List<String> supportedPackageExtensions,
            long maxJarBytes,
            long maxPythonZipBytes,
            boolean hotReloadAvailable,
            boolean pythonRuntimeReady,
            Optional<String> pythonRuntimeVersion,
            Optional<String> cubismVersion,
            String hotReloadRulesSummary) {
        /**
         * Creates a validated {@code PluginDevContract}.
         *
         * @param frameworkVersion framework version
         * @param apiVersion API version
         * @param manifestFormat manifest format
         * @param manifestSchemaVersion manifest schema version
         * @param knownPermissions canonical permission vocabulary
         * @param unsafeHotReloadCapabilities unsafe hot-reload capabilities
         * @param supportedPackageExtensions supported extensions
         * @param maxJarBytes maximum JAR size
         * @param maxPythonZipBytes maximum Python ZIP size
         * @param hotReloadAvailable whether hot reload is available
         * @param pythonRuntimeReady whether Python runtime is ready
         * @param pythonRuntimeVersion optional Python version
         * @param cubismVersion optional Cubism version
         * @param hotReloadRulesSummary hot-reload rules summary
         */
        public PluginDevContract {
            if (frameworkVersion == null || frameworkVersion.isBlank())
                throw new IllegalArgumentException("frameworkVersion must not be blank");
            if (apiVersion == null || apiVersion.isBlank())
                throw new IllegalArgumentException("apiVersion must not be blank");
            if (manifestFormat == null || manifestFormat.isBlank())
                throw new IllegalArgumentException("manifestFormat must not be blank");
            if (manifestSchemaVersion < 1) throw new IllegalArgumentException("manifestSchemaVersion must be positive");
            knownPermissions = knownPermissions == null ? List.of() : List.copyOf(knownPermissions);
            unsafeHotReloadCapabilities =
                    unsafeHotReloadCapabilities == null ? List.of() : List.copyOf(unsafeHotReloadCapabilities);
            supportedPackageExtensions =
                    supportedPackageExtensions == null ? List.of() : List.copyOf(supportedPackageExtensions);
            if (maxJarBytes < 0L) throw new IllegalArgumentException("maxJarBytes must not be negative");
            if (maxPythonZipBytes < 0L) throw new IllegalArgumentException("maxPythonZipBytes must not be negative");
            pythonRuntimeVersion = pythonRuntimeVersion == null ? Optional.empty() : pythonRuntimeVersion;
            cubismVersion = cubismVersion == null ? Optional.empty() : cubismVersion;
            hotReloadRulesSummary = hotReloadRulesSummary == null ? "" : hotReloadRulesSummary;
        }
    }

    /**
     * Summary of a parsed descriptor extracted during offline package inspection.
     *
     * @param id plugin identifier
     * @param name display name
     * @param version plugin version
     * @param turboismApi declared Turboism API range
     * @param runtimeKind runtime kind ({@code "java"} or {@code "python"})
     * @param hotReloadDeclared whether {@code lifecycle.hotReload == true}
     * @param entrypoints declared entrypoints
     * @param permissions declared permission IDs
     * @param capabilities declared capabilities
     * @param requiresPython optional Python version requirement for Python plugins
     */
    record InspectedDescriptor(
            String id,
            String name,
            String version,
            String turboismApi,
            String runtimeKind,
            boolean hotReloadDeclared,
            List<String> entrypoints,
            List<String> permissions,
            List<String> capabilities,
            Optional<String> requiresPython) {
        /**
         * Creates a validated {@code InspectedDescriptor}.
         *
         * @param id plugin id
         * @param name display name
         * @param version version
         * @param turboismApi Turboism API range
         * @param runtimeKind runtime kind
         * @param hotReloadDeclared hot-reload declaration
         * @param entrypoints entrypoints
         * @param permissions permission IDs
         * @param capabilities capabilities
         * @param requiresPython optional Python requirement
         */
        public InspectedDescriptor {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
            if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
            if (version == null || version.isBlank()) throw new IllegalArgumentException("version must not be blank");
            turboismApi = turboismApi == null ? "" : turboismApi;
            runtimeKind = runtimeKind == null || runtimeKind.isBlank() ? "java" : runtimeKind;
            entrypoints = entrypoints == null ? List.of() : List.copyOf(entrypoints);
            permissions = permissions == null ? List.of() : List.copyOf(permissions);
            capabilities = capabilities == null ? List.of() : List.copyOf(capabilities);
            requiresPython = requiresPython == null ? Optional.empty() : requiresPython;
        }
    }

    /**
     * Dependency satisfaction verdict for one declared dependency during offline inspection.
     *
     * @param id target plugin id
     * @param type dependency type ({@code "required"} or {@code "optional"})
     * @param requiredRange declared version range
     * @param installedVersion installed version if present
     * @param satisfied whether the dependency is currently satisfied
     * @param code machine-readable status code
     */
    record DependencyStatus(
            String id,
            String type,
            String requiredRange,
            Optional<String> installedVersion,
            boolean satisfied,
            String code) {
        /**
         * Creates a validated {@code DependencyStatus}.
         *
         * @param id target plugin id
         * @param type dependency type
         * @param requiredRange declared version range
         * @param installedVersion optional installed version
         * @param satisfied whether satisfied
         * @param code status code
         */
        public DependencyStatus {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
            type = type == null ? "" : type;
            requiredRange = requiredRange == null ? "" : requiredRange;
            installedVersion = installedVersion == null ? Optional.empty() : installedVersion;
            code = code == null || code.isBlank() ? (satisfied ? "SATISFIED" : "UNSATISFIED") : code;
        }
    }

    /**
     * Structured outcome of a zero-execution offline package preflight inspection.
     *
     * @param valid whether the package passed all static contract and archive checks
     * @param runtimeKind detected runtime kind ({@code "java"}, {@code "python"}, or {@code "unknown"})
     * @param code primary machine-readable outcome code
     * @param message path-free diagnostic summary
     * @param descriptor parsed descriptor summary when readable
     * @param errorCodes ordered list of stable error codes (empty when valid)
     * @param dependencies dependency satisfaction verdicts
     * @param apiCompatible whether {@code turboismApi} is compatible with the active runtime
     * @param hotReloadSafe whether the package satisfies fail-closed hot-reload admission rules
     * @param hotReloadBlockers machine-readable reasons disqualifying hot reload (empty when safe)
     */
    record PackageInspectionResult(
            boolean valid,
            String runtimeKind,
            String code,
            String message,
            Optional<InspectedDescriptor> descriptor,
            List<String> errorCodes,
            List<DependencyStatus> dependencies,
            boolean apiCompatible,
            boolean hotReloadSafe,
            List<String> hotReloadBlockers) {
        /**
         * Creates a validated {@code PackageInspectionResult}.
         *
         * @param valid whether valid
         * @param runtimeKind detected runtime kind
         * @param code primary outcome code
         * @param message diagnostic summary
         * @param descriptor optional parsed descriptor
         * @param errorCodes error codes
         * @param dependencies dependency verdicts
         * @param apiCompatible whether API-compatible
         * @param hotReloadSafe whether hot-reload safe
         * @param hotReloadBlockers hot-reload blockers
         */
        public PackageInspectionResult {
            runtimeKind = runtimeKind == null || runtimeKind.isBlank() ? "unknown" : runtimeKind;
            if (code == null || code.isBlank()) throw new IllegalArgumentException("code must not be blank");
            message = message == null ? "" : message;
            descriptor = descriptor == null ? Optional.empty() : descriptor;
            errorCodes = errorCodes == null ? List.of() : List.copyOf(errorCodes);
            dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
            hotReloadBlockers = hotReloadBlockers == null ? List.of() : List.copyOf(hotReloadBlockers);
        }
    }
}
