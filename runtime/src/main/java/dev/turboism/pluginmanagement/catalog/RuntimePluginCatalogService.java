package dev.turboism.pluginmanagement.catalog;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.descriptor.CubismVersionSidecar;
import dev.turboism.core.plugin.PluginHotReloadPort;
import dev.turboism.core.version.PluginVersion;
import dev.turboism.core.version.VersionRange;
import dev.turboism.distribution.LocalPluginJarPreparer;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.script.host.PythonHostConfiguration;
import dev.turboism.script.host.PythonInterpreterPreflight;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.runtime.PluginCatalogService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.userfile.UserFileGrantResolver;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/**
 * Permission-gated runtime implementation of {@link PluginCatalogService}.
 *
 * <p>Exposes path-free plugin catalog listings, detailed descriptor metadata, the machine-readable
 * host development contract, and zero-execution offline JAR/ZIP package preflight inspection.</p>
 */
public final class RuntimePluginCatalogService implements PluginCatalogService {

    private static final String MANIFEST_FORMAT = "META-INF/turboism/plugin.json";
    private static final int MANIFEST_SCHEMA_VERSION = 1;
    private static final long MAX_JAR_BYTES = 1024L * 1024L * 1024L;
    private static final long MAX_PYTHON_ZIP_BYTES = 32L * 1024L * 1024L;
    private static final List<String> SUPPORTED_EXTENSIONS = List.of("jar", "zip");
    private static final List<String> UNSAFE_HOT_RELOAD_CAPABILITIES =
            List.of("agent-hook", "bytecode-transform", "host-transform", "native-hook", "redefine-classes");
    private static final Set<String> UNSAFE_CAPABILITY_SET = Set.copyOf(UNSAFE_HOT_RELOAD_CAPABILITIES);
    private static final String HOT_RELOAD_RULES_SUMMARY =
            "Plugin must declare lifecycle.hotReload=true, must not be turboism.core or a protected bridge, "
                    + "must not declare unsafe bytecode/agent/native capabilities, and JARs must not contain "
                    + "META-INF/turboism/hooks, Premain-Class, or Agent-Class.";

    private final String callerPluginId;
    private final PermissionChecker permissions;
    private final RuntimePluginManagementService management;

    /**
     * Creates a permission-gated catalog service bound to one caller plugin scope.
     *
     * @param callerPluginId authenticated calling plugin id
     * @param permissions permission checker for the calling plugin
     * @param management runtime plugin management service
     */
    public RuntimePluginCatalogService(
            final String callerPluginId,
            final PermissionChecker permissions,
            final RuntimePluginManagementService management) {
        if (callerPluginId == null || callerPluginId.isBlank()) {
            throw new IllegalArgumentException("callerPluginId must not be blank");
        }
        this.callerPluginId = callerPluginId;
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.management = Objects.requireNonNull(management, "management");
    }

    @Override
    public List<PluginSummary> listPlugins() {
        permissions.check(PermissionIds.TURBOISM_PLUGIN_CATALOG_READ, "plugin.catalog.list");
        final List<CorePluginManagement.PluginInfo> plugins = management.plugins();
        final List<PluginSummary> summaries = new ArrayList<>(plugins.size());
        for (final CorePluginManagement.PluginInfo info : plugins) {
            final Optional<CorePluginManagement.PluginDetails> detail = management.details(info.id());
            summaries.add(toSummary(
                    info,
                    detail.map(CorePluginManagement.PluginDetails::hotReload).orElse(false)));
        }
        return List.copyOf(summaries);
    }

    @Override
    public Optional<PluginDetail> pluginDetails(final String pluginId) {
        permissions.check(PermissionIds.TURBOISM_PLUGIN_CATALOG_READ, "plugin.catalog.details");
        if (pluginId == null || pluginId.isBlank()) {
            return Optional.empty();
        }
        return management.details(pluginId.strip()).map(this::toDetail);
    }

    @Override
    public PluginDevContract devContract() {
        permissions.check(PermissionIds.TURBOISM_PLUGIN_CATALOG_READ, "plugin.catalog.dev_contract");
        final FrameworkBuildInfo buildInfo = FrameworkBuildInfo.current();
        final List<String> knownPermissions =
                PermissionIds.KNOWN_IDS.stream().sorted().toList();
        final Path home = management.homeDirectory();
        final PythonHostConfiguration pythonConfig = PythonHostConfiguration.resolve(home);
        final boolean pythonEnabled =
                pythonConfig.enabled() && pythonConfig.pythonExecutable().isPresent();
        Optional<String> pythonVersion = Optional.empty();
        boolean pythonReady = false;
        if (pythonEnabled) {
            final PythonInterpreterPreflight.CheckResult probe =
                    PythonInterpreterPreflight.checkRequiresPython(home, Optional.of(">=0"));
            pythonVersion = probe.detectedVersion();
            pythonReady = probe.compatible() && pythonVersion.isPresent();
        }
        final Optional<String> cubismVersion =
                management.cubismVersionSupplier().get();
        return new PluginDevContract(
                buildInfo.version(),
                buildInfo.apiVersion().toString(),
                MANIFEST_FORMAT,
                MANIFEST_SCHEMA_VERSION,
                knownPermissions,
                UNSAFE_HOT_RELOAD_CAPABILITIES,
                SUPPORTED_EXTENSIONS,
                MAX_JAR_BYTES,
                MAX_PYTHON_ZIP_BYTES,
                management.hotReloadPort() != null,
                pythonReady,
                pythonVersion,
                cubismVersion == null ? Optional.empty() : cubismVersion,
                HOT_RELOAD_RULES_SUMMARY);
    }

    @Override
    public PackageInspectionResult inspectPackage(final UserFileHandle packageHandle) {
        permissions.check(PermissionIds.TURBOISM_PLUGIN_PACKAGE_INSPECT, "plugin.package.inspect");
        Objects.requireNonNull(packageHandle, "packageHandle");
        final Path resolved = UserFileGrantResolver.resolveReadFile(callerPluginId, packageHandle);
        if (resolved == null) {
            return rejected("unknown", "USER_FILE_GRANT_REJECTED", "User file grant is missing, expired, or invalid.");
        }
        final Path fileName = resolved.getFileName();
        final String lowerName = fileName == null ? "" : fileName.toString().toLowerCase(Locale.ROOT);
        if (lowerName.endsWith(".zip")) {
            return inspectPythonZip(resolved);
        }
        if (lowerName.endsWith(".jar")) {
            return inspectJavaJar(resolved);
        }
        return rejected(
                "unknown", "PLUGIN_UNSUPPORTED_PACKAGE_FORMAT", "Only .jar and .zip plugin packages are supported.");
    }

    private PackageInspectionResult inspectPythonZip(final Path zipPath) {
        final RuntimePluginManagementService.PythonZipInspection inspection = management.inspectPythonZip(zipPath);
        if (!inspection.valid() || inspection.descriptor() == null) {
            final String code = inspection.code() == null || inspection.code().isBlank()
                    ? "PYTHON_PLUGIN_ZIP_INVALID"
                    : inspection.code();
            return rejected(
                    "python", code, sanitizeMessage(inspection.message(), zipPath, "Invalid Python plugin ZIP."));
        }
        final PluginDescriptor descriptor = inspection.descriptor();
        final InspectedDescriptor summary = toInspectedDescriptor(descriptor, "python", inspection.requiresPython());
        final List<String> errors = new ArrayList<>();
        final boolean apiCompatible = checkApiCompatibility(descriptor.turboismApi(), errors);
        final List<DependencyStatus> deps = evaluateDependencies(descriptor, errors);
        evaluateCubismSidecar(inspection.cubismSidecar(), errors);
        final List<String> blockers = collectHotReloadBlockers(descriptor, null);
        final boolean valid = errors.isEmpty();
        final String primaryCode = valid ? "VALID" : errors.get(0);
        final String message = valid
                ? "Python plugin package passed offline contract inspection."
                : "Python plugin package has " + errors.size() + " compatibility or contract issue(s).";
        return new PackageInspectionResult(
                valid,
                "python",
                primaryCode,
                message,
                Optional.of(summary),
                errors,
                deps,
                apiCompatible,
                blockers.isEmpty(),
                blockers);
    }

    private PackageInspectionResult inspectJavaJar(final Path jarPath) {
        final LocalPluginJarPreparer.StagedInspection inspection =
                new LocalPluginJarPreparer().inspectForStaging(jarPath, "package.jar");
        if (inspection instanceof LocalPluginJarPreparer.StagedInspectionRejected rejected) {
            return rejected(
                    "java",
                    rejected.code(),
                    "Java plugin JAR failed static contract inspection (" + rejected.code() + ").");
        }
        final LocalPluginJarPreparer.StagedInspectionPassed passed =
                (LocalPluginJarPreparer.StagedInspectionPassed) inspection;
        final PluginDescriptor descriptor = passed.descriptor();
        final InspectedDescriptor summary = toInspectedDescriptor(descriptor, "java", Optional.empty());
        final List<String> errors = new ArrayList<>();
        if (CorePluginManagement.CORE_PLUGIN_ID.equals(descriptor.id())) {
            errors.add("PLUGIN_RESERVED_ID");
        }
        final boolean apiCompatible = checkApiCompatibility(descriptor.turboismApi(), errors);
        final List<DependencyStatus> deps = evaluateDependencies(descriptor, errors);
        final List<String> blockers = collectHotReloadBlockers(descriptor, jarPath);
        final boolean valid = errors.isEmpty();
        final String primaryCode = valid ? "VALID" : errors.get(0);
        final String message = valid
                ? "Java plugin JAR passed offline contract inspection."
                : "Java plugin JAR has " + errors.size() + " compatibility or contract issue(s).";
        return new PackageInspectionResult(
                valid,
                "java",
                primaryCode,
                message,
                Optional.of(summary),
                errors,
                deps,
                apiCompatible,
                blockers.isEmpty(),
                blockers);
    }

    private void evaluateCubismSidecar(final CubismVersionSidecar.Read sidecar, final List<String> errors) {
        if (sidecar instanceof CubismVersionSidecar.Read.Malformed malformed) {
            final String code = malformed.code();
            errors.add(code == null || code.isBlank() ? "CUBISM_SIDECAR_MALFORMED" : code);
            return;
        }
        if (sidecar instanceof CubismVersionSidecar.Read.Declared declared) {
            final Optional<String> activeCubism =
                    management.cubismVersionSupplier().get();
            if (activeCubism != null
                    && activeCubism.isPresent()
                    && !activeCubism.orElseThrow().isBlank()
                    && !declared.declaration().supportedVersions().contains(activeCubism.orElseThrow())) {
                errors.add("CUBISM_SIDECAR_INCOMPATIBLE");
            }
        }
    }

    private boolean checkApiCompatibility(final String rangeText, final List<String> errors) {
        try {
            final VersionRange range = VersionRange.parse(rangeText);
            if (range.contains(FrameworkBuildInfo.current().apiVersion())) {
                return true;
            }
            errors.add("TURBOISM_API_INCOMPATIBLE");
            return false;
        } catch (IllegalArgumentException invalid) {
            errors.add("PLUGIN_META_BAD_VERSION_RANGE");
            return false;
        }
    }

    private List<DependencyStatus> evaluateDependencies(final PluginDescriptor descriptor, final List<String> errors) {
        final List<PluginDescriptor.DependencyRef> refs = descriptor.dependencies();
        if (refs == null || refs.isEmpty()) {
            return List.of();
        }
        final Map<String, CorePluginManagement.PluginInfo> installed = new HashMap<>();
        for (final CorePluginManagement.PluginInfo info : management.plugins()) {
            installed.put(info.id(), info);
        }
        final List<DependencyStatus> results = new ArrayList<>(refs.size());
        for (final PluginDescriptor.DependencyRef dep : refs) {
            final boolean required = "required".equalsIgnoreCase(dep.type());
            final CorePluginManagement.PluginInfo present = installed.get(dep.id());
            final VersionRange range;
            try {
                range = VersionRange.parse(dep.version());
            } catch (IllegalArgumentException invalid) {
                if (required) {
                    errors.add("PLUGIN_DEPENDENCY_INCOMPATIBLE");
                }
                results.add(new DependencyStatus(
                        dep.id(),
                        dep.type(),
                        dep.version(),
                        present == null ? Optional.empty() : Optional.of(present.version()),
                        false,
                        "PLUGIN_DEPENDENCY_RANGE_INVALID"));
                continue;
            }
            if (present == null) {
                if (required) {
                    errors.add("PLUGIN_DEPENDENCY_MISSING");
                }
                results.add(new DependencyStatus(
                        dep.id(),
                        dep.type(),
                        dep.version(),
                        Optional.empty(),
                        !required,
                        required ? "PLUGIN_DEPENDENCY_MISSING" : "OPTIONAL_NOT_INSTALLED"));
                continue;
            }
            final PluginVersion presentVersion;
            try {
                presentVersion = PluginVersion.parse(present.version());
            } catch (IllegalArgumentException invalid) {
                if (required) {
                    errors.add("PLUGIN_DEPENDENCY_INCOMPATIBLE");
                }
                results.add(new DependencyStatus(
                        dep.id(),
                        dep.type(),
                        dep.version(),
                        Optional.of(present.version()),
                        false,
                        "PLUGIN_DEPENDENCY_INCOMPATIBLE"));
                continue;
            }
            final boolean matches = range.contains(presentVersion);
            if (!matches && required) {
                errors.add("PLUGIN_DEPENDENCY_INCOMPATIBLE");
            }
            results.add(new DependencyStatus(
                    dep.id(),
                    dep.type(),
                    dep.version(),
                    Optional.of(present.version()),
                    matches,
                    matches ? "SATISFIED" : "PLUGIN_DEPENDENCY_INCOMPATIBLE"));
        }
        return List.copyOf(results);
    }

    private List<String> collectHotReloadBlockers(final PluginDescriptor descriptor, final Path jarPath) {
        final LinkedHashSet<String> blockers = new LinkedHashSet<>();
        if (CorePluginManagement.CORE_PLUGIN_ID.equals(descriptor.id())) {
            blockers.add("CORE_PROTECTED");
        }
        if (RuntimePluginDevReloadService.isProtectedPlugin(descriptor.id(), callerPluginId)) {
            blockers.add("PROTECTED_BRIDGE_PLUGIN");
        }
        if (!descriptor.hotReload()) {
            blockers.add("HOT_RELOAD_NOT_DECLARED");
        }
        for (final String capability : descriptor.capabilities()) {
            if (UNSAFE_CAPABILITY_SET.contains(capability)) {
                blockers.add("UNSAFE_CAPABILITY:" + capability);
            }
        }
        if (jarPath != null && Files.isRegularFile(jarPath, LinkOption.NOFOLLOW_LINKS)) {
            try (JarFile jar = new JarFile(jarPath.toFile(), false)) {
                if (jar.getJarEntry("META-INF/turboism/hooks") != null
                        || jar.stream().anyMatch(entry -> entry.getName().startsWith("META-INF/turboism/hooks/"))) {
                    blockers.add("CONTAINS_HOST_HOOKS");
                }
                final Manifest manifest = jar.getManifest();
                if (manifest != null) {
                    final Attributes attrs = manifest.getMainAttributes();
                    if (attrs.getValue("Premain-Class") != null || attrs.getValue("Agent-Class") != null) {
                        blockers.add("CONTAINS_JVM_AGENT_MANIFEST");
                    }
                }
            } catch (IOException unreadable) {
                blockers.add("JAR_UNREADABLE");
            }
        }
        return List.copyOf(blockers);
    }

    private PluginSummary toSummary(final CorePluginManagement.PluginInfo info, final boolean hotReloadSupported) {
        final String runtimeKind = resolveRuntimeKind(info.id(), info.core());
        final PluginHotReloadPort port = management.hotReloadPort();
        final long generation =
                port == null ? -1L : port.activeGeneration(info.id()).orElse(-1L);
        return new PluginSummary(
                info.id(),
                info.name(),
                info.version(),
                info.description(),
                runtimeKind,
                info.effectiveState(),
                info.desiredState(),
                info.core(),
                info.pendingOperation(),
                hotReloadSupported,
                generation,
                info.category(),
                info.tags());
    }

    private PluginDetail toDetail(final CorePluginManagement.PluginDetails details) {
        final PluginSummary summary = toSummary(details.plugin(), details.hotReload());
        final List<Author> authors = details.authors().stream()
                .map(author -> new Author(author.name(), author.email()))
                .toList();
        final List<Dependency> dependencies = details.dependencies().stream()
                .map(dep -> new Dependency(dep.id(), dep.type(), dep.version(), dep.ordering(), dep.reason()))
                .toList();
        final List<PermissionDeclaration> perms = details.permissions().stream()
                .map(perm -> new PermissionDeclaration(perm.id(), perm.scope(), perm.reason()))
                .toList();
        final List<EventExport> exports = details.eventExports().stream()
                .map(exp -> new EventExport(exp.id(), exp.contractVersion(), exp.eventType()))
                .toList();
        final List<EventImport> imports = details.eventImports().stream()
                .map(imp -> new EventImport(
                        imp.providerId(), imp.eventId(), imp.contractVersion(), imp.eventType(), imp.required()))
                .toList();
        final Optional<CubismCompatibility> cubism = details.cubismCompatibility()
                .map(compat -> new CubismCompatibility(compat.supportedVersions(), compat.fullFeatureVersions()));
        final Optional<StartupMetrics> startup = details.plugin()
                .startupMetrics()
                .map(metrics -> new StartupMetrics(
                        metrics.loadMillis(), metrics.edtCalls(), metrics.edtWaitMillis(), metrics.phaseTimeline()));
        return new PluginDetail(
                summary,
                details.turboismApi(),
                authors,
                details.license(),
                details.website(),
                dependencies,
                perms,
                details.capabilities(),
                details.requiresCubism(),
                details.ui(),
                details.entrypoints(),
                details.resources(),
                details.i18nBaseName(),
                details.locales(),
                exports,
                imports,
                details.hotReload(),
                cubism,
                startup);
    }

    private String resolveRuntimeKind(final String pluginId, final boolean core) {
        if (core) {
            return "java";
        }
        return management.runtimeKindFor(pluginId);
    }

    private static InspectedDescriptor toInspectedDescriptor(
            final PluginDescriptor descriptor, final String runtimeKind, final Optional<String> requiresPython) {
        return new InspectedDescriptor(
                descriptor.id(),
                descriptor.name(),
                descriptor.version(),
                descriptor.turboismApi(),
                runtimeKind,
                descriptor.hotReload(),
                descriptor.entrypoints(),
                descriptor.permissions().stream()
                        .map(PluginDescriptor.PermissionRef::id)
                        .toList(),
                descriptor.capabilities(),
                requiresPython);
    }

    private static PackageInspectionResult rejected(final String runtimeKind, final String code, final String message) {
        return new PackageInspectionResult(
                false,
                runtimeKind,
                code,
                message,
                Optional.empty(),
                List.of(code),
                List.of(),
                false,
                false,
                List.of(code));
    }

    private static String sanitizeMessage(final String raw, final Path secretPath, final String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String sanitized = raw;
        if (secretPath != null) {
            sanitized = sanitized.replace(secretPath.toString(), "<package>");
            final Path normalized = secretPath.toAbsolutePath().normalize();
            sanitized = sanitized.replace(normalized.toString(), "<package>");
            if (normalized.getParent() != null) {
                sanitized = sanitized.replace(normalized.getParent().toString(), "<directory>");
            }
        }
        return sanitized;
    }
}
