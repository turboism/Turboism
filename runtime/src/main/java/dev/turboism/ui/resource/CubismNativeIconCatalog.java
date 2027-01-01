package dev.turboism.ui.resource;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import dev.turboism.sdk.ui.resource.CubismIcon;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Static evidence only: PNG resource paths in the exact reviewed 5.2/5.3 artifacts, not bundled
 * assets.
 *
 * <p>The whole-artifact identity in {@link ReviewedHostArtifacts} proves the archive, and
 * {@link CubismNativeIconResolver#decodePng} proves each extracted PNG's signature, size and
 * square bounds.</p>
 */
final class CubismNativeIconCatalog {

    private static final int VARIANTS_PER_ICON = 20;
    private static final int[] SCALES = {100, 125, 150, 175, 200};
    private static final Map<NativeIconVariant, String> RESOURCES = buildVariants();

    private CubismNativeIconCatalog() {}

    static Optional<HostArtifactDigest> artifact(final String version) {
        java.util.Objects.requireNonNull(version, "version");
        if (!ReviewedResourceTable.supportedVersions("host-symbols", "nativeIconCatalog.supportedSince")
                .contains(version)) {
            return Optional.empty();
        }
        return ReviewedHostArtifacts.all().stream()
                .filter(artifact -> ReviewedHostArtifacts.cubismVersionOf(artifact)
                        .orElseThrow()
                        .equals(version))
                .findFirst();
    }

    static Map<NativeIconVariant, String> resources() {
        return RESOURCES;
    }

    private static Map<NativeIconVariant, String> buildVariants() {
        final Map<NativeIconVariant, String> result = new LinkedHashMap<>();
        for (final CubismIcon icon : CubismIcon.values()) {
            for (final NativeIconVariant.Theme theme : NativeIconVariant.Theme.values()) {
                for (final boolean disabled : new boolean[] {false, true}) {
                    for (final int scale : SCALES) {
                        final NativeIconVariant key = new NativeIconVariant(icon, theme, scale, disabled);
                        if (result.putIfAbsent(key, key.resourcePath()) != null) {
                            throw new IllegalStateException("duplicate native icon variant");
                        }
                    }
                }
            }
        }
        if (result.size() != CubismIcon.values().length * VARIANTS_PER_ICON) {
            throw new IllegalStateException("incomplete native icon catalog");
        }
        return Map.copyOf(result);
    }
}
