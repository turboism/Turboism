package dev.turboism.exportsettings.orchestration;

import dev.turboism.exportsettings.ProtectedExportHardeningPolicy;
import dev.turboism.exportsettings.ProtectedExportHostOperations;
import dev.turboism.exportsettings.ProtectedExportOrchestrator;
import dev.turboism.sdk.cubism.export.ProtectedExportPlan;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Executes deformer flattening and chunked ArtMesh/settings identity obfuscation on the
 * disposable copy model.
 */
public final class ProtectedExportFlattenObfuscateCoordinator {
    private final ProtectedExportHostOperations host;
    private final int obfuscateChunkSize;
    private final ProtectedExportBehaviorCoordinator.EdtCaller edtCaller;
    private final ProtectedExportBehaviorCoordinator.SessionGuards guards;

    /**
     * Creates a flatten and obfuscation coordinator.
     *
     * @param host host model operations facade
     * @param obfuscateChunkSize maximum ArtMeshes rewritten per EDT chunk
     * @param edtCaller EDT marshalling callback
     * @param guards session liveness guard callbacks
     */
    public ProtectedExportFlattenObfuscateCoordinator(
            final ProtectedExportHostOperations host,
            final int obfuscateChunkSize,
            final ProtectedExportBehaviorCoordinator.EdtCaller edtCaller,
            final ProtectedExportBehaviorCoordinator.SessionGuards guards) {
        this.host = Objects.requireNonNull(host, "host");
        this.obfuscateChunkSize = obfuscateChunkSize;
        this.edtCaller = Objects.requireNonNull(edtCaller, "edtCaller");
        this.guards = Objects.requireNonNull(guards, "guards");
    }

    /** Flattens planned deformers leaf-to-root on the disposable copy model. */
    public void flatten(final ProtectedExportSession<?, ?, ?> session) throws Exception {
        final boolean hybridMode =
                session.hardeningPolicy.deformerMode() == ProtectedExportHardeningPolicy.DeformerMode.HYBRID_OBFUSCATE;
        final List<String> flattened = new ArrayList<>();
        final Set<String> retained = new LinkedHashSet<>();

        final int keyformBudget = session.hardeningPolicy.maxKeyformsPerMesh();
        for (String guid : session.plan.deformerOrderLeafToRoot()) {
            if (hybridMode && hasRetainedChildDeformer(guid, session.census.deformerParentGuids(), retained)) {
                retained.add(guid);
                continue;
            }
            final Boolean applied = edtCaller.call(() -> {
                guards.requireGeneration(session, session.hostGeneration);
                guards.requireLiveCopy(session, ProtectedExportOrchestrator.FLATTEN_FAILED_KEY);
                final Object liveSource =
                        guards.requireCopyModelSource(session, ProtectedExportOrchestrator.FLATTEN_FAILED_KEY);
                final Object source = resolveDeformer(liveSource, guid);
                if (source == null) {
                    return Boolean.FALSE;
                }
                if (hybridMode && host.usesExtendedInterpolationForSource(source)) {
                    diag(session, "retain-ext-interp d=" + guid);
                    return null;
                }
                if (hybridMode && exceedsHybridKeyformBudget(source, keyformBudget)) {
                    diag(session, "retain-budget d=" + guid);
                    return null;
                }
                diag(
                        session,
                        "deformer d=" + guid
                                + " bindings="
                                + host.keyformBindings(source).size()
                                + " children="
                                + host.deformerChildren(source).size());
                host.bakeDeformer(liveSource, session.copyModelInstance, source);
                guards.requireGeneration(session, session.hostGeneration);
                guards.requireLiveCopy(session, ProtectedExportOrchestrator.FLATTEN_FAILED_KEY);
                final Object postSource =
                        guards.requireCopyModelSource(session, ProtectedExportOrchestrator.FLATTEN_FAILED_KEY);
                return resolveDeformer(postSource, guid) == null ? Boolean.TRUE : Boolean.FALSE;
            });
            if (applied == null && hybridMode) {
                retained.add(guid);
                continue;
            }
            if (!Boolean.TRUE.equals(applied)) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.FLATTEN_FAILED_KEY);
            }
            flattened.add(guid);
        }
        session.flattenedDeformerGuids = List.copyOf(flattened);
        session.allowSurvivingDeformers = hybridMode && !retained.isEmpty();

        if (!session.allowSurvivingDeformers) {
            final boolean clean = edtCaller.call(() -> {
                guards.requireLiveCopy(session, ProtectedExportOrchestrator.FLATTEN_FAILED_KEY);
                final Object liveSource =
                        guards.requireCopyModelSource(session, ProtectedExportOrchestrator.FLATTEN_FAILED_KEY);
                for (Object deformer : host.allDeformers(liveSource)) {
                    if (host.isWarpDeformer(deformer) || host.isRotationDeformer(deformer)) {
                        return Boolean.FALSE;
                    }
                }
                return Boolean.TRUE;
            });
            if (!clean) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.FLATTEN_FAILED_KEY);
            }
        }
        session.phase = ProtectedExportOrchestrator.Phase.FLATTENED;
    }

    /**
     * Applies chunked ArtMesh identity rewrites and settings identity rewrites on the copy model.
     *
     * @param session active export session
     * @param plan admitted export plan
     * @throws Exception if EDT marshalling fails
     */
    public void applyIdentityRewrites(final ProtectedExportSession<?, ?, ?> session, final ProtectedExportPlan plan)
            throws Exception {
        final Map<String, Object> meshByGuid = edtCaller.call(() -> {
            guards.requireGeneration(session, session.hostGeneration);
            guards.requireLiveCopy(session, ProtectedExportOrchestrator.OBFUSCATE_FAILED_KEY);
            final Object liveSource =
                    guards.requireCopyModelSource(session, ProtectedExportOrchestrator.OBFUSCATE_FAILED_KEY);
            final Map<String, Object> indexed = new LinkedHashMap<>();
            for (Object mesh : host.allArtMeshes(liveSource)) {
                final String guid = host.objectGuid(mesh);
                if (guid != null) {
                    indexed.putIfAbsent(guid, mesh);
                }
            }
            for (String plannedGuid : plan.artMeshTargets().keySet()) {
                final Object mesh = indexed.get(plannedGuid);
                if (mesh == null || !host.isArtMeshSource(mesh)) {
                    return null;
                }
            }
            return indexed;
        });
        if (meshByGuid == null) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.OBFUSCATE_FAILED_KEY);
        }
        final List<Map.Entry<String, ProtectedExportPlan.Target>> artMeshEntries =
                new ArrayList<>(plan.artMeshTargets().entrySet());
        for (int start = 0; start < artMeshEntries.size(); start += obfuscateChunkSize) {
            final int from = start;
            final int to = Math.min(start + obfuscateChunkSize, artMeshEntries.size());
            guards.requireGeneration(session, session.hostGeneration);
            final boolean applied = edtCaller.call(() -> {
                guards.requireGeneration(session, session.hostGeneration);
                guards.requireLiveCopy(session, ProtectedExportOrchestrator.OBFUSCATE_FAILED_KEY);
                guards.requireCopyModelSource(session, ProtectedExportOrchestrator.OBFUSCATE_FAILED_KEY);
                for (int i = from; i < to; i++) {
                    final Map.Entry<String, ProtectedExportPlan.Target> entry = artMeshEntries.get(i);
                    final Object mesh = meshByGuid.get(entry.getKey());
                    final ProtectedExportPlan.Target target = entry.getValue();
                    if (mesh == null || !host.isArtMeshSource(mesh)) {
                        return Boolean.FALSE;
                    }
                    host.setObjectLocalName(mesh, target.name());
                    host.setDrawableId(mesh, target.idToken());
                    if (!target.name().equals(host.objectLocalName(mesh))
                            || !target.idToken().equals(host.drawableIdString(mesh))) {
                        return Boolean.FALSE;
                    }
                }
                return Boolean.TRUE;
            });
            if (!Boolean.TRUE.equals(applied)) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.OBFUSCATE_FAILED_KEY);
            }
        }
        if (!plan.physicsSettings().isEmpty() || !plan.motionSyncSettings().isEmpty()) {
            guards.requireGeneration(session, session.hostGeneration);
            final boolean settingsApplied = edtCaller.call(() -> {
                guards.requireGeneration(session, session.hostGeneration);
                guards.requireLiveCopy(session, ProtectedExportOrchestrator.OBFUSCATE_FAILED_KEY);
                final Object liveSource =
                        guards.requireCopyModelSource(session, ProtectedExportOrchestrator.OBFUSCATE_FAILED_KEY);
                if (!plan.physicsSettings().isEmpty()
                        && !applySettingsBatch(host.allPhysicsSettings(liveSource), plan.physicsSettings())) {
                    return Boolean.FALSE;
                }
                if (!plan.motionSyncSettings().isEmpty()
                        && !applySettingsBatch(host.allMotionSyncSettings(liveSource), plan.motionSyncSettings())) {
                    return Boolean.FALSE;
                }
                return Boolean.TRUE;
            });
            if (!Boolean.TRUE.equals(settingsApplied)) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.OBFUSCATE_FAILED_KEY);
            }
        }
    }

    private Object resolveDeformer(final Object modelSource, final String guid) {
        for (Object deformer : host.allDeformers(modelSource)) {
            if (guid.equals(host.deformerGuid(deformer))) {
                return deformer;
            }
        }
        return null;
    }

    private boolean applySettingsBatch(final List<?> settings, final Map<String, ProtectedExportPlan.Target> targets) {
        final Map<String, Object> byGuid = new LinkedHashMap<>();
        for (Object setting : settings) {
            final String guid = host.settingsGuid(setting);
            if (guid != null) {
                byGuid.putIfAbsent(guid, setting);
            }
        }
        for (Map.Entry<String, ProtectedExportPlan.Target> entry : targets.entrySet()) {
            final Object source = byGuid.get(entry.getKey());
            if (source == null) {
                return false;
            }
            final ProtectedExportPlan.Target target = entry.getValue();
            host.setSettingsName(source, target.name());
            host.setSettingsId(source, target.idToken());
            if (!target.name().equals(host.settingsName(source))
                    || !target.idToken().equals(host.settingsIdString(source))) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasRetainedChildDeformer(
            final String parentGuid, final Map<String, String> childToParent, final Set<String> retained) {
        for (Map.Entry<String, String> edge : childToParent.entrySet()) {
            if (parentGuid.equals(edge.getValue()) && retained.contains(edge.getKey())) {
                return true;
            }
        }
        return false;
    }

    private boolean exceedsHybridKeyformBudget(final Object deformerSource, final int budget) {
        final Map<String, Set<Float>> deformerKeys = collectBoundKeys(deformerSource);
        if (deformerKeys.isEmpty()) {
            return false;
        }
        for (Object child : host.deformerChildren(deformerSource)) {
            final Map<String, Set<Float>> merged = collectBoundKeys(child);
            for (Map.Entry<String, Set<Float>> entry : deformerKeys.entrySet()) {
                merged.computeIfAbsent(entry.getKey(), ignored -> new LinkedHashSet<>())
                        .addAll(entry.getValue());
            }
            long product = 1L;
            for (Set<Float> keys : merged.values()) {
                final int factor = Math.max(1, keys.size());
                product *= factor;
                if (product > budget) {
                    return true;
                }
            }
        }
        return false;
    }

    private Map<String, Set<Float>> collectBoundKeys(final Object controllableSource) {
        final Map<String, Set<Float>> byParam = new LinkedHashMap<>();
        for (Object binding : host.keyformBindings(controllableSource)) {
            final String paramId = host.keyformBindingParameterId(binding);
            if (paramId == null || paramId.isBlank()) {
                continue;
            }
            byParam.computeIfAbsent(paramId, ignored -> new LinkedHashSet<>()).addAll(host.keyformBindingKeys(binding));
        }
        return byParam;
    }

    private static void diag(final ProtectedExportSession<?, ?, ?> session, final String message) {
        final StringBuilder buffer = session.flattenDiag;
        if (buffer.length() + message.length() + 1 <= 4096) {
            buffer.append(message).append(';');
        }
    }
}
