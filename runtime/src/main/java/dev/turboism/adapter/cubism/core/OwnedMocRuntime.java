package dev.turboism.adapter.cubism.core;

import dev.turboism.adapter.cubism.core.composition.CoreOffscreenRenderingDefinition;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.CorePublicApiSelectorContract;
import dev.turboism.mapping.verification.selector.OwnedMocSelectorContract;
import dev.turboism.sdk.cubism.core.MocConsistency;
import dev.turboism.sdk.cubism.core.MocData;
import dev.turboism.sdk.cubism.core.MocLoader;
import dev.turboism.sdk.cubism.core.MocVersion;
import dev.turboism.sdk.cubism.core.OwnedCanvasInfo;
import dev.turboism.sdk.cubism.core.OwnedDeformer;
import dev.turboism.sdk.cubism.core.OwnedDrawable;
import dev.turboism.sdk.cubism.core.OwnedGlue;
import dev.turboism.sdk.cubism.core.OwnedMoc;
import dev.turboism.sdk.cubism.core.OwnedModel;
import dev.turboism.sdk.cubism.core.OwnedOffscreenRendering;
import dev.turboism.sdk.cubism.core.OwnedParameter;
import dev.turboism.sdk.cubism.core.OwnedPart;
import dev.turboism.sdk.cubism.core.OwnedPartialUpdateRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Runtime implementation of the owned-Moc {@link MocLoader} projection.
 *
 * <p>Builds plugin-owned Core models from {@code .moc3} bytes through the verified
 * Core public API. The structural read surface (canvas, parameters, parts, drawables,
 * glues, deformers) reuses {@link CoreCallSiteTable}; lifecycle (instantiate, update,
 * close, native handles) goes through {@link CorePublicApiProvider}. No Core write
 * member crosses the public SDK projection.</p>
 *
 * <p>Fail-closed: construction requires the provider, the resolver, and the additive
 * owned-Moc selector evidence for the exact artifact profile.</p>
 *
 * <p>{@link OwnedModelParameterWriter} is the sole runtime-private write seam: it
 * writes through the live {@code CubismParameters.getValues()} array over the
 * already-bound verified call sites, for the protected-export behavior oracle.
 * The public {@link OwnedModel} projection stays read-only.</p>
 */
final class OwnedMocRuntime implements MocLoader, OwnedModelParameterWriter {

    private final CorePublicApiProvider provider;
    private final CoreCallSiteTable callSites;
    private final Runnable freshness;
    private final int mocByteQuota;

    private OwnedMocRuntime(
            final CorePublicApiProvider provider,
            final CoreCallSiteTable callSites,
            final Runnable freshness,
            final int mocByteQuota) {
        this.provider = Objects.requireNonNull(provider, "provider");
        this.callSites = Objects.requireNonNull(callSites, "callSites");
        this.freshness = Objects.requireNonNull(freshness, "freshness");
        if (mocByteQuota < 1) {
            throw new IllegalArgumentException("mocByteQuota must be positive");
        }
        this.mocByteQuota = mocByteQuota;
    }

    static CoreProviderResult<OwnedMocRuntime> admit(
            final CorePublicApiProvider provider,
            final VerifiedMemberResolver resolver,
            final Runnable freshness,
            final int mocByteQuota) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(freshness, "freshness");
        if (!provider.available()) {
            return failed(CoreProviderFailure.Code.ADAPTER_UNAVAILABLE, "Core public API provider is unavailable.");
        }
        if (!resolver.authorizesFeature(
                OwnedMocSelectorContract.ADAPTER_SLICE_ID,
                OwnedMocSelectorContract.CAPABILITY_ID,
                OwnedMocSelectorContract.REQUIRED_ALIASES)) {
            return failed(
                    CoreProviderFailure.Code.EVIDENCE_REJECTED,
                    "Verified resolver does not authorize the owned-Moc selector contract.");
        }
        try {
            final CoreCallSiteTable callSites = CoreCallSiteTable.bind(resolver, provider.artifactProfile());
            return CoreProviderResult.success(new OwnedMocRuntime(provider, callSites, freshness, mocByteQuota));
        } catch (VerifiedAccessException exception) {
            return failed(
                    exception.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION
                            ? CoreProviderFailure.Code.RESOLUTION_FAILED
                            : CoreProviderFailure.Code.INVOCATION_FAILED,
                    "Core owned-Moc call sites could not be bound safely.");
        } catch (RuntimeException exception) {
            return failed(
                    CoreProviderFailure.Code.RESOLUTION_FAILED, "Core owned-Moc call-site admission failed safely.");
        }
    }

    @Override
    public OwnedMoc load(final MocData data) {
        final MocData value = Objects.requireNonNull(data, "data");
        if (value.size() > mocByteQuota) {
            throw new IllegalArgumentException("MOC data exceeds the configured byte quota of " + mocByteQuota + ".");
        }
        freshness.run();
        final byte[] bytes = value.toByteArray();
        final MocVersion version =
                MocVersions.normalize(requireValue(provider.mocVersion(bytes.clone()), "Core MOC version"));
        final boolean consistent = requireValue(provider.hasMocConsistency(bytes.clone()), "Core MOC consistency");
        final Object rawMoc = requireValue(provider.instantiateMoc(bytes.clone()), "Core MOC instantiation");
        return new OwnedMocImpl(rawMoc, version, consistent ? MocConsistency.CONSISTENT : MocConsistency.INCONSISTENT);
    }

    /**
     * Runtime-private parameter write used by the protected-export behavior
     * oracle: resolves the live {@code CubismParameters} object, locates the
     * parameter index by ID, and writes through the mutable
     * {@code getValues()} array. All members are already-bound verified call
     * sites; nothing here reaches the public SDK surface.
     */
    @Override
    public void writeParameterValue(final OwnedModel model, final String parameterId, final float value) {
        Objects.requireNonNull(parameterId, "parameterId");
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("value must be finite");
        }
        if (!(model instanceof OwnedModelImpl impl) || impl.owner() != this) {
            throw new IllegalStateException("Model is not owned by this runtime.");
        }
        synchronized (impl.parent) {
            impl.requireOpen();
            final Object parameters = requireObject(
                    callSites.invokeRaw(CorePublicApiSelectorContract.MODEL_GET_PARAMETERS, impl.rawModel),
                    "Core parameters are unavailable.");
            final Object idsValue = callSites.invokeRaw(CorePublicApiSelectorContract.PARAMETERS_GET_IDS, parameters);
            if (!(idsValue instanceof String[] ids)) {
                throw new IllegalStateException("Core parameter identifiers have an invalid representation.");
            }
            final Object valuesValue =
                    callSites.invokeRaw(CorePublicApiSelectorContract.PARAMETERS_GET_VALUES, parameters);
            if (!(valuesValue instanceof float[] values) || values.length != ids.length) {
                throw new IllegalStateException("Core parameter current values have an invalid representation.");
            }
            int index = -1;
            for (int i = 0; i < ids.length; i++) {
                if (parameterId.equals(ids[i])) {
                    index = i;
                    break;
                }
            }
            if (index < 0) {
                throw new IllegalStateException("Core parameter is absent: " + parameterId);
            }
            values[index] = value;
        }
    }

    private static Object requireObject(final Object value, final String message) {
        if (value == null) {
            throw new IllegalStateException(message);
        }
        return value;
    }

    private final class OwnedMocImpl implements OwnedMoc {

        private final Object rawMoc;
        private final MocVersion version;
        private final MocConsistency consistency;
        private boolean closed;
        private final List<OwnedModelImpl> children = new ArrayList<>();

        private OwnedMocImpl(final Object rawMoc, final MocVersion version, final MocConsistency consistency) {
            this.rawMoc = Objects.requireNonNull(rawMoc, "rawMoc");
            this.version = Objects.requireNonNull(version, "version");
            this.consistency = Objects.requireNonNull(consistency, "consistency");
        }

        @Override
        public MocVersion version() {
            return version;
        }

        @Override
        public MocConsistency consistency() {
            return consistency;
        }

        @Override
        public synchronized long nativeHandle() {
            requireOpen();
            return requireValue(provider.mocNativeHandle(rawMoc), "Core MOC native handle");
        }

        @Override
        public synchronized OwnedModel instantiateModel() {
            requireOpen();
            final Object rawModel =
                    requireValue(provider.instantiateOwnedModel(rawMoc), "Core owned model instantiation");
            final OwnedModelImpl child = new OwnedModelImpl(this, rawModel);
            children.add(child);
            return child;
        }

        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            for (OwnedModelImpl child : List.copyOf(children)) child.close();
            requireValue(provider.closeOwnedMoc(rawMoc), "Core owned MOC close");
            closed = true;
        }

        private void requireOpen() {
            if (closed) {
                throw new IllegalStateException("Owned MOC is closed.");
            }
        }
    }

    private final class OwnedModelImpl implements OwnedModel {

        private final Object rawModel;
        private final OwnedMocImpl parent;
        private boolean closed;

        private OwnedModelImpl(final OwnedMocImpl parent, final Object rawModel) {
            this.parent = parent;
            this.rawModel = Objects.requireNonNull(rawModel, "rawModel");
        }

        /** The runtime instance that owns this model's Core handle. */
        private OwnedMocRuntime owner() {
            return OwnedMocRuntime.this;
        }

        @Override
        public long nativeHandle() {
            synchronized (parent) {
                requireOpen();
                return requireValue(provider.modelNativeHandle(rawModel), "Core model native handle");
            }
        }

        @Override
        public OwnedCanvasInfo canvasInfo() {
            return toCanvas(read(
                    () -> fullStructureAvailable() ? projectSnapshot().canvas() : callSites.projectCanvas(rawModel)));
        }

        @Override
        public List<OwnedParameter> parameters() {
            final List<OwnedParameter> values = new ArrayList<>();
            for (CoreParameterDefinition parameter : read(() -> fullStructureAvailable()
                    ? projectSnapshot().parameters()
                    : callSites.projectParameters(rawModel))) {
                values.add(new OwnedParameter(
                        parameter.id(),
                        parameter.typeNumber(),
                        parameter.minimumValue(),
                        parameter.maximumValue(),
                        parameter.defaultValue(),
                        parameter.currentValue(),
                        List.copyOf(parameter.keyValues()),
                        parameter.repeat()));
            }
            return List.copyOf(values);
        }

        @Override
        public List<OwnedPart> parts() {
            final List<OwnedPart> values = new ArrayList<>();
            for (CorePartDefinition part : read(
                    () -> fullStructureAvailable() ? projectSnapshot().parts() : callSites.projectParts(rawModel))) {
                values.add(new OwnedPart(part.id(), part.opacity(), part.parentIndex()));
            }
            return List.copyOf(values);
        }

        @Override
        public List<OwnedDrawable> drawables() {
            final List<OwnedDrawable> values = new ArrayList<>();
            for (CoreDrawableDefinition drawable : drawableSnapshot().drawables()) {
                values.add(new OwnedDrawable(
                        drawable.id(),
                        drawable.constantFlag(),
                        drawable.dynamicFlag(),
                        drawable.blendMode(),
                        drawable.textureIndex(),
                        drawable.drawOrder(),
                        drawable.renderOrder(),
                        drawable.opacity(),
                        List.copyOf(drawable.masks()),
                        List.copyOf(drawable.vertexPositions()),
                        List.copyOf(drawable.vertexUvs()),
                        List.copyOf(drawable.indices()),
                        drawable.multiplyColor(),
                        drawable.screenColor(),
                        drawable.parentPartIndex(),
                        drawable.parentDeformerIndex(),
                        List.copyOf(drawable.parameters()),
                        drawable.colorComposition(),
                        drawable.alphaComposition()));
            }
            return List.copyOf(values);
        }

        @Override
        public List<OwnedGlue> glues() {
            final List<OwnedGlue> values = new ArrayList<>();
            for (CoreGlueDefinition glue : relationSnapshot().glues()) {
                values.add(
                        new OwnedGlue(glue.id(), glue.drawableA(), glue.drawableB(), List.copyOf(glue.parameters())));
            }
            return List.copyOf(values);
        }

        @Override
        public List<OwnedDeformer> deformers() {
            final List<OwnedDeformer> values = new ArrayList<>();
            for (CoreDeformerDefinition deformer : relationSnapshot().deformers()) {
                values.add(new OwnedDeformer(
                        deformer.id(), deformer.parentDeformerIndex(), List.copyOf(deformer.parameters())));
            }
            return List.copyOf(values);
        }

        @Override
        public List<OwnedOffscreenRendering> offscreenRenderings() {
            final List<OwnedOffscreenRendering> values = new ArrayList<>();
            for (CoreOffscreenRenderingDefinition offscreen :
                    offscreenSnapshot().offscreenRenderings()) {
                values.add(new OwnedOffscreenRendering(
                        offscreen.index(),
                        offscreen.constantFlag(),
                        offscreen.blendMode(),
                        offscreen.colorComposition(),
                        offscreen.alphaComposition(),
                        offscreen.opacity(),
                        offscreen.ownerIndex(),
                        offscreen.multiplyColor(),
                        offscreen.screenColor(),
                        List.copyOf(offscreen.masks())));
            }
            return List.copyOf(values);
        }

        @Override
        public void update() {
            synchronized (parent) {
                requireOpen();
                requireValue(provider.updateOwnedModel(rawModel), "Core owned model update");
            }
        }

        @Override
        public void partialUpdate(final OwnedPartialUpdateRequest request) {
            final OwnedPartialUpdateRequest nonNullRequest = Objects.requireNonNull(request, "request");
            synchronized (parent) {
                requireOpen();
                if (!provider.capabilities().partialUpdate()) {
                    throw new UnsupportedOperationException("Core partial update is unavailable on this Core profile.");
                }
                requireValue(
                        provider.partialUpdateOwnedModel(rawModel, nonNullRequest), "Core owned model partial update");
            }
        }

        @Override
        public void close() {
            synchronized (parent) {
                if (closed) return;
                requireValue(provider.closeOwnedModel(rawModel), "Core owned model close");
                closed = true;
                parent.children.remove(this);
            }
        }

        private CoreStructuralSnapshot drawableSnapshot() {
            return read(() -> {
                if (!drawableGeometryAvailable()) {
                    throw new UnsupportedOperationException(
                            "Core Drawable geometry reads are unavailable on this Core profile.");
                }
                return projectSnapshot();
            });
        }

        private CoreStructuralSnapshot relationSnapshot() {
            return read(() -> {
                if (!fullStructureAvailable()) {
                    throw new UnsupportedOperationException(
                            "Core Glue and Deformer relation reads are unavailable on this Core profile.");
                }
                return projectSnapshot();
            });
        }

        private CoreStructuralSnapshot offscreenSnapshot() {
            return read(() -> {
                if (!provider.capabilities().offscreenRendering()) {
                    throw new UnsupportedOperationException(
                            "Core OffscreenRendering reads are unavailable on this Core profile.");
                }
                return projectSnapshot();
            });
        }

        private boolean drawableGeometryAvailable() {
            return CorePublicApiSelectorContract.capabilityIdsFor(provider.artifactProfile())
                    .orElseThrow()
                    .contains(CorePublicApiSelectorContract.DRAWABLE_GEOMETRY_CAPABILITY_ID);
        }

        private boolean fullStructureAvailable() {
            return CorePublicApiSelectorContract.capabilityIdsFor(provider.artifactProfile())
                    .orElseThrow()
                    .contains(CorePublicApiSelectorContract.DEFORMER_GLUE_GEOMETRY_CAPABILITY_ID);
        }

        private CoreStructuralSnapshot projectSnapshot() {
            return callSites.project(rawModel, 0L, "owned-moc", provider.providerId(), provider.artifactProfile());
        }

        private <T> T read(final java.util.function.Supplier<T> operation) {
            synchronized (parent) {
                requireOpen();
                try {
                    return operation.get();
                } catch (CoreStructuralValidationException | IllegalArgumentException exception) {
                    throw new IllegalStateException("Core owned model read failed safely: " + exception);
                }
            }
        }

        private void requireOpen() {
            if (closed) {
                throw new IllegalStateException("Owned model is closed.");
            }
        }
    }

    private OwnedCanvasInfo toCanvas(final CoreCanvasSnapshot canvas) {
        return new OwnedCanvasInfo(
                canvas.widthPixels(),
                canvas.heightPixels(),
                canvas.originXPixels(),
                canvas.originYPixels(),
                canvas.pixelsPerUnit());
    }

    private static <T> T requireValue(final CoreProviderResult<T> result, final String feature) {
        final CoreProviderFailure failure =
                Objects.requireNonNull(result, "result").failure().orElse(null);
        if (failure == null) {
            return result.value().orElseThrow();
        }
        if (failure.code() == CoreProviderFailure.Code.ADAPTER_UNAVAILABLE
                || failure.code() == CoreProviderFailure.Code.EVIDENCE_REJECTED) {
            throw new UnsupportedOperationException(feature + " is unavailable.");
        }
        throw new IllegalStateException(feature + " failed: " + failure.code());
    }

    private static <T> CoreProviderResult<T> failed(final CoreProviderFailure.Code code, final String message) {
        return CoreProviderResult.failed(new CoreProviderFailure(code, message));
    }
}
