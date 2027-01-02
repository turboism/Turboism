package dev.turboism.adapter.host.connect;

import static dev.turboism.adapter.host.connect.VerifiedHostAdapterConnectorSupport.closeAfterFailure;

import dev.turboism.adapter.HostVerificationEvidence;
import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.core.CoreVersionExpectation;
import dev.turboism.adapter.cubism.core.RuntimeCoreModelBackend;
import dev.turboism.adapter.cubism.editor.EditorBackedCubismModelAccess;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasDataModelCapture;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutProvider;
import dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasLayoutProvider;
import dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract;
import dev.turboism.adapter.ui.OffCanvasBackgroundHostAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.BoundingBoxOverlayButtonVerificationManifest;
import dev.turboism.mapping.verification.CanvasOverlayVerificationManifest;
import dev.turboism.mapping.verification.EditorModelAdmissionEvidence;
import dev.turboism.mapping.verification.EmbeddedPanelVerificationManifest;
import dev.turboism.mapping.verification.MainToolbarVerificationManifest;
import dev.turboism.mapping.verification.ProjectWorkspaceVerificationManifest;
import dev.turboism.mapping.verification.SliceRegistry;
import dev.turboism.mapping.verification.TopMenuVerificationManifest;
import dev.turboism.mapping.verification.UiEmbeddedPanelAliases;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.SliceContract;
import dev.turboism.mapping.verification.jar.ArtifactJarSession;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import dev.turboism.mapping.verification.resolver.SliceResolverFactory;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.ui.action.EditorUiActionRouter;
import dev.turboism.ui.appearance.AppearanceHostProvider;
import dev.turboism.ui.appearance.FlatLafAppearanceHostProvider;
import dev.turboism.ui.appearance.SwingFlatLafHostOperations;
import dev.turboism.ui.appearance.UnavailableAppearanceHostProvider;
import dev.turboism.ui.panel.RecentProjectBoardHostOperations;
import dev.turboism.ui.resource.CubismNativeIconResolver;
import dev.turboism.ui.resource.DisplayScaleSampler;
import dev.turboism.ui.resource.RuntimeUiResourceService;
import dev.turboism.ui.toolbar.ProjectFileCompletionSource;
import java.awt.Color;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Wiring-task scheduling, slice resolution, admission evidence, core/appearance material, and
 * diagnostic helpers for {@code VerifiedHostAdapterConnector}.
 */
public final class VerifiedHostAdapterWiringSupport {

    private VerifiedHostAdapterWiringSupport() {}

    /**
     * Value paired with its elapsed wall-clock duration in milliseconds.
     *
     * @param <T> resolved value type
     * @param value resolved value
     * @param durationMillis elapsed execution time in milliseconds
     */
    public record TimedValue<T>(T value, long durationMillis) {}

    /** Tracked submitted wiring task so unstarted work can be cancelled safely on failure. */
    public static final class SubmittedTask {
        final AtomicBoolean started = new AtomicBoolean();
        Future<?> future;
    }

    /**
     * Outcome of resolving an optional editor-command slice.
     *
     * @param resolver resolved member resolver, or {@code null}
     * @param status diagnostic status token ({@code "ready"}, {@code "absent"}, or {@code "degraded"})
     */
    public record EditorCommandSliceResolution(VerifiedMemberResolver resolver, String status) {}

    /** Factory seam for resolving a single verification slice. */
    @FunctionalInterface
    public interface SliceResolverSupplier {
        /**
         * Creates a member resolver for {@code slice}.
         *
         * @param slice verification slice
         * @return resolved member resolver, or {@code null}
         * @throws Exception if resolution fails
         */
        VerifiedMemberResolver create(HostVerificationEvidence.Slice slice) throws Exception;
    }

    /** Factory seam for constructing compatibility-bound admission evidence. */
    @FunctionalInterface
    public interface CompatEvidenceFactory<T> {
        /**
         * Builds admission evidence for a compatibility-bound slice.
         *
         * @param contract admitted slice contract
         * @param artifact measured live artifact digest
         * @return admission evidence instance
         */
        T create(SliceContract contract, HostArtifactDigest artifact);
    }

    /**
     * Submits {@code work} to {@code lane} while joining {@code parentScope}, falling back to
     * inline execution if the lane is absent or saturated.
     *
     * @param <T> task result type
     * @param lane optional wiring executor
     * @param parentScope parent artifact JAR session scope
     * @param submitted mutable list tracking submitted tasks for failure drainage
     * @param work work callable
     * @return future yielding the timed result
     */
    public static <T> Future<TimedValue<T>> submitWiringTask(
            final ExecutorService lane,
            final ArtifactJarSession.Scope parentScope,
            final List<SubmittedTask> submitted,
            final Callable<T> work) {
        final SubmittedTask task = new SubmittedTask();
        final Callable<TimedValue<T>> timed = () -> {
            if (!task.started.compareAndSet(false, true)) {
                return null;
            }
            final long startedAt = System.nanoTime();
            try (ArtifactJarSession ignored = ArtifactJarSession.join(parentScope)) {
                final T value = work.call();
                return new TimedValue<>(value, (System.nanoTime() - startedAt) / 1_000_000L);
            }
        };
        if (lane != null) {
            try {
                final Future<TimedValue<T>> future = lane.submit(timed);
                task.future = future;
                submitted.add(task);
                return future;
            } catch (RejectedExecutionException saturated) {
                // Fall back to inline execution if the bounded lane is saturated.
            }
        }
        final FutureTask<TimedValue<T>> inline = new FutureTask<>(timed);
        inline.run();
        return inline;
    }

    /**
     * Awaits a timed future, unwrapping {@link ExecutionException} and restoring interrupt status.
     *
     * @param <T> result type
     * @param future future to await
     * @return timed value
     * @throws Throwable underlying task failure or interruption
     */
    public static <T> TimedValue<T> awaitTimed(final Future<TimedValue<T>> future) throws Throwable {
        try {
            return future.get();
        } catch (ExecutionException execution) {
            throw execution.getCause() != null ? execution.getCause() : execution;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw interrupted;
        }
    }

    /**
     * Awaits a timed future and appends its duration to {@code timeline} when both {@code timeline}
     * and {@code step} are non-null.
     *
     * @param <T> result type
     * @param future future to await
     * @param timeline optional timeline buffer
     * @param step optional step label
     * @return resolved value
     * @throws Throwable underlying task failure or interruption
     */
    public static <T> T awaitStep(final Future<TimedValue<T>> future, final StringBuilder timeline, final String step)
            throws Throwable {
        final TimedValue<T> timed = awaitTimed(future);
        if (timeline != null && step != null) {
            appendStepMillis(timeline, step, timed.durationMillis());
        }
        return timed.value();
    }

    /**
     * Resolves embedded-panel admission evidence for {@code slice} and {@code resolver}, returning
     * {@code null} when a compatibility binding does not support workspace layout hosting.
     *
     * @param slice embedded-panel verification slice
     * @param resolver resolved member resolver
     * @return admission evidence, or {@code null} when unsupported
     * @throws Exception if admission computation fails
     */
    public static EmbeddedPanelVerificationManifest.AdmissionEvidence embeddedPanelAdmission(
            final HostVerificationEvidence.Slice slice, final VerifiedMemberResolver resolver) throws Exception {
        if (resolver.isCompatibilityBinding()
                && !dev.turboism.ui.workspace.layout.VerifiedWorkspaceLayoutHostProvider.supports(resolver)) {
            return null;
        }
        return sliceAdmissionEvidence(
                slice,
                EmbeddedPanelVerificationManifest::admissionForArtifact,
                (contract, artifact) -> new EmbeddedPanelVerificationManifest.AdmissionEvidence(
                        contract.declaredVersion(), artifact.size(), artifact.sha256(), contract.adapterSliceId()));
    }

    /**
     * Submits an optional verification slice resolution onto the wiring executor lane.
     *
     * @param lane wiring executor
     * @param parentScope parent artifact jar scope
     * @param submitted list tracking submitted tasks for cancellation
     * @param slice optional verification slice
     * @param resolverFactory optional slice resolver factory
     * @return future yielding the timed resolved member resolver, or {@code null}
     */
    public static Future<TimedValue<VerifiedMemberResolver>> submitOptionalSliceResolver(
            final ExecutorService lane,
            final ArtifactJarSession.Scope parentScope,
            final List<SubmittedTask> submitted,
            final Optional<HostVerificationEvidence.Slice> slice,
            final SliceResolverSupplier resolverFactory) {
        return submitWiringTask(lane, parentScope, submitted, () -> optionalSliceResolver(slice, resolverFactory));
    }

    /**
     * Submits optional bounding-box overlay wiring onto the wiring executor lane.
     *
     * @param lane wiring executor
     * @param parentScope parent artifact jar scope
     * @param submitted list tracking submitted tasks for cancellation
     * @param evidence verification evidence
     * @param resolverFactory optional overlay resolver factory
     * @param enabled whether overlay UI resources are enabled
     * @return future yielding the timed overlay material
     */
    public static Future<TimedValue<OverlayMaterial>> submitOptionalOverlay(
            final ExecutorService lane,
            final ArtifactJarSession.Scope parentScope,
            final List<SubmittedTask> submitted,
            final HostVerificationEvidence evidence,
            final SliceResolverSupplier resolverFactory,
            final boolean enabled) {
        return submitWiringTask(
                lane, parentScope, submitted, () -> optionalOverlayMaterial(evidence, resolverFactory, enabled));
    }

    /**
     * Submits optional canvas overlay wiring onto the wiring executor lane.
     *
     * @param lane wiring executor
     * @param parentScope parent artifact jar scope
     * @param submitted list tracking submitted tasks for cancellation
     * @param evidence verification evidence
     * @param resolverFactory optional canvas overlay resolver factory
     * @return future yielding the timed canvas overlay material
     */
    public static Future<TimedValue<CanvasOverlayMaterial>> submitOptionalCanvasOverlay(
            final ExecutorService lane,
            final ArtifactJarSession.Scope parentScope,
            final List<SubmittedTask> submitted,
            final HostVerificationEvidence evidence,
            final SliceResolverSupplier resolverFactory) {
        return submitWiringTask(
                lane, parentScope, submitted, () -> optionalCanvasOverlayMaterial(evidence, resolverFactory));
    }

    /**
     * Submits an optional editor-command slice resolution onto the wiring executor lane.
     *
     * @param lane wiring executor
     * @param parentScope parent artifact jar scope
     * @param submitted list tracking submitted tasks for cancellation
     * @param sliceName diagnostic slice name
     * @param slice optional verification slice
     * @param resolverFactory optional slice resolver factory
     * @return future yielding the timed slice resolution
     */
    public static Future<TimedValue<EditorCommandSliceResolution>> submitOptionalSlice(
            final ExecutorService lane,
            final ArtifactJarSession.Scope parentScope,
            final List<SubmittedTask> submitted,
            final String sliceName,
            final Optional<HostVerificationEvidence.Slice> slice,
            final SliceResolverSupplier resolverFactory) {
        return submitWiringTask(
                lane, parentScope, submitted, () -> optionalEditorCommandResolver(sliceName, slice, resolverFactory));
    }

    /**
     * Resolves an optional editor-command slice, degrading safely on non-fatal failure.
     *
     * @param sliceName diagnostic slice name
     * @param slice optional verification slice
     * @param resolverFactory optional slice resolver factory
     * @return resolution result with status token
     */
    public static EditorCommandSliceResolution optionalEditorCommandResolver(
            final String sliceName,
            final Optional<HostVerificationEvidence.Slice> slice,
            final SliceResolverSupplier resolverFactory) {
        if (slice.isEmpty() || resolverFactory == null) {
            return new EditorCommandSliceResolution(null, "absent");
        }
        try {
            final VerifiedMemberResolver resolved = resolverFactory.create(slice.orElseThrow());
            return new EditorCommandSliceResolution(resolved, resolved == null ? "absent" : "ready");
        } catch (Exception | LinkageError failure) {
            RuntimeDiagnostics.warn(
                    "host-bind",
                    "Editor command slice " + sliceName + " degraded: "
                            + failure.getClass().getSimpleName());
            return new EditorCommandSliceResolution(null, "degraded");
        }
    }

    /**
     * Awaits an optional editor-command slice future and appends timing and status to
     * {@code timeline}.
     *
     * @param future future yielding the slice resolution
     * @param timeline optional timeline buffer
     * @param step optional step label
     * @return resolved member resolver, or {@code null}
     * @throws Throwable underlying failure
     */
    public static VerifiedMemberResolver awaitEditorCommandSlice(
            final Future<TimedValue<EditorCommandSliceResolution>> future,
            final StringBuilder timeline,
            final String step)
            throws Throwable {
        final TimedValue<EditorCommandSliceResolution> timed = awaitTimed(future);
        final EditorCommandSliceResolution resolution = timed.value();
        if (timeline != null && step != null) {
            timeline.append(' ')
                    .append(step)
                    .append('=')
                    .append(timed.durationMillis())
                    .append('(')
                    .append(resolution.status())
                    .append(')');
        }
        return resolution.resolver();
    }

    /**
     * Cancels unstarted wiring tasks and drains running tasks, merging secondary failures with
     * fatal errors prioritized.
     *
     * @param submitted tasks submitted during wiring
     * @param primaryFailure primary failure that triggered teardown
     * @return combined failure
     */
    public static Throwable drainSubmittedTasks(final List<SubmittedTask> submitted, final Throwable primaryFailure) {
        Throwable combined = primaryFailure;
        for (final SubmittedTask task : submitted) {
            // Only cancel tasks that have not started running. Calling Future.cancel(false) on an
            // already-running FutureTask transitions it to CANCELLED and suppresses any fatal Error
            // thrown by the worker thread.
            if (task.started.compareAndSet(false, true)) {
                task.future.cancel(false);
            }
        }
        for (final SubmittedTask task : submitted) {
            if (task.future.isCancelled()) {
                continue;
            }
            try {
                task.future.get();
            } catch (CancellationException ignored) {
                // Unstarted task cancelled cleanly.
            } catch (ExecutionException execution) {
                final Throwable cause = execution.getCause() != null ? execution.getCause() : execution;
                combined = FatalErrors.mergeForCleanup(combined, cause);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                combined = FatalErrors.mergeForCleanup(combined, interrupted);
            }
        }
        return combined;
    }

    /**
     * Constructs a verified texture-atlas layout provider when the resolver authorizes the profile.
     *
     * @param resolver verified editor member resolver
     * @param sessionId active host session identifier
     * @param capture texture-atlas data model capture
     * @param ambientScopeActive ambient authoring-scope supplier
     * @param authoringWriter optional authoring writer
     * @return texture-atlas layout provider, or {@code null} when unauthorized
     */
    public static TextureAtlasLayoutProvider textureAtlasProvider(
            final VerifiedMemberResolver resolver,
            final String sessionId,
            final TextureAtlasDataModelCapture capture,
            final BooleanSupplier ambientScopeActive,
            final EditorAuthoringWriter authoringWriter) {
        final VerifiedTextureAtlasSelectorContract.Profile profile = VerifiedTextureAtlasSelectorContract.profileFor(
                        resolver.admittedCubismVersion())
                .orElse(null);
        if (profile == null) {
            return null;
        }
        return resolver.authorizesFeature(
                        VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                        VerifiedTextureAtlasSelectorContract.CAPABILITY_ID,
                        profile.requiredAliases())
                ? new VerifiedTextureAtlasLayoutProvider(
                        resolver, sessionId, capture, profile, ambientScopeActive, authoringWriter)
                : null;
    }

    /**
     * Ambient authoring-transaction observation for the texture-atlas layout apply.
     *
     * @param modelAccess bound model access
     * @return supplier reporting whether an ambient authoring scope is active
     */
    public static BooleanSupplier ambientAuthoringScopeAccess(final CubismModelAccess modelAccess) {
        return modelAccess instanceof EditorBackedCubismModelAccess editorAccess
                ? editorAccess::ambientAuthoringScopeActive
                : () -> false;
    }

    /**
     * Returns the authoring writer owned by {@code modelAccess}, or {@code null}.
     *
     * @param modelAccess bound model access
     * @return authoring writer, or {@code null}
     */
    public static EditorAuthoringWriter authoringWriterAccess(final CubismModelAccess modelAccess) {
        return modelAccess instanceof EditorBackedCubismModelAccess editorAccess
                ? editorAccess.authoringWriter()
                : null;
    }

    /**
     * Dispatch seam: slices carrying an admitted compatible {@link SliceContract} create a
     * compatibility-bound resolver; everything else keeps the exact reviewed path unchanged.
     *
     * @param slice verification slice
     * @param factory slice resolver factory
     * @return resolved member resolver
     * @throws IOException if artifact inspection fails
     */
    public static VerifiedMemberResolver resolverForSlice(
            final HostVerificationEvidence.Slice slice, final SliceResolverFactory factory) throws IOException {
        final SliceContract contract =
                slice.contract().filter(SliceContract::compatible).orElse(null);
        return contract == null
                ? factory.create(slice.reviewedRecord(), slice.verifiedArtifact(), slice.hostClassLoader())
                : factory.createCompatible(
                        slice.reviewedRecord(), slice.verifiedArtifact(), slice.hostClassLoader(), contract);
    }

    /**
     * Admission evidence for a slice: exact slices keep the manifest's reviewed-artifact lookup;
     * compatibility-bound slices report the host-declared version and measured live artifact digest.
     *
     * @param <T> admission evidence type
     * @param slice verification slice
     * @param exactEvidence exact-slice evidence factory
     * @param compatEvidence compatibility-slice evidence factory
     * @return admission evidence
     * @throws IOException if digest calculation fails
     */
    public static <T> T sliceAdmissionEvidence(
            final HostVerificationEvidence.Slice slice,
            final Function<HostArtifactDigest, T> exactEvidence,
            final CompatEvidenceFactory<T> compatEvidence)
            throws IOException {
        final HostArtifactDigest artifact = HostArtifactDigestCache.cached(slice.verifiedArtifact());
        final SliceContract contract =
                slice.contract().filter(SliceContract::compatible).orElse(null);
        return contract == null ? exactEvidence.apply(artifact) : compatEvidence.create(contract, artifact);
    }

    /**
     * Builds editor-model admission evidence for {@code slice}.
     *
     * @param slice editor-model verification slice
     * @param resolver resolved member resolver
     * @return editor-model admission evidence
     */
    public static EditorModelAdmissionEvidence editorAdmission(
            final HostVerificationEvidence.Slice slice, final VerifiedMemberResolver resolver) {
        try {
            final SliceContract contract =
                    slice.contract().filter(SliceContract::compatible).orElse(null);
            if (contract != null) {
                final HostArtifactDigest actual = HostArtifactDigestCache.cached(slice.verifiedArtifact());
                return new EditorModelAdmissionEvidence(
                        contract.declaredVersion(), actual.size(), actual.sha256(), contract.adapterSliceId());
            }
            return EditorModelAdmissionEvidence.forArtifact(HostArtifactDigestCache.cached(slice.verifiedArtifact()));
        } catch (IOException missingTestArtifact) {
            return EditorModelAdmissionEvidence.forResolver(resolver);
        }
    }

    /**
     * Admits the Cubism Core runtime backend from {@code evidence} when present.
     *
     * @param evidence host verification evidence
     * @return admitted core backend, or {@code null} when absent
     * @throws Exception if core admission fails
     */
    public static RuntimeCoreModelBackend coreMaterial(final HostVerificationEvidence evidence) throws Exception {
        if (evidence.coreRuntime().isEmpty()) return null;
        final HostVerificationEvidence.Slice slice = evidence.coreRuntime().orElseThrow();
        final VerifiedMemberResolver resolver =
                resolverForSlice(slice, SliceRegistry.CORE_PUBLIC_API.resolverFactory());
        final var admission = RuntimeCoreModelBackend.admit(
                resolver, CoreVersionExpectation.reviewedProfile(resolver.admittedCubismVersion()));
        if (!admission.isSuccess()) {
            final var failure = admission.failure().orElseThrow();
            throw new IllegalArgumentException("Verified Cubism Core runtime admission failed safely: " + failure.code()
                    + ": " + failure.message());
        }
        return admission.value().orElseThrow();
    }

    /**
     * Reports where host-admission wiring spent its time; one line per connect.
     *
     * @param timeline accumulated step timings
     * @param mark end timestamp in nanoseconds
     * @param startedAt start timestamp in nanoseconds
     */
    public static void logWiringTimeline(final StringBuilder timeline, final long mark, final long startedAt) {
        RuntimeDiagnostics.info(
                "host-bind", "Host wiring timeline:" + timeline + " totalMs=" + (mark - startedAt) / 1_000_000L);
    }

    /**
     * Records a wiring step duration onto {@code timeline} and returns the new mark timestamp.
     *
     * @param timeline timeline buffer
     * @param step step label
     * @param previousMark previous timestamp in nanoseconds
     * @return current timestamp in nanoseconds
     */
    public static long wiringStep(final StringBuilder timeline, final String step, final long previousMark) {
        final long now = System.nanoTime();
        appendStepMillis(timeline, step, (now - previousMark) / 1_000_000L);
        return now;
    }

    /**
     * Appends one {@code step=millis} token to {@code timeline}.
     *
     * @param timeline timeline buffer
     * @param step step label
     * @param millis elapsed milliseconds
     */
    public static void appendStepMillis(final StringBuilder timeline, final String step, final long millis) {
        timeline.append(' ').append(step).append('=').append(millis);
    }

    /**
     * Logs a toolbar debug diagnostic message.
     *
     * @param message diagnostic message
     */
    public static void diag(final String message) {
        RuntimeDiagnostics.debug("toolbar", message);
    }

    /**
     * Creates the production UI resource owner backed by native Cubism icons and display scale.
     *
     * @param panelResolver embedded panel member resolver
     * @param adapters runtime host adapters
     * @return connected UI resource service
     */
    public static RuntimeUiResourceService productionUiResourceOwner(
            final VerifiedMemberResolver panelResolver, final RuntimeHostAdapters adapters) {
        CubismNativeIconResolver iconResolver = null;
        try {
            iconResolver = CubismNativeIconResolver.preload(panelResolver, UiEmbeddedPanelAliases.APP_CONTROLLER_CLASS);
            return RuntimeUiResourceService.connected(
                    iconResolver,
                    () -> {
                        final var result = adapters.themeStatus().themeStatus();
                        return result != null && result.isAvailable()
                                ? result.value().orElse(Optional.empty())
                                : Optional.empty();
                    },
                    DisplayScaleSampler::samplePercent);
        } catch (RuntimeException | LinkageError optionalFailure) {
            // The resolver is not yet owned by RuntimeUiResourceService when construction fails.
            // Release it here so optional icon failure cannot leak a partially-created cache.
            closeAfterFailure(optionalFailure, iconResolver);
            throw optionalFailure;
        }
    }

    /**
     * Attaches recent-project board host operations to {@code adapters} when both panel resolver
     * and action router are available.
     *
     * @param panelResolver embedded panel member resolver, or {@code null}
     * @param actionRouter editor UI action router, or {@code null}
     * @param locale effective locale supplier
     * @param projectFileLifecycle project file completion source
     * @param adapters base runtime host adapters
     * @return enriched runtime host adapters
     */
    public static RuntimeHostAdapters boardHost(
            final VerifiedMemberResolver panelResolver,
            final EditorUiActionRouter actionRouter,
            final Supplier<Locale> locale,
            final ProjectFileCompletionSource projectFileLifecycle,
            final RuntimeHostAdapters adapters) {
        if (panelResolver == null || actionRouter == null) {
            return adapters;
        }
        return RuntimeHostAdapters.withRecentProjectBoard(
                adapters,
                new RecentProjectBoardHostOperations(panelResolver, actionRouter, locale, projectFileLifecycle));
    }

    /**
     * Returns an unavailable appearance host provider.
     *
     * @return unavailable appearance provider
     */
    public static AppearanceHostProvider unavailableAppearanceProvider() {
        return new UnavailableAppearanceHostProvider();
    }

    /**
     * Constructs the production appearance host provider for {@code slice}.
     *
     * @param slice project/workspace verification slice
     * @return appearance host provider
     * @throws Exception if artifact inspection fails
     */
    public static AppearanceHostProvider productionAppearanceProvider(final HostVerificationEvidence.Slice slice)
            throws Exception {
        if (!Files.isRegularFile(slice.verifiedArtifact())) {
            return unavailableAppearanceProvider();
        }
        // Compatibility-bound slices resolve the provider against the admitted
        // contract's source version; exact slices keep the artifact lookup.
        final String version = slice.contract().isPresent()
                ? slice.contract().orElseThrow().sourceVersion()
                : ProjectWorkspaceVerificationManifest.versionForArtifact(
                        HostArtifactDigestCache.cached(slice.verifiedArtifact()));
        // Preserve ordinary theme application for compatibility-bound, unreviewed artifacts;
        // their native background keeps the early-bootstrap restart fallback.
        final Consumer<Color> refreshBackground =
                ReviewedHostArtifacts.isReviewed(HostArtifactDigestCache.cached(slice.verifiedArtifact()))
                        ? new OffCanvasBackgroundHostAccess(slice.verifiedArtifact(), slice.hostClassLoader())
                        : background -> {};
        return productionAppearanceProviderForVersion(
                version, new SwingFlatLafHostOperations(slice.hostClassLoader(), refreshBackground));
    }

    /**
     * Constructs the production appearance host provider for an explicit Cubism version.
     *
     * @param version admitted Cubism version
     * @param hostOperations FlatLaf host operations
     * @return appearance host provider
     */
    public static AppearanceHostProvider productionAppearanceProviderForVersion(
            final String version, final FlatLafAppearanceHostProvider.HostOperations hostOperations) {
        if (!ReviewedHostArtifacts.admitsFullRuntime(version)) {
            return unavailableAppearanceProvider();
        }
        return new FlatLafAppearanceHostProvider(version, hostOperations);
    }

    /**
     * Verified main-toolbar slice material.
     *
     * @param resolver member resolver
     * @param admission admission evidence
     */
    public record ToolbarMaterial(
            VerifiedMemberResolver resolver, MainToolbarVerificationManifest.AdmissionEvidence admission) {}

    /**
     * Verified top-menu slice material.
     *
     * @param resolver member resolver
     * @param admission admission evidence
     */
    public record TopMenuMaterial(
            VerifiedMemberResolver resolver, TopMenuVerificationManifest.AdmissionEvidence admission) {}

    /**
     * Verified bounding-box overlay button slice material.
     *
     * @param resolver member resolver
     * @param admission admission evidence
     */
    public record OverlayMaterial(
            VerifiedMemberResolver resolver,
            BoundingBoxOverlayButtonVerificationManifest.AdmissionEvidence admission) {}

    /**
     * Verified canvas-overlay slice material.
     *
     * @param resolver member resolver
     * @param admission admission evidence
     */
    public record CanvasOverlayMaterial(
            VerifiedMemberResolver resolver, CanvasOverlayVerificationManifest.AdmissionEvidence admission) {}

    /**
     * Builds main-toolbar slice material when the slice and dependencies are available.
     *
     * @param evidence host verification evidence
     * @param resolverFactory main-toolbar resolver factory, or {@code null}
     * @param enabled whether toolbar UI prerequisites are present
     * @return toolbar material, or {@code null}
     * @throws Exception if resolution fails
     */
    public static ToolbarMaterial toolbarMaterial(
            final HostVerificationEvidence evidence, final SliceResolverSupplier resolverFactory, final boolean enabled)
            throws Exception {
        if (evidence.mainToolbar().isEmpty() || resolverFactory == null || !enabled) {
            RuntimeDiagnostics.debug("toolbar", "Main toolbar integration is unavailable");
            return null;
        }
        final HostVerificationEvidence.Slice slice = evidence.mainToolbar().orElseThrow();
        return new ToolbarMaterial(
                resolverFactory.create(slice),
                sliceAdmissionEvidence(
                        slice,
                        MainToolbarVerificationManifest::admissionForArtifact,
                        (contract, artifact) -> new MainToolbarVerificationManifest.AdmissionEvidence(
                                contract.declaredVersion(),
                                artifact.size(),
                                artifact.sha256(),
                                contract.adapterSliceId())));
    }

    /**
     * Builds top-menu slice material when the slice and dependencies are available.
     *
     * @param evidence host verification evidence
     * @param resolverFactory top-menu resolver factory, or {@code null}
     * @param enabled whether top-menu prerequisites are present
     * @return top-menu material, or {@code null}
     * @throws Exception if resolution fails
     */
    public static TopMenuMaterial topMenuMaterial(
            final HostVerificationEvidence evidence, final SliceResolverSupplier resolverFactory, final boolean enabled)
            throws Exception {
        if (evidence.topMenu().isEmpty() || resolverFactory == null || !enabled) {
            return null;
        }
        final HostVerificationEvidence.Slice slice = evidence.topMenu().orElseThrow();
        return new TopMenuMaterial(
                resolverFactory.create(slice),
                sliceAdmissionEvidence(
                        slice,
                        TopMenuVerificationManifest::admissionForArtifact,
                        (contract, artifact) -> new TopMenuVerificationManifest.AdmissionEvidence(
                                contract.declaredVersion(),
                                artifact.size(),
                                artifact.sha256(),
                                contract.adapterSliceId())));
    }

    /**
     * Resolves an optional verification slice when both slice and factory are present.
     *
     * @param slice optional verification slice
     * @param resolverFactory optional resolver factory
     * @return resolved member resolver, or {@code null}
     * @throws Exception if resolution fails
     */
    public static VerifiedMemberResolver optionalSliceResolver(
            final Optional<HostVerificationEvidence.Slice> slice, final SliceResolverSupplier resolverFactory)
            throws Exception {
        if (slice.isEmpty() || resolverFactory == null) {
            return null;
        }
        return resolverFactory.create(slice.orElseThrow());
    }

    /**
     * Builds optional bounding-box overlay button material, returning {@code null} if unavailable.
     *
     * @param evidence host verification evidence
     * @param resolverFactory overlay resolver factory, or {@code null}
     * @param enabled whether UI resource prerequisites are present
     * @return overlay material, or {@code null}
     */
    public static OverlayMaterial optionalOverlayMaterial(
            final HostVerificationEvidence evidence,
            final SliceResolverSupplier resolverFactory,
            final boolean enabled) {
        try {
            if (evidence.boundingBoxOverlayButton().isEmpty() || resolverFactory == null || !enabled) {
                return null;
            }
            final HostVerificationEvidence.Slice slice =
                    evidence.boundingBoxOverlayButton().orElseThrow();
            return new OverlayMaterial(
                    resolverFactory.create(slice),
                    sliceAdmissionEvidence(
                            slice,
                            BoundingBoxOverlayButtonVerificationManifest::admissionForArtifact,
                            (contract, artifact) -> new BoundingBoxOverlayButtonVerificationManifest.AdmissionEvidence(
                                    contract.declaredVersion(), artifact.size(), artifact.sha256())));
        } catch (Exception unavailable) {
            return null;
        }
    }

    /**
     * Builds optional canvas-overlay material, returning {@code null} if unavailable.
     *
     * @param evidence host verification evidence
     * @param resolverFactory canvas-overlay resolver factory, or {@code null}
     * @return canvas-overlay material, or {@code null}
     */
    public static CanvasOverlayMaterial optionalCanvasOverlayMaterial(
            final HostVerificationEvidence evidence, final SliceResolverSupplier resolverFactory) {
        try {
            if (evidence.canvasOverlay().isEmpty() || resolverFactory == null) {
                return null;
            }
            final HostVerificationEvidence.Slice slice =
                    evidence.canvasOverlay().orElseThrow();
            return new CanvasOverlayMaterial(
                    resolverFactory.create(slice),
                    sliceAdmissionEvidence(
                            slice,
                            CanvasOverlayVerificationManifest::admissionForArtifact,
                            (contract, artifact) -> new CanvasOverlayVerificationManifest.AdmissionEvidence(
                                    contract.declaredVersion(), artifact.size(), artifact.sha256())));
        } catch (Exception unavailable) {
            return null;
        }
    }

    /**
     * The identity stamped into a menu-captured {@code ContextMenuSelection}: the live
     * document/model binding identity when a verified editor binding exists, or {@code "unbound"}.
     *
     * @param modelAccess bound model access
     * @return binding identity or {@code "unbound"}
     */
    public static String menuBindingIdentity(final CubismModelAccess modelAccess) {
        if (modelAccess instanceof EditorBackedCubismModelAccess editorAccess) {
            try {
                return editorAccess.currentBindingIdentity();
            } catch (RuntimeException unavailable) {
                // No verified modeling document/model is bound right now; stay unbound.
            }
        }
        return "unbound";
    }

    /**
     * Collects all non-null verified editor-UI resolvers into an immutable list.
     *
     * @param resolver primary editor resolver
     * @param toolbar optional toolbar material
     * @param panelResolver optional panel resolver
     * @param topMenu optional top-menu material
     * @param controlAppearance optional control-appearance resolver
     * @param overlay optional overlay material
     * @param canvasOverlay optional canvas-overlay material
     * @return immutable list of non-null verified UI resolvers
     */
    public static List<VerifiedMemberResolver> collectBoundEditorUiResolvers(
            final VerifiedMemberResolver resolver,
            final ToolbarMaterial toolbar,
            final VerifiedMemberResolver panelResolver,
            final TopMenuMaterial topMenu,
            final VerifiedMemberResolver controlAppearance,
            final OverlayMaterial overlay,
            final CanvasOverlayMaterial canvasOverlay) {
        final List<VerifiedMemberResolver> uiResolvers = new java.util.ArrayList<>();
        if (resolver != null) uiResolvers.add(resolver);
        if (toolbar != null && toolbar.resolver() != null) uiResolvers.add(toolbar.resolver());
        if (panelResolver != null) uiResolvers.add(panelResolver);
        if (topMenu != null && topMenu.resolver() != null) uiResolvers.add(topMenu.resolver());
        if (controlAppearance != null) uiResolvers.add(controlAppearance);
        if (overlay != null && overlay.resolver() != null) uiResolvers.add(overlay.resolver());
        if (canvasOverlay != null && canvasOverlay.resolver() != null) uiResolvers.add(canvasOverlay.resolver());
        return List.copyOf(uiResolvers);
    }

    /**
     * Best-effort native icon resource loading off the EDT, returning {@code null} on EDT ingress
     * or optional load failure.
     *
     * @param hasPanel whether panel material is present
     * @param loader resource owner factory supplier
     * @return loaded resource service, or {@code null}
     */
    public static RuntimeUiResourceService loadOptionalUiResources(
            final boolean hasPanel, final Supplier<RuntimeUiResourceService> loader) {
        if (!hasPanel) {
            return null;
        }
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            RuntimeDiagnostics.warn("embedded-panels", "Native icon preload skipped on the EDT; using text fallback");
            return null;
        }
        RuntimeUiResourceService resourceOwner = null;
        try {
            resourceOwner = loader.get();
            return resourceOwner;
        } catch (RuntimeException | LinkageError optionalFailure) {
            closeAfterFailure(optionalFailure, resourceOwner);
            RuntimeDiagnostics.error(
                    "embedded-panels",
                    "Native icon resources unavailable; retaining healthy text fallback",
                    optionalFailure);
            return null;
        }
    }
}
