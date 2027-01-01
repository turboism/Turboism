package dev.turboism.plugin.shapepasteworkbench.domain;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.core.CoreRuntimeInfo;
import dev.turboism.sdk.cubism.core.CoreVersion;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.PasteBlendSettingsSnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeObjectKind;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Version-aware capability gating for {@link ShapeCopyPasteService} aligned with
 * {@code compatibility/cubism/version-boundaries.json}.
 *
 * <ul>
 *   <li>{@code 5.0.00}–{@code 5.3.05}: core {@code copyShapes} ({@code ART_MESH}, {@code ART_PATH},
 *       {@code WARP_DEFORMER}, {@code ROTATION_DEFORMER}), full-attribute {@code blendPaste}, and
 *       {@code pasteBlendSettings} / {@code updatePasteBlendSettings}.</li>
 *   <li>{@code 5.2.00}–{@code 5.3.05}: selective 11-attribute {@code ShapePasteAttributeFilter}
 *       and mirrored-position {@code ShapeMirrorPasteConfig}.</li>
 *   <li>{@code 5.3.00}–{@code 5.3.05}: {@code PART} and {@code ALIAS} object kinds.</li>
 * </ul>
 *
 * @param cubismVersion resolved Cubism Editor version string, or empty when unknown
 * @param supportsCoreBlendPaste whether core copy/blend-paste and host settings are supported
 * @param supportsSelectiveAttributesAndMirror whether 11-attribute filter and mirror paste are supported
 * @param supportsPartAndAliasObjects whether {@code PART} and {@code ALIAS} objects are selectable
 */
public record ShapePasteCapabilities(
        String cubismVersion,
        boolean supportsCoreBlendPaste,
        boolean supportsSelectiveAttributesAndMirror,
        boolean supportsPartAndAliasObjects) {

    private static final Pattern VERSION_PATTERN = Pattern.compile("^(\\d+)\\.(\\d+)\\.(\\d+).*");

    /**
     * Creates a validated capabilities snapshot.
     *
     * @param cubismVersion resolved Cubism Editor version string, or empty when unknown
     * @param supportsCoreBlendPaste whether core copy/blend-paste and host settings are supported
     * @param supportsSelectiveAttributesAndMirror whether 11-attribute filter and mirror paste are supported
     * @param supportsPartAndAliasObjects whether {@code PART} and {@code ALIAS} objects are selectable
     */
    public ShapePasteCapabilities {
        cubismVersion = cubismVersion == null ? "" : cubismVersion.trim();
    }

    /**
     * Evaluates capabilities for the specified Cubism Editor version string.
     *
     * <p>Unknown or unparseable versions fail closed to core-only capabilities
     * ({@code 5.0.00} baseline without {@code 5.2.00+} selective/mirror controls).</p>
     *
     * @param cubismVersion Cubism Editor version string such as {@code "5.1.03"} or {@code "5.3.05"}
     * @return resolved capabilities
     */
    public static ShapePasteCapabilities forVersion(final String cubismVersion) {
        final String normalized = cubismVersion == null ? "" : cubismVersion.trim();
        final int[] parsed = parseMajorMinorPatch(normalized);
        if (parsed == null) {
            return new ShapePasteCapabilities(normalized, true, false, false);
        }
        final int major = parsed[0];
        final int minor = parsed[1];
        final boolean core = major > 5 || (major == 5 && minor >= 0);
        final boolean selectiveAndMirror = major > 5 || (major == 5 && minor >= 2);
        final boolean partAndAlias = major > 5 || (major == 5 && minor >= 3);
        return new ShapePasteCapabilities(normalized, core, selectiveAndMirror, partAndAlias);
    }

    /**
     * Resolves the active Cubism Editor version from {@link CubismFacade} using public SDK
     * contracts and returns the corresponding {@link ShapePasteCapabilities}.
     *
     * @param cubism active Cubism facade
     * @return resolved capabilities
     */
    public static ShapePasteCapabilities resolve(final CubismFacade cubism) {
        return forVersion(resolveCubismVersion(cubism).orElse(""));
    }

    /**
     * Resolves the active Cubism Editor version string via {@link ShapeCopyPasteService}, falling
     * back to {@link CoreRuntimeInfo} when unavailable.
     *
     * @param cubism active Cubism facade
     * @return optional non-blank Cubism version string
     */
    public static Optional<String> resolveCubismVersion(final CubismFacade cubism) {
        if (cubism == null) {
            return Optional.empty();
        }
        try {
            final ShapeCopyPasteService shapeService = cubism.shapeCopyPaste();
            if (shapeService != null) {
                final PasteBlendSettingsSnapshot settings = shapeService.pasteBlendSettings();
                if (settings != null && !settings.cubismVersion().isBlank()) {
                    return Optional.of(settings.cubismVersion().trim());
                }
            }
        } catch (final RuntimeException ignored) {
            // Fall through to Core runtime version fallback.
        }
        try {
            final CoreRuntimeInfo core = cubism.coreRuntime();
            if (core != null && core.isAvailable()) {
                final CoreVersion version = core.version();
                if (version != null) {
                    return Optional.of(String.format(
                            Locale.ROOT, "%d.%d.%02d", version.major(), version.minor(), version.patch()));
                }
            }
        } catch (final RuntimeException ignored) {
            // Unknown version fails closed.
        }
        return Optional.empty();
    }

    /**
     * Returns whether the given {@link ShapeObjectKind} is selectable on this host version.
     *
     * @param kind object kind to test
     * @return {@code true} when supported
     */
    public boolean isObjectKindAllowed(final ShapeObjectKind kind) {
        Objects.requireNonNull(kind, "kind");
        return switch (kind) {
            case ART_MESH, ART_PATH, WARP_DEFORMER, ROTATION_DEFORMER -> supportsCoreBlendPaste;
            case PART, ALIAS -> supportsPartAndAliasObjects;
        };
    }

    private static int[] parseMajorMinorPatch(final String version) {
        if (version == null || version.isBlank()) {
            return null;
        }
        final Matcher matcher = VERSION_PATTERN.matcher(version.trim());
        if (!matcher.matches()) {
            return null;
        }
        try {
            return new int[] {
                Integer.parseInt(matcher.group(1)),
                Integer.parseInt(matcher.group(2)),
                Integer.parseInt(matcher.group(3))
            };
        } catch (final NumberFormatException ex) {
            return null;
        }
    }
}
