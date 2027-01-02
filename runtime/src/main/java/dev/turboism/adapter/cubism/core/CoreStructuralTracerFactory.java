package dev.turboism.adapter.cubism.core;

import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.CorePublicApiSelectorContract;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Admits a closeable structural tracer from one already-admitted exact-profile provider. */
final class CoreStructuralTracerFactory {

    private CoreStructuralTracerFactory() {}

    static CoreProviderResult<CoreStructuralTracer> admit(
            final CorePublicApiProvider provider, final VerifiedMemberResolver resolver) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(resolver, "resolver");

        if (!provider.available()) {
            return failed(CoreProviderFailure.Code.ADAPTER_UNAVAILABLE, "Core public API provider is unavailable.");
        }

        final String artifactProfile = provider.artifactProfile();
        final Set<String> profileCapabilities =
                CorePublicApiSelectorContract.capabilityIdsFor(artifactProfile).orElse(Set.of());
        if (!profileCapabilities.contains(CorePublicApiSelectorContract.DRAWABLE_GEOMETRY_CAPABILITY_ID)) {
            return failed(
                    CoreProviderFailure.Code.EVIDENCE_REJECTED,
                    "Core profile does not authorize the Drawable geometry surface.");
        }
        final String resolverProfile = CorePublicApiProviderFactory.artifactProfile(resolver.admittedCubismVersion());
        final Optional<String> expectedProviderId = CorePublicApiSelectorContract.providerIdFor(artifactProfile);
        final Optional<Set<String>> requiredAliases = CorePublicApiSelectorContract.requiredAliasesFor(artifactProfile);
        final boolean exactPlan = resolver.authorizes(
                CorePublicApiSelectorContract.ADAPTER_SLICE_ID, profileCapabilities, requiredAliases.orElseThrow());
        final boolean extendedTestPlan = !exactPlan
                && requiredAliases.orElseThrow().stream().allMatch(alias -> {
                    try {
                        resolver.verifiedSelector(alias);
                        return true;
                    } catch (RuntimeException exception) {
                        return false;
                    }
                });
        if (expectedProviderId.isEmpty()
                || requiredAliases.isEmpty()
                || !expectedProviderId.orElseThrow().equals(provider.providerId())
                || !artifactProfile.equals(resolverProfile)
                || (!exactPlan && !extendedTestPlan)) {
            return failed(
                    CoreProviderFailure.Code.EVIDENCE_REJECTED,
                    "Core provider and verified structural evidence do not match.");
        }

        try {
            return CoreProviderResult.success(new CoreStructuralTracer(
                    provider.providerId(), artifactProfile, CoreStructuralProjector.bind(resolver, artifactProfile)));
        } catch (VerifiedAccessException exception) {
            return failed(
                    exception.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION
                            ? CoreProviderFailure.Code.RESOLUTION_FAILED
                            : CoreProviderFailure.Code.INVOCATION_FAILED,
                    "Core structural call sites could not be bound safely.");
        } catch (RuntimeException exception) {
            return failed(
                    CoreProviderFailure.Code.RESOLUTION_FAILED, "Core structural call-site admission failed safely.");
        }
    }

    private static <T> CoreProviderResult<T> failed(final CoreProviderFailure.Code code, final String message) {
        return CoreProviderResult.failed(new CoreProviderFailure(code, message));
    }
}
