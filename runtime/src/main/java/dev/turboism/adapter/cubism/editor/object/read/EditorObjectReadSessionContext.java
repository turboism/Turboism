package dev.turboism.adapter.cubism.editor.object.read;

import dev.turboism.adapter.cubism.core.CoreDrawableDefinition;
import dev.turboism.adapter.cubism.core.CoreEvaluatedJoin;
import dev.turboism.adapter.cubism.editor.object.composition.EditorCompositionReadSupport;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.resolver.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathAuthoringSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathBrushCatalogSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathDefaultBrushSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathLineInfoPickSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathSelectorContract;
import dev.turboism.mapping.verification.selector.EditorClipMaskReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.ColorComposition;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Shared read-session state, call-site lifecycle, and feature authorization context for Cubism
 * Editor object read collaborators.
 */
public final class EditorObjectReadSessionContext implements AutoCloseable {

    private final VerifiedMemberResolver resolver;
    private final BiConsumer<String, Object> currentGuard;
    private final CoreEvaluatedJoin evaluatedJoin;
    private final Function<String, Boolean> lazyPublish;
    private final EditorAuthoringTransactionCoordinator coordinator;

    private volatile GeneratedEditorObjectReadSessionCallSites callSites;
    private volatile VerifiedCallSiteBundle compositionBundle;
    private volatile EditorCompositionReadSupport compositionSupport;
    private volatile boolean closed;

    /**
     * Creates a new editor object read session context.
     *
     * @param resolver verified host member resolver
     * @param currentGuard guard verifying that the model handle is still current
     * @param evaluatedJoin optional Core evaluated join
     * @param lazyPublish optional lazy publish callback for Core evaluated data
     * @param coordinator optional authoring transaction coordinator
     */
    public EditorObjectReadSessionContext(
            final VerifiedMemberResolver resolver,
            final BiConsumer<String, Object> currentGuard,
            final CoreEvaluatedJoin evaluatedJoin,
            final Function<String, Boolean> lazyPublish,
            final EditorAuthoringTransactionCoordinator coordinator) {
        this.resolver = resolver;
        this.currentGuard = currentGuard;
        this.evaluatedJoin = evaluatedJoin;
        this.lazyPublish = lazyPublish;
        this.coordinator = coordinator;
    }

    /**
     * Returns the prebound read-session call sites, binding them lazily on first use.
     *
     * @return prebound read-session call sites
     */
    public GeneratedEditorObjectReadSessionCallSites handles() {
        final GeneratedEditorObjectReadSessionCallSites current = callSites;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("EditorObjectReadCore is closed.");
            }
            if (callSites == null) {
                callSites = GeneratedEditorObjectReadSessionCallSites.bind(resolver);
            }
            return callSites;
        }
    }

    /**
     * Returns the prebound composition read helper, binding it lazily on first use.
     *
     * @return prebound composition read helper
     */
    public EditorCompositionReadSupport composition() {
        final EditorCompositionReadSupport current = compositionSupport;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("EditorObjectReadCore is closed.");
            }
            if (compositionSupport == null) {
                compositionSupport = VerifiedCallSiteBundle.build(resolver, bundle -> {
                    compositionBundle = bundle;
                    return EditorCompositionReadSupport.bind(bundle);
                });
            }
            return compositionSupport;
        }
    }

    /** Releases any prebound native call-site handles held by this read session. */
    @Override
    public synchronized void close() {
        closed = true;
        final GeneratedEditorObjectReadSessionCallSites current = callSites;
        callSites = null;
        if (current != null) {
            current.close();
        }
        final VerifiedCallSiteBundle currentCompositionBundle = compositionBundle;
        compositionBundle = null;
        compositionSupport = null;
        if (currentCompositionBundle != null) {
            currentCompositionBundle.close();
        }
    }

    /**
     * Returns whether this read session has been closed.
     *
     * @return {@code true} if closed
     */
    public boolean isClosed() {
        return closed;
    }

    /**
     * Returns the verified member resolver bound to this read session.
     *
     * @return verified member resolver
     */
    public VerifiedMemberResolver resolver() {
        return resolver;
    }

    /**
     * Returns the optional authoring transaction coordinator.
     *
     * @return authoring transaction coordinator, or {@code null}
     */
    public EditorAuthoringTransactionCoordinator coordinator() {
        return coordinator;
    }

    /**
     * Verifies that the supplied model handle is still current for the given document identity.
     *
     * @param identity document identity
     * @param model live host model
     */
    public void requireCurrent(final String identity, final Object model) {
        currentGuard.accept(identity, model);
    }

    /**
     * Returns whether a source batch transaction is currently active.
     *
     * @return {@code true} when a source batch is active
     */
    public boolean sourceBatchActive() {
        return coordinator != null && coordinator.sourceBatchActive();
    }

    /**
     * Returns whether the resolver is bound to an exact reviewed Cubism Editor artifact.
     *
     * @return {@code true} when the host is an exact reviewed generation
     */
    public boolean reviewedGenerationAdmitted() {
        Objects.requireNonNull(resolver, "resolver");
        return !resolver.isCompatibilityBinding()
                && ReviewedHostArtifacts.reviewedCubismVersions().contains(resolver.cubismVersion());
    }

    /** Verifies authorization for ArtMesh and Deformer read projections. */
    public void requireAuthorized() {
        if (!resolver.authorizesFeature(
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectReadSelectorContract.CAPABILITY_ID,
                EditorObjectReadSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtMesh and Deformer reads require exact verified host evidence.");
        }
    }

    /** Verifies authorization for ArtMesh clip-mask read projections. */
    public void requireClipMaskReadAuthorized() {
        if (!resolver.authorizesFeature(
                        EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorObjectReadSelectorContract.CAPABILITY_ID,
                        EditorObjectReadSelectorContract.REQUIRED_ALIASES)
                || !resolver.authorizesFeature(
                        EditorClipMaskReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorClipMaskReadSelectorContract.CAPABILITY_ID,
                        EditorClipMaskReadSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtMesh clip-mask reads require independent exact verified host evidence.");
        }
    }

    /** Verifies authorization for ArtPath read projections. */
    public void requireArtPathReadAuthorized() {
        if (!resolver.authorizesFeature(
                EditorArtPathSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathSelectorContract.CAPABILITY_ID,
                EditorArtPathSelectorContract.READ_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath reads require exact verified Cubism 5.0+ host evidence.");
        }
    }

    /** Verifies authorization for ArtPath authoring read/write projections. */
    public void requireArtPathAuthoringAuthorized() {
        requireArtPathReadAuthorized();
        if (!resolver.authorizesFeature(
                EditorArtPathAuthoringSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathAuthoringSelectorContract.CAPABILITY_ID,
                EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES)) {
            throw EditorObjectReadProjectionOps.unavailable(
                    "Editor ArtPath authoring requires exact verified Cubism 5.0+ host evidence.");
        }
    }

    /** Verifies authorization for ArtPath brush catalog reads. */
    public void requireArtPathBrushCatalogAuthorized() {
        if (!reviewedGenerationAdmitted()
                || !resolver.authorizesFeature(
                        EditorArtPathBrushCatalogSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathBrushCatalogSelectorContract.CAPABILITY_ID,
                        EditorArtPathBrushCatalogSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath brush catalog requires exact verified Cubism 5.0+ host evidence.");
        }
    }

    /** Verifies authorization for ArtPath default brush setting reads. */
    public void requireArtPathDefaultBrushReadAuthorized() {
        if (!reviewedGenerationAdmitted()
                || !resolver.authorizesFeature(
                        EditorArtPathDefaultBrushSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathDefaultBrushSelectorContract.CAPABILITY_ID,
                        EditorArtPathDefaultBrushSelectorContract.READ_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath default brush settings require exact verified Cubism 5.0+ host evidence.");
        }
    }

    /** Verifies authorization for ArtPath line info picking. */
    public void requireArtPathLineInfoPickAuthorized() {
        if (!reviewedGenerationAdmitted()
                || !resolver.authorizesFeature(
                        EditorArtPathLineInfoPickSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathLineInfoPickSelectorContract.CAPABILITY_ID,
                        EditorArtPathLineInfoPickSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath line info picking requires exact verified Cubism 5.0+ host evidence.");
        }
    }

    /**
     * Reads evaluated Core drawable data for the given document identity and drawable ID.
     *
     * @param identity document identity
     * @param id drawable identifier
     * @return Core drawable definition
     */
    public CoreDrawableDefinition evaluated(final String identity, final String id) {
        if (evaluatedJoin == null) {
            throw new IllegalStateException("Core evaluated data is unavailable: no Core evaluated join is installed.");
        }
        try {
            return evaluatedJoin.evaluated(identity).drawable(id);
        } catch (IllegalStateException unavailable) {
            if (lazyPublish == null || !unavailable.getMessage().contains("No verified active Core model")) {
                throw unavailable;
            }
            if (!lazyPublish.apply(identity)) {
                throw unavailable;
            }
            // Retried once after a successful lazy publish; any further failure propagates.
            return evaluatedJoin.evaluated(identity).drawable(id);
        }
    }

    /**
     * Derives an ArtPath's legacy blend mode from its host color composition.
     *
     * @param artPathSource the art path source
     * @return the art path blend mode
     */
    public BlendMode artPathBlendMode(final Object artPathSource) {
        return composition().artPathBlendMode(artPathSource);
    }

    /**
     * Decodes an ArtPath's host color composition.
     *
     * @param artPathSource the art path source
     * @return the art path color composition
     */
    public ColorComposition artPathColorComposition(final Object artPathSource) {
        return composition().artPathColorComposition(artPathSource);
    }
}
