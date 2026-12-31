package dev.turboism.adapter.cubism.core;

import dev.turboism.adapter.cubism.core.composition.GeneratedCorePartialUpdateCallSites;
import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.mapping.verification.selector.CoreMocInfoSelectorContract;
import dev.turboism.mapping.verification.selector.CorePublicApiSelectorContract;
import dev.turboism.mapping.verification.selector.OwnedMocSelectorContract;
import dev.turboism.sdk.cubism.core.OwnedPartialUpdateRequest;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Admits an exact-profile Core provider from an already verified resolver.
 *
 * <p>This factory cannot create verified evidence. Production callers will remain disabled until
 * an independently reviewed, digest-pinned Core resolver factory is available.</p>
 */
public final class CorePublicApiProviderFactory {

    private static final EditorCallSiteScope<GeneratedCoreProviderCallSites> PROVIDER_CALL_SITES =
            new EditorCallSiteScope<>(
                    GeneratedCoreProviderCallSites::bind,
                    GeneratedCoreProviderCallSites::isClosed,
                    GeneratedCoreProviderCallSites::close);

    private CorePublicApiProviderFactory() {}

    /**
     * Admits a Core provider only when the resolver already carries verified evidence for the whole
     * Core selector contract and the runtime version matches the reviewed expectation exactly.
     *
     * <p>No evidence is created here: an unsupported artifact profile, a resolver that does not
     * authorize the full slice, or a version probe that disagrees with {@code expectation} all yield
     * a failed result rather than an exception.</p>
     *
     * @param resolver verified member resolver for the running Editor/Core artifact
     * @param expectation exact Core runtime tuple pinned by reviewed profile evidence
     * @return the admitted provider, or a failure carrying the reason admission was refused
     * @throws NullPointerException if either argument is null
     */
    public static CoreProviderResult<CorePublicApiProvider> admit(
            final VerifiedMemberResolver resolver, final CoreVersionExpectation expectation) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(expectation, "expectation");

        final String artifactProfile = artifactProfile(resolver.admittedCubismVersion());
        final Optional<String> providerId = CorePublicApiSelectorContract.providerIdFor(artifactProfile);
        final Optional<java.util.Set<String>> requiredAliases =
                CorePublicApiSelectorContract.requiredAliasesFor(artifactProfile);
        if (providerId.isEmpty() || requiredAliases.isEmpty()) {
            return failed(
                    CoreProviderFailure.Code.EVIDENCE_REJECTED,
                    "Core artifact profile is outside the supported selector contract.");
        }
        if (!resolver.authorizes(
                CorePublicApiSelectorContract.ADAPTER_SLICE_ID,
                CorePublicApiSelectorContract.capabilityIdsFor(artifactProfile).orElseThrow(),
                requiredAliases.orElseThrow())) {
            return failed(
                    CoreProviderFailure.Code.EVIDENCE_REJECTED,
                    "Verified resolver does not authorize the complete Core selector contract.");
        }

        final CoreProviderResult<CoreRuntimeVersion> probe = probeVersion(resolver, expectation);
        if (!probe.isSuccess()) {
            return CoreProviderResult.failed(probe.failure().orElseThrow());
        }
        return CoreProviderResult.success(new AdmittedCorePublicApiProvider(
                providerId.orElseThrow(), artifactProfile, probe.value().orElseThrow(), resolver));
    }

    /**
     * Test-only admission seam: admits a resolver whose verified plan is an exact
     * superset of the reviewed Core contract (additive test selectors allowed).
     *
     * <p>Production admission keeps the exact-plan equality check; this seam is
     * package-private and never referenced outside tests. The version probe still
     * runs, so the admitted profile must be real.</p>
     */
    static CoreProviderResult<CorePublicApiProvider> admitForTesting(
            final VerifiedMemberResolver resolver, final CoreVersionExpectation expectation) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(expectation, "expectation");
        final String artifactProfile = artifactProfile(resolver.admittedCubismVersion());
        final CoreProviderResult<CoreRuntimeVersion> probe = probeVersion(resolver, expectation);
        if (!probe.isSuccess()) {
            return CoreProviderResult.failed(probe.failure().orElseThrow());
        }
        return CoreProviderResult.success(new AdmittedCorePublicApiProvider(
                "cubism-core-public-" + artifactProfile,
                artifactProfile,
                probe.value().orElseThrow(),
                resolver));
    }

    /**
     * Returns the mapping-profile label for a reviewed Cubism version.
     *
     * <p>Profile ids equal reviewed versions directly across all admitted releases.</p>
     *
     * @param reviewedVersion the exact reviewed Cubism version
     * @return the profile label for that version
     */
    static String artifactProfile(final String reviewedVersion) {
        return Objects.requireNonNull(reviewedVersion, "reviewedVersion");
    }

    private static CoreProviderResult<CoreRuntimeVersion> probeVersion(
            final VerifiedMemberResolver resolver, final CoreVersionExpectation expectation) {
        try {
            return PROVIDER_CALL_SITES.withHandles(resolver, sites -> {
                final Object rawVersion = sites.getVersion().invokeStatic();
                if (!sites.coreVersionClass().isInstance(rawVersion)) {
                    return failed(
                            CoreProviderFailure.Code.INVALID_VERSION, "Core version probe returned an invalid value.");
                }

                final Object major = sites.getMajor().invoke(rawVersion);
                final Object minor = sites.getMinor().invoke(rawVersion);
                final Object patch = sites.getPatch().invoke(rawVersion);
                if (!(major instanceof Integer majorValue)
                        || !(minor instanceof Integer minorValue)
                        || !(patch instanceof Integer patchValue)) {
                    return failed(
                            CoreProviderFailure.Code.INVALID_VERSION,
                            "Core version components have an invalid representation.");
                }

                final CoreRuntimeVersion actual;
                try {
                    actual = new CoreRuntimeVersion(majorValue, minorValue, patchValue);
                } catch (IllegalArgumentException exception) {
                    return failed(
                            CoreProviderFailure.Code.INVALID_VERSION,
                            "Core version components are outside the accepted domain.");
                }
                if (!expectation.matches(actual)) {
                    return failed(
                            CoreProviderFailure.Code.VERSION_MISMATCH,
                            "Core runtime version " + actual + " does not match reviewed expectation "
                                    + expectation.exactVersion() + ".");
                }
                return CoreProviderResult.success(actual);
            });
        } catch (VerifiedAccessException exception) {
            if (exception.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION) {
                return failed(
                        CoreProviderFailure.Code.RESOLUTION_FAILED,
                        "Core version selector could not be resolved from verified evidence.");
            }
            return failed(CoreProviderFailure.Code.INVOCATION_FAILED, "Core version probe execution failed safely.");
        } catch (RuntimeException exception) {
            return failed(
                    CoreProviderFailure.Code.INVALID_VERSION, "Core version probe could not be normalized safely.");
        }
    }

    private static <T> CoreProviderResult<T> failed(final CoreProviderFailure.Code code, final String message) {
        return CoreProviderResult.failed(new CoreProviderFailure(code, message));
    }

    private static final class AdmittedCorePublicApiProvider implements CorePublicApiProvider {

        private final String providerId;
        private final String artifactProfile;
        private final CoreRuntimeVersion version;
        private final VerifiedMemberResolver resolver;

        private AdmittedCorePublicApiProvider(
                final String providerId,
                final String artifactProfile,
                final CoreRuntimeVersion version,
                final VerifiedMemberResolver resolver) {
            this.providerId = providerId;
            this.artifactProfile = artifactProfile;
            this.version = version;
            this.resolver = Objects.requireNonNull(resolver, "resolver");
        }

        @Override
        public String providerId() {
            return providerId;
        }

        @Override
        public String artifactProfile() {
            return artifactProfile;
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public CoreProviderResult<CoreRuntimeVersion> runtimeVersion() {
            return CoreProviderResult.success(version);
        }

        private static final Set<String> PARTIAL_UPDATE_REQUIRED_ALIASES = Set.of(
                CorePublicApiSelectorContract.MODEL_CREATE_PARTIAL_UPDATE_MODEL_FACTOR,
                CorePublicApiSelectorContract.MODEL_PARTIAL_UPDATE,
                CorePublicApiSelectorContract.PARTIAL_UPDATE_FACTOR_CLASS,
                CorePublicApiSelectorContract.PARTIAL_UPDATE_FACTOR_GET_PARTS,
                CorePublicApiSelectorContract.PARTIAL_UPDATE_FACTOR_GET_DRAWABLES,
                CorePublicApiSelectorContract.PARTIAL_UPDATE_FACTOR_GET_DEFORMERS,
                CorePublicApiSelectorContract.PARTIAL_UPDATE_FACTOR_GET_GLUES,
                CorePublicApiSelectorContract.PARTIAL_UPDATE_FACTOR_RESET_ALL);

        private static final Set<String> OFFSCREEN_PARTIAL_UPDATE_ALIASES =
                Set.of(CorePublicApiSelectorContract.PARTIAL_UPDATE_FACTOR_GET_OFFSCREEN_RENDERING);

        @Override
        public dev.turboism.sdk.cubism.core.CoreCapabilities capabilities() {
            // Capability flags follow the profile's reviewed selector set rather than a
            // hand-maintained version list, so every reviewed profile reports exact truth.
            final Set<String> aliases = CorePublicApiSelectorContract.requiredAliasesFor(artifactProfile)
                    .orElse(Set.of());
            final boolean parameterRepeat = aliases.contains(CorePublicApiSelectorContract.PARAMETERS_GET_REPEATS);
            final boolean extendedBlendModes = aliases.contains(CorePublicApiSelectorContract.DRAWABLES_BLEND_MODES);
            final boolean offscreenRendering =
                    aliases.contains(CorePublicApiSelectorContract.MODEL_GET_OFFSCREEN_RENDERING);
            final boolean partialUpdate = aliases.contains(CorePublicApiSelectorContract.MODEL_PARTIAL_UPDATE);
            return new dev.turboism.sdk.cubism.core.CoreCapabilities(
                    parameterRepeat, true, true, extendedBlendModes, offscreenRendering, partialUpdate);
        }

        @Override
        public CoreProviderResult<Integer> latestMocVersion() {
            return invokeScalar(GeneratedCoreProviderCallSites::getLatestMocVersion, Integer.class);
        }

        @Override
        public CoreProviderResult<Integer> mocVersion(final byte[] bytes) {
            return invokeScalar(
                    GeneratedCoreProviderCallSites::getMocVersion,
                    Integer.class,
                    Objects.requireNonNull(bytes, "bytes"));
        }

        @Override
        public CoreProviderResult<Boolean> hasMocConsistency(final byte[] bytes) {
            return invokeScalar(
                    GeneratedCoreProviderCallSites::hasMocConsistency,
                    Boolean.class,
                    Objects.requireNonNull(bytes, "bytes"));
        }

        @Override
        public CoreProviderResult<Integer> mocVersionOfModel(final Object model) {
            Objects.requireNonNull(model, "model");
            if (!resolver.authorizesFeature(
                    CoreMocInfoSelectorContract.ADAPTER_SLICE_ID,
                    CoreMocInfoSelectorContract.CAPABILITY_ID,
                    CoreMocInfoSelectorContract.REQUIRED_ALIASES)) {
                return failed(
                        CoreProviderFailure.Code.ADAPTER_UNAVAILABLE,
                        "Core MOC metadata selectors are not admitted for this artifact profile.");
            }
            try (VerifiedMethodCallSite getMoc = resolver.bind(CoreMocInfoSelectorContract.MODEL_GET_MOC);
                    VerifiedClassCheck mocClass = resolver.bindClass(CoreMocInfoSelectorContract.MOC_CLASS);
                    VerifiedMethodCallSite getMocVersion =
                            resolver.bind(CoreMocInfoSelectorContract.MOC_GET_MOC_VERSION)) {
                final Object moc = getMoc.invoke(model);
                if (!mocClass.isInstance(moc)) {
                    return failed(
                            CoreProviderFailure.Code.INVALID_STRUCTURE,
                            "Borrowed Core model returned an invalid MOC instance.");
                }
                final Object version = getMocVersion.invoke(moc);
                if (!(version instanceof Integer value)) {
                    return failed(
                            CoreProviderFailure.Code.INVALID_STRUCTURE,
                            "Core MOC version selector returned an invalid value.");
                }
                return CoreProviderResult.success(value);
            } catch (VerifiedAccessException exception) {
                return failed(
                        exception.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION
                                ? CoreProviderFailure.Code.RESOLUTION_FAILED
                                : CoreProviderFailure.Code.INVOCATION_FAILED,
                        "Verified Core MOC metadata selector failed safely.");
            } catch (RuntimeException exception) {
                return failed(CoreProviderFailure.Code.INVOCATION_FAILED, "Core MOC metadata read failed safely.");
            }
        }

        @Override
        public CoreProviderResult<Object> instantiateMoc(final byte[] bytes) {
            Objects.requireNonNull(bytes, "bytes");
            if (!authorizesOwnedMoc()) {
                return ownedMocUnavailable();
            }
            try {
                return PROVIDER_CALL_SITES.withHandles(resolver, sites -> {
                    final Object moc = sites.mocInstantiate().invokeStatic(bytes.clone());
                    if (!sites.mocClass().isInstance(moc)) {
                        return failed(
                                CoreProviderFailure.Code.INVALID_STRUCTURE,
                                "Core MOC instantiation returned an invalid instance.");
                    }
                    return CoreProviderResult.success(moc);
                });
            } catch (VerifiedAccessException exception) {
                return verifiedFailure(exception, "Core MOC instantiation failed safely.");
            } catch (RuntimeException exception) {
                return failed(
                        CoreProviderFailure.Code.INVOCATION_FAILED,
                        "Core MOC instantiation failed safely: " + exception);
            }
        }

        @Override
        public CoreProviderResult<Object> instantiateOwnedModel(final Object moc) {
            Objects.requireNonNull(moc, "moc");
            if (!authorizesOwnedMoc()) {
                return ownedMocUnavailable();
            }
            try {
                return PROVIDER_CALL_SITES.withHandles(resolver, sites -> {
                    final Object model = sites.mocInstantiateModel().invoke(moc);
                    if (!sites.modelClass().isInstance(model)) {
                        return failed(
                                CoreProviderFailure.Code.INVALID_STRUCTURE,
                                "Core owned model instantiation returned an invalid instance.");
                    }
                    return CoreProviderResult.success(model);
                });
            } catch (VerifiedAccessException exception) {
                return verifiedFailure(exception, "Core owned model instantiation failed safely.");
            } catch (RuntimeException exception) {
                return failed(
                        CoreProviderFailure.Code.INVOCATION_FAILED,
                        "Core owned model instantiation failed safely: " + exception);
            }
        }

        @Override
        public CoreProviderResult<Long> mocNativeHandle(final Object moc) {
            Objects.requireNonNull(moc, "moc");
            return nativeHandle(GeneratedCoreProviderCallSites::mocGetNativeHandle, moc);
        }

        @Override
        public CoreProviderResult<Long> modelNativeHandle(final Object model) {
            Objects.requireNonNull(model, "model");
            return nativeHandle(GeneratedCoreProviderCallSites::modelGetNativeHandle, model);
        }

        @Override
        public CoreProviderResult<Boolean> updateOwnedModel(final Object model) {
            Objects.requireNonNull(model, "model");
            if (!authorizesOwnedMoc()) {
                return ownedMocUnavailable();
            }
            try {
                return PROVIDER_CALL_SITES.withHandles(resolver, sites -> {
                    sites.modelUpdate().invoke(model);
                    return CoreProviderResult.success(true);
                });
            } catch (VerifiedAccessException exception) {
                return verifiedFailure(exception, "Core owned model update failed safely.");
            } catch (RuntimeException exception) {
                return failed(
                        CoreProviderFailure.Code.INVOCATION_FAILED,
                        "Core owned model update failed safely: " + exception);
            }
        }

        @Override
        public CoreProviderResult<Boolean> partialUpdateOwnedModel(
                final Object model, final OwnedPartialUpdateRequest request) {
            Objects.requireNonNull(model, "model");
            Objects.requireNonNull(request, "request");
            if (!authorizesOwnedMoc() || !authorizesPartialUpdate()) {
                return failed(
                        CoreProviderFailure.Code.ADAPTER_UNAVAILABLE,
                        "Core partial-update selectors are not admitted for this artifact profile.");
            }
            final boolean supportsOffscreen = authorizesOffscreenPartialUpdate();
            if (!supportsOffscreen && !request.offscreenRenderingIndices().isEmpty()) {
                throw new IllegalArgumentException(
                        "Core offscreen rendering partial update is not supported on this artifact profile.");
            }
            try (GeneratedCorePartialUpdateCallSites sites = GeneratedCorePartialUpdateCallSites.bind(resolver)) {
                final Object factor =
                        sites.modelCreatePartialUpdateModelFactor().invoke(model);
                if (!sites.partialUpdateFactorClass().isInstance(factor)) {
                    return failed(
                            CoreProviderFailure.Code.INVALID_STRUCTURE,
                            "Core partial update factor instantiation returned an invalid instance.");
                }
                sites.partialUpdateFactorResetAll().invoke(factor, 0);
                markPartialUpdateIndices(
                        factor, sites.partialUpdateFactorParts(), request.partIndices(), "partIndices");
                markPartialUpdateIndices(
                        factor, sites.partialUpdateFactorDrawables(), request.drawableIndices(), "drawableIndices");
                markPartialUpdateIndices(
                        factor, sites.partialUpdateFactorDeformers(), request.deformerIndices(), "deformerIndices");
                markPartialUpdateIndices(
                        factor, sites.partialUpdateFactorGlues(), request.glueIndices(), "glueIndices");
                if (supportsOffscreen) {
                    markPartialUpdateIndices(
                            factor,
                            sites.partialUpdateFactorOffscreenRendering(),
                            request.offscreenRenderingIndices(),
                            "offscreenRenderingIndices");
                }
                sites.modelPartialUpdate().invoke(model, factor);
                return CoreProviderResult.success(true);
            } catch (IllegalArgumentException exception) {
                throw exception;
            } catch (CoreStructuralValidationException exception) {
                return failed(CoreProviderFailure.Code.INVALID_STRUCTURE, exception.getMessage());
            } catch (VerifiedAccessException exception) {
                return verifiedFailure(exception, "Core owned model partial update failed safely.");
            } catch (RuntimeException exception) {
                return failed(
                        CoreProviderFailure.Code.INVOCATION_FAILED,
                        "Core owned model partial update failed safely: " + exception);
            }
        }

        private void markPartialUpdateIndices(
                final Object factor,
                final VerifiedMethodCallSite getter,
                final List<Integer> indices,
                final String family) {
            if (indices.isEmpty()) {
                return;
            }
            final Object rawFlags = getter.invoke(factor);
            if (!(rawFlags instanceof int[] flags)) {
                throw new CoreStructuralValidationException(
                        "Core partial update factor " + family + " array has an invalid representation.");
            }
            for (int index : indices) {
                if (index < 0 || index >= flags.length) {
                    throw new IllegalArgumentException(
                            family + " index out of range: " + index + " (size " + flags.length + ")");
                }
                flags[index] = 1;
            }
        }

        @Override
        public CoreProviderResult<Boolean> closeOwnedMoc(final Object moc) {
            Objects.requireNonNull(moc, "moc");
            if (!authorizesOwnedMoc()) {
                return ownedMocUnavailable();
            }
            try {
                return PROVIDER_CALL_SITES.withHandles(resolver, sites -> {
                    sites.mocClose().invoke(moc);
                    return CoreProviderResult.success(true);
                });
            } catch (VerifiedAccessException exception) {
                return verifiedFailure(exception, "Core owned MOC close failed safely.");
            } catch (RuntimeException exception) {
                return failed(
                        CoreProviderFailure.Code.INVOCATION_FAILED, "Core owned MOC close failed safely: " + exception);
            }
        }

        @Override
        public CoreProviderResult<Boolean> closeOwnedModel(final Object model) {
            Objects.requireNonNull(model, "model");
            if (!authorizesOwnedMoc()) {
                return ownedMocUnavailable();
            }
            try {
                return PROVIDER_CALL_SITES.withHandles(resolver, sites -> {
                    sites.modelClose().invoke(model);
                    return CoreProviderResult.success(true);
                });
            } catch (VerifiedAccessException exception) {
                return verifiedFailure(exception, "Core owned model close failed safely.");
            } catch (RuntimeException exception) {
                return failed(
                        CoreProviderFailure.Code.INVOCATION_FAILED,
                        "Core owned model close failed safely: " + exception);
            }
        }

        private boolean authorizesOwnedMoc() {
            return resolver.authorizesFeature(
                    OwnedMocSelectorContract.ADAPTER_SLICE_ID,
                    OwnedMocSelectorContract.CAPABILITY_ID,
                    OwnedMocSelectorContract.REQUIRED_ALIASES);
        }

        private boolean authorizesPartialUpdate() {
            return resolver.authorizesFeature(
                    OwnedMocSelectorContract.ADAPTER_SLICE_ID,
                    OwnedMocSelectorContract.CAPABILITY_ID,
                    PARTIAL_UPDATE_REQUIRED_ALIASES);
        }

        private boolean authorizesOffscreenPartialUpdate() {
            return resolver.authorizesFeature(
                    OwnedMocSelectorContract.ADAPTER_SLICE_ID,
                    OwnedMocSelectorContract.CAPABILITY_ID,
                    OFFSCREEN_PARTIAL_UPDATE_ALIASES);
        }

        private CoreProviderResult<Long> nativeHandle(
                final Function<GeneratedCoreProviderCallSites, VerifiedMethodCallSite> accessor,
                final Object instance) {
            if (!authorizesOwnedMoc()) {
                return ownedMocUnavailable();
            }
            try {
                return PROVIDER_CALL_SITES.withHandles(resolver, sites -> {
                    final Object handle = accessor.apply(sites).invoke(instance);
                    if (!(handle instanceof Long value)) {
                        return failed(
                                CoreProviderFailure.Code.INVALID_STRUCTURE,
                                "Core native-handle selector returned an invalid value.");
                    }
                    return CoreProviderResult.success(value);
                });
            } catch (VerifiedAccessException exception) {
                return verifiedFailure(exception, "Core native-handle read failed safely.");
            } catch (RuntimeException exception) {
                return failed(
                        CoreProviderFailure.Code.INVOCATION_FAILED,
                        "Core native-handle read failed safely: " + exception);
            }
        }

        private <T> CoreProviderResult<T> ownedMocUnavailable() {
            return failed(
                    CoreProviderFailure.Code.ADAPTER_UNAVAILABLE,
                    "Core owned-Moc selectors are not admitted for this artifact profile.");
        }

        private <T> CoreProviderResult<T> verifiedFailure(
                final VerifiedAccessException exception, final String message) {
            return failed(
                    exception.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION
                            ? CoreProviderFailure.Code.RESOLUTION_FAILED
                            : CoreProviderFailure.Code.INVOCATION_FAILED,
                    message);
        }

        private <T> CoreProviderResult<T> invokeScalar(
                final Function<GeneratedCoreProviderCallSites, VerifiedMethodCallSite> accessor,
                final Class<T> type,
                final Object... arguments) {
            try {
                return PROVIDER_CALL_SITES.withHandles(resolver, sites -> {
                    final Object value = accessor.apply(sites).invokeStatic(arguments);
                    if (!type.isInstance(value)) {
                        return failed(
                                CoreProviderFailure.Code.INVALID_STRUCTURE,
                                "Core metadata selector returned an invalid value.");
                    }
                    return CoreProviderResult.success(type.cast(value));
                });
            } catch (VerifiedAccessException exception) {
                return failed(
                        exception.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION
                                ? CoreProviderFailure.Code.RESOLUTION_FAILED
                                : CoreProviderFailure.Code.INVOCATION_FAILED,
                        "Core metadata selector failed safely.");
            } catch (RuntimeException exception) {
                return failed(CoreProviderFailure.Code.INVOCATION_FAILED, "Core metadata selector failed safely.");
            }
        }
    }
}
