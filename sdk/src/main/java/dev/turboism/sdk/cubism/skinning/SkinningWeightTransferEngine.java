package dev.turboism.sdk.cubism.skinning;

import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.BudgetExceededException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyRowPolicy;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyWeightRowException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GlueCleanupSummary;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GlueTransferSummary;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.TransferMode;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupOptions;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferPreview;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pure computational engine for cross-ArtMesh spatial Glue weight transfer and deterministic weight cleanup.
 *
 * <p>Uses a bounded 2D Uniform Grid spatial index to avoid {@code O(V_target * T_source)} scans on dense meshes.</p>
 */
final class SkinningWeightTransferEngine {

    private static final double BARYCENTRIC_EPSILON = 1e-5;
    private static final double DEGENERATE_AREA_EPSILON = 1e-12;
    private static final float WEIGHT_CHANGE_EPSILON = 1e-6f;
    private static final int MAX_GRID_AXIS = 256;

    private SkinningWeightTransferEngine() {}

    /** Oriented view of one Glue relative to a specific ArtMesh. */
    record OrientedGlueData(
            String glueId, boolean meshIsDrawableA, String partnerArtMeshId, List<GlueVertexBinding> bindings) {
        OrientedGlueData {
            Objects.requireNonNull(glueId, "glueId");
            Objects.requireNonNull(partnerArtMeshId, "partnerArtMeshId");
            bindings = List.copyOf(Objects.requireNonNull(bindings, "bindings"));
        }
    }

    /** Planned transfer mapping between one source Glue and one target Glue (existing or newly created). */
    record GlueTransferTarget(
            OrientedGlueData sourceGlue,
            String targetGlueId,
            boolean createNew,
            boolean targetMeshIsDrawableA,
            String targetPartnerArtMeshId,
            List<GlueVertexBinding> existingTargetBindings) {
        GlueTransferTarget {
            Objects.requireNonNull(sourceGlue, "sourceGlue");
            Objects.requireNonNull(targetGlueId, "targetGlueId");
            Objects.requireNonNull(targetPartnerArtMeshId, "targetPartnerArtMeshId");
            existingTargetBindings =
                    List.copyOf(Objects.requireNonNull(existingTargetBindings, "existingTargetBindings"));
        }
    }

    /** Planned bindings to write for one Glue during transfer. */
    record PlannedGlueWrite(
            GlueTransferTarget target, List<GlueVertexBinding> plannedBindings, GlueTransferSummary summary) {}

    /** Complete pure computation output for a weight transfer request. */
    record TransferComputation(WeightTransferPreview preview, List<PlannedGlueWrite> writes) {}

    /** Planned bindings to write for one Glue during cleanup. */
    record PlannedCleanupWrite(
            OrientedGlueData glue, List<GlueVertexBinding> plannedBindings, GlueCleanupSummary summary) {}

    /** Complete pure computation output for a weight cleanup request. */
    record CleanupComputation(WeightCleanupResult result, List<PlannedCleanupWrite> writes) {}

    private record VertexSample(boolean matched, int v0, int v1, int v2, double b0, double b1, double b2) {
        static VertexSample unmatched() {
            return new VertexSample(false, -1, -1, -1, 0.0, 0.0, 0.0);
        }

        static VertexSample single(final int vertexIndex) {
            return new VertexSample(true, vertexIndex, -1, -1, 1.0, 0.0, 0.0);
        }

        static VertexSample triangle(
                final int v0, final int v1, final int v2, final double b0, final double b1, final double b2) {
            return new VertexSample(true, v0, v1, v2, b0, b1, b2);
        }
    }

    private record VertexWeightEntry(int partnerVertexIndex, float meshWeight, float partnerWeight) {}

    private record Influence(
            String glueId, int partnerVertexIndex, float meshWeight, float partnerWeight, boolean allowedByWhitelist) {}

    static TransferComputation computeTransfer(
            final String sourceArtMeshId,
            final String targetArtMeshId,
            final ArtMeshGeometry sourceGeometry,
            final ArtMeshGeometry targetGeometry,
            final TransferMode mode,
            final GeometrySpace geometrySpace,
            final Optional<Float> tolerance,
            final Optional<Float> mirrorAxis,
            final List<Integer> requestedVertexIndices,
            final List<GlueTransferTarget> targets,
            final Optional<WeightCleanupOptions> postCleanupOptions) {
        Objects.requireNonNull(sourceGeometry, "sourceGeometry");
        Objects.requireNonNull(targetGeometry, "targetGeometry");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(geometrySpace, "geometrySpace");
        Objects.requireNonNull(targets, "targets");

        validateMeshBudget(sourceGeometry, "sourceArtMesh");
        validateMeshBudget(targetGeometry, "targetArtMesh");
        if (targets.size() > SkinningWeightTransferService.MAX_GLUES_PER_REQUEST) {
            throw new BudgetExceededException("Target Glue count " + targets.size() + " exceeds maximum "
                    + SkinningWeightTransferService.MAX_GLUES_PER_REQUEST);
        }

        final int sourceVertexCount = sourceGeometry.positions().size();
        final int targetVertexCount = targetGeometry.positions().size();
        final int[] targetVertices = resolveTargetVertices(requestedVertexIndices, targetVertexCount);

        if (mode == TransferMode.TOPOLOGY) {
            if (sourceVertexCount != targetVertexCount
                    || !sourceGeometry.triangleIndices().equals(targetGeometry.triangleIndices())) {
                throw new IllegalArgumentException(
                        "Source and target ArtMesh topology do not match for TOPOLOGY transfer mode");
            }
        }

        final float[] srcX = new float[sourceVertexCount];
        final float[] srcY = new float[sourceVertexCount];
        final boolean mirror = mirrorAxis.isPresent();
        final float axis = mirror ? mirrorAxis.get() : 0.0f;
        for (int i = 0; i < sourceVertexCount; i++) {
            final Point2 p = sourceGeometry.positions().get(i);
            srcX[i] = mirror ? (2.0f * axis - p.x()) : p.x();
            srcY[i] = p.y();
        }

        final VertexSample[] samples = sampleTargetVertices(
                mode,
                srcX,
                srcY,
                sourceGeometry.triangleIndices(),
                targetGeometry.positions(),
                targetVertices,
                tolerance);

        int matchedCount = 0;
        int unmatchedCount = 0;
        final ArrayList<Integer> unmatchedSample = new ArrayList<>();
        boolean truncated = false;
        for (int i = 0; i < targetVertices.length; i++) {
            if (samples[i].matched()) {
                matchedCount++;
            } else {
                unmatchedCount++;
                if (unmatchedSample.size() < SkinningWeightTransferService.MAX_UNMATCHED_SAMPLE_INDICES) {
                    unmatchedSample.add(targetVertices[i]);
                } else {
                    truncated = true;
                }
            }
        }

        final Set<Integer> selectedSet = new HashSet<>(targetVertices.length * 2);
        for (int idx : targetVertices) {
            selectedSet.add(idx);
        }

        // Compute raw transferred bindings per target Glue
        final ArrayList<List<GlueVertexBinding>> plannedBindingsPerTarget = new ArrayList<>(targets.size());
        for (final GlueTransferTarget target : targets) {
            final Map<Integer, VertexWeightEntry> sourceByVertex = indexBindingsByMeshVertex(target.sourceGlue());
            final Map<Integer, VertexWeightEntry> targetByVertex = new LinkedHashMap<>();

            // Preserve existing bindings on vertices outside requested subset OR unmatched vertices
            for (final GlueVertexBinding existing : target.existingTargetBindings()) {
                final int meshIdx = target.targetMeshIsDrawableA() ? existing.vertexIndexA() : existing.vertexIndexB();
                final int partnerIdx =
                        target.targetMeshIsDrawableA() ? existing.vertexIndexB() : existing.vertexIndexA();
                final float meshW = target.targetMeshIsDrawableA() ? existing.weightA() : existing.weightB();
                final float partnerW = target.targetMeshIsDrawableA() ? existing.weightB() : existing.weightA();
                targetByVertex.putIfAbsent(meshIdx, new VertexWeightEntry(partnerIdx, meshW, partnerW));
            }

            for (int i = 0; i < targetVertices.length; i++) {
                final VertexSample sample = samples[i];
                if (!sample.matched()) {
                    continue;
                }
                final int targetIdx = targetVertices[i];
                final VertexWeightEntry sampled = sampleWeightEntry(sample, sourceByVertex);
                if (sampled == null) {
                    targetByVertex.remove(targetIdx);
                } else {
                    targetByVertex.put(targetIdx, sampled);
                }
            }

            plannedBindingsPerTarget.add(assembleBindings(targetByVertex, target.targetMeshIsDrawableA()));
        }

        // Optional post-transfer cleanup
        if (postCleanupOptions.isPresent() && !targets.isEmpty()) {
            final WeightCleanupOptions opts = postCleanupOptions.get();
            final ArrayList<OrientedGlueData> postTransferGlues = new ArrayList<>(targets.size());
            for (int i = 0; i < targets.size(); i++) {
                final GlueTransferTarget target = targets.get(i);
                postTransferGlues.add(new OrientedGlueData(
                        target.targetGlueId(),
                        target.targetMeshIsDrawableA(),
                        target.targetPartnerArtMeshId(),
                        plannedBindingsPerTarget.get(i)));
            }
            final List<Integer> cleanupVertices =
                    opts.vertexIndices().isEmpty() ? requestedVertexIndices : opts.vertexIndices();
            final WeightCleanupOptions effectiveCleanup = new WeightCleanupOptions(
                    opts.maxInfluences(),
                    opts.cutoff(),
                    opts.restrictToGlueIds(),
                    cleanupVertices,
                    opts.emptyRowPolicy());
            final CleanupComputation cleaned =
                    computeCleanup(targetArtMeshId, targetVertexCount, postTransferGlues, effectiveCleanup, false);
            for (int i = 0; i < cleaned.writes().size(); i++) {
                plannedBindingsPerTarget.set(i, cleaned.writes().get(i).plannedBindings());
            }
        }

        final ArrayList<PlannedGlueWrite> writes = new ArrayList<>(targets.size());
        final ArrayList<GlueTransferSummary> summaries = new ArrayList<>(targets.size());
        final ArrayList<String> affectedGlueIds = new ArrayList<>(targets.size());
        int totalChangedBindings = 0;

        for (int i = 0; i < targets.size(); i++) {
            final GlueTransferTarget target = targets.get(i);
            final List<GlueVertexBinding> before = target.existingTargetBindings();
            final List<GlueVertexBinding> after = plannedBindingsPerTarget.get(i);
            final int changed = countBindingDifferences(before, after);
            totalChangedBindings += changed;
            final GlueTransferSummary summary = new GlueTransferSummary(
                    target.sourceGlue().glueId(),
                    target.targetGlueId(),
                    target.createNew(),
                    before.size(),
                    after.size(),
                    changed);
            summaries.add(summary);
            if (target.createNew() || changed > 0) {
                affectedGlueIds.add(target.targetGlueId());
            }
            writes.add(new PlannedGlueWrite(target, after, summary));
        }

        final WeightTransferPreview preview = new WeightTransferPreview(
                sourceArtMeshId,
                targetArtMeshId,
                mode,
                geometrySpace,
                targetVertices.length,
                matchedCount,
                unmatchedCount,
                unmatchedSample,
                truncated,
                affectedGlueIds,
                summaries,
                totalChangedBindings);
        return new TransferComputation(preview, writes);
    }

    static CleanupComputation computeCleanup(
            final String artMeshId,
            final int vertexCount,
            final List<OrientedGlueData> attachedGlues,
            final WeightCleanupOptions options,
            final boolean dryRun) {
        Objects.requireNonNull(artMeshId, "artMeshId");
        Objects.requireNonNull(attachedGlues, "attachedGlues");
        Objects.requireNonNull(options, "options");

        if (vertexCount > SkinningWeightTransferService.MAX_VERTICES_PER_MESH) {
            throw new BudgetExceededException("ArtMesh vertex count " + vertexCount + " exceeds maximum "
                    + SkinningWeightTransferService.MAX_VERTICES_PER_MESH);
        }
        if (attachedGlues.size() > SkinningWeightTransferService.MAX_GLUES_PER_REQUEST) {
            throw new BudgetExceededException("Attached Glue count " + attachedGlues.size() + " exceeds maximum "
                    + SkinningWeightTransferService.MAX_GLUES_PER_REQUEST);
        }

        final int[] targetVertices = resolveTargetVertices(options.vertexIndices(), vertexCount);
        final Set<String> attachedIds = new HashSet<>(attachedGlues.size() * 2);
        for (OrientedGlueData glue : attachedGlues) {
            attachedIds.add(glue.glueId());
        }
        final Set<String> whitelist = new HashSet<>(options.restrictToGlueIds());
        for (String allowedId : whitelist) {
            if (!attachedIds.contains(allowedId)) {
                throw new IllegalArgumentException(
                        "restrictToGlueIds contains Glue ID not attached to ArtMesh " + artMeshId + ": " + allowedId);
            }
        }
        final boolean hasWhitelist = !whitelist.isEmpty();

        // Group existing influences per vertex across all attached Glues
        final Map<Integer, List<Influence>> influencesByVertex = new HashMap<>();
        final Map<String, Map<Integer, List<GlueVertexBinding>>> preservedByGlue = new LinkedHashMap<>();
        final Set<Integer> selectedVertexSet = new HashSet<>(targetVertices.length * 2);
        for (int idx : targetVertices) {
            selectedVertexSet.add(idx);
        }

        for (final OrientedGlueData glue : attachedGlues) {
            final Map<Integer, List<GlueVertexBinding>> kept = new LinkedHashMap<>();
            preservedByGlue.put(glue.glueId(), kept);
            final boolean allowed = !hasWhitelist || whitelist.contains(glue.glueId());
            for (final GlueVertexBinding binding : glue.bindings()) {
                final int meshIdx = glue.meshIsDrawableA() ? binding.vertexIndexA() : binding.vertexIndexB();
                final int partnerIdx = glue.meshIsDrawableA() ? binding.vertexIndexB() : binding.vertexIndexA();
                final float meshW = glue.meshIsDrawableA() ? binding.weightA() : binding.weightB();
                final float partnerW = glue.meshIsDrawableA() ? binding.weightB() : binding.weightA();
                if (!selectedVertexSet.contains(meshIdx)) {
                    kept.computeIfAbsent(meshIdx, k -> new ArrayList<>()).add(binding);
                } else {
                    influencesByVertex
                            .computeIfAbsent(meshIdx, k -> new ArrayList<>())
                            .add(new Influence(glue.glueId(), partnerIdx, meshW, partnerW, allowed));
                }
            }
        }

        final Comparator<Influence> influenceComparator = Comparator.comparingDouble(
                        (Influence inf) -> -((double) inf.meshWeight()))
                .thenComparing(Influence::glueId)
                .thenComparingInt(Influence::partnerVertexIndex);

        int modifiedVertices = 0;
        int fallbackVertices = 0;
        final ArrayList<Integer> offendingEmptyRows = new ArrayList<>();

        final Map<String, List<GlueVertexBinding>> newBindingsByGlue = new LinkedHashMap<>();
        for (OrientedGlueData glue : attachedGlues) {
            final ArrayList<GlueVertexBinding> list = new ArrayList<>();
            for (List<GlueVertexBinding> preserved :
                    preservedByGlue.get(glue.glueId()).values()) {
                list.addAll(preserved);
            }
            newBindingsByGlue.put(glue.glueId(), list);
        }
        final Map<String, Boolean> glueSideA = new HashMap<>();
        for (OrientedGlueData glue : attachedGlues) {
            glueSideA.put(glue.glueId(), glue.meshIsDrawableA());
        }

        for (final int vertexIdx : targetVertices) {
            final List<Influence> original = influencesByVertex.get(vertexIdx);
            if (original == null || original.isEmpty()) {
                continue;
            }
            final ArrayList<Influence> surviving = new ArrayList<>(original.size());
            for (Influence inf : original) {
                if (inf.allowedByWhitelist() && inf.meshWeight() >= options.cutoff() && inf.meshWeight() > 0.0f) {
                    surviving.add(inf);
                }
            }
            surviving.sort(influenceComparator);
            if (surviving.size() > options.maxInfluences()) {
                surviving.subList(options.maxInfluences(), surviving.size()).clear();
            }

            if (surviving.isEmpty()) {
                if (options.emptyRowPolicy() == EmptyRowPolicy.REJECT) {
                    if (offendingEmptyRows.size() < SkinningWeightTransferService.MAX_UNMATCHED_SAMPLE_INDICES) {
                        offendingEmptyRows.add(vertexIdx);
                    }
                    continue;
                }
                // KEEP_DOMINANT: prefer highest-weight whitelisted influence, else overall highest
                final ArrayList<Influence> fallbackPool = new ArrayList<>();
                for (Influence inf : original) {
                    if (inf.allowedByWhitelist()) {
                        fallbackPool.add(inf);
                    }
                }
                if (fallbackPool.isEmpty()) {
                    fallbackPool.addAll(original);
                }
                fallbackPool.sort(influenceComparator);
                final Influence dominant = fallbackPool.get(0);
                surviving.add(new Influence(
                        dominant.glueId(),
                        dominant.partnerVertexIndex(),
                        1.0f,
                        dominant.partnerWeight(),
                        dominant.allowedByWhitelist()));
                fallbackVertices++;
            }

            // Deterministic double-precision normalization
            double sum = 0.0;
            for (Influence inf : surviving) {
                sum += inf.meshWeight();
            }
            final ArrayList<Influence> normalized = new ArrayList<>(surviving.size());
            if (sum > 0.0) {
                for (Influence inf : surviving) {
                    final float normW = clampUnit((float) (inf.meshWeight() / sum));
                    normalized.add(new Influence(
                            inf.glueId(),
                            inf.partnerVertexIndex(),
                            normW,
                            inf.partnerWeight(),
                            inf.allowedByWhitelist()));
                }
            } else {
                final Influence first = surviving.get(0);
                normalized.add(new Influence(
                        first.glueId(),
                        first.partnerVertexIndex(),
                        1.0f,
                        first.partnerWeight(),
                        first.allowedByWhitelist()));
            }

            if (vertexInfluencesChanged(original, normalized)) {
                modifiedVertices++;
            }

            for (Influence inf : normalized) {
                final boolean sideA = glueSideA.get(inf.glueId());
                final GlueVertexBinding binding = sideA
                        ? new GlueVertexBinding(
                                vertexIdx, inf.partnerVertexIndex(), inf.meshWeight(), inf.partnerWeight())
                        : new GlueVertexBinding(
                                inf.partnerVertexIndex(), vertexIdx, inf.partnerWeight(), inf.meshWeight());
                newBindingsByGlue.get(inf.glueId()).add(binding);
            }
        }

        if (!offendingEmptyRows.isEmpty()) {
            throw new EmptyWeightRowException(
                    "Weight cleanup removed all valid influences on " + offendingEmptyRows.size()
                            + " vertex/vertices (policy=REJECT)",
                    offendingEmptyRows);
        }

        final ArrayList<PlannedCleanupWrite> writes = new ArrayList<>(attachedGlues.size());
        final ArrayList<GlueCleanupSummary> summaries = new ArrayList<>(attachedGlues.size());
        final ArrayList<String> affectedGlueIds = new ArrayList<>();
        int totalRemoved = 0;
        int totalRenormalized = 0;

        for (final OrientedGlueData glue : attachedGlues) {
            final List<GlueVertexBinding> planned = newBindingsByGlue.get(glue.glueId());
            planned.sort(Comparator.comparingInt(GlueVertexBinding::vertexIndexA)
                    .thenComparingInt(GlueVertexBinding::vertexIndexB));
            final List<GlueVertexBinding> immutablePlanned = List.copyOf(planned);
            final DiffStats diff = computeCleanupDiff(glue.bindings(), immutablePlanned);
            totalRemoved += diff.removed();
            totalRenormalized += diff.renormalized();
            final GlueCleanupSummary summary = new GlueCleanupSummary(
                    glue.glueId(),
                    glue.bindings().size(),
                    immutablePlanned.size(),
                    diff.removed(),
                    diff.renormalized());
            summaries.add(summary);
            if (diff.removed() > 0
                    || diff.renormalized() > 0
                    || !glue.bindings().equals(immutablePlanned)) {
                affectedGlueIds.add(glue.glueId());
            }
            writes.add(new PlannedCleanupWrite(glue, immutablePlanned, summary));
        }

        final WeightCleanupResult result = new WeightCleanupResult(
                artMeshId,
                dryRun,
                !dryRun && !affectedGlueIds.isEmpty(),
                targetVertices.length,
                modifiedVertices,
                fallbackVertices,
                affectedGlueIds,
                summaries,
                totalRemoved,
                totalRenormalized);
        return new CleanupComputation(result, writes);
    }

    private static VertexSample[] sampleTargetVertices(
            final TransferMode mode,
            final float[] srcX,
            final float[] srcY,
            final List<Integer> sourceTriangles,
            final List<Point2> targetPositions,
            final int[] targetVertices,
            final Optional<Float> tolerance) {
        final VertexSample[] samples = new VertexSample[targetVertices.length];
        if (srcX.length == 0) {
            Arrays.fill(samples, VertexSample.unmatched());
            return samples;
        }
        if (mode == TransferMode.TOPOLOGY) {
            for (int i = 0; i < targetVertices.length; i++) {
                samples[i] = VertexSample.single(targetVertices[i]);
            }
            return samples;
        }

        final Bounds bounds = computeBounds(srcX, srcY);
        if (mode == TransferMode.NEAREST) {
            final float tol =
                    tolerance.orElseThrow(() -> new IllegalArgumentException("tolerance is required for NEAREST mode"));
            final double tolSq = ((double) tol) * ((double) tol);
            final PointGrid grid = PointGrid.build(srcX, srcY, bounds);
            for (int i = 0; i < targetVertices.length; i++) {
                final Point2 tp = targetPositions.get(targetVertices[i]);
                final int nearest = grid.findNearest(tp.x(), tp.y(), tol, tolSq, srcX, srcY);
                samples[i] = nearest >= 0 ? VertexSample.single(nearest) : VertexSample.unmatched();
            }
            return samples;
        }

        // TransferMode.INTERPOLATE
        final int triCount = sourceTriangles.size() / 3;
        final TriangleGrid triGrid = TriangleGrid.build(srcX, srcY, sourceTriangles, triCount, bounds);
        final PointGrid fallbackGrid = tolerance.isPresent() ? PointGrid.build(srcX, srcY, bounds) : null;
        final float fallbackTol = tolerance.orElse(0.0f);
        final double fallbackTolSq = ((double) fallbackTol) * ((double) fallbackTol);

        for (int i = 0; i < targetVertices.length; i++) {
            final Point2 tp = targetPositions.get(targetVertices[i]);
            VertexSample sample = triGrid.sampleBarycentric(tp.x(), tp.y(), srcX, srcY, sourceTriangles);
            if (!sample.matched() && fallbackGrid != null) {
                final int nearest = fallbackGrid.findNearest(tp.x(), tp.y(), fallbackTol, fallbackTolSq, srcX, srcY);
                if (nearest >= 0) {
                    sample = VertexSample.single(nearest);
                }
            }
            samples[i] = sample;
        }
        return samples;
    }

    private static VertexWeightEntry sampleWeightEntry(
            final VertexSample sample, final Map<Integer, VertexWeightEntry> sourceByVertex) {
        if (sample.v1() < 0) {
            return sourceByVertex.get(sample.v0());
        }
        final VertexWeightEntry e0 = sourceByVertex.get(sample.v0());
        final VertexWeightEntry e1 = sourceByVertex.get(sample.v1());
        final VertexWeightEntry e2 = sourceByVertex.get(sample.v2());
        if (e0 == null && e1 == null && e2 == null) {
            return null;
        }
        final double wMesh = (e0 != null ? sample.b0() * e0.meshWeight() : 0.0)
                + (e1 != null ? sample.b1() * e1.meshWeight() : 0.0)
                + (e2 != null ? sample.b2() * e2.meshWeight() : 0.0);
        final double wPartner = (e0 != null ? sample.b0() * e0.partnerWeight() : 0.0)
                + (e1 != null ? sample.b1() * e1.partnerWeight() : 0.0)
                + (e2 != null ? sample.b2() * e2.partnerWeight() : 0.0);

        // Choose dominant contributing vertex's partnerVertexIndex deterministically
        int partnerVertex = -1;
        double bestContribution = -1.0;
        if (e0 != null) {
            final double c = sample.b0() * Math.max(e0.meshWeight(), 1e-6);
            if (c > bestContribution) {
                bestContribution = c;
                partnerVertex = e0.partnerVertexIndex();
            }
        }
        if (e1 != null) {
            final double c = sample.b1() * Math.max(e1.meshWeight(), 1e-6);
            if (c > bestContribution) {
                bestContribution = c;
                partnerVertex = e1.partnerVertexIndex();
            }
        }
        if (e2 != null) {
            final double c = sample.b2() * Math.max(e2.meshWeight(), 1e-6);
            if (c > bestContribution) {
                partnerVertex = e2.partnerVertexIndex();
            }
        }
        if (partnerVertex < 0) {
            return null;
        }
        final float clampedMesh = clampUnit((float) wMesh);
        final float clampedPartner = clampUnit((float) wPartner);
        if (clampedMesh == 0.0f && clampedPartner == 0.0f) {
            return null;
        }
        return new VertexWeightEntry(partnerVertex, clampedMesh, clampedPartner);
    }

    private static Map<Integer, VertexWeightEntry> indexBindingsByMeshVertex(final OrientedGlueData glue) {
        final Map<Integer, VertexWeightEntry> map =
                new HashMap<>(glue.bindings().size() * 2);
        for (final GlueVertexBinding binding : glue.bindings()) {
            final int meshIdx = glue.meshIsDrawableA() ? binding.vertexIndexA() : binding.vertexIndexB();
            final int partnerIdx = glue.meshIsDrawableA() ? binding.vertexIndexB() : binding.vertexIndexA();
            final float meshW = glue.meshIsDrawableA() ? binding.weightA() : binding.weightB();
            final float partnerW = glue.meshIsDrawableA() ? binding.weightB() : binding.weightA();
            final VertexWeightEntry existing = map.get(meshIdx);
            if (existing == null || meshW > existing.meshWeight()) {
                map.put(meshIdx, new VertexWeightEntry(partnerIdx, meshW, partnerW));
            }
        }
        return map;
    }

    private static List<GlueVertexBinding> assembleBindings(
            final Map<Integer, VertexWeightEntry> byMeshVertex, final boolean meshIsDrawableA) {
        final ArrayList<GlueVertexBinding> result = new ArrayList<>(byMeshVertex.size());
        for (Map.Entry<Integer, VertexWeightEntry> entry : byMeshVertex.entrySet()) {
            final int meshIdx = entry.getKey();
            final VertexWeightEntry w = entry.getValue();
            result.add(
                    meshIsDrawableA
                            ? new GlueVertexBinding(meshIdx, w.partnerVertexIndex(), w.meshWeight(), w.partnerWeight())
                            : new GlueVertexBinding(
                                    w.partnerVertexIndex(), meshIdx, w.partnerWeight(), w.meshWeight()));
        }
        result.sort(Comparator.comparingInt(GlueVertexBinding::vertexIndexA)
                .thenComparingInt(GlueVertexBinding::vertexIndexB));
        return List.copyOf(result);
    }

    private static int[] resolveTargetVertices(final List<Integer> requested, final int vertexCount) {
        if (requested == null || requested.isEmpty()) {
            final int[] all = new int[vertexCount];
            for (int i = 0; i < vertexCount; i++) {
                all[i] = i;
            }
            return all;
        }
        final int[] selected = new int[requested.size()];
        for (int i = 0; i < requested.size(); i++) {
            final int idx = requested.get(i);
            if (idx < 0 || idx >= vertexCount) {
                throw new IllegalArgumentException(
                        "vertexIndices entry " + idx + " is out of bounds for vertexCount=" + vertexCount);
            }
            selected[i] = idx;
        }
        return selected;
    }

    private static void validateMeshBudget(final ArtMeshGeometry geometry, final String label) {
        if (geometry.positions().size() > SkinningWeightTransferService.MAX_VERTICES_PER_MESH) {
            throw new BudgetExceededException(
                    label + " vertex count " + geometry.positions().size() + " exceeds maximum "
                            + SkinningWeightTransferService.MAX_VERTICES_PER_MESH);
        }
        final int triCount = geometry.triangleIndices().size() / 3;
        if (triCount > SkinningWeightTransferService.MAX_TRIANGLES_PER_MESH) {
            throw new BudgetExceededException(label + " triangle count " + triCount + " exceeds maximum "
                    + SkinningWeightTransferService.MAX_TRIANGLES_PER_MESH);
        }
    }

    private static boolean vertexInfluencesChanged(final List<Influence> original, final List<Influence> normalized) {
        if (original.size() != normalized.size()) {
            return true;
        }
        final Map<String, Float> origMap = new HashMap<>(original.size() * 2);
        for (Influence inf : original) {
            origMap.put(inf.glueId() + "#" + inf.partnerVertexIndex(), inf.meshWeight());
        }
        for (Influence inf : normalized) {
            final Float prev = origMap.get(inf.glueId() + "#" + inf.partnerVertexIndex());
            if (prev == null || Math.abs(prev - inf.meshWeight()) > WEIGHT_CHANGE_EPSILON) {
                return true;
            }
        }
        return false;
    }

    private static int countBindingDifferences(
            final List<GlueVertexBinding> before, final List<GlueVertexBinding> after) {
        final Map<Long, GlueVertexBinding> beforeMap = new HashMap<>(before.size() * 2);
        for (GlueVertexBinding b : before) {
            beforeMap.put(pairKey(b), b);
        }
        final Map<Long, GlueVertexBinding> afterMap = new HashMap<>(after.size() * 2);
        for (GlueVertexBinding a : after) {
            afterMap.put(pairKey(a), a);
        }
        int changed = 0;
        for (Map.Entry<Long, GlueVertexBinding> entry : afterMap.entrySet()) {
            final GlueVertexBinding prev = beforeMap.get(entry.getKey());
            if (prev == null || bindingWeightsDiffer(prev, entry.getValue())) {
                changed++;
            }
        }
        for (Long key : beforeMap.keySet()) {
            if (!afterMap.containsKey(key)) {
                changed++;
            }
        }
        return changed;
    }

    private record DiffStats(int removed, int renormalized) {}

    private static DiffStats computeCleanupDiff(
            final List<GlueVertexBinding> before, final List<GlueVertexBinding> after) {
        final Map<Long, GlueVertexBinding> afterMap = new HashMap<>(after.size() * 2);
        for (GlueVertexBinding a : after) {
            afterMap.put(pairKey(a), a);
        }
        int removed = 0;
        int renormalized = 0;
        for (GlueVertexBinding b : before) {
            final GlueVertexBinding a = afterMap.get(pairKey(b));
            if (a == null) {
                removed++;
            } else if (bindingWeightsDiffer(b, a)) {
                renormalized++;
            }
        }
        return new DiffStats(removed, renormalized);
    }

    private static boolean bindingWeightsDiffer(final GlueVertexBinding a, final GlueVertexBinding b) {
        return Math.abs(a.weightA() - b.weightA()) > WEIGHT_CHANGE_EPSILON
                || Math.abs(a.weightB() - b.weightB()) > WEIGHT_CHANGE_EPSILON;
    }

    private static long pairKey(final GlueVertexBinding binding) {
        return (((long) binding.vertexIndexA()) << 32) | (binding.vertexIndexB() & 0xFFFFFFFFL);
    }

    private static float clampUnit(final float value) {
        if (!Float.isFinite(value) || value <= 0.0f) {
            return 0.0f;
        }
        return Math.min(1.0f, value);
    }

    private record Bounds(double minX, double minY, double maxX, double maxY) {}

    private static Bounds computeBounds(final float[] xs, final float[] ys) {
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < xs.length; i++) {
            final double x = xs[i];
            final double y = ys[i];
            if (x < minX) minX = x;
            if (y < minY) minY = y;
            if (x > maxX) maxX = x;
            if (y > maxY) maxY = y;
        }
        return new Bounds(minX, minY, maxX, maxY);
    }

    /** Lightweight 2D Uniform Grid spatial index over source triangles. */
    private static final class TriangleGrid {
        private final double minX;
        private final double minY;
        private final double invCellW;
        private final double invCellH;
        private final int nx;
        private final int ny;
        private final int[][] cells;

        private TriangleGrid(
                final double minX,
                final double minY,
                final double invCellW,
                final double invCellH,
                final int nx,
                final int ny,
                final int[][] cells) {
            this.minX = minX;
            this.minY = minY;
            this.invCellW = invCellW;
            this.invCellH = invCellH;
            this.nx = nx;
            this.ny = ny;
            this.cells = cells;
        }

        static TriangleGrid build(
                final float[] xs,
                final float[] ys,
                final List<Integer> indices,
                final int triCount,
                final Bounds bounds) {
            if (triCount == 0) {
                return new TriangleGrid(0.0, 0.0, 0.0, 0.0, 1, 1, new int[1][0]);
            }
            final double width = Math.max(bounds.maxX() - bounds.minX(), 1e-6);
            final double height = Math.max(bounds.maxY() - bounds.minY(), 1e-6);
            final int targetAxis = Math.max(1, Math.min(MAX_GRID_AXIS, (int) Math.ceil(Math.sqrt(triCount))));
            final double aspect = width / height;
            final int nx = Math.max(1, Math.min(MAX_GRID_AXIS, (int) Math.round(targetAxis * Math.sqrt(aspect))));
            final int ny = Math.max(1, Math.min(MAX_GRID_AXIS, (int) Math.round(targetAxis / Math.sqrt(aspect))));
            final double invCellW = nx / width;
            final double invCellH = ny / height;

            final int cellCount = nx * ny;
            final ArrayList<ArrayList<Integer>> buckets = new ArrayList<>(cellCount);
            for (int i = 0; i < cellCount; i++) {
                buckets.add(null);
            }
            for (int t = 0; t < triCount; t++) {
                final int i0 = indices.get(t * 3);
                final int i1 = indices.get(t * 3 + 1);
                final int i2 = indices.get(t * 3 + 2);
                final double tMinX = Math.min(xs[i0], Math.min(xs[i1], xs[i2]));
                final double tMaxX = Math.max(xs[i0], Math.max(xs[i1], xs[i2]));
                final double tMinY = Math.min(ys[i0], Math.min(ys[i1], ys[i2]));
                final double tMaxY = Math.max(ys[i0], Math.max(ys[i1], ys[i2]));

                final int cx0 = clampCell((int) Math.floor((tMinX - bounds.minX()) * invCellW), nx);
                final int cx1 = clampCell((int) Math.floor((tMaxX - bounds.minX()) * invCellW), nx);
                final int cy0 = clampCell((int) Math.floor((tMinY - bounds.minY()) * invCellH), ny);
                final int cy1 = clampCell((int) Math.floor((tMaxY - bounds.minY()) * invCellH), ny);

                for (int cy = cy0; cy <= cy1; cy++) {
                    final int row = cy * nx;
                    for (int cx = cx0; cx <= cx1; cx++) {
                        final int idx = row + cx;
                        ArrayList<Integer> bucket = buckets.get(idx);
                        if (bucket == null) {
                            bucket = new ArrayList<>(4);
                            buckets.set(idx, bucket);
                        }
                        bucket.add(t);
                    }
                }
            }

            final int[][] cells = new int[cellCount][];
            for (int i = 0; i < cellCount; i++) {
                final ArrayList<Integer> bucket = buckets.get(i);
                if (bucket == null) {
                    cells[i] = new int[0];
                } else {
                    final int[] arr = new int[bucket.size()];
                    for (int j = 0; j < arr.length; j++) {
                        arr[j] = bucket.get(j);
                    }
                    cells[i] = arr;
                }
            }
            return new TriangleGrid(bounds.minX(), bounds.minY(), invCellW, invCellH, nx, ny, cells);
        }

        VertexSample sampleBarycentric(
                final float px, final float py, final float[] xs, final float[] ys, final List<Integer> indices) {
            if (invCellW == 0.0) {
                return VertexSample.unmatched();
            }
            final int cx = (int) Math.floor((px - minX) * invCellW);
            final int cy = (int) Math.floor((py - minY) * invCellH);
            if (cx < -1 || cx > nx || cy < -1 || cy > ny) {
                return VertexSample.unmatched();
            }
            final int clampedX = clampCell(cx, nx);
            final int clampedY = clampCell(cy, ny);
            final int[] candidates = cells[clampedY * nx + clampedX];

            VertexSample best = VertexSample.unmatched();
            double bestMinBary = Double.NEGATIVE_INFINITY;
            int bestTri = Integer.MAX_VALUE;

            for (final int t : candidates) {
                final int i0 = indices.get(t * 3);
                final int i1 = indices.get(t * 3 + 1);
                final int i2 = indices.get(t * 3 + 2);
                final double x0 = xs[i0];
                final double y0 = ys[i0];
                final double v0x = xs[i1] - x0;
                final double v0y = ys[i1] - y0;
                final double v1x = xs[i2] - x0;
                final double v1y = ys[i2] - y0;
                final double denom = v0x * v1y - v0y * v1x;
                if (Math.abs(denom) < DEGENERATE_AREA_EPSILON) {
                    continue;
                }
                final double v2x = px - x0;
                final double v2y = py - y0;
                final double b1 = (v2x * v1y - v2y * v1x) / denom;
                final double b2 = (v0x * v2y - v0y * v2x) / denom;
                final double b0 = 1.0 - b1 - b2;
                if (b0 >= -BARYCENTRIC_EPSILON && b1 >= -BARYCENTRIC_EPSILON && b2 >= -BARYCENTRIC_EPSILON) {
                    final double minBary = Math.min(b0, Math.min(b1, b2));
                    if (minBary > bestMinBary || (minBary == bestMinBary && t < bestTri)) {
                        final double c0 = Math.max(0.0, b0);
                        final double c1 = Math.max(0.0, b1);
                        final double c2 = Math.max(0.0, b2);
                        final double sum = c0 + c1 + c2;
                        best = VertexSample.triangle(i0, i1, i2, c0 / sum, c1 / sum, c2 / sum);
                        bestMinBary = minBary;
                        bestTri = t;
                    }
                }
            }
            return best;
        }
    }

    /** Lightweight 2D Uniform Grid spatial index over source vertices for nearest-neighbor queries. */
    private static final class PointGrid {
        private final double minX;
        private final double minY;
        private final double cellW;
        private final double cellH;
        private final double invCellW;
        private final double invCellH;
        private final int nx;
        private final int ny;
        private final int[][] cells;

        private PointGrid(
                final double minX,
                final double minY,
                final double cellW,
                final double cellH,
                final int nx,
                final int ny,
                final int[][] cells) {
            this.minX = minX;
            this.minY = minY;
            this.cellW = cellW;
            this.cellH = cellH;
            this.invCellW = 1.0 / cellW;
            this.invCellH = 1.0 / cellH;
            this.nx = nx;
            this.ny = ny;
            this.cells = cells;
        }

        static PointGrid build(final float[] xs, final float[] ys, final Bounds bounds) {
            final int n = xs.length;
            final double width = Math.max(bounds.maxX() - bounds.minX(), 1e-6);
            final double height = Math.max(bounds.maxY() - bounds.minY(), 1e-6);
            final int targetAxis = Math.max(1, Math.min(MAX_GRID_AXIS, (int) Math.ceil(Math.sqrt(n))));
            final double aspect = width / height;
            final int nx = Math.max(1, Math.min(MAX_GRID_AXIS, (int) Math.round(targetAxis * Math.sqrt(aspect))));
            final int ny = Math.max(1, Math.min(MAX_GRID_AXIS, (int) Math.round(targetAxis / Math.sqrt(aspect))));
            final double cellW = width / nx;
            final double cellH = height / ny;
            final double invCellW = 1.0 / cellW;
            final double invCellH = 1.0 / cellH;

            final int cellCount = nx * ny;
            final ArrayList<ArrayList<Integer>> buckets = new ArrayList<>(cellCount);
            for (int i = 0; i < cellCount; i++) {
                buckets.add(null);
            }
            for (int i = 0; i < n; i++) {
                final int cx = clampCell((int) Math.floor((xs[i] - bounds.minX()) * invCellW), nx);
                final int cy = clampCell((int) Math.floor((ys[i] - bounds.minY()) * invCellH), ny);
                final int idx = cy * nx + cx;
                ArrayList<Integer> bucket = buckets.get(idx);
                if (bucket == null) {
                    bucket = new ArrayList<>(4);
                    buckets.set(idx, bucket);
                }
                bucket.add(i);
            }

            final int[][] cells = new int[cellCount][];
            for (int i = 0; i < cellCount; i++) {
                final ArrayList<Integer> bucket = buckets.get(i);
                if (bucket == null) {
                    cells[i] = new int[0];
                } else {
                    final int[] arr = new int[bucket.size()];
                    for (int j = 0; j < arr.length; j++) {
                        arr[j] = bucket.get(j);
                    }
                    cells[i] = arr;
                }
            }
            return new PointGrid(bounds.minX(), bounds.minY(), cellW, cellH, nx, ny, cells);
        }

        int findNearest(
                final float px,
                final float py,
                final float tolerance,
                final double tolSq,
                final float[] xs,
                final float[] ys) {
            final int minCx = clampCell((int) Math.floor((px - tolerance - minX) * invCellW), nx);
            final int maxCx = clampCell((int) Math.floor((px + tolerance - minX) * invCellW), nx);
            final int minCy = clampCell((int) Math.floor((py - tolerance - minY) * invCellH), ny);
            final int maxCy = clampCell((int) Math.floor((py + tolerance - minY) * invCellH), ny);

            // Quick reject if point + tolerance does not overlap grid bounds at all
            final double gridMaxX = minX + nx * cellW;
            final double gridMaxY = minY + ny * cellH;
            if (px + tolerance < minX
                    || px - tolerance > gridMaxX
                    || py + tolerance < minY
                    || py - tolerance > gridMaxY) {
                return -1;
            }

            int bestIndex = -1;
            double bestDistSq = tolSq;

            for (int cy = minCy; cy <= maxCy; cy++) {
                final double cellMinY = minY + cy * cellH;
                final double cellMaxY = cellMinY + cellH;
                final double dyCell = py < cellMinY ? (cellMinY - py) : (py > cellMaxY ? (py - cellMaxY) : 0.0);
                final double dyCellSq = dyCell * dyCell;
                if (dyCellSq > bestDistSq) {
                    continue;
                }
                final int row = cy * nx;
                for (int cx = minCx; cx <= maxCx; cx++) {
                    final double cellMinX = minX + cx * cellW;
                    final double cellMaxX = cellMinX + cellW;
                    final double dxCell = px < cellMinX ? (cellMinX - px) : (px > cellMaxX ? (px - cellMaxX) : 0.0);
                    if (dxCell * dxCell + dyCellSq > bestDistSq) {
                        continue;
                    }
                    final int[] bucket = cells[row + cx];
                    for (final int idx : bucket) {
                        final double dx = px - xs[idx];
                        final double dy = py - ys[idx];
                        final double distSq = dx * dx + dy * dy;
                        if (distSq < bestDistSq || (distSq == bestDistSq && (bestIndex < 0 || idx < bestIndex))) {
                            bestDistSq = distSq;
                            bestIndex = idx;
                        }
                    }
                }
            }
            return bestIndex;
        }
    }

    private static int clampCell(final int cell, final int max) {
        if (cell < 0) return 0;
        if (cell >= max) return max - 1;
        return cell;
    }
}
