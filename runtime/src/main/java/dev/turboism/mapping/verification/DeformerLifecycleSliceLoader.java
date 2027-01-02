package dev.turboism.mapping.verification;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedSliceLoaderSupport;
import java.util.Optional;

/**
 * Loads and caches the reviewed {@code deformer-lifecycle} {@link VerifiedMemberResolver} for the
 * active Cubism Editor version from the embedded verification record resource.
 *
 * <p>Fails closed with {@link Optional#empty()} whenever the admitted Cubism version is unreviewed,
 * the embedded record is missing, or schema validation fails.</p>
 */
public final class DeformerLifecycleSliceLoader {

    private static final VerifiedSliceLoaderSupport LOADER = new VerifiedSliceLoaderSupport(
            "-deformer-lifecycle.json",
            DeformerLifecycleVerificationManifest.ADAPTER_SLICE_ID,
            DeformerLifecycleVerificationManifest.CAPABILITY_IDS,
            DeformerLifecycleVerificationManifest.REQUIRED_ALIASES,
            DeformerLifecycleVerificationManifest::reviewedCubismVersions);

    private DeformerLifecycleSliceLoader() {}

    /**
     * Resolves the verified {@code deformer-lifecycle} slice resolver for {@code editorResolver}.
     *
     * @param editorResolver the admitted {@code editor-model} resolver
     * @return verified {@code deformer-lifecycle} resolver, or empty when unavailable
     */
    public static Optional<VerifiedMemberResolver> resolveFor(final VerifiedMemberResolver editorResolver) {
        return LOADER.resolveFor(editorResolver);
    }

    /**
     * Loads a {@code deformer-lifecycle} {@link VerifiedMemberResolver} for an explicit reviewed
     * Cubism version and host {@link ClassLoader}.
     *
     * @param cubismVersion reviewed Cubism Editor version string (e.g. {@code "5.3.05"})
     * @param hostClassLoader host class loader to bind resolved members against
     * @return verified resolver, or empty when the version is unreviewed or its record is absent
     */
    public static Optional<VerifiedMemberResolver> loadForVersion(
            final String cubismVersion, final ClassLoader hostClassLoader) {
        return LOADER.loadForVersion(cubismVersion, hostClassLoader);
    }
}
