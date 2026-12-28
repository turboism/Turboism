package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.runtime.PluginCatalogService;
import dev.turboism.sdk.runtime.PluginDevReloadService;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * MCP domain for permission-gated plugin discovery, machine-readable host development contract,
 * zero-execution offline package preflight inspection, and controlled hot-reload/enablement.
 *
 * <p>Never accepts or exposes raw host filesystem paths: package inspection and hot-reload consume
 * session-bound {@link UserFileMode#READ} grants from {@link McpFileGrantDomain}.</p>
 */
public final class McpPluginDevDomain {

    /** Tool listing all plugins known to the runtime. */
    public static final String LIST_TOOL = "turboism.plugins.list";
    /** Tool returning detailed descriptor metadata for one plugin. */
    public static final String DETAILS_TOOL = "turboism.plugins.details";
    /** Tool returning the machine-readable host plugin development contract. */
    public static final String DEV_CONTRACT_TOOL = "turboism.plugins.dev_contract";
    /** Tool performing zero-execution offline preflight inspection of a granted JAR/ZIP package. */
    public static final String INSPECT_PACKAGE_TOOL = "turboism.plugins.inspect_package";
    /** Tool performing controlled hot-reload (or hot-load) of a granted JAR/ZIP package. */
    public static final String HOT_RELOAD_TOOL = "turboism.plugins.hot_reload";
    /** Tool toggling enabled state of an installed non-core, non-self plugin. */
    public static final String SET_ENABLED_TOOL = "turboism.plugins.set_enabled";

    /** Dynamic JSON resource exposing the live plugin catalog. */
    public static final String CATALOG_RESOURCE = "turboism://plugins/catalog";
    /** Dynamic JSON resource exposing the host plugin development contract. */
    public static final String DEV_CONTRACT_RESOURCE = "turboism://plugins/dev-contract";

    private static final String CORE_PLUGIN_ID = "turboism.core";
    private static final String MCP_PLUGIN_ID = "dev.turboism.plugin.mcp";
    private static final Set<String> ALLOWED_PACKAGE_EXTENSIONS = Set.of("jar", "zip");
    private static final String CAPABILITY_ID = "turboism.plugin-dev";
    private static final String JSON_MIME_TYPE = "application/json";
    private static final List<String> SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();

    private final PluginCatalogService catalog;
    private final PluginDevReloadService devReload;
    private final McpFileGrantDomain fileGrants;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpPluginDevDomain}.
     *
     * @param catalog permission-gated plugin catalog service
     * @param devReload permission-gated plugin dev reload service
     * @param fileGrants session-scoped user file grant domain
     * @param execution MCP execution bridge
     */
    public McpPluginDevDomain(
            final PluginCatalogService catalog,
            final PluginDevReloadService devReload,
            final McpFileGrantDomain fileGrants,
            final McpExecutionBridge execution) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.devReload = Objects.requireNonNull(devReload, "devReload");
        this.fileGrants = Objects.requireNonNull(fileGrants, "fileGrants");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Returns the 6 plugin discovery, inspection, and controlled hot-reload tools.
     *
     * @return immutable tool catalog
     */
    public McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(
                registeredTool(LIST_TOOL, McpOperationEffect.READ, listToolDefinition(), this::handleList),
                registeredTool(DETAILS_TOOL, McpOperationEffect.READ, detailsToolDefinition(), this::handleDetails),
                registeredTool(
                        DEV_CONTRACT_TOOL,
                        McpOperationEffect.READ,
                        devContractToolDefinition(),
                        this::handleDevContract),
                registeredTool(
                        INSPECT_PACKAGE_TOOL,
                        McpOperationEffect.READ,
                        inspectPackageToolDefinition(),
                        this::handleInspectPackage),
                registeredTool(
                        HOT_RELOAD_TOOL,
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        hotReloadToolDefinition(),
                        this::handleHotReload),
                registeredTool(
                        SET_ENABLED_TOOL,
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        setEnabledToolDefinition(),
                        this::handleSetEnabled)));
    }

    /**
     * Returns the 2 dynamic read-only JSON resources for plugin catalog and dev contract.
     *
     * @return immutable resource catalog
     */
    public McpResourceCatalog resources() {
        final List<Map<String, Object>> definitions = List.of(
                immutableMap(
                        entry("uri", CATALOG_RESOURCE),
                        entry("name", "Installed and loaded plugin catalog"),
                        entry(
                                "description",
                                "Path-free live catalog of plugins known to the Turboism runtime, including "
                                        + "lifecycle state, runtime kind, hot-reload eligibility, and active "
                                        + "generation. Updated push-style via PluginLifecycleEvent."),
                        entry("mimeType", JSON_MIME_TYPE)),
                immutableMap(
                        entry("uri", DEV_CONTRACT_RESOURCE),
                        entry("name", "Host plugin development contract"),
                        entry(
                                "description",
                                "Machine-readable Turboism host plugin development contract including framework "
                                        + "and API versions, manifest format, canonical permission vocabulary, "
                                        + "package size limits, and hot-reload admission rules."),
                        entry("mimeType", JSON_MIME_TYPE)));
        return new McpResourceCatalog(definitions, List.of(), uri -> {
            if (CATALOG_RESOURCE.equals(uri)) {
                return List.of(immutableMap(
                        entry("uri", CATALOG_RESOURCE),
                        entry("mimeType", JSON_MIME_TYPE),
                        entry("text", Json.stringify(readCatalogResourcePayload()))));
            }
            if (DEV_CONTRACT_RESOURCE.equals(uri)) {
                return List.of(immutableMap(
                        entry("uri", DEV_CONTRACT_RESOURCE),
                        entry("mimeType", JSON_MIME_TYPE),
                        entry("text", Json.stringify(readDevContractResourcePayload()))));
            }
            throw new McpResourceCatalog.ResourceNotFound(uri);
        });
    }

    private McpRegisteredTool registeredTool(
            final String name,
            final McpOperationEffect effect,
            final Map<String, Object> definition,
            final java.util.function.Function<Map<String, Object>, Map<String, Object>> handler) {
        return McpRegisteredTool.typed(
                definition,
                effect,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.exact(
                        CAPABILITY_ID,
                        SUPPORTED_VERSIONS,
                        List.of(McpVersionSupport.OperationSupport.available(
                                name,
                                effect,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Turboism plugin development operation " + name))),
                execution,
                args -> toolEnvelope(handler.apply(args)));
    }

    private Map<String, Object> readCatalogResourcePayload() {
        if (!catalog.isAvailable()) {
            return immutableMap(entry("available", false), entry("count", 0), entry("plugins", List.of()));
        }
        final List<PluginCatalogService.PluginSummary> plugins = catalog.listPlugins();
        return immutableMap(
                entry("available", true),
                entry("count", plugins.size()),
                entry(
                        "plugins",
                        plugins.stream().map(McpPluginDevDomain::summaryMap).toList()));
    }

    private Map<String, Object> readDevContractResourcePayload() {
        if (!catalog.isAvailable()) {
            return immutableMap(entry("available", false));
        }
        return immutableMap(entry("available", true), entry("contract", devContractMap(catalog.devContract())));
    }

    private Map<String, Object> handleList(final Map<String, Object> args) {
        if (!catalog.isAvailable()) {
            return error("UNAVAILABLE", "Plugin catalog service is not available.");
        }
        try {
            final List<PluginCatalogService.PluginSummary> plugins = catalog.listPlugins();
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("available", true);
            out.put("count", plugins.size());
            out.put(
                    "plugins",
                    plugins.stream().map(McpPluginDevDomain::summaryMap).toList());
            return Collections.unmodifiableMap(out);
        } catch (RuntimeException failure) {
            return error("PLUGIN_CATALOG_FAILED", safeMessage(failure));
        }
    }

    private Map<String, Object> handleDetails(final Map<String, Object> args) {
        if (!catalog.isAvailable()) {
            return error("UNAVAILABLE", "Plugin catalog service is not available.");
        }
        final String pluginId = McpToolArgParsers.requiredTrimmedText(args, "pluginId", 128);
        try {
            final Optional<PluginCatalogService.PluginDetail> detail = catalog.pluginDetails(pluginId);
            if (detail.isEmpty()) {
                return error("PLUGIN_NOT_FOUND", "Unknown plugin id: " + pluginId);
            }
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("available", true);
            out.put("found", true);
            out.put("plugin", detailMap(detail.orElseThrow()));
            return Collections.unmodifiableMap(out);
        } catch (RuntimeException failure) {
            return error("PLUGIN_DETAILS_FAILED", safeMessage(failure));
        }
    }

    private Map<String, Object> handleDevContract(final Map<String, Object> args) {
        if (!catalog.isAvailable()) {
            return error("UNAVAILABLE", "Plugin catalog service is not available.");
        }
        try {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("available", true);
            out.put("contract", devContractMap(catalog.devContract()));
            return Collections.unmodifiableMap(out);
        } catch (RuntimeException failure) {
            return error("DEV_CONTRACT_FAILED", safeMessage(failure));
        }
    }

    private Map<String, Object> handleInspectPackage(final Map<String, Object> args) {
        if (!catalog.isAvailable()) {
            return error("UNAVAILABLE", "Plugin catalog service is not available.");
        }
        final String session = McpRequestRegistry.currentSessionId();
        if (session.isBlank()) {
            return error("SESSION_REQUIRED", "An active MCP session is required to consume a file grant.");
        }
        final String grantId = McpToolArgParsers.requiredTrimmedText(args, "grantId", 128);
        try (var lease =
                fileGrants.consumeAllowedExtensions(session, grantId, UserFileMode.READ, ALLOWED_PACKAGE_EXTENSIONS)) {
            final PluginCatalogService.PackageInspectionResult result = catalog.inspectPackage(lease.handle());
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", result.valid());
            out.put("available", true);
            out.put("inspection", inspectionMap(result));
            if (!result.valid()) {
                out.put("code", result.code());
                out.put("message", result.message());
            }
            return Collections.unmodifiableMap(out);
        } catch (IllegalArgumentException | IllegalStateException grantError) {
            return error(grantErrorCode(grantError), safeMessage(grantError));
        } catch (RuntimeException failure) {
            return error("INSPECT_PACKAGE_FAILED", safeMessage(failure));
        }
    }

    private Map<String, Object> handleHotReload(final Map<String, Object> args) {
        if (!devReload.isAvailable()) {
            return error("UNAVAILABLE", "Plugin dev reload service is not available.");
        }
        final String session = McpRequestRegistry.currentSessionId();
        if (session.isBlank()) {
            return error("SESSION_REQUIRED", "An active MCP session is required to consume a file grant.");
        }
        final String grantId = McpToolArgParsers.requiredTrimmedText(args, "grantId", 128);
        try (var lease =
                fileGrants.consumeAllowedExtensions(session, grantId, UserFileMode.READ, ALLOWED_PACKAGE_EXTENSIONS)) {
            final PluginDevReloadService.HotReloadOutcome outcome = devReload.hotReload(lease.handle());
            return reloadOutcomeMap(outcome);
        } catch (IllegalArgumentException | IllegalStateException grantError) {
            return error(grantErrorCode(grantError), safeMessage(grantError));
        } catch (RuntimeException failure) {
            return error("HOT_RELOAD_FAILED", safeMessage(failure));
        }
    }

    private Map<String, Object> handleSetEnabled(final Map<String, Object> args) {
        if (!devReload.isAvailable()) {
            return error("UNAVAILABLE", "Plugin dev reload service is not available.");
        }
        final String pluginId = McpToolArgParsers.requiredTrimmedText(args, "pluginId", 128);
        final Object rawEnabled = args.get("enabled");
        if (!(rawEnabled instanceof Boolean enabled)) {
            return error("INVALID_ARGUMENT", "enabled must be a boolean.");
        }
        if (CORE_PLUGIN_ID.equals(pluginId)) {
            return error("PLUGIN_CORE_PROTECTED", "The Turboism framework component cannot be modified.");
        }
        if (MCP_PLUGIN_ID.equals(pluginId)) {
            return error("PLUGIN_SELF_PROTECTED", "The MCP bridge plugin cannot be modified remotely.");
        }
        try {
            return reloadOutcomeMap(devReload.setEnabled(pluginId, enabled));
        } catch (RuntimeException failure) {
            return error("SET_ENABLED_FAILED", safeMessage(failure));
        }
    }

    private static Map<String, Object> reloadOutcomeMap(final PluginDevReloadService.HotReloadOutcome outcome) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", outcome.accepted());
        out.put("available", true);
        out.put("accepted", outcome.accepted());
        out.put("code", outcome.code());
        out.put("rolledBack", outcome.rolledBack());
        outcome.generation().ifPresent(gen -> out.put("generation", gen));
        outcome.pluginId().ifPresent(id -> out.put("pluginId", id));
        outcome.version().ifPresent(ver -> out.put("version", ver));
        out.put("message", outcome.message());
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, Object> summaryMap(final PluginCatalogService.PluginSummary summary) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", summary.id());
        map.put("name", summary.name());
        map.put("version", summary.version());
        map.put("description", summary.description());
        map.put("runtimeKind", summary.runtimeKind());
        map.put("effectiveState", summary.effectiveState());
        map.put("desiredState", summary.desiredState());
        map.put("core", summary.core());
        summary.pendingOperation().ifPresent(op -> map.put("pendingOperation", op));
        map.put("hotReloadSupported", summary.hotReloadSupported());
        map.put("generation", summary.generation());
        map.put("category", summary.category());
        map.put("tags", summary.tags());
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> detailMap(final PluginCatalogService.PluginDetail detail) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("summary", summaryMap(detail.summary()));
        map.put("turboismApi", detail.turboismApi());
        map.put(
                "authors",
                detail.authors().stream()
                        .map(author -> {
                            final Map<String, Object> a = new LinkedHashMap<>();
                            a.put("name", author.name());
                            author.email().ifPresent(email -> a.put("email", email));
                            return Collections.unmodifiableMap(a);
                        })
                        .toList());
        map.put("license", detail.license());
        detail.website().ifPresent(website -> map.put("website", website));
        map.put(
                "dependencies",
                detail.dependencies().stream()
                        .map(dep -> {
                            final Map<String, Object> d = new LinkedHashMap<>();
                            d.put("id", dep.id());
                            d.put("type", dep.type());
                            d.put("version", dep.version());
                            d.put("ordering", dep.ordering());
                            dep.reason().ifPresent(r -> d.put("reason", r));
                            return Collections.unmodifiableMap(d);
                        })
                        .toList());
        map.put(
                "permissions",
                detail.permissions().stream()
                        .map(perm -> {
                            final Map<String, Object> p = new LinkedHashMap<>();
                            p.put("id", perm.id());
                            p.put("scope", perm.scope());
                            perm.reason().ifPresent(r -> p.put("reason", r));
                            return Collections.unmodifiableMap(p);
                        })
                        .toList());
        map.put("capabilities", detail.capabilities());
        map.put("requiresCubism", detail.requiresCubism());
        map.put("ui", detail.ui());
        map.put("entrypoints", detail.entrypoints());
        map.put("resources", detail.resources());
        map.put("i18nBaseName", detail.i18nBaseName());
        map.put("locales", detail.locales());
        map.put(
                "eventExports",
                detail.eventExports().stream()
                        .map(exp -> immutableMap(
                                entry("id", exp.id()),
                                entry("contractVersion", exp.contractVersion()),
                                entry("eventType", exp.eventType())))
                        .toList());
        map.put(
                "eventImports",
                detail.eventImports().stream()
                        .map(imp -> immutableMap(
                                entry("providerId", imp.providerId()),
                                entry("eventId", imp.eventId()),
                                entry("contractVersion", imp.contractVersion()),
                                entry("eventType", imp.eventType()),
                                entry("required", imp.required())))
                        .toList());
        map.put("hotReload", detail.hotReload());
        detail.cubismCompatibility().ifPresent(compat -> {
            final Map<String, Object> c = new LinkedHashMap<>();
            c.put("supportedVersions", compat.supportedVersions());
            compat.fullFeatureVersions().ifPresent(full -> c.put("fullFeatureVersions", full));
            map.put("cubismCompatibility", Collections.unmodifiableMap(c));
        });
        detail.startupMetrics()
                .ifPresent(metrics -> map.put(
                        "startupMetrics",
                        immutableMap(
                                entry("loadMillis", metrics.loadMillis()),
                                entry("edtCalls", metrics.edtCalls()),
                                entry("edtWaitMillis", metrics.edtWaitMillis()),
                                entry("phaseTimeline", metrics.phaseTimeline()))));
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> devContractMap(final PluginCatalogService.PluginDevContract contract) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("frameworkVersion", contract.frameworkVersion());
        map.put("apiVersion", contract.apiVersion());
        map.put("manifestFormat", contract.manifestFormat());
        map.put("manifestSchemaVersion", contract.manifestSchemaVersion());
        map.put("knownPermissions", contract.knownPermissions());
        map.put("unsafeHotReloadCapabilities", contract.unsafeHotReloadCapabilities());
        map.put("supportedPackageExtensions", contract.supportedPackageExtensions());
        map.put("maxJarBytes", contract.maxJarBytes());
        map.put("maxPythonZipBytes", contract.maxPythonZipBytes());
        map.put("hotReloadAvailable", contract.hotReloadAvailable());
        map.put("pythonRuntimeReady", contract.pythonRuntimeReady());
        contract.pythonRuntimeVersion().ifPresent(ver -> map.put("pythonRuntimeVersion", ver));
        contract.cubismVersion().ifPresent(ver -> map.put("cubismVersion", ver));
        map.put("hotReloadRulesSummary", contract.hotReloadRulesSummary());
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> inspectionMap(final PluginCatalogService.PackageInspectionResult result) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("valid", result.valid());
        map.put("runtimeKind", result.runtimeKind());
        map.put("code", result.code());
        map.put("message", result.message());
        result.descriptor().ifPresent(desc -> {
            final Map<String, Object> d = new LinkedHashMap<>();
            d.put("id", desc.id());
            d.put("name", desc.name());
            d.put("version", desc.version());
            d.put("turboismApi", desc.turboismApi());
            d.put("runtimeKind", desc.runtimeKind());
            d.put("hotReloadDeclared", desc.hotReloadDeclared());
            d.put("entrypoints", desc.entrypoints());
            d.put("permissions", desc.permissions());
            d.put("capabilities", desc.capabilities());
            desc.requiresPython().ifPresent(py -> d.put("requiresPython", py));
            map.put("descriptor", Collections.unmodifiableMap(d));
        });
        map.put("errorCodes", result.errorCodes());
        map.put(
                "dependencies",
                result.dependencies().stream()
                        .map(dep -> {
                            final Map<String, Object> d = new LinkedHashMap<>();
                            d.put("id", dep.id());
                            d.put("type", dep.type());
                            d.put("requiredRange", dep.requiredRange());
                            dep.installedVersion().ifPresent(ver -> d.put("installedVersion", ver));
                            d.put("satisfied", dep.satisfied());
                            d.put("code", dep.code());
                            return Collections.unmodifiableMap(d);
                        })
                        .toList());
        map.put("apiCompatible", result.apiCompatible());
        map.put("hotReloadSafe", result.hotReloadSafe());
        map.put("hotReloadBlockers", result.hotReloadBlockers());
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> toolEnvelope(final Map<String, Object> structured) {
        final boolean isError = Boolean.FALSE.equals(structured.get("ok"));
        final Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put(
                "content", List.of(immutableMap(entry("type", "text"), entry("text", Json.stringify(structured)))));
        envelope.put("structuredContent", structured);
        if (isError) {
            envelope.put("isError", true);
        }
        return Collections.unmodifiableMap(envelope);
    }

    private static Map<String, Object> error(final String code, final String message) {
        return immutableMap(
                entry("ok", false), entry("code", code), entry("message", message == null ? code : message));
    }

    private static String grantErrorCode(final RuntimeException failure) {
        final String msg = failure.getMessage();
        if (msg != null && msg.startsWith("GRANT_")) {
            return msg;
        }
        return "USER_FILE_GRANT_REJECTED";
    }

    private static Map<String, Object> objectOutputSchema() {
        return immutableMap(entry("type", "object"), entry("additionalProperties", true));
    }

    private static Map<String, Object> readAnnotations() {
        return immutableMap(
                entry("readOnlyHint", true),
                entry("destructiveHint", false),
                entry("idempotentHint", true),
                entry("openWorldHint", false));
    }

    private static Map<String, Object> writeAnnotations() {
        return immutableMap(
                entry("readOnlyHint", false),
                entry("destructiveHint", false),
                entry("idempotentHint", false),
                entry("openWorldHint", false));
    }

    private static Map<String, Object> listToolDefinition() {
        return immutableMap(
                entry("name", LIST_TOOL),
                entry("title", "List Turboism plugins"),
                entry(
                        "description",
                        "Lists all plugins known to the Turboism runtime (live, installed, or pending) with "
                                + "lifecycle state, runtime kind, hot-reload eligibility, and active generation. "
                                + "Never exposes host filesystem paths."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry("properties", immutableMap()),
                                entry("additionalProperties", false))),
                entry("outputSchema", objectOutputSchema()),
                entry("annotations", readAnnotations()));
    }

    private static Map<String, Object> detailsToolDefinition() {
        return immutableMap(
                entry("name", DETAILS_TOOL),
                entry("title", "Inspect Turboism plugin details"),
                entry(
                        "description",
                        "Returns detailed descriptor metadata (API range, permissions, capabilities, dependencies, "
                                + "entrypoints, i18n, events, hot-reload declaration, startup metrics) for one "
                                + "known plugin without exposing host filesystem paths."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(entry(
                                                "pluginId",
                                                immutableMap(
                                                        entry("type", "string"),
                                                        entry("description", "Unique plugin identifier."))))),
                                entry("required", List.of("pluginId")),
                                entry("additionalProperties", false))),
                entry("outputSchema", objectOutputSchema()),
                entry("annotations", readAnnotations()));
    }

    private static Map<String, Object> devContractToolDefinition() {
        return immutableMap(
                entry("name", DEV_CONTRACT_TOOL),
                entry("title", "Read Turboism plugin development contract"),
                entry(
                        "description",
                        "Returns the machine-readable Turboism host plugin development contract (framework/API "
                                + "versions, manifest format, canonical permission vocabulary, package limits, "
                                + "Python runtime readiness, and hot-reload admission rules)."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry("properties", immutableMap()),
                                entry("additionalProperties", false))),
                entry("outputSchema", objectOutputSchema()),
                entry("annotations", readAnnotations()));
    }

    private static Map<String, Object> inspectPackageToolDefinition() {
        return immutableMap(
                entry("name", INSPECT_PACKAGE_TOOL),
                entry("title", "Inspect plugin package offline"),
                entry(
                        "description",
                        "Performs zero-execution, in-memory offline preflight inspection of a user-authorized "
                                + "local plugin package (.jar or .zip) referenced by a READ file grantId. "
                                + "Checks archive contract, API range, dependencies, and hot-reload safety "
                                + "without extracting to disk or executing plugin code."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(entry(
                                                "grantId",
                                                immutableMap(
                                                        entry("type", "string"),
                                                        entry(
                                                                "description",
                                                                "Active READ grantId obtained from "
                                                                        + "turboism.files.request_grant for a .jar or "
                                                                        + ".zip plugin package."))))),
                                entry("required", List.of("grantId")),
                                entry("additionalProperties", false))),
                entry("outputSchema", objectOutputSchema()),
                entry("annotations", readAnnotations()));
    }

    private static Map<String, Object> hotReloadToolDefinition() {
        return immutableMap(
                entry("name", HOT_RELOAD_TOOL),
                entry("title", "Hot-reload plugin package"),
                entry(
                        "description",
                        "Validates and atomically hot-replaces (or hot-loads) a user-authorized local plugin "
                                + "package (.jar or .zip) referenced by a READ file grantId. Requires "
                                + "lifecycle.hotReload=true, rejects turboism.core and dev.turboism.plugin.mcp, "
                                + "and automatically rolls back on activation failure."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(entry(
                                                "grantId",
                                                immutableMap(
                                                        entry("type", "string"),
                                                        entry(
                                                                "description",
                                                                "Active READ grantId obtained from "
                                                                        + "turboism.files.request_grant for a .jar or "
                                                                        + ".zip plugin package."))))),
                                entry("required", List.of("grantId")),
                                entry("additionalProperties", false))),
                entry("outputSchema", objectOutputSchema()),
                entry("annotations", writeAnnotations()));
    }

    private static Map<String, Object> setEnabledToolDefinition() {
        return immutableMap(
                entry("name", SET_ENABLED_TOOL),
                entry("title", "Enable or disable plugin"),
                entry(
                        "description",
                        "Enables or disables an installed non-core, non-self plugin and applies hot-load or "
                                + "hot-unload immediately when supported."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(
                                                entry(
                                                        "pluginId",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry("description", "Unique plugin identifier."))),
                                                entry(
                                                        "enabled",
                                                        immutableMap(
                                                                entry("type", "boolean"),
                                                                entry(
                                                                        "description",
                                                                        "Desired enabled state (true to enable, "
                                                                                + "false to disable)."))))),
                                entry("required", List.of("pluginId", "enabled")),
                                entry("additionalProperties", false))),
                entry("outputSchema", objectOutputSchema()),
                entry("annotations", writeAnnotations()));
    }
}
