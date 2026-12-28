package dev.turboism.plugin.virtualbonedeformer.export;

import dev.turboism.plugin.virtualbonedeformer.baking.SdkWarpDeformerBakeExecutor;
import dev.turboism.plugin.virtualbonedeformer.baking.WarpDeformerBaker;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.ModelProfile;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Production {@link IsolatedExportHostOperations} implementation backed strictly by Turboism SDK
 * document, model, Undo history, authoring dry-run transaction, and official MOC3 export services.
 *
 * <p>Isolation guarantee: every baked WarpDeformer write is staged in memory and then executed
 * inside {@link AuthoringTransactionService#executeDryRun}, which runs the official
 * {@link CubismModel#exportMoc(CubismMocExportSettings)} exporter and unconditionally rolls back
 * every mutation while proving the host {@link HistorySnapshot} is unchanged. If dry-run isolation,
 * active model access, Undo history inspection, or native export is unavailable, every entry point
 * fails closed rather than mutating the source document or faking success.</p>
 */
public final class SdkIsolatedExportHostOperations implements IsolatedExportHostOperations {

    private static final float DEFAULT_PIXELS_PER_UNIT = 1000.0f;

    private final PluginContext context;
    private final PluginLogger logger;
    private final Map<String, IsolatedSession> sessions = new ConcurrentHashMap<>();
    private volatile CubismMocExport lastMocExport;

    /**
     * Creates a production SDK-backed isolated export host adapter.
     *
     * @param context plugin context exposing SDK Cubism services
     * @param logger plugin logger
     */
    public SdkIsolatedExportHostOperations(final PluginContext context, final PluginLogger logger) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Returns the most recent {@link CubismMocExport} payload produced during isolated export.
     *
     * @return last exported MOC payload, if any
     */
    public Optional<CubismMocExport> lastMocExport() {
        return Optional.ofNullable(lastMocExport);
    }

    /**
     * Returns {@code false} because {@link ExportLifecycleEvent.BeforeVeto} intentionally omits
     * destination filesystem paths, {@link CubismModel#exportMoc(CubismMocExportSettings)} returns
     * an in-memory {@link CubismMocExport} payload rather than writing to disk, and isolated
     * {@code .motion3} delivery is unavailable. Callers must therefore never veto/cancel a user's
     * native Cubism export when using this adapter.
     *
     * @param descriptor export lifecycle descriptor
     * @return always {@code false}
     */
    @Override
    public boolean canDeliverNativeExport(final ExportLifecycleEvent.Descriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        return false;
    }

    @Override
    public SourceInvariants snapshotSourceInvariants(final String modelGuid) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        final CubismModel model = requireMatchingActiveModel(modelGuid);
        final HistorySnapshot history = requireAvailableHistory();
        final String fingerprint = computeStructuralFingerprint(model, history);
        return new SourceInvariants(modelGuid, fingerprint, history.position());
    }

    @Override
    public IsolatedCopyHandle cloneToIsolatedCopy(final String modelGuid) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        requireMatchingActiveModel(modelGuid);
        requireAvailableHistory();
        requireAuthoringTransactions();
        final String copyId = "isolated-" + UUID.randomUUID();
        sessions.put(copyId, new IsolatedSession(modelGuid));
        return new IsolatedCopyHandle(copyId, modelGuid);
    }

    @Override
    public List<Point2> readWarpRestControlPoints(final IsolatedCopyHandle copy, final String warpDeformerId) {
        final IsolatedSession session = requireSession(copy);
        final CubismModel model = requireMatchingActiveModel(session.sourceModelGuid);
        return SdkWarpDeformerBakeExecutor.findWarpDeformerById(model, warpDeformerId, null)
                .map(SdkWarpDeformerBakeExecutor::readRestControlPoints)
                .orElse(List.of());
    }

    @Override
    public void applyWarpBakePlanToCopy(final IsolatedCopyHandle copy, final WarpDeformerBaker.WarpBakePlan plan) {
        Objects.requireNonNull(plan, "plan");
        final IsolatedSession session = requireSession(copy);
        session.stagedWarpPlans.add(plan);
    }

    @Override
    public void applyMotionFramesToCopy(
            final IsolatedCopyHandle copy,
            final String warpDeformerId,
            final Map<Double, List<Point2>> framesByTimeSeconds) {
        Objects.requireNonNull(warpDeformerId, "warpDeformerId");
        Objects.requireNonNull(framesByTimeSeconds, "framesByTimeSeconds");
        final IsolatedSession session = requireSession(copy);
        session.stagedMotionFrames.put(warpDeformerId, Map.copyOf(framesByTimeSeconds));
    }

    @Override
    public void driveNativeExportOnCopy(
            final IsolatedCopyHandle copy, final ExportLifecycleEvent.Descriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        final IsolatedSession session = requireSession(copy);
        if (descriptor.kind() == ExportLifecycleEvent.Kind.MOTION) {
            throw new UnsupportedOperationException(
                    "Isolated .motion3 export requires host motion-export isolation support");
        }
        if (descriptor.kind() != ExportLifecycleEvent.Kind.EMBEDDED_MODEL) {
            throw new UnsupportedOperationException("Unsupported isolated export kind: " + descriptor.kind());
        }
        final CubismModel model = requireMatchingActiveModel(session.sourceModelGuid);
        final AuthoringTransactionService tx = requireAuthoringTransactions();

        final AuthoringTransactionResult<CubismMocExport> result =
                tx.executeDryRun(AuthoringTransactionOptions.of("Isolated Virtual Bone Export"), () -> {
                    for (final WarpDeformerBaker.WarpBakePlan plan : session.stagedWarpPlans) {
                        final WarpDeformer warp = SdkWarpDeformerBakeExecutor.findWarpDeformerById(
                                        model, plan.warpDeformerId(), null)
                                .orElseThrow(() -> new IllegalStateException(
                                        "Bound WarpDeformer missing during isolated export: " + plan.warpDeformerId()));
                        SdkWarpDeformerBakeExecutor.applyWarpBakePlan(model, warp, plan);
                    }
                    final CubismMocExportSettings settings = buildExportSettings(model);
                    final CubismMocExport exported = model.exportMoc(settings);
                    if (exported == null) {
                        throw new IllegalStateException("Host exportMoc returned null");
                    }
                    return exported;
                });

        if (result == null || result.outcome() != AuthoringTransactionOutcome.NO_CHANGE) {
            final String outcome = result == null ? "null" : result.outcome().name();
            final String diagnostic =
                    result == null ? "unavailable" : result.diagnosticId().orElse("unknown");
            throw new IllegalStateException(
                    "Isolated export dry-run did not complete cleanly (" + outcome + ": " + diagnostic + ")");
        }
        this.lastMocExport = result.value().orElse(null);
        logger.info("Completed isolated-copy .moc3 export via SDK dry-run transaction for model "
                + session.sourceModelGuid);
    }

    @Override
    public void disposeIsolatedCopy(final IsolatedCopyHandle copy) {
        if (copy != null) {
            sessions.remove(copy.copyId());
        }
    }

    private IsolatedSession requireSession(final IsolatedCopyHandle copy) {
        Objects.requireNonNull(copy, "copy");
        final IsolatedSession session = sessions.get(copy.copyId());
        if (session == null) {
            throw new IllegalStateException("Unknown or already disposed isolated export copy: " + copy.copyId());
        }
        return session;
    }

    private CubismModel requireMatchingActiveModel(final String expectedModelGuid) {
        final CubismModel model;
        try {
            model = context.cubism().model().active();
        } catch (final RuntimeException unavailable) {
            throw new IllegalStateException(
                    "Active Cubism model is unavailable for isolated export: " + unavailable.getMessage(), unavailable);
        }
        if (model == null
                || model.id() == null
                || !expectedModelGuid.equals(model.id().value())) {
            throw new IllegalStateException(
                    "Active Cubism model does not match export target model " + expectedModelGuid);
        }
        return model;
    }

    private HistorySnapshot requireAvailableHistory() {
        final CubismHistory history = context.cubism().history();
        if (history == null) {
            throw new IllegalStateException("Cubism Undo history service is unavailable for isolated export");
        }
        final HistorySnapshot snapshot = history.snapshot();
        if (snapshot == null || snapshot.availability() != HistorySnapshot.Availability.AVAILABLE) {
            throw new IllegalStateException("Cubism Undo history snapshot is unavailable for isolated export");
        }
        return snapshot;
    }

    private AuthoringTransactionService requireAuthoringTransactions() {
        final AuthoringTransactionService tx = context.cubism().authoringTransactions();
        if (tx == null || tx == AuthoringTransactionService.Unavailable.INSTANCE) {
            throw new IllegalStateException("AuthoringTransactionService is unavailable for isolated export");
        }
        return tx;
    }

    private static CubismMocExportSettings buildExportSettings(final CubismModel model) {
        float originX = 0.0f;
        float originY = 0.0f;
        float pixelsPerUnit = DEFAULT_PIXELS_PER_UNIT;
        try {
            final ModelProfile profile = model.profile();
            if (profile != null && Float.isFinite(profile.pixelsPerUnit()) && profile.pixelsPerUnit() > 0.0f) {
                originX = profile.originXPixels();
                originY = profile.originYPixels();
                pixelsPerUnit = profile.pixelsPerUnit();
            }
        } catch (final RuntimeException ignored) {
            // Fall back to safe finite defaults when host profile is unavailable.
        }
        return CubismMocExportSettings.builder(originX, originY, pixelsPerUnit).build();
    }

    private static String computeStructuralFingerprint(final CubismModel model, final HistorySnapshot history) {
        final StringBuilder sb = new StringBuilder(256);
        sb.append("model=").append(model.id().value());
        sb.append("|gen=").append(history.generation());
        sb.append("|rev=").append(history.revision());
        sb.append("|pos=").append(history.position());
        sb.append("|entries=").append(history.entries().size());
        try {
            final var deformers = model.deformers();
            if (deformers != null) {
                for (final Deformer deformer : deformers.all()) {
                    if (deformer == null || deformer.id() == null) {
                        continue;
                    }
                    sb.append("|d=").append(deformer.id().value());
                    if (deformer instanceof WarpDeformer warp) {
                        final List<Point2> points = SdkWarpDeformerBakeExecutor.readRestControlPoints(warp);
                        sb.append(':').append(points.size());
                        for (final Point2 p : points) {
                            sb.append(',')
                                    .append(Float.floatToIntBits(p.x()))
                                    .append('/')
                                    .append(Float.floatToIntBits(p.y()));
                        }
                    }
                }
            }
        } catch (final RuntimeException ignored) {
            // Best-effort geometry fingerprint in addition to history invariants.
        }
        return sb.toString();
    }

    private static final class IsolatedSession {
        final String sourceModelGuid;
        final List<WarpDeformerBaker.WarpBakePlan> stagedWarpPlans = new ArrayList<>();
        final Map<String, Map<Double, List<Point2>>> stagedMotionFrames = new LinkedHashMap<>();

        IsolatedSession(final String sourceModelGuid) {
            this.sourceModelGuid = sourceModelGuid;
        }
    }
}
