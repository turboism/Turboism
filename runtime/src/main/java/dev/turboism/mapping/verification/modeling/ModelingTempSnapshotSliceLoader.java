package dev.turboism.mapping.verification.modeling;

import dev.turboism.mapping.verification.DeformerLifecycleVerificationManifest;
import dev.turboism.mapping.verification.ModelingTempSnapshotVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedSliceLoaderSupport;
import java.util.Optional;

/**
 * Loads and caches the reviewed {@code modeling-temp-snapshot} {@link VerifiedMemberResolver} for
 * the active Cubism Editor version from the embedded verification record resource.
 *
 * <p>All 12 temporary-snapshot selectors and read/write capabilities are required across all 21
 * reviewed Cubism Editor releases ({@code 5.0.00}–{@code 5.3.05}).</p>
 */
public final class ModelingTempSnapshotSliceLoader {

    private static final VerifiedSliceLoaderSupport LOADER = new VerifiedSliceLoaderSupport(
            "-modeling-temp-snapshot.json",
            ModelingTempSnapshotVerificationManifest.ADAPTER_SLICE_ID,
            ModelingTempSnapshotVerificationManifest.REQUIRED_CAPABILITY_IDS,
            ModelingTempSnapshotVerificationManifest.REQUIRED_ALIASES,
            DeformerLifecycleVerificationManifest::reviewedCubismVersions);

    private ModelingTempSnapshotSliceLoader() {}

    /**
     * Resolves the verified {@code modeling-temp-snapshot} slice resolver for
     * {@code editorResolver}.
     *
     * @param editorResolver the admitted {@code editor-model} resolver
     * @return verified {@code modeling-temp-snapshot} resolver, or empty when unavailable
     */
    public static Optional<VerifiedMemberResolver> resolveFor(final VerifiedMemberResolver editorResolver) {
        return LOADER.resolveFor(editorResolver);
    }

    /**
     * Loads a {@code modeling-temp-snapshot} {@link VerifiedMemberResolver} for an explicit
     * reviewed Cubism version and host {@link ClassLoader}.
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
