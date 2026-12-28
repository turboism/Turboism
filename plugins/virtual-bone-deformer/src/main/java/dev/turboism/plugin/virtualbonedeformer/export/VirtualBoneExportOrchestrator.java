package dev.turboism.plugin.virtualbonedeformer.export;

import dev.turboism.plugin.virtualbonedeformer.baking.WarpDeformerBaker;
import dev.turboism.plugin.virtualbonedeformer.baking.WarpGridSkinningSolver;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDeformerIdentity;
import dev.turboism.plugin.virtualbonedeformer.model.ControlPointWeights;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneMapping;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.plugin.virtualbonedeformer.solver.RigEvaluator;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import dev.turboism.plugin.virtualbonedeformer.solver.SkeletalPhysicsState;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Coordinates isolated-copy virtual bone baking when Cubism exports {@code .moc3}
 * ({@link ExportLifecycleEvent.Kind#EMBEDDED_MODEL}) or {@code .motion3}
 * ({@link ExportLifecycleEvent.Kind#MOTION}) artifacts, following the
 * {@code ProtectedExportOrchestrator} pattern.
 *
 * <p>Guarantees:</p>
 * <ul>
 *   <li>Source {@code .cmo3} content hash and host Undo stack depth are verified unchanged after
 *       every export (success or failure).</li>
 *   <li>Re-entrancy guard prevents inner export re-drive from recursively triggering baking.</li>
 *   <li>Isolated working copy is always disposed in a {@code finally} block.</li>
 * </ul>
 */
public final class VirtualBoneExportOrchestrator {

    /**
     * Outcome report for one isolated-copy export baking session.
     *
     * @param handled whether the orchestrator intercepted and baked for this export
     * @param succeeded whether baking and native export on the isolated copy succeeded
     * @param sourceIntact whether post-export source document hash and Undo depth matched pre-export
     * @param copyDisposed whether the isolated copy was cleaned up
     * @param bakedKeyformCount total keyforms/frames baked into the isolated copy
     * @param failureReason empty on success, or bounded error summary on failure
     */
    public record ExportBakeReport(
            boolean handled,
            boolean succeeded,
            boolean sourceIntact,
            boolean copyDisposed,
            int bakedKeyformCount,
            String failureReason) {}

    private static final double DEFAULT_MOTION_FPS = 30.0;
    private static final double DEFAULT_MOTION_DURATION_SECONDS = 1.0;

    private final IsolatedExportHostOperations host;
    private final AtomicBoolean exportWindow = new AtomicBoolean();

    /**
     * Creates an export orchestrator backed by {@code host}.
     *
     * @param host isolated export host operations
     */
    public VirtualBoneExportOrchestrator(final IsolatedExportHostOperations host) {
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * Returns whether an inner isolated-copy export is currently executing on this orchestrator.
     *
     * @return {@code true} during inner export re-drive
     */
    public boolean isInExportWindow() {
        return exportWindow.get();
    }

    /**
     * Returns whether the backing {@link IsolatedExportHostOperations} can deliver a baked export
     * artifact to the user's chosen destination for {@code descriptor}.
     *
     * @param descriptor export lifecycle descriptor
     * @return {@code true} only when intercepting and vetoing the native export can deliver output
     */
    public boolean canDeliverNativeExport(final ExportLifecycleEvent.Descriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        return supportsExportKind(descriptor.kind()) && host.canDeliverNativeExport(descriptor);
    }

    /**
     * Returns whether {@code kind} is a runtime artifact export that requires virtual bone baking.
     *
     * @param kind export artifact kind
     * @return {@code true} for {@code EMBEDDED_MODEL} (`.moc3`) or {@code MOTION} (`.motion3`)
     */
    public static boolean supportsExportKind(final ExportLifecycleEvent.Kind kind) {
        return kind == ExportLifecycleEvent.Kind.EMBEDDED_MODEL || kind == ExportLifecycleEvent.Kind.MOTION;
    }

    /**
     * Returns whether {@code deformerId} is a backing deformer managed by Virtual Bone Deformer
     * according to the shared {@value BoneDeformerIdentity#DEFORMER_ID_PREFIX} prefix convention.
     *
     * @param deformerId candidate Cubism deformer ID
     * @return {@code true} when {@code deformerId} carries the bone deformer prefix
     */
    public static boolean isManagedBoneDeformer(final String deformerId) {
        return BoneDeformerIdentity.isBoneDeformerId(deformerId);
    }

    /**
     * Resolves all effective {@link WarpBindingDefinition} targets for {@code rig}, combining
     * explicit sidecar bindings with any bone-level {@code turboism_bone_deformer_*} backing
     * deformers not yet listed explicitly.
     *
     * @param rig virtual bone rig
     * @return immutable list of warp bindings to bake during isolated export
     */
    public static List<WarpBindingDefinition> effectiveWarpBindings(final VirtualBoneRig rig) {
        Objects.requireNonNull(rig, "rig");
        final List<WarpBindingDefinition> resolved = new ArrayList<>(rig.warpBindings());
        final Set<String> seenIds = new LinkedHashSet<>();
        for (final WarpBindingDefinition binding : rig.warpBindings()) {
            seenIds.add(binding.warpDeformerId());
        }
        for (final BoneDefinition bone : rig.bones()) {
            bone.backingDeformerId()
                    .filter(BoneDeformerIdentity::isBoneDeformerId)
                    .filter(seenIds::add)
                    .ifPresent(id -> resolved.add(WarpBindingDefinition.defaults(id, id)));
        }
        return List.copyOf(resolved);
    }

    /**
     * Executes isolated-copy baking and native export for {@code descriptor} and {@code rigs}.
     *
     * @param descriptor export lifecycle descriptor
     * @param modelGuid owning source model GUID
     * @param rigs active virtual bone rigs for the model
     * @return immutable export bake report
     */
    public ExportBakeReport executeIsolatedExport(
            final ExportLifecycleEvent.Descriptor descriptor, final String modelGuid, final List<VirtualBoneRig> rigs) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(modelGuid, "modelGuid");
        Objects.requireNonNull(rigs, "rigs");

        if (!supportsExportKind(descriptor.kind())) {
            return new ExportBakeReport(false, true, true, true, 0, "");
        }
        final List<VirtualBoneRig> activeRigs = rigs.stream()
                .filter(VirtualBoneRig::enabled)
                .filter(rig -> !effectiveWarpBindings(rig).isEmpty())
                .toList();
        if (activeRigs.isEmpty()) {
            return new ExportBakeReport(false, true, true, true, 0, "");
        }
        if (!exportWindow.compareAndSet(false, true)) {
            // Re-entrant inner export call: pass through cleanly without double-baking.
            return new ExportBakeReport(false, true, true, true, 0, "");
        }

        IsolatedExportHostOperations.SourceInvariants before = null;
        IsolatedExportHostOperations.IsolatedCopyHandle copy = null;
        boolean copyDisposed = false;
        int totalBaked = 0;
        boolean succeeded = false;
        String failureReason = "";

        try {
            before = host.snapshotSourceInvariants(modelGuid);
            copy = host.cloneToIsolatedCopy(modelGuid);
            if (descriptor.kind() == ExportLifecycleEvent.Kind.EMBEDDED_MODEL) {
                totalBaked = bakeEmbeddedModelOnCopy(copy, activeRigs);
            } else {
                totalBaked = bakeMotionOnCopy(copy, activeRigs, DEFAULT_MOTION_DURATION_SECONDS, DEFAULT_MOTION_FPS);
            }
            host.driveNativeExportOnCopy(copy, descriptor);
            succeeded = true;
        } catch (final RuntimeException failure) {
            succeeded = false;
            failureReason = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        } finally {
            if (copy != null) {
                try {
                    host.disposeIsolatedCopy(copy);
                    copyDisposed = true;
                } catch (final RuntimeException disposeFailure) {
                    copyDisposed = false;
                    if (failureReason.isEmpty()) {
                        failureReason = "Isolated copy cleanup failed: " + disposeFailure.getMessage();
                    }
                }
            } else {
                copyDisposed = true;
            }
            exportWindow.set(false);
        }

        final boolean sourceIntact;
        if (before == null) {
            sourceIntact = true;
        } else {
            boolean intact;
            try {
                final IsolatedExportHostOperations.SourceInvariants after = host.snapshotSourceInvariants(modelGuid);
                intact = before.documentContentHash().equals(after.documentContentHash())
                        && before.undoStackDepth() == after.undoStackDepth();
            } catch (final RuntimeException verifyFailure) {
                intact = false;
                if (failureReason.isEmpty()) {
                    failureReason = "Post-export invariant verification failed: " + verifyFailure.getMessage();
                }
            }
            sourceIntact = intact;
        }
        if (!sourceIntact) {
            succeeded = false;
            if (failureReason.isEmpty()) {
                failureReason = "Source document invariants mutated during export";
            }
        }
        return new ExportBakeReport(true, succeeded, sourceIntact, copyDisposed, totalBaked, failureReason);
    }

    private int bakeEmbeddedModelOnCopy(
            final IsolatedExportHostOperations.IsolatedCopyHandle copy, final List<VirtualBoneRig> rigs) {
        int bakedSamples = 0;
        for (final VirtualBoneRig rig : rigs) {
            final Set<String> paramIds = new LinkedHashSet<>();
            for (final ParameterBoneMapping mapping : rig.parameterMappings()) {
                paramIds.add(mapping.parameterId());
            }
            for (final WarpBindingDefinition binding : effectiveWarpBindings(rig)) {
                final List<Point2> restPoints = host.readWarpRestControlPoints(copy, binding.warpDeformerId());
                if (restPoints.isEmpty()) {
                    continue;
                }
                if (paramIds.isEmpty()) {
                    final WarpDeformerBaker.WarpBakePlan singlePlan = WarpDeformerBaker.planParameterSweepBake(
                            rig, binding, restPoints, "__rest__", List.of(0.0), Map.of());
                    host.applyWarpBakePlanToCopy(copy, singlePlan);
                    bakedSamples += singlePlan.samples().size();
                } else {
                    for (final String paramId : paramIds) {
                        final List<Double> baseKeys = baseKeyValuesForParam(rig, paramId);
                        final WarpDeformerBaker.WarpBakePlan plan = WarpDeformerBaker.planParameterSweepBake(
                                rig, binding, restPoints, paramId, baseKeys, Map.of());
                        host.applyWarpBakePlanToCopy(copy, plan);
                        bakedSamples += plan.samples().size();
                    }
                }
            }
        }
        return bakedSamples;
    }

    private int bakeMotionOnCopy(
            final IsolatedExportHostOperations.IsolatedCopyHandle copy,
            final List<VirtualBoneRig> rigs,
            final double durationSeconds,
            final double fps) {
        final int frameCount = Math.max(1, (int) Math.round(durationSeconds * fps));
        int totalFrames = 0;
        for (final VirtualBoneRig rig : rigs) {
            final SkeletalPhysicsState physicsState = new SkeletalPhysicsState();
            physicsState.resetAll();
            final RigPoseState restPose = RigEvaluator.evaluateKinematic(rig, Map.of());
            for (final WarpBindingDefinition binding : effectiveWarpBindings(rig)) {
                final List<Point2> restPoints = host.readWarpRestControlPoints(copy, binding.warpDeformerId());
                if (restPoints.isEmpty()) {
                    continue;
                }
                final Map<Integer, ControlPointWeights> weights =
                        WarpGridSkinningSolver.resolveWeights(restPoints, restPose, binding);
                final Map<Double, List<Point2>> frames = new LinkedHashMap<>();
                for (int frame = 0; frame <= frameCount; frame++) {
                    final double timeSec = frame / fps;
                    final RigPoseState posed = RigEvaluator.evaluateAtTimeline(rig, Map.of(), physicsState, timeSec);
                    final List<Point2> deformed =
                            WarpGridSkinningSolver.deform(restPoints, posed, weights, binding.skinningMethod());
                    frames.put(timeSec, deformed);
                }
                host.applyMotionFramesToCopy(copy, binding.warpDeformerId(), frames);
                totalFrames += frames.size();
            }
        }
        return totalFrames;
    }

    private static List<Double> baseKeyValuesForParam(final VirtualBoneRig rig, final String paramId) {
        double min = Double.POSITIVE_INFINITY;
        double def = 0.0;
        double max = Double.NEGATIVE_INFINITY;
        for (final ParameterBoneMapping mapping : rig.parameterMappings()) {
            if (mapping.parameterId().equals(paramId)) {
                min = Math.min(min, mapping.minParam());
                def = mapping.defaultParam();
                max = Math.max(max, mapping.maxParam());
            }
        }
        if (!Double.isFinite(min) || !Double.isFinite(max)) {
            return List.of(-1.0, 0.0, 1.0);
        }
        if (Math.abs(min - def) < 1e-6 || Math.abs(max - def) < 1e-6) {
            return List.of(min, max);
        }
        return List.of(min, def, max);
    }
}
