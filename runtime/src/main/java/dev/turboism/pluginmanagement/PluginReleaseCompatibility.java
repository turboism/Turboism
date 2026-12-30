package dev.turboism.pluginmanagement;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.version.PluginVersion;
import dev.turboism.core.version.VersionRange;
import dev.turboism.internal.core.CorePluginManagement.PluginDetails;
import dev.turboism.internal.core.CorePluginManagement.PluginInfo;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogDependency;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginMarketService.InstallPlan;
import dev.turboism.pluginmanagement.PluginMarketService.InstallPlanStep;
import dev.turboism.pluginmanagement.PluginMarketService.MarketSnapshot;
import dev.turboism.pluginmanagement.PluginMarketService.PluginMarketStatus;
import dev.turboism.pluginmanagement.PluginMarketService.StatusType;
import dev.turboism.script.host.PythonInterpreterPreflight;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Single source of truth for whether a catalog release may run on this installation.
 *
 * <p>The market browser and the background auto-updater must agree: a release the market offers
 * must be one the updater would also accept, and a release the market hides must never be staged
 * silently. Both callers therefore evaluate through this class instead of repeating the rules.</p>
 */
public final class PluginReleaseCompatibility {

    /** Catalog platform identifier for the Windows x64 distribution. */
    public static final String PLATFORM_WINDOWS_X64 = "windows-x64";

    /** The only platform this distribution ships; catalog releases must declare it. */
    public static final String REQUIRED_PLATFORM = PLATFORM_WINDOWS_X64;

    private PluginReleaseCompatibility() {}

    /** Rule that rejected a release. */
    public enum Rejection {
        /** Declared {@code turboismApi} range excludes the running framework API. */
        TURBOISM_API,
        /** Release channel is not offered to the installed framework channel. */
        CHANNEL,
        /** Release needs a Cubism Editor host and none is attached. */
        CUBISM_HOST,
        /** Attached Cubism Editor version is outside the declared support list. */
        CUBISM_VERSION,
        /** Release does not target this distribution platform. */
        PLATFORM,
        /** A required inter-plugin dependency is missing or out of range. */
        DEPENDENCY,
        /** Local Python interpreter is unavailable or does not satisfy {@code requiresPython}. */
        PYTHON_VERSION
    }

    /**
     * Structured metadata describing why a catalog release was rejected, enabling localized UI
     * rendering without parsing English diagnostic strings.
     *
     * @param rejection rule that rejected the release
     * @param code machine-readable detail code (for example {@link PythonInterpreterPreflight#CODE_RUNTIME_UNAVAILABLE})
     * @param requiredValue required version, range, channel, or platform value when applicable
     * @param actualValue detected runtime, channel, Cubism, or interpreter value when applicable
     * @param dependencyId unsatisfied dependency plugin id when {@code rejection} is {@link Rejection#DEPENDENCY}
     */
    public record CompatibilityDetail(
            Rejection rejection,
            String code,
            Optional<String> requiredValue,
            Optional<String> actualValue,
            Optional<String> dependencyId) {

        /**
         * Canonical compact constructor validating required fields.
         *
         * @param rejection rule that rejected the release
         * @param code machine-readable detail code
         * @param requiredValue required version, range, channel, or platform value
         * @param actualValue detected runtime, channel, Cubism, or interpreter value
         * @param dependencyId unsatisfied dependency plugin id
         */
        public CompatibilityDetail {
            rejection = Objects.requireNonNull(rejection, "rejection");
            code = Objects.requireNonNull(code, "code");
            requiredValue = requiredValue == null ? Optional.empty() : requiredValue;
            actualValue = actualValue == null ? Optional.empty() : actualValue;
            dependencyId = dependencyId == null ? Optional.empty() : dependencyId;
        }
    }

    /**
     * Outcome of one compatibility evaluation.
     *
     * @param rejection the first failing rule; empty when the release is admitted
     * @param detail human-readable diagnostic explanation; empty when the release is admitted
     * @param structuredDetail structured rejection metadata for localization; empty when admitted
     */
    public record Verdict(
            Optional<Rejection> rejection, Optional<String> detail, Optional<CompatibilityDetail> structuredDetail) {

        /**
         * Canonical compact constructor validating non-null optionals.
         *
         * @param rejection the first failing rule
         * @param detail human-readable diagnostic explanation
         * @param structuredDetail structured rejection metadata
         */
        public Verdict {
            rejection = Objects.requireNonNull(rejection, "rejection");
            detail = Objects.requireNonNull(detail, "detail");
            structuredDetail = structuredDetail == null ? Optional.empty() : structuredDetail;
        }

        /**
         * Backwards-compatible constructor omitting structured detail.
         *
         * @param rejection the first failing rule
         * @param detail human-readable diagnostic explanation
         */
        public Verdict(final Optional<Rejection> rejection, final Optional<String> detail) {
            this(rejection, detail, Optional.empty());
        }

        /**
         * Returns a verdict that admits the release.
         *
         * @return the admitted
         */
        public static Verdict admitted() {
            return new Verdict(Optional.empty(), Optional.empty(), Optional.empty());
        }

        /**
         * Returns a verdict that rejects the release for the given rule.
         *
         * @param rejection the rejection
         * @param detail the detail
         * @return the rejected
         */
        public static Verdict rejected(final Rejection rejection, final String detail) {
            final Rejection nonNullRejection = Objects.requireNonNull(rejection, "rejection");
            return new Verdict(
                    Optional.of(nonNullRejection),
                    Optional.of(detail),
                    Optional.of(new CompatibilityDetail(
                            nonNullRejection,
                            nonNullRejection.name(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty())));
        }

        /**
         * Returns a verdict that rejects the release with both diagnostic text and structured metadata.
         *
         * @param rejection rule that rejected the release
         * @param detail diagnostic explanation for logs
         * @param structuredDetail structured rejection metadata for localization
         * @return rejected verdict
         */
        public static Verdict rejected(
                final Rejection rejection, final String detail, final CompatibilityDetail structuredDetail) {
            return new Verdict(
                    Optional.of(Objects.requireNonNull(rejection, "rejection")),
                    Optional.of(detail),
                    Optional.of(Objects.requireNonNull(structuredDetail, "structuredDetail")));
        }

        /**
         * Returns {@code true} when no rule rejected the release.
         *
         * @return {@code true} if compatible succeeds
         */
        public boolean compatible() {
            return rejection.isEmpty();
        }
    }

    /**
     * Evaluates the environment rules for one release.
     *
     * @param release catalog release under evaluation
     * @param runtimeApi framework API version of the running installation
     * @param channel framework channel the installation was packaged for
     * @param cubismVersion attached Cubism Editor version, or empty when no host is attached
     * @return the first failing rule, or an admitted verdict
     */
    public static Verdict evaluate(
            final CatalogRelease release,
            final PluginVersion runtimeApi,
            final FrameworkBuildInfo.Channel channel,
            final Optional<String> cubismVersion) {
        return evaluate(release, runtimeApi, channel, cubismVersion, null);
    }

    /**
     * Evaluates the environment rules for one release, including event-driven local Python
     * interpreter preflight when {@code turboismHome} is provided and the release declares
     * {@code requiresPython}.
     *
     * @param release catalog release under evaluation
     * @param runtimeApi framework API version of the running installation
     * @param channel framework channel the installation was packaged for
     * @param cubismVersion attached Cubism Editor version, or empty when no host is attached
     * @param turboismHome optional Turboism home directory for local Python interpreter preflight
     * @return the first failing rule, or an admitted verdict
     */
    public static Verdict evaluate(
            final CatalogRelease release,
            final PluginVersion runtimeApi,
            final FrameworkBuildInfo.Channel channel,
            final Optional<String> cubismVersion,
            final Path turboismHome) {
        Objects.requireNonNull(release, "release");
        Objects.requireNonNull(runtimeApi, "runtimeApi");
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(cubismVersion, "cubismVersion");

        final VersionRange apiRange;
        try {
            apiRange = VersionRange.parse(release.turboismApi());
        } catch (IllegalArgumentException invalid) {
            return Verdict.rejected(
                    Rejection.TURBOISM_API,
                    "Declared Turboism API range is invalid",
                    new CompatibilityDetail(
                            Rejection.TURBOISM_API,
                            "API_RANGE_INVALID",
                            Optional.ofNullable(release.turboismApi()),
                            Optional.of(runtimeApi.toString()),
                            Optional.empty()));
        }
        if (!apiRange.contains(runtimeApi)) {
            return Verdict.rejected(
                    Rejection.TURBOISM_API,
                    "Requires Turboism API " + release.turboismApi() + " (current is " + runtimeApi + ")",
                    new CompatibilityDetail(
                            Rejection.TURBOISM_API,
                            Rejection.TURBOISM_API.name(),
                            Optional.of(release.turboismApi()),
                            Optional.of(runtimeApi.toString()),
                            Optional.empty()));
        }
        if (!channelAccepts(channel, release.channel())) {
            return Verdict.rejected(
                    Rejection.CHANNEL,
                    "Release channel " + release.channel() + " is not offered to a " + channel.wireName()
                            + " installation",
                    new CompatibilityDetail(
                            Rejection.CHANNEL,
                            Rejection.CHANNEL.name(),
                            Optional.of(release.channel()),
                            Optional.of(channel.wireName()),
                            Optional.empty()));
        }
        if (!release.platforms().contains(REQUIRED_PLATFORM)) {
            return Verdict.rejected(
                    Rejection.PLATFORM,
                    "Release does not support platform " + REQUIRED_PLATFORM,
                    new CompatibilityDetail(
                            Rejection.PLATFORM,
                            Rejection.PLATFORM.name(),
                            Optional.of(REQUIRED_PLATFORM),
                            Optional.empty(),
                            Optional.empty()));
        }
        if (release.requiresCubism()) {
            if (cubismVersion.isEmpty()) {
                return Verdict.rejected(
                        Rejection.CUBISM_HOST,
                        "Requires Cubism host",
                        new CompatibilityDetail(
                                Rejection.CUBISM_HOST,
                                Rejection.CUBISM_HOST.name(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty()));
            }
            if (!release.cubismVersions().contains(cubismVersion.orElseThrow())) {
                return Verdict.rejected(
                        Rejection.CUBISM_VERSION,
                        "Cubism " + cubismVersion.orElseThrow() + " is not in supported versions",
                        new CompatibilityDetail(
                                Rejection.CUBISM_VERSION,
                                Rejection.CUBISM_VERSION.name(),
                                release.cubismVersions().isEmpty()
                                        ? Optional.empty()
                                        : Optional.of(String.join(", ", release.cubismVersions())),
                                Optional.of(cubismVersion.orElseThrow()),
                                Optional.empty()));
            }
        }
        if (turboismHome != null && release.requiresPython().isPresent()) {
            final PythonInterpreterPreflight.CheckResult pyCheck =
                    PythonInterpreterPreflight.checkRequiresPython(turboismHome, release.requiresPython());
            if (!pyCheck.compatible()) {
                return Verdict.rejected(
                        Rejection.PYTHON_VERSION,
                        pyCheck.message(),
                        new CompatibilityDetail(
                                Rejection.PYTHON_VERSION,
                                pyCheck.code(),
                                pyCheck.requiredSpec().or(release::requiresPython),
                                pyCheck.detectedVersion(),
                                Optional.empty()));
            }
        }
        return Verdict.admitted();
    }

    /**
     * Evaluates required inter-plugin dependencies against the versions available after installation.
     *
     * @param release catalog release under evaluation
     * @param availableVersions plugin id to version that will be present once the release installs
     * @return the first unsatisfied required dependency, or an admitted verdict
     */
    public static Verdict evaluateDependencies(
            final CatalogRelease release, final Map<String, PluginVersion> availableVersions) {
        Objects.requireNonNull(release, "release");
        Objects.requireNonNull(availableVersions, "availableVersions");

        for (CatalogDependency dependency : release.dependencies()) {
            if (!dependency.isRequired()) continue;
            final PluginVersion available = availableVersions.get(dependency.id());
            if (available == null) {
                return Verdict.rejected(
                        Rejection.DEPENDENCY,
                        "Requires plugin " + dependency.id() + " " + dependency.version(),
                        new CompatibilityDetail(
                                Rejection.DEPENDENCY,
                                "DEPENDENCY_MISSING",
                                Optional.of(dependency.version()),
                                Optional.empty(),
                                Optional.of(dependency.id())));
            }
            final VersionRange range;
            try {
                range = VersionRange.parse(dependency.version());
            } catch (IllegalArgumentException invalid) {
                return Verdict.rejected(
                        Rejection.DEPENDENCY,
                        "Dependency " + dependency.id() + " declares an invalid range " + dependency.version(),
                        new CompatibilityDetail(
                                Rejection.DEPENDENCY,
                                "DEPENDENCY_INVALID_RANGE",
                                Optional.of(dependency.version()),
                                Optional.of(available.toString()),
                                Optional.of(dependency.id())));
            }
            if (!range.contains(available)) {
                return Verdict.rejected(
                        Rejection.DEPENDENCY,
                        "Requires plugin " + dependency.id() + " " + dependency.version() + " (installed is "
                                + available + ")",
                        new CompatibilityDetail(
                                Rejection.DEPENDENCY,
                                "DEPENDENCY_VERSION_MISMATCH",
                                Optional.of(dependency.version()),
                                Optional.of(available.toString()),
                                Optional.of(dependency.id())));
            }
        }
        return Verdict.admitted();
    }

    /**
     * Returns whether a framework channel is offered releases published on a catalog channel.
     *
     * @param frameworkChannel installed framework channel
     * @param releaseChannel catalog release channel
     * @return {@code true} when the installation may install or update to that release
     */
    public static boolean channelAccepts(
            final FrameworkBuildInfo.Channel frameworkChannel, final String releaseChannel) {
        Objects.requireNonNull(frameworkChannel, "frameworkChannel");
        return switch (frameworkChannel) {
            case BETA, NIGHTLY ->
                CatalogRelease.CHANNEL_STABLE.equals(releaseChannel)
                        || CatalogRelease.CHANNEL_PREVIEW.equals(releaseChannel);
            case STABLE, UNKNOWN -> CatalogRelease.CHANNEL_STABLE.equals(releaseChannel);
        };
    }

    /**
     * Compatibility evaluation, market status computation, rollback dependent checks, and topological
     * required-dependency install planning for {@link PluginMarketService}.
     */
    static final class MarketPlanResolver {

        private final Path home;
        private final RuntimePluginManagementService managementService;
        private final PluginVersion turboismApiVersion;
        private final Supplier<FrameworkBuildInfo.Channel> frameworkChannelSupplier;
        private final Supplier<Map<String, String>> loadFailuresSupplier;

        MarketPlanResolver(
                final Path home,
                final RuntimePluginManagementService managementService,
                final PluginVersion turboismApiVersion,
                final Supplier<FrameworkBuildInfo.Channel> frameworkChannelSupplier,
                final Supplier<Map<String, String>> loadFailuresSupplier) {
            this.home = Objects.requireNonNull(home, "home");
            this.managementService = Objects.requireNonNull(managementService, "managementService");
            this.turboismApiVersion = Objects.requireNonNull(turboismApiVersion, "turboismApiVersion");
            this.frameworkChannelSupplier =
                    Objects.requireNonNull(frameworkChannelSupplier, "frameworkChannelSupplier");
            this.loadFailuresSupplier = Objects.requireNonNull(loadFailuresSupplier, "loadFailuresSupplier");
        }

        MarketSnapshot buildSnapshot(final PluginCatalog catalog, final Optional<String> activeCubism) {
            final List<PluginInfo> installed = List.copyOf(managementService.plugins());
            final Map<String, PluginInfo> byId = new LinkedHashMap<>();
            installed.forEach(plugin -> byId.put(plugin.id(), plugin));
            final Map<String, PluginVersion> catalogTargets = catalogTargets(catalog, activeCubism);
            final Map<String, PluginMarketStatus> statuses = new LinkedHashMap<>();
            for (CatalogPlugin plugin : catalog.plugins()) {
                statuses.put(
                        plugin.id(),
                        resolveStatus(plugin, byId.get(plugin.id()), installed, catalogTargets, activeCubism));
            }
            return new MarketSnapshot(catalog, installed, statuses);
        }

        PluginMarketStatus resolveStatus(
                final CatalogPlugin plugin, final PluginCatalog currentCatalog, final Optional<String> activeCubism) {
            final List<PluginInfo> installedList = managementService.plugins();
            final PluginInfo installed = installedList.stream()
                    .filter(p -> p.id().equals(plugin.id()))
                    .findFirst()
                    .orElse(null);
            return resolveStatus(
                    plugin,
                    installed,
                    installedList,
                    currentCatalog == null ? Map.of() : catalogTargets(currentCatalog, activeCubism),
                    activeCubism);
        }

        static String resolveLatestActiveVersion(final PluginCatalog catalog, final String pluginId) {
            return catalog.findPlugin(pluginId)
                    .flatMap(p -> p.releases().stream()
                            .filter(CatalogRelease::isActive)
                            .max(Comparator.comparing(r -> PluginVersion.parse(r.version())))
                            .map(CatalogRelease::version))
                    .orElse(null);
        }

        PluginMarketStatus resolveStatus(
                final CatalogPlugin plugin,
                final PluginInfo installed,
                final List<PluginInfo> installedList,
                final Map<String, PluginVersion> catalogTargets,
                final Optional<String> activeCubism) {
            final PluginMarketStatus status =
                    computeStatus(plugin, installed, installedList, catalogTargets, activeCubism);
            final String failure = loadFailuresSupplier.get().get(plugin.id());
            if (failure == null) {
                return status;
            }
            return new PluginMarketStatus(
                    StatusType.LOAD_FAILED,
                    status.installedVersion(),
                    status.targetRelease(),
                    Optional.of(failure.isBlank() ? StatusType.LOAD_FAILED.name() : failure),
                    status.compatibleReleases(),
                    status.compatibilityDetail());
        }

        private PluginMarketStatus computeStatus(
                final CatalogPlugin plugin,
                final PluginInfo installed,
                final List<PluginInfo> installedList,
                final Map<String, PluginVersion> catalogTargets,
                final Optional<String> activeCubism) {
            final List<CatalogRelease> activeReleases =
                    plugin.releases().stream().filter(CatalogRelease::isActive).toList();
            final List<CatalogRelease> compatibleReleases = activeReleases.stream()
                    .filter(r -> isCompatible(plugin, r, installedList, catalogTargets, activeCubism))
                    .sorted(Comparator.comparing((CatalogRelease r) -> PluginVersion.parse(r.version()))
                            .reversed())
                    .toList();

            if (compatibleReleases.isEmpty()) {
                final CatalogRelease latestActive = activeReleases.stream()
                        .max(Comparator.comparing(r -> PluginVersion.parse(r.version())))
                        .orElse(null);
                final Optional<Verdict> verdict = latestActive == null
                        ? Optional.empty()
                        : Optional.of(incompatibilityVerdict(
                                plugin, latestActive, installedList, catalogTargets, activeCubism));
                if (installed != null) {
                    return new PluginMarketStatus(
                            StatusType.INSTALLED,
                            Optional.of(installed.version()),
                            Optional.empty(),
                            verdict.map(v -> v.detail().orElse("Release is incompatible")),
                            List.of(),
                            verdict.flatMap(Verdict::structuredDetail));
                }
                final String reason = verdict.map(v -> v.detail().orElse("Release is incompatible"))
                        .orElse("No compatible releases available");
                return new PluginMarketStatus(
                        StatusType.INCOMPATIBLE,
                        Optional.empty(),
                        Optional.ofNullable(latestActive),
                        Optional.of(reason),
                        List.of(),
                        verdict.flatMap(Verdict::structuredDetail));
            }

            final CatalogRelease bestRelease = compatibleReleases.get(0);
            if (installed != null) {
                final PluginVersion currentVer = PluginVersion.parse(installed.version());
                final PluginVersion bestVer = PluginVersion.parse(bestRelease.version());
                if (bestVer.compareTo(currentVer) > 0) {
                    return new PluginMarketStatus(
                            StatusType.UPDATE_AVAILABLE,
                            Optional.of(installed.version()),
                            Optional.of(bestRelease),
                            Optional.empty(),
                            compatibleReleases);
                }
                return new PluginMarketStatus(
                        StatusType.INSTALLED,
                        Optional.of(installed.version()),
                        Optional.of(bestRelease),
                        Optional.empty(),
                        compatibleReleases);
            }

            return new PluginMarketStatus(
                    StatusType.NOT_INSTALLED,
                    Optional.empty(),
                    Optional.of(bestRelease),
                    Optional.empty(),
                    compatibleReleases);
        }

        boolean isCompatible(
                final CatalogPlugin plugin,
                final CatalogRelease release,
                final List<PluginInfo> installed,
                final Map<String, PluginVersion> catalogTargets,
                final Optional<String> activeCubism) {
            final FrameworkBuildInfo.Channel activeChannel =
                    Objects.requireNonNull(frameworkChannelSupplier.get(), "frameworkChannel");
            if (!evaluate(release, turboismApiVersion, activeChannel, activeCubism, home)
                    .compatible()) {
                return false;
            }
            return evaluateDependencies(release, postInstallVersions(plugin.id(), release, installed, catalogTargets))
                    .compatible();
        }

        private Verdict incompatibilityVerdict(
                final CatalogPlugin plugin,
                final CatalogRelease release,
                final List<PluginInfo> installed,
                final Map<String, PluginVersion> catalogTargets,
                final Optional<String> activeCubism) {
            final FrameworkBuildInfo.Channel activeChannel =
                    Objects.requireNonNull(frameworkChannelSupplier.get(), "frameworkChannel");
            final Verdict environment = evaluate(release, turboismApiVersion, activeChannel, activeCubism, home);
            if (!environment.compatible()) {
                return environment;
            }
            return evaluateDependencies(release, postInstallVersions(plugin.id(), release, installed, catalogTargets));
        }

        String incompatibilityReason(
                final CatalogPlugin plugin,
                final CatalogRelease release,
                final List<PluginInfo> installed,
                final Map<String, PluginVersion> catalogTargets,
                final Optional<String> activeCubism) {
            return incompatibilityVerdict(plugin, release, installed, catalogTargets, activeCubism)
                    .detail()
                    .orElse("Release is incompatible");
        }

        Map<String, PluginVersion> catalogTargets(final PluginCatalog catalog, final Optional<String> activeCubism) {
            final FrameworkBuildInfo.Channel activeChannel =
                    Objects.requireNonNull(frameworkChannelSupplier.get(), "frameworkChannel");
            final Map<String, PluginVersion> targets = new LinkedHashMap<>();
            for (CatalogPlugin plugin : catalog.plugins()) {
                plugin.releases().stream()
                        .filter(CatalogRelease::isActive)
                        .filter(release -> evaluate(release, turboismApiVersion, activeChannel, activeCubism, home)
                                .compatible())
                        .max(Comparator.comparing((CatalogRelease release) -> PluginVersion.parse(release.version())))
                        .ifPresent(release -> targets.put(plugin.id(), PluginVersion.parse(release.version())));
            }
            return targets;
        }

        private static Map<String, PluginVersion> postInstallVersions(
                final String ownerId,
                final CatalogRelease release,
                final List<PluginInfo> installed,
                final Map<String, PluginVersion> catalogTargets) {
            final Map<String, PluginVersion> versions = new LinkedHashMap<>(catalogTargets);
            for (PluginInfo entry : installed) {
                try {
                    versions.put(entry.id(), PluginVersion.parse(entry.version()));
                } catch (IllegalArgumentException invalid) {
                    // An unparsable installed version cannot satisfy any range, so it stays absent.
                }
            }
            versions.put(ownerId, PluginVersion.parse(release.version()));
            return versions;
        }

        List<String> findBrokenDependentsForVersion(final String pluginId, final String targetVersion) {
            Objects.requireNonNull(pluginId, "pluginId");
            Objects.requireNonNull(targetVersion, "targetVersion");
            final PluginVersion target = PluginVersion.parse(targetVersion);
            final List<String> broken = new ArrayList<>();
            for (PluginInfo info : managementService.plugins()) {
                if (info.id().equals(pluginId) || "DISABLED".equalsIgnoreCase(info.desiredState())) {
                    continue;
                }
                final Optional<PluginDetails> details = managementService.details(info.id());
                if (details.isEmpty()) {
                    continue;
                }
                for (var dep : details.get().dependencies()) {
                    if (!"required".equalsIgnoreCase(dep.type()) || !pluginId.equals(dep.id())) {
                        continue;
                    }
                    if (dep.version() == null || dep.version().isBlank()) {
                        continue;
                    }
                    try {
                        if (!VersionRange.parse(dep.version()).contains(target)) {
                            broken.add(info.name() + " (" + info.id() + ") requires " + dep.version());
                        }
                    } catch (IllegalArgumentException ignored) {
                        // Ignore unparsable third-party version range in advisory check.
                    }
                }
            }
            return List.copyOf(broken);
        }

        InstallPlan resolveInstallPlanSync(
                final CatalogPlugin targetPlugin,
                final CatalogRelease targetRelease,
                final PluginCatalog catalog,
                final List<PluginInfo> installed,
                final Optional<String> activeCubism) {
            Objects.requireNonNull(targetPlugin, "targetPlugin");
            Objects.requireNonNull(targetRelease, "targetRelease");
            final FrameworkBuildInfo.Channel activeChannel =
                    Objects.requireNonNull(frameworkChannelSupplier.get(), "frameworkChannel");

            final Verdict targetEnv = evaluate(targetRelease, turboismApiVersion, activeChannel, activeCubism, home);
            if (!targetEnv.compatible()) {
                final CompatibilityDetail detail = targetEnv
                        .structuredDetail()
                        .orElseGet(() -> new CompatibilityDetail(
                                targetEnv.rejection().orElse(Rejection.TURBOISM_API),
                                targetEnv.rejection().map(Enum::name).orElse("PLUGIN_INCOMPATIBLE"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty()));
                return InstallPlan.failed(detail, targetEnv.detail().orElse("Release is incompatible"));
            }

            final Map<String, PluginVersion> installedVersions = new LinkedHashMap<>();
            if (installed != null) {
                for (PluginInfo entry : installed) {
                    if (StatusType.NOT_INSTALLED.name().equalsIgnoreCase(entry.effectiveState())) {
                        continue;
                    }
                    try {
                        installedVersions.put(entry.id(), PluginVersion.parse(entry.version()));
                    } catch (IllegalArgumentException ignored) {
                        // Unparsable local version cannot satisfy a range.
                    }
                }
            }

            final Map<String, CatalogPlugin> catalogById = new LinkedHashMap<>();
            if (catalog != null) {
                for (CatalogPlugin entry : catalog.plugins()) {
                    catalogById.put(entry.id(), entry);
                }
            }

            final Set<String> visiting = new LinkedHashSet<>();
            final Map<String, InstallPlanStep> plannedById = new LinkedHashMap<>();
            final InstallPlan failure = collectInstallPlan(
                    targetPlugin,
                    targetRelease,
                    false,
                    catalogById,
                    installedVersions,
                    activeChannel,
                    activeCubism,
                    visiting,
                    plannedById);
            if (failure != null) {
                return failure;
            }
            return InstallPlan.resolved(List.copyOf(plannedById.values()));
        }

        private InstallPlan collectInstallPlan(
                final CatalogPlugin plugin,
                final CatalogRelease release,
                final boolean isDependency,
                final Map<String, CatalogPlugin> catalogById,
                final Map<String, PluginVersion> installedVersions,
                final FrameworkBuildInfo.Channel activeChannel,
                final Optional<String> activeCubism,
                final Set<String> visiting,
                final Map<String, InstallPlanStep> plannedById) {
            visiting.add(plugin.id());
            for (CatalogDependency dep : release.dependencies()) {
                if (!dep.isRequired()) {
                    continue;
                }
                final VersionRange range;
                try {
                    range = VersionRange.parse(dep.version());
                } catch (IllegalArgumentException invalid) {
                    return InstallPlan.failed(
                            new CompatibilityDetail(
                                    Rejection.DEPENDENCY,
                                    "DEPENDENCY_INVALID_RANGE",
                                    Optional.of(dep.version()),
                                    Optional.empty(),
                                    Optional.of(dep.id())),
                            "Dependency " + dep.id() + " declares an invalid range " + dep.version());
                }

                if (visiting.contains(dep.id())) {
                    return InstallPlan.failed(
                            new CompatibilityDetail(
                                    Rejection.DEPENDENCY,
                                    "DEPENDENCY_CYCLE",
                                    Optional.of(dep.version()),
                                    Optional.empty(),
                                    Optional.of(dep.id())),
                            "Circular required dependency detected involving " + dep.id());
                }

                final InstallPlanStep alreadyPlanned = plannedById.get(dep.id());
                if (alreadyPlanned != null) {
                    final PluginVersion plannedVer =
                            PluginVersion.parse(alreadyPlanned.release().version());
                    if (!range.contains(plannedVer)) {
                        return InstallPlan.failed(
                                new CompatibilityDetail(
                                        Rejection.DEPENDENCY,
                                        "DEPENDENCY_VERSION_MISMATCH",
                                        Optional.of(dep.version()),
                                        Optional.of(plannedVer.toString()),
                                        Optional.of(dep.id())),
                                "Requires plugin " + dep.id() + " " + dep.version() + " (planned is " + plannedVer
                                        + ")");
                    }
                    continue;
                }

                final PluginVersion localVer = installedVersions.get(dep.id());
                if (localVer != null && range.contains(localVer)) {
                    continue;
                }

                final CatalogPlugin depPlugin = catalogById.get(dep.id());
                if (depPlugin == null) {
                    final String code = localVer != null ? "DEPENDENCY_VERSION_MISMATCH" : "DEPENDENCY_MISSING";
                    return InstallPlan.failed(
                            new CompatibilityDetail(
                                    Rejection.DEPENDENCY,
                                    code,
                                    Optional.of(dep.version()),
                                    Optional.ofNullable(localVer).map(PluginVersion::toString),
                                    Optional.of(dep.id())),
                            "Requires plugin " + dep.id() + " " + dep.version());
                }

                final Optional<CatalogRelease> candidate = depPlugin.releases().stream()
                        .filter(CatalogRelease::isActive)
                        .filter(candidateRelease -> {
                            try {
                                return range.contains(PluginVersion.parse(candidateRelease.version()));
                            } catch (IllegalArgumentException ignored) {
                                return false;
                            }
                        })
                        .filter(candidateRelease -> evaluate(
                                        candidateRelease, turboismApiVersion, activeChannel, activeCubism, home)
                                .compatible())
                        .max(Comparator.comparing((CatalogRelease r) -> PluginVersion.parse(r.version())));

                if (candidate.isEmpty()) {
                    final Optional<String> highestAvailable = depPlugin.releases().stream()
                            .filter(CatalogRelease::isActive)
                            .filter(r -> evaluate(r, turboismApiVersion, activeChannel, activeCubism, home)
                                    .compatible())
                            .max(Comparator.comparing((CatalogRelease r) -> PluginVersion.parse(r.version())))
                            .map(CatalogRelease::version);
                    final Optional<String> actual = highestAvailable.or(
                            () -> Optional.ofNullable(localVer).map(PluginVersion::toString));
                    final String code = actual.isPresent() ? "DEPENDENCY_VERSION_MISMATCH" : "DEPENDENCY_MISSING";
                    return InstallPlan.failed(
                            new CompatibilityDetail(
                                    Rejection.DEPENDENCY,
                                    code,
                                    Optional.of(dep.version()),
                                    actual,
                                    Optional.of(dep.id())),
                            "No compatible release found for required dependency " + dep.id() + " " + dep.version());
                }

                final InstallPlan nestedFailure = collectInstallPlan(
                        depPlugin,
                        candidate.orElseThrow(),
                        true,
                        catalogById,
                        installedVersions,
                        activeChannel,
                        activeCubism,
                        visiting,
                        plannedById);
                if (nestedFailure != null) {
                    return nestedFailure;
                }
            }
            visiting.remove(plugin.id());
            plannedById.put(plugin.id(), new InstallPlanStep(plugin, release, isDependency));
            return null;
        }
    }
}
