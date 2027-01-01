package dev.turboism.adapter.cubism.core;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import java.util.Objects;

/**
 * Runtime-owned composition root for the verified Core model read backend.
 *
 * <p>The backend owns the borrowed-model source and structural call sites for one admitted host
 * profile. Publishing and clearing borrowed models remain Runtime operations; plugin code receives
 * only {@link CubismModelAccess}. Closing the backend waits for scoped reads, forgets borrowed
 * references, and never closes an Editor-owned Core model.</p>
 */
public final class RuntimeCoreModelBackend implements AutoCloseable {

    private final BorrowedCoreModelSource source;
    private final CorePublicApiProvider provider;
    private final CoreStructuralTracer tracer;
    private final CubismModelAccess modelAccess;
    private final dev.turboism.sdk.cubism.core.CoreRuntimeInfo runtimeInfo;
    private final Object lifecycle = new Object();
    private volatile boolean closed;
    private final VerifiedMemberResolver resolver;

    private RuntimeCoreModelBackend(
            final BorrowedCoreModelSource source,
            final CoreStructuralTracer tracer,
            final CorePublicApiProvider provider,
            final VerifiedMemberResolver resolver) {
        this.source = Objects.requireNonNull(source, "source");
        this.provider = Objects.requireNonNull(provider, "provider");
        this.tracer = tracer;
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.runtimeInfo = new CoreRuntimeMetadata(
                provider, resolver, this::requireOpen, CoreRuntimeMetadata.DEFAULT_MOC_BYTE_QUOTA);
        this.modelAccess = tracer == null
                ? () -> {
                    requireOpen();
                    throw new UnsupportedOperationException("Complete Core geometry is unavailable on this profile.");
                }
                : new CoreBackedCubismModelAccess(source, provider, tracer);
    }

    /**
     * Admits exact Core metadata/owned-MOC evidence; complete geometry is enabled only when separately authorized.
     *
     * @param resolver the resolver
     * @param expectation the expectation
     * @return the admit
     */
    public static CoreProviderResult<RuntimeCoreModelBackend> admit(
            final VerifiedMemberResolver resolver, final CoreVersionExpectation expectation) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(expectation, "expectation");
        final CoreProviderResult<CorePublicApiProvider> providerResult =
                CorePublicApiProviderFactory.admit(resolver, expectation);
        if (!providerResult.isSuccess()) {
            return CoreProviderResult.failed(providerResult.failure().orElseThrow());
        }
        final CorePublicApiProvider provider = providerResult.value().orElseThrow();
        if (!hasGeometryEvidence(provider)) {
            return CoreProviderResult.success(
                    new RuntimeCoreModelBackend(new BorrowedCoreModelSource(), null, provider, resolver));
        }
        final CoreProviderResult<CoreStructuralTracer> tracerResult =
                CoreStructuralTracerFactory.admit(provider, resolver);
        if (!tracerResult.isSuccess()) {
            return CoreProviderResult.failed(tracerResult.failure().orElseThrow());
        }
        return CoreProviderResult.success(new RuntimeCoreModelBackend(
                new BorrowedCoreModelSource(), tracerResult.value().orElseThrow(), provider, resolver));
    }

    /**
     * Test-only admission seam mirroring {@link #admit} for resolvers whose verified plan is an
     * exact superset of the reviewed Core contract (additive test selectors and capabilities are
     * allowed, e.g. the MOC metadata capability). Never referenced by production wiring.
     *
     * @param resolver the resolver
     * @param expectation the expectation
     * @return the admit for testing
     */
    public static CoreProviderResult<RuntimeCoreModelBackend> admitForTesting(
            final VerifiedMemberResolver resolver, final CoreVersionExpectation expectation) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(expectation, "expectation");
        final CoreProviderResult<CorePublicApiProvider> providerResult =
                CorePublicApiProviderFactory.admitForTesting(resolver, expectation);
        if (!providerResult.isSuccess()) {
            return CoreProviderResult.failed(providerResult.failure().orElseThrow());
        }
        final CorePublicApiProvider provider = providerResult.value().orElseThrow();
        if (!hasGeometryEvidence(provider)) {
            return CoreProviderResult.success(
                    new RuntimeCoreModelBackend(new BorrowedCoreModelSource(), null, provider, resolver));
        }
        final CoreProviderResult<CoreStructuralTracer> tracerResult =
                CoreStructuralTracerFactory.admit(provider, resolver);
        if (!tracerResult.isSuccess()) {
            return CoreProviderResult.failed(tracerResult.failure().orElseThrow());
        }
        return CoreProviderResult.success(new RuntimeCoreModelBackend(
                new BorrowedCoreModelSource(), tracerResult.value().orElseThrow(), provider, resolver));
    }

    /**
     * Returns the plugin-facing model access without exposing provider or host objects.
     *
     * @return the model access
     */
    public CubismModelAccess modelAccess() {
        return modelAccess;
    }

    /**
     * Returns normalized metadata for the admitted Core provider.
     *
     * @return the core runtime info
     */
    public dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntimeInfo() {
        return runtimeInfo;
    }

    /**
     * Whether this admitted profile carries complete borrowed geometry evidence.
     *
     * @return {@code true} if complete geometry available succeeds
     */
    public boolean completeGeometryAvailable() {
        requireOpen();
        return tracer != null;
    }

    /**
     * Publishes the current Editor-owned Core model after verified Runtime acquisition.
     * A receiver outside the verified Core model type is never published; evaluated
     * reads then keep reporting that no verified active Core model is available.
     *
     * @param borrowedModel the borrowed model
     * @param modelIdentity the model identity
     */
    public void publishBorrowedModel(final Object borrowedModel, final String modelIdentity) {
        synchronized (lifecycle) {
            requireOpen();
            requireGeometry();
            if (!tracer.acceptsCoreModel(borrowedModel)) {
                // A refused receiver poisons its publish identity on the shared source:
                // every join — existing or later-issued — fails closed on reads derived
                // from it instead of serving a previously published model's data.
                source.refusePublication(modelIdentity);
                return;
            }
            source.publishBorrowedModel(borrowedModel, modelIdentity);
        }
    }

    /**
     * Returns the generation-bound Core evaluated join for Editor-backed views.
     *
     * <p>The join reuses the backend's borrowed-model source, provider, and
     * structural tracer; it never writes to Core. Closing the backend invalidates
     * every later join access.</p>
     *
     * @return the evaluated join
     */
    public CoreEvaluatedJoin evaluatedJoin() {
        requireOpen();
        requireGeometry();
        return new CoreEvaluatedJoin(source, provider, tracer);
    }

    /** Clears the current model and invalidates every previously issued SDK object. */
    public void clearBorrowedModel() {
        synchronized (lifecycle) {
            requireOpen();
            source.clearBorrowedModel();
        }
    }

    @Override
    public void close() {
        synchronized (lifecycle) {
            if (closed) {
                return;
            }
            closed = true;
            source.close();
            if (tracer != null) tracer.close();
        }
    }

    private static boolean hasGeometryEvidence(final CorePublicApiProvider provider) {
        return dev.turboism.mapping.verification.selector.CorePublicApiSelectorContract.capabilityIdsFor(
                        provider.artifactProfile())
                .orElseThrow()
                .contains(
                        dev.turboism.mapping.verification.selector.CorePublicApiSelectorContract
                                .DRAWABLE_GEOMETRY_CAPABILITY_ID);
    }

    private void requireGeometry() {
        if (tracer == null) {
            throw new UnsupportedOperationException("Complete Core geometry is unavailable on this profile.");
        }
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("Runtime Core model backend is closed.");
        }
    }
}
