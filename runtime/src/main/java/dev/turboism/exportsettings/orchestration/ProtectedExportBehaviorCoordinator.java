package dev.turboism.exportsettings.orchestration;

import dev.turboism.core.runtime.work.FatalErrors;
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
 *
 * @param <BS> behavior snapshot type owned by the parent package
 * @param <PE> parameter expectation type owned by the parent package
 */
public final class ProtectedExportBehaviorCoordinator<BS, PE> {

    /**
     * Single sampled parameter point evaluated during behavior capture.
     *
     * @param parameterId authored parameter identifier
     * @param value sampled parameter value
     */
    public record SamplePoint(String parameterId, float value) {}

    /** EDT marshalling seam that unwraps {@link OrchestrationRejection}. */
    @FunctionalInterface
    public interface EdtCaller {
        /**
         * Executes {@code action} on the EDT and returns its result.
         *
         * @param <T> return value type
         * @param action callable to execute on the EDT
         * @return result produced by {@code action}
         * @throws Exception if {@code action} or EDT dispatch fails
         */
        <T> T call(Callable<T> action) throws Exception;
    }

    /** Session admission and copy-liveness guard callbacks owned by the orchestrator. */
    public interface SessionGuards {
        /**
         * Rejects the session if the host generation or admission state no longer matches {@code expected}.
         *
         * @param session active export session
         * @param expected expected host generation
         */
        void requireGeneration(ProtectedExportSession<?, ?, ?, ?, ?, ?> session, long expected);

        /**
         * Rejects the session if the disposable copy document is no longer active and live.
         *
         * @param session active export session
         * @param failureKey bounded failure key to report on mismatch
         */
        void requireLiveCopy(ProtectedExportSession<?, ?, ?, ?, ?, ?> session, String failureKey);

        /**
         * Verifies and returns the live model source of the disposable copy document.
         *
         * @param session active export session
         * @param failureKey bounded failure key to report on mismatch
         * @return live copy model source handle
         */
        Object requireCopyModelSource(ProtectedExportSession<?, ?, ?, ?, ?, ?> session, String failureKey);
    }

    /**
     * Bridge into behavior snapshot construction and drift evaluation owned by the parent package.
     *
     * @param <BS> behavior snapshot type
     * @param <PE> parameter expectation type
     */
    public interface BehaviorStagingBridge<BS, PE> {
        /**
         * Returns the parameter identifier of {@code expectation}.
         *
         * @param expectation parameter expectation
         * @return parameter identifier
         */
        String id(PE expectation);

        /**
         * Returns the minimum parameter value of {@code expectation}.
         *
         * @param expectation parameter expectation
         * @return minimum value
         */
        float minimumValue(PE expectation);

        /**
         * Returns the maximum parameter value of {@code expectation}.
         *
         * @param expectation parameter expectation
         * @return maximum value
         */
        float maximumValue(PE expectation);

        /**
         * Returns the default parameter value of {@code expectation}.
         *
         * @param expectation parameter expectation
         * @return default value
         */
        float defaultValue(PE expectation);

        /**
         * Returns the authored keyform values of {@code expectation}.
         *
         * @param expectation parameter expectation
         * @return list of keyform values
         */
        List<Float> keys(PE expectation);

        /**
         * Constructs a behavior snapshot from sampled points, baseline frame, and sampled frames.
         *
         * @param samples sampled parameter points
         * @param baseline baseline vertex positions keyed by ArtMesh key
         * @param frames sampled vertex positions per sample point
         * @return constructed behavior snapshot
         */
        BS createSnapshot(List<SamplePoint> samples, Map<String, float[]> baseline, List<Map<String, float[]>> frames);

        /**
         * Evaluates vertex position drift between pre- and post-mutation behavior snapshots.
         *
         * @param original pre-mutation behavior snapshot
         * @param mutated post-mutation behavior snapshot
         * @param guidToToken mapping from original ArtMesh GUID to obfuscated drawable token
         * @return bounded drift description, or {@code null} when within tolerance
         */
        String behaviorDrift(BS original, BS mutated, Map<String, String> guidToToken);
    }

    private final ProtectedExportHostPort host;
    private final LongSupplier hostGeneration;
    private final int behaviorSampleChunkSize;
    private final EdtCaller edtCaller;
    private final SessionGuards guards;
    private final BehaviorStagingBridge<BS, PE> bridge;

    /**
     * Creates a behavior capture and comparison coordinator.
     *
     * @param host host model operations port
     * @param hostGeneration current host generation supplier
     * @param behaviorSampleChunkSize maximum behavior samples evaluated per EDT chunk
     * @param edtCaller EDT marshalling callback
     * @param guards session liveness guard callbacks
     * @param bridge staging bridge for behavior snapshot creation and drift checks
     */
    public ProtectedExportBehaviorCoordinator(
            final ProtectedExportHostPort host,
            final LongSupplier hostGeneration,
            final int behaviorSampleChunkSize,
            final EdtCaller edtCaller,
            final SessionGuards guards,
            final BehaviorStagingBridge<BS, PE> bridge) {
        this.host = Objects.requireNonNull(host, "host");
        this.hostGeneration = Objects.requireNonNull(hostGeneration, "hostGeneration");
        this.behaviorSampleChunkSize = behaviorSampleChunkSize;
        this.edtCaller = Objects.requireNonNull(edtCaller, "edtCaller");
        this.guards = Objects.requireNonNull(guards, "guards");
        this.bridge = Objects.requireNonNull(bridge, "bridge");
    }

    /**
     * Rejects publication when flatten/obfuscation changed authored behavior.
     *
     * @param session active export session
     * @param plan admitted export plan
     */
    public void compareBehavior(
            final ProtectedExportSession<?, ?, ?, BS, PE, ?> session, final ProtectedExportPlan plan) {
        final Map<String, String> guidToToken = new LinkedHashMap<>();
        for (Map.Entry<String, ProtectedExportPlan.Target> entry :
                plan.artMeshTargets().entrySet()) {
            guidToToken.put(entry.getKey(), entry.getValue().idToken());
        }
        final String drift;
        try {
            drift = bridge.behaviorDrift(session.originalBehavior, session.behavior, guidToToken);
        } finally {
            session.originalBehavior = null;
        }
        if (drift != null) {
            final String diagText = session.flattenDiag.toString();
            throw new OrchestrationRejection(
                    ProtectedExportFailureKeys.BEHAVIOR_MISMATCH_KEY,
                    drift + (diagText.isEmpty() ? "" : " |flatten:" + diagText));
        }
        session.phase = OrchestrationPhase.BEHAVIOR_COMPARED;
    }

    /**
     * Captures a sampled behavior snapshot on the copy's live instance in bounded EDT chunks.
     *
     * @param session active export session
     * @param guidToKey mapping from authored ArtMesh GUID to snapshot key
     * @return captured behavior snapshot
     * @throws Exception if EDT marshalling or host evaluation fails
     */
    public BS captureBehaviorSnapshot(
            final ProtectedExportSession<?, ?, ?, BS, PE, ?> session, final Map<String, String> guidToKey)
            throws Exception {
        final List<SamplePoint> samples = behaviorSamples(session.expectedParameters);
        final Map<String, PE> expected = session.expectedParameters;
        final BehaviorCaptureState state = edtCaller.call(() -> {
            guards.requireGeneration(session, session.hostGeneration);
            guards.requireLiveCopy(session, ProtectedExportFailureKeys.BEHAVIOR_CAPTURE_FAILED_KEY);
            final Object source =
                    guards.requireCopyModelSource(session, ProtectedExportFailureKeys.BEHAVIOR_CAPTURE_FAILED_KEY);
            final Object instance = session.copyModelInstance;
            if (instance == null) {
                throw new OrchestrationRejection(ProtectedExportFailureKeys.BEHAVIOR_CAPTURE_FAILED_KEY);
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
            for (PE expectation : expected.values()) {
                final String expectationId = bridge.id(expectation);
                final Object parameter = paramById.get(expectationId);
                if (parameter == null) {
                    throw new OrchestrationRejection(ProtectedExportFailureKeys.BEHAVIOR_CAPTURE_FAILED_KEY);
                }
                params.put(expectationId, parameter);
                priorValues.put(expectationId, host.parameterInstanceValue(parameter));
            }
            boolean mutated = false;
            try {
                mutated = true;
                for (Map.Entry<String, Object> entry : params.entrySet()) {
                    host.setParameterInstanceValue(entry.getValue(), bridge.defaultValue(expected.get(entry.getKey())));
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
            throw new OrchestrationRejection(ProtectedExportFailureKeys.BEHAVIOR_CAPTURE_FAILED_KEY);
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
                    guards.requireLiveCopy(session, ProtectedExportFailureKeys.BEHAVIOR_CAPTURE_FAILED_KEY);
                    final Object liveSource = guards.requireCopyModelSource(
                            session, ProtectedExportFailureKeys.BEHAVIOR_CAPTURE_FAILED_KEY);
                    if (liveSource != state.source() || session.copyModelInstance != state.instance()) {
                        throw new OrchestrationRejection(ProtectedExportFailureKeys.BEHAVIOR_CAPTURE_FAILED_KEY);
                    }
                    final List<Map<String, float[]>> batch = new ArrayList<>(to - from);
                    for (int i = from; i < to; i++) {
                        final SamplePoint sample = samples.get(i);
                        final Object parameter = state.params().get(sample.parameterId());
                        host.setParameterInstanceValue(parameter, sample.value());
                        host.evaluateModelInstance(state.instance());
                        batch.add(captureFrame(state.instance(), guidToKey));
                        host.setParameterInstanceValue(
                                parameter, bridge.defaultValue(expected.get(sample.parameterId())));
                    }
                    return batch;
                });
                frames.addAll(chunkFrames);
            }
            return bridge.createSnapshot(samples, state.baseline(), frames);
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

    private List<SamplePoint> behaviorSamples(final Map<String, PE> expected) {
        final int maxSamples = 64;
        final List<SamplePoint> samples = new ArrayList<>();
        final List<String> ids = new ArrayList<>(expected.keySet());
        Collections.sort(ids);
        for (String id : ids) {
            final PE expectation = expected.get(id);
            final Set<Float> points = new TreeSet<>();
            points.add(bridge.minimumValue(expectation));
            points.add(bridge.maximumValue(expectation));
            points.addAll(bridge.keys(expectation));
            for (float point : points) {
                if (!Float.isFinite(point)) {
                    continue;
                }
                if (samples.size() >= maxSamples) {
                    return List.copyOf(samples);
                }
                samples.add(new SamplePoint(id, point));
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
                        ProtectedExportFailureKeys.BEHAVIOR_CAPTURE_FAILED_KEY, "invalid-positions:" + key);
            }
            for (float position : positions) {
                if (!Float.isFinite(position)) {
                    throw new OrchestrationRejection(
                            ProtectedExportFailureKeys.BEHAVIOR_CAPTURE_FAILED_KEY, "non-finite-positions:" + key);
                }
            }
            frame.put(key, positions);
        }
        for (String key : guidToKey.values()) {
            if (!frame.containsKey(key)) {
                throw new OrchestrationRejection(
                        ProtectedExportFailureKeys.BEHAVIOR_CAPTURE_FAILED_KEY, "uncaptured-drawable:" + key);
            }
        }
        return Map.copyOf(frame);
    }
}
