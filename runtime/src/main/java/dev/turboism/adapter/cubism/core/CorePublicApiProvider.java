package dev.turboism.adapter.cubism.core;

/**
 * Runtime-internal, version-normalized seam over Cubism Core's public API.
 *
 * <p>Plugins never receive this provider or a raw Core value. Later model reads extend this seam
 * with immutable adapter-owned projections.</p>
 */
public interface CorePublicApiProvider {

    /**
     * @return the stable identity of this provider implementation
     */
    String providerId();

    /**
     * @return the exact artifact profile this provider was admitted for (for example
     *         {@code "5.3.02"}); selector evidence is admitted per profile
     */
    String artifactProfile();

    /**
     * @return {@code true} when the provider is attached to a usable Core; when
     *         {@code false} operations answer failed results instead of touching Core
     */
    boolean available();

    /**
     * @return the observed Core runtime version, or a failed result when it cannot be read
     */
    CoreProviderResult<CoreRuntimeVersion> runtimeVersion();

    /**
     * The capability flags for this provider's artifact profile.
     *
     * <p>The default derives them from {@link #artifactProfile()}: parameter-repeat support for
     * every reviewed 5.3-generation profile and MOC metadata always assumed readable. The
     * generation is selected from the generated reviewed-version table, so a successor reviewed
     * generation is not misread as a pre-5.3 profile.</p>
     *
     * @return the capability flags; never null
     */
    default dev.turboism.sdk.cubism.core.CoreCapabilities capabilities() {
        final String profile = artifactProfile();
        return new dev.turboism.sdk.cubism.core.CoreCapabilities(
                dev.turboism.mapping.verification.contract.ReviewedResourceTable.supportedVersions(
                                "host-symbols", "coreParameterRepeat.supportedSince")
                        .contains(profile),
                true,
                false,
                dev.turboism.mapping.verification.contract.ReviewedResourceTable.supportedVersions(
                                "host-symbols", "coreExtendedBlendModes.supportedSince")
                        .contains(profile),
                dev.turboism.mapping.verification.contract.ReviewedResourceTable.supportedVersions(
                                "host-symbols", "coreOffscreenRendering.supportedSince")
                        .contains(profile),
                dev.turboism.mapping.verification.contract.ReviewedResourceTable.supportedVersions(
                                "host-symbols", "corePartialUpdate.supportedSince")
                        .contains(profile));
    }

    /**
     * The newest MOC format version the Core runtime accepts.
     *
     * <p>The default fails closed with {@code ADAPTER_UNAVAILABLE}; profiles that admit the
     * MOC metadata selectors override it.</p>
     *
     * @return the version constant, or a failed result when the selectors are not admitted
     */
    default CoreProviderResult<Integer> latestMocVersion() {
        return unavailableMocOperation();
    }

    /**
     * The MOC format version carried by raw MOC bytes.
     *
     * @param bytes the serialized MOC data to inspect
     * @return the version constant, or a failed result when the selectors are not admitted
     */
    default CoreProviderResult<Integer> mocVersion(final byte[] bytes) {
        return unavailableMocOperation();
    }

    /**
     * Whether raw MOC bytes pass the Core consistency check.
     *
     * @param bytes the serialized MOC data to check
     * @return the consistency verdict, or a failed result when the selectors are not
     *         admitted
     */
    default CoreProviderResult<Boolean> hasMocConsistency(final byte[] bytes) {
        return unavailableMocOperation();
    }

    /**
     * Returns the borrowed model's MOC format version (one of the Core
     * {@code Live2DCubismCore.MocVersion} constants), when the exact profile
     * authorizes the MOC metadata selectors.
     *
     * @param model the model
     * @return the moc version of model
     */
    default CoreProviderResult<Integer> mocVersionOfModel(final Object model) {
        return unavailableMocOperation();
    }

    /**
     * Builds a plugin-owned Core {@code CubismMoc} from MOC bytes.
     *
     * <p>Fail-closed: requires the additive owned-Moc selector evidence for the exact
     * artifact profile; otherwise returns {@code ADAPTER_UNAVAILABLE}.</p>
     *
     * @param bytes the bytes
     * @return the instantiate moc
     */
    default CoreProviderResult<Object> instantiateMoc(final byte[] bytes) {
        return unavailableOwnedMocOperation();
    }

    /**
     * Instantiates one Core {@code CubismModel} from an owned MOC instance.
     *
     * @param moc the moc
     * @return the instantiate owned model
     */
    default CoreProviderResult<Object> instantiateOwnedModel(final Object moc) {
        return unavailableOwnedMocOperation();
    }

    /**
     * Returns the native handle of an owned MOC instance.
     *
     * @param moc the moc
     * @return the moc native handle
     */
    default CoreProviderResult<Long> mocNativeHandle(final Object moc) {
        return unavailableOwnedMocOperation();
    }

    /**
     * Returns the native handle of an owned model instance.
     *
     * @param model the model
     * @return the model native handle
     */
    default CoreProviderResult<Long> modelNativeHandle(final Object model) {
        return unavailableOwnedMocOperation();
    }

    /**
     * Runs the Core evaluation step on an owned model instance.
     *
     * @param model the model
     * @return the update owned model
     */
    default CoreProviderResult<Boolean> updateOwnedModel(final Object model) {
        return unavailableOwnedMocOperation();
    }

    /**
     * Runs a selective Core partial evaluation step on an owned model instance.
     *
     * @param model the model
     * @param request the immutable partial update selection
     * @return {@code true} on success, or a failed result when partial update selectors are not admitted
     */
    default CoreProviderResult<Boolean> partialUpdateOwnedModel(
            final Object model, final dev.turboism.sdk.cubism.core.OwnedPartialUpdateRequest request) {
        return unavailableOwnedMocOperation();
    }

    /**
     * Closes an owned MOC instance (Core close semantics).
     *
     * @param moc the moc
     * @return the close owned moc
     */
    default CoreProviderResult<Boolean> closeOwnedMoc(final Object moc) {
        return unavailableOwnedMocOperation();
    }

    /**
     * Closes an owned model instance (Core close semantics).
     *
     * @param model the model
     * @return the close owned model
     */
    default CoreProviderResult<Boolean> closeOwnedModel(final Object model) {
        return unavailableOwnedMocOperation();
    }

    private static <T> CoreProviderResult<T> unavailableOwnedMocOperation() {
        return CoreProviderResult.failed(new CoreProviderFailure(
                CoreProviderFailure.Code.ADAPTER_UNAVAILABLE,
                "Core owned-Moc selector evidence is not admitted for this artifact profile."));
    }

    private static <T> CoreProviderResult<T> unavailableMocOperation() {
        return CoreProviderResult.failed(new CoreProviderFailure(
                CoreProviderFailure.Code.ADAPTER_UNAVAILABLE,
                "Core MOC selector evidence is not admitted for this artifact profile."));
    }

    /**
     * A provider for when no Core is attached.
     *
     * @return the fail-closed provider: {@link #available()} is {@code false} and reads
     *         answer failed {@code ADAPTER_UNAVAILABLE} results
     */
    static CorePublicApiProvider safeMode() {
        return UnavailableCorePublicApiProvider.INSTANCE;
    }
}

final class UnavailableCorePublicApiProvider implements CorePublicApiProvider {

    static final UnavailableCorePublicApiProvider INSTANCE = new UnavailableCorePublicApiProvider();

    private UnavailableCorePublicApiProvider() {}

    @Override
    public String providerId() {
        return "cubism-core-unavailable";
    }

    @Override
    public String artifactProfile() {
        return "unavailable";
    }

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public CoreProviderResult<CoreRuntimeVersion> runtimeVersion() {
        return CoreProviderResult.failed(new CoreProviderFailure(
                CoreProviderFailure.Code.ADAPTER_UNAVAILABLE,
                "Cubism Core public API provider is unavailable; safe mode is active."));
    }

    @Override
    public dev.turboism.sdk.cubism.core.CoreCapabilities capabilities() {
        return new dev.turboism.sdk.cubism.core.CoreCapabilities(false, false, false, false, false, false);
    }
}
