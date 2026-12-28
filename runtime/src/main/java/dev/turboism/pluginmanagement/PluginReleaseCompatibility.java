package dev.turboism.pluginmanagement;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.version.PluginVersion;
import dev.turboism.core.version.VersionRange;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogDependency;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.script.host.PythonInterpreterPreflight;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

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
}
