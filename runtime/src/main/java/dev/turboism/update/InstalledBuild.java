package dev.turboism.update;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.core.FrameworkBuildInfo;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

/**
 * Installed product identity used for update comparison and display.
 *
 * <p>The numeric version is empty when the packaged identity has no canonical
 * numeric core; an unrecorded historical build never receives an invented build
 * number.</p>
 *
 * @param version the version
 * @param buildNumber the build number
 * @param display the display
 * @param channel the channel
 * @param variant the variant
 * @param localBuild whether local build is enabled
 */
public record InstalledBuild(
        Optional<UpdateVersion> version,
        OptionalLong buildNumber,
        String display,
        String channel,
        String variant,
        boolean localBuild) {
    /** Variant full. */
    public static final String VARIANT_FULL = "full";
    /** Variant thin. */
    public static final String VARIANT_THIN = "thin";
    /** Metadata file name. */
    public static final String METADATA_FILE_NAME = "installed-build.json";

    private static final String RELEASE_PLUGINS_RESOURCE = "/META-INF/turboism/release-plugins.txt";
    private static final String RELEASE_PLUGIN_PREFIX = ":plugins:";

    /**
     * JAR file names of the first-party plugins a full release installs, derived from the single
     * manifest shared with the packaging lanes ({@code packaging/release-plugins.txt}), bundled into
     * the runtime JAR at build time. A missing or malformed manifest fails class initialization
     * closed rather than falling back to a stale list.
     */
    public static final Set<String> FIRST_PARTY_PLUGIN_JARS = loadFirstPartyPluginJars();

    /**
     * Creates an installed build identity, defaulting localBuild to false.
     *
     * @param version the version
     * @param buildNumber the build number
     * @param display the display
     * @param channel the channel
     * @param variant the variant
     */
    public InstalledBuild(
            final Optional<UpdateVersion> version,
            final OptionalLong buildNumber,
            final String display,
            final String channel,
            final String variant) {
        this(version, buildNumber, display, channel, variant, false);
    }

    /**
     * Creates an installed build identity, defaulting variant to full.
     *
     * @param version the version
     * @param buildNumber the build number
     * @param display the display
     * @param channel the channel
     */
    public InstalledBuild(
            final Optional<UpdateVersion> version,
            final OptionalLong buildNumber,
            final String display,
            final String channel) {
        this(version, buildNumber, display, channel, VARIANT_FULL, false);
    }

    /**
     * Creates an installed build identity, inferring the release channel from {@code display}.
     *
     * @param version the version
     * @param buildNumber the build number
     * @param display the display
     */
    public InstalledBuild(final Optional<UpdateVersion> version, final OptionalLong buildNumber, final String display) {
        this(version, buildNumber, display, inferChannel(display), VARIANT_FULL, false);
    }

    /**
     * Creates a new {@code InstalledBuild} instance.
     *
     * @param version the version
     * @param buildNumber the build number
     * @param display the display
     * @param channel the channel
     * @param variant the variant
     * @param localBuild whether local build is enabled
     */
    public InstalledBuild {
        version = Objects.requireNonNull(version, "version");
        buildNumber = Objects.requireNonNull(buildNumber, "buildNumber");
        display = Objects.requireNonNull(display, "display");
        channel = Objects.requireNonNull(channel, "channel");
        variant = Objects.requireNonNull(variant, "variant");
        if (display.isBlank()) throw new IllegalArgumentException("display must not be blank");
        if (!UpdateDiscovery.isSupportedChannel(channel)) {
            throw new IllegalArgumentException("channel is unsupported: " + channel);
        }
        if (!VARIANT_FULL.equalsIgnoreCase(variant) && !VARIANT_THIN.equalsIgnoreCase(variant)) {
            throw new IllegalArgumentException("variant must be full or thin: " + variant);
        }
        variant = variant.toLowerCase(Locale.ROOT);
        if (buildNumber.isPresent() && buildNumber.getAsLong() <= 0) {
            throw new IllegalArgumentException("buildNumber must be positive");
        }
    }

    /**
     * Reads the packaged framework identity; never consults the network.
     *
     * @return the current
     */
    public static InstalledBuild current() {
        return from(FrameworkBuildInfo.current());
    }

    /**
     * Projects the packaged framework identity with explicit home directory to detect installed-build metadata.
     *
     * @param home the home
     * @return the for home
     */
    public static InstalledBuild forHome(final Path home) {
        return from(FrameworkBuildInfo.current(), home);
    }

    /**
     * Projects the packaged framework identity into the update-comparison view, defaulting variant to full.
     *
     * @param info the info
     * @return the resulting installed build
     */
    public static InstalledBuild from(final FrameworkBuildInfo info) {
        return from(info, null);
    }

    /**
     * Projects the packaged framework identity into the update-comparison view, resolving variant from home.
     *
     * @param info the info
     * @param home the home
     * @return the resulting installed build
     */
    public static InstalledBuild from(final FrameworkBuildInfo info, final Path home) {
        Objects.requireNonNull(info, "info");
        return new InstalledBuild(
                numericCore(info.version()),
                info.buildNumber(),
                info.displayVersion(),
                channelFor(info.channel()),
                inferVariant(home),
                info.isLocalBuild());
    }

    /**
     * Loads the bundled release-plugin manifest. Each entry is a {@code :plugins:<module>} project
     * path and installs as {@code plugins/<module>.jar}; blank lines, comments, duplicates and any
     * other shape fail closed, matching the packaging lanes' parsing.
     */
    private static Set<String> loadFirstPartyPluginJars() {
        try (InputStream in = InstalledBuild.class.getResourceAsStream(RELEASE_PLUGINS_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("bundled release plugin manifest is missing");
            }
            final List<String> jars = new ArrayList<>();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                final String entry = line.strip();
                if (!entry.matches(RELEASE_PLUGIN_PREFIX + "[a-z0-9-]+")) {
                    throw new IllegalStateException("release plugin manifest contains an invalid entry");
                }
                jars.add(entry.substring(RELEASE_PLUGIN_PREFIX.length()) + ".jar");
            }
            if (jars.isEmpty()) {
                throw new IllegalStateException("release plugin manifest is empty");
            }
            final Set<String> unique = Set.copyOf(jars);
            if (unique.size() != jars.size()) {
                throw new IllegalStateException("release plugin manifest contains duplicates");
            }
            return unique;
        } catch (IOException e) {
            throw new IllegalStateException("cannot read bundled release plugin manifest", e);
        }
    }

    /**
     * Detects whether the installed variant is full or thin from metadata or plugin presence.
     *
     * @param home the home
     * @return the infer variant
     */
    public static String inferVariant(final Path home) {
        if (home == null) return VARIANT_FULL;
        final Path metadata = home.resolve(METADATA_FILE_NAME);
        if (Files.isRegularFile(metadata)) {
            try {
                final JsonNode tree = UpdateFileSupport.readObject(home, metadata);
                if (tree != null) {
                    final JsonNode variantNode = tree.get("variant");
                    if (variantNode != null
                            && variantNode.isTextual()
                            && !variantNode.textValue().isBlank()) {
                        final String v = variantNode.textValue().trim().toLowerCase(Locale.ROOT);
                        if (VARIANT_FULL.equals(v) || VARIANT_THIN.equals(v)) {
                            return v;
                        }
                    }
                }
            } catch (IOException | RuntimeException ignored) {
                // If metadata is corrupt, fall through to inference by plugins presence.
            }
        }
        // When absent, infer full if first-party plugins are present; otherwise thin.
        final Path plugins = home.resolve("plugins");
        if (Files.isDirectory(plugins)) {
            for (final String jarName : FIRST_PARTY_PLUGIN_JARS) {
                if (Files.exists(plugins.resolve(jarName))) {
                    return VARIANT_FULL;
                }
            }
        }
        return VARIANT_THIN;
    }

    /**
     * Deterministic construction seam used by focused tests.
     *
     * @param version the version
     * @param buildNumber the build number
     * @param display the display
     * @return the resulting installed build
     */
    public static InstalledBuild of(final String version, final OptionalLong buildNumber, final String display) {
        return new InstalledBuild(numericCore(version), buildNumber, display, inferChannel(version), VARIANT_FULL);
    }

    /**
     * Deterministic construction seam with an explicit release channel used by focused tests.
     *
     * @param version the version
     * @param channel the channel
     * @param buildNumber the build number
     * @param display the display
     * @return the resulting installed build
     */
    public static InstalledBuild of(
            final String version, final String channel, final OptionalLong buildNumber, final String display) {
        return new InstalledBuild(numericCore(version), buildNumber, display, channel, VARIANT_FULL);
    }

    /**
     * Deterministic construction seam with an explicit variant used by focused tests.
     *
     * @param version the version
     * @param channel the channel
     * @param variant the variant
     * @param buildNumber the build number
     * @param display the display
     * @return the resulting installed build
     */
    public static InstalledBuild of(
            final String version,
            final String channel,
            final String variant,
            final OptionalLong buildNumber,
            final String display) {
        return new InstalledBuild(numericCore(version), buildNumber, display, channel, variant);
    }

    /**
     * Deterministic construction seam for unnumbered local builds used by focused tests.
     *
     * @param version the version
     * @param channel the channel
     * @param display the display
     * @return the local of
     */
    public static InstalledBuild localOf(final String version, final String channel, final String display) {
        return new InstalledBuild(numericCore(version), OptionalLong.empty(), display, channel, VARIANT_FULL, true);
    }

    /**
     * Maps a packaged build channel to the release-discovery channel wire name.
     *
     * @param channel the channel
     * @return the channel for
     */
    public static String channelFor(final FrameworkBuildInfo.Channel channel) {
        Objects.requireNonNull(channel, "channel");
        return switch (channel) {
            case BETA -> UpdateDiscovery.CHANNEL_BETA;
            case NIGHTLY -> UpdateDiscovery.CHANNEL_NIGHTLY;
            case STABLE, UNKNOWN -> UpdateDiscovery.CHANNEL_STABLE;
        };
    }

    private static String inferChannel(final String value) {
        if (value == null) return UpdateDiscovery.CHANNEL_STABLE;
        if (value.contains("-0.nightly.") || value.contains("(nightly,")) {
            return UpdateDiscovery.CHANNEL_NIGHTLY;
        }
        if (value.contains("-alpha.")
                || value.contains("-beta.")
                || value.contains("-rc.")
                || value.contains("(beta,")) {
            return UpdateDiscovery.CHANNEL_BETA;
        }
        return UpdateDiscovery.CHANNEL_STABLE;
    }

    /**
     * Returns the exact installed version text used in reminders and diagnostics.
     *
     * @return the version text
     */
    public String versionText() {
        return display;
    }

    private static Optional<UpdateVersion> numericCore(final String value) {
        if (value == null || value.isBlank()) return Optional.empty();
        try {
            return Optional.of(UpdateVersion.parseInstalled(value.trim()));
        } catch (IllegalArgumentException unsupported) {
            return Optional.empty();
        }
    }
}
