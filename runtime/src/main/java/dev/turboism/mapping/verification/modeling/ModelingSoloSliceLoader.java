package dev.turboism.mapping.verification.modeling;

import dev.turboism.mapping.verification.DeformerLifecycleVerificationManifest;
import dev.turboism.mapping.verification.ModelingSoloVerificationManifest;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedSliceLoaderSupport;
import java.util.Optional;

/**
 * Loads and caches the reviewed {@code modeling-solo} {@link VerifiedMemberResolver} for the active
 * Cubism Editor version from the embedded verification record resource.
 *
 * <p>Core modeling-solo selectors and capabilities are required across all 21 reviewed Cubism
 * Editor releases ({@code 5.0.00}–{@code 5.3.05}). Cubism {@code 5.3.00+} display-control selectors
 * and capabilities remain preserved on the returned resolver when present in the release record
 * and absent on {@code 5.0.00}–{@code 5.2.03}.</p>
 */
public final class ModelingSoloSliceLoader {

    private static final VerifiedSliceLoaderSupport LOADER = new VerifiedSliceLoaderSupport(
            "-modeling-solo.json",
            ModelingSoloVerificationManifest.ADAPTER_SLICE_ID,
            ModelingSoloVerificationManifest.CORE_CAPABILITY_IDS,
            ModelingSoloVerificationManifest.CORE_REQUIRED_ALIASES,
            DeformerLifecycleVerificationManifest::reviewedCubismVersions);

    private ModelingSoloSliceLoader() {}

    /**
     * Resolves the verified {@code modeling-solo} slice resolver for {@code editorResolver}.
     *
     * @param editorResolver the admitted {@code editor-model} resolver
     * @return verified {@code modeling-solo} resolver, or empty when unavailable
     */
    public static Optional<VerifiedMemberResolver> resolveFor(final VerifiedMemberResolver editorResolver) {
        return LOADER.resolveFor(editorResolver);
    }

    /**
     * Loads a {@code modeling-solo} {@link VerifiedMemberResolver} for an explicit reviewed Cubism
     * version and host {@link ClassLoader}.
     *
     * @param cubismVersion reviewed Cubism Editor version string
     * @param hostClassLoader host class loader to bind resolved members against
     * @return verified resolver, or empty when the version is unreviewed or its record is absent
     */
    public static Optional<VerifiedMemberResolver> loadForVersion(
            final String cubismVersion, final ClassLoader hostClassLoader) {
        return LOADER.loadForVersion(cubismVersion, hostClassLoader);
    }
}
