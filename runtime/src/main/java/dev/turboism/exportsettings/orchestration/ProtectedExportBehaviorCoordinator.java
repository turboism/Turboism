package dev.turboism.exportsettings.orchestration;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.ProtectedExportHostOperations;
import dev.turboism.exportsettings.ProtectedExportOrchestrator;
import dev.turboism.exportsettings.ProtectedExportStaging;
import dev.turboism.sdk.cubism.export.ProtectedExportPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.function.LongSupplier;

/**
 * Captures and compares sampled ArtMesh behavior snapshots on the disposable copy model
 * in bounded event-driven EDT chunks, restoring every touched parameter afterward.
 */
public final class ProtectedExportBehaviorCoordinator {

    /** EDT marshalling seam that unwraps {@link OrchestrationRejection}. */
    @FunctionalInterface
    public interface EdtCaller {
        /** Executes {@code action} on the EDT and returns its result. */
        <T> T call(Callable<T> action) throws Exception;
    }

    /** Session admission and copy-liveness guard callbacks owned by the orchestrator. */
    public interface SessionGuards {
        void requireGeneration(ProtectedExportSession<?, ?, ?> session, long expected);

        void requireLiveCopy(ProtectedExportSession<?, ?, ?> session, String failureKey);

        Object requireCopyModelSource(ProtectedExportSession<?, ?, ?> session, String failureKey);
    }

    private final ProtectedExportHostOperations host;
    private final LongSupplier hostGeneration;
    private final int behaviorSampleChunkSize;
    private final EdtCaller edtCaller;
    private final SessionGuards guards;

    /**
     * Creates a behavior capture and comparison coordinator.
     *
     * @param host host model operations facade
     * @param hostGeneration current host generation supplier
     * @param behaviorSampleChunkSize maximum behavior samples evaluated per EDT chunk
     * @param edtCaller EDT marshalling callback
     * @param guards session liveness guard callbacks
     */
    public ProtectedExportBehaviorCoordinator(
            final ProtectedExportHostOperations host,
            final LongSupplier hostGeneration,
            final int behaviorSampleChunkSize,
            final EdtCaller edtCaller,
            final SessionGuards guards) {
        this.host = Objects.requireNonNull(host, "host");
        this.hostGeneration = Objects.requireNonNull(hostGeneration, "hostGeneration");
        this.behaviorSampleChunkSize = behaviorSampleChunkSize;
        this.edtCaller = Objects.requireNonNull(edtCaller, "edtCaller");
        this.guards = Objects.requireNonNull(guards, "guards");
    }

    /**
     * Rejects publication when flatten/obfuscation changed authored behavior.
     *
     * @param session active export session
     * @param plan admitted export plan
     */
    public void compareBehavior(final ProtectedExportSession<?, ?, ?> session, final ProtectedExportPlan plan) {
        final Map<String, String> guidToToken = new LinkedHashMap<>();
        for (Map.Entry<String, ProtectedExportPlan.Target> entry :
                plan.artMeshTargets().entrySet()) {
            guidToToken.put(entry.getKey(), entry.getValue().idToken());
        }
        final String drift;
        try {
            drift = ProtectedExportStaging.behaviorDrift(session.originalBehavior, session.behavior, guidToToken);
        } finally {
            session.originalBehavior = null;
        }
        if (drift != null) {
            final String diagText = session.flattenDiag.toString();
            throw new OrchestrationRejection(
                    ProtectedExportOrchestrator.BEHAVIOR_MISMATCH_KEY,
                    drift + (diagText.isEmpty() ? "" : " |flatten:" + diagText));
        }
        session.phase = ProtectedExportOrchestrator.Phase.BEHAVIOR_COMPARED;
    }

    /**
     * Captures a sampled behavior snapshot on the copy's live instance in bounded EDT chunks.
     *
     * @param session active export session
     * @param guidToKey mapping from authored ArtMesh GUID to snapshot key
     * @return captured behavior snapshot
     * @throws Exception if EDT marshalling or host evaluation fails
     */
    public ProtectedExportStaging.BehaviorSnapshot captureBehaviorSnapshot(
            final ProtectedExportSession<?, ?, ?> session, final Map<String, String> guidToKey) throws Exception {
        final List<ProtectedExportStaging.BehaviorSample> samples = behaviorSamples(session.expectedParameters);
        final Map<String, ProtectedExportStaging.ParameterExpectation> expected = session.expectedParameters;
        final BehaviorCaptureState state = edtCaller.call(() -> {
            guards.requireGeneration(session, session.hostGeneration);
            guards.requireLiveCopy(session, ProtectedExportOrchestrator.BEHAVIOR_CAPTURE_FAILED_KEY);
            final Object source =
                    guards.requireCopyModelSource(session, ProtectedExportOrchestrator.BEHAVIOR_CAPTURE_FAILED_KEY);
            final Object instance = session.copyModelInstance;
            if (instance == null) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.BEHAVIOR_CAPTURE_FAILED_KEY);
            }
            final Map<String, Object> paramById = new LinkedHashMap<>();
            for (Object parameter : host.liveParameters(source)) {
                final String id = host.parameterInstanceId(parameter);
                if (id != null) {
                    paramById.putIfAbsent(id, parameter);
                }
            }
            final Map<String, Object> params = new LinkedHashMap<>();
            final Map<String, Float> priorValues = new LinkedHashMap<>();
            for (var expectation : expected.values()) {
                final Object parameter = paramById.get(expectation.id());
                if (parameter == null) {
                    throw new OrchestrationRejection(ProtectedExportOrchestrator.BEHAVIOR_CAPTURE_FAILED_KEY);
                }
                params.put(expectation.id(), parameter);
                priorValues.put(expectation.id(), host.parameterInstanceValue(parameter));
            }
            boolean mutated = false;
            try {
                mutated = true;
                for (Map.Entry<String, Object> entry : params.entrySet()) {
                    host.setParameterInstanceValue(
                            entry.getValue(), expected.get(entry.getKey()).defaultValue());
                }
                host.evaluateModelInstance(instance);
                final Map<String, float[]> baseline = captureFrame(instance, guidToKey);
                return new BehaviorCaptureState(source, instance, params, priorValues, baseline);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (mutated) {
                    try {
                        restoreSampledParameters(params, priorValues, instance);
                    } catch (Throwable restoreFailure) {
                        FatalErrors.rethrowIfFatal(restoreFailure);
                        failure.addSuppressed(restoreFailure);
                    }
                }
                throw failure;
            }
        });
        if (state == null) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.BEHAVIOR_CAPTURE_FAILED_KEY);
        }
        Throwable primaryFailure = null;
        try {
            final List<Map<String, float[]>> frames = new ArrayList<>(samples.size());
            for (int start = 0; start < samples.size(); start += behaviorSampleChunkSize) {
                final int from = start;
                final int to = Math.min(start + behaviorSampleChunkSize, samples.size());
                guards.requireGeneration(session, session.hostGeneration);
                final List<Map<String, float[]>> chunkFrames = edtCaller.call(() -> {
                    guards.requireGeneration(session, session.hostGeneration);
                    guards.requireLiveCopy(session, ProtectedExportOrchestrator.BEHAVIOR_CAPTURE_FAILED_KEY);
                    final Object liveSource = guards.requireCopyModelSource(
                            session, ProtectedExportOrchestrator.BEHAVIOR_CAPTURE_FAILED_KEY);
                    if (liveSource != state.source() || session.copyModelInstance != state.instance()) {
                        throw new OrchestrationRejection(ProtectedExportOrchestrator.BEHAVIOR_CAPTURE_FAILED_KEY);
                    }
                    final List<Map<String, float[]>> batch = new ArrayList<>(to - from);
                    for (int i = from; i < to; i++) {
                        final var sample = samples.get(i);
                        final Object parameter = state.params().get(sample.parameterId());
                        host.setParameterInstanceValue(parameter, sample.value());
                        host.evaluateModelInstance(state.instance());
                        batch.add(captureFrame(state.instance(), guidToKey));
                        host.setParameterInstanceValue(
                                parameter, expected.get(sample.parameterId()).defaultValue());
                    }
                    return batch;
                });
                frames.addAll(chunkFrames);
            }
            return new ProtectedExportStaging.BehaviorSnapshot(samples, state.baseline(), frames);
        } catch (Throwable failure) {
            primaryFailure = failure;
            throw failure;
        } finally {
            try {
                edtCaller.call(() -> {
                    if (hostGeneration.getAsLong() != session.hostGeneration
                            || host.currentDocument() != session.copyDocument
                            || !host.projectContains(session.copyDocument)) {
                        return null;
                    }
                    final Object liveSource = host.documentModelSource(session.copyDocument);
                    if (liveSource == null
                            || liveSource != state.source()
                            || host.modelSourceCurrentInstance(liveSource) != state.instance()) {
                        return null;
                    }
                    restoreSampledParameters(state.params(), state.priorValues(), state.instance());
                    return null;
                });
            } catch (Throwable restoreFailure) {
                FatalErrors.rethrowIfFatal(restoreFailure);
                if (primaryFailure != null) {
                    primaryFailure.addSuppressed(restoreFailure);
                } else {
                    throw restoreFailure;
                }
            }
        }
    }

    private void restoreSampledParameters(
            final Map<String, Object> params, final Map<String, Float> priorValues, final Object instance) {
        for (Map.Entry<String, Object> entry : params.entrySet()) {
            host.setParameterInstanceValue(entry.getValue(), priorValues.get(entry.getKey()));
        }
        host.evaluateModelInstance(instance);
    }

    private List<ProtectedExportStaging.BehaviorSample> behaviorSamples(
            final Map<String, ProtectedExportStaging.ParameterExpectation> expected) {
        final int maxSamples = 64;
        final List<ProtectedExportStaging.BehaviorSample> samples = new ArrayList<>();
        final List<String> ids = new ArrayList<>(expected.keySet());
        Collections.sort(ids);
        for (String id : ids) {
            final var expectation = expected.get(id);
            final Set<Float> points = new TreeSet<>();
            points.add(expectation.minimumValue());
            points.add(expectation.maximumValue());
            points.addAll(expectation.keys());
            for (float point : points) {
                if (!Float.isFinite(point)) {
                    continue;
                }
                if (samples.size() >= maxSamples) {
                    return List.copyOf(samples);
                }
                samples.add(new ProtectedExportStaging.BehaviorSample(id, point));
            }
        }
        return List.copyOf(samples);
    }

    private Map<String, float[]> captureFrame(final Object modelInstance, final Map<String, String> guidToKey) {
        final Map<String, float[]> frame = new LinkedHashMap<>();
        for (Object mesh : host.modelInstanceArtMeshes(modelInstance)) {
            final Object meshSource = host.artMeshInstanceSource(mesh);
            final String guid = meshSource == null ? null : host.objectGuid(meshSource);
            final String key = guid == null ? null : guidToKey.get(guid);
            if (key == null) {
                continue;
            }
            final float[] positions = host.evaluatedArtMeshPositions(mesh);
            if (positions == null || positions.length == 0 || (positions.length & 1) != 0) {
                throw new OrchestrationRejection(
                        ProtectedExportOrchestrator.BEHAVIOR_CAPTURE_FAILED_KEY, "invalid-positions:" + key);
            }
            for (float position : positions) {
                if (!Float.isFinite(position)) {
                    throw new OrchestrationRejection(
                            ProtectedExportOrchestrator.BEHAVIOR_CAPTURE_FAILED_KEY, "non-finite-positions:" + key);
                }
            }
            frame.put(key, positions);
        }
        for (String key : guidToKey.values()) {
            if (!frame.containsKey(key)) {
                throw new OrchestrationRejection(
                        ProtectedExportOrchestrator.BEHAVIOR_CAPTURE_FAILED_KEY, "uncaptured-drawable:" + key);
            }
        }
        return Map.copyOf(frame);
    }
}
