package dev.turboism.sdk.cubism.skinning;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferEngine.GlueRoute;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferEngine.VertexWeightSample;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.BudgetExceededException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexPolicy;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexWeightsException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupOptions;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupRequest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Package-private weight cleanup, pruning, normalization, and binding-diff helper for skinning weight transfer.
 */
final class SkinningWeightCleaner {

    private static final float WEIGHT_CHANGE_EPS = 1e-6F;

    private SkinningWeightCleaner() {}

    record PlannedGlueUpdate(String glueId, List<GlueVertexBinding> bindings) {}

    record CleanupPlan(
            int processedVertices,
            int modifiedVertices,
            int prunedBindingCount,
            int fallbackVertices,
            List<String> affectedGlueIds,
            int totalBindingsBefore,
            int totalBindingsAfter,
            List<PlannedGlueUpdate> updates) {}

    private record VertexGlueInfluence(
            String glueId, boolean onSideA, int partnerVertexIndex, float selfWeight, float partnerWeight) {}

    private record PrunedVertexOutcome(List<VertexGlueInfluence> kept, boolean usedFallback) {}

    private record MeshGlueRef(Glue glue, boolean onSideA, List<GlueVertexBinding> initialBindings) {
        String glueId() {
            return glue.id().value();
        }
    }

    static CleanupPlan buildCleanupPlan(final CubismModel model, final WeightCleanupRequest request) {
        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            final Drawable targetDrawable = model.drawables().find(new ArtMeshId(request.artMeshId()));
            final int vertexCount = targetDrawable.geometry().positions().size();
            if (vertexCount > SkinningWeightTransferEngine.MAX_TARGET_VERTICES) {
                throw new BudgetExceededException("ArtMesh vertex count "
                        + vertexCount
                        + " exceeds limit "
                        + SkinningWeightTransferEngine.MAX_TARGET_VERTICES);
            }

            final List<Glue> allGlues = model.glues().all();
            if (allGlues.size() > SkinningWeightTransferEngine.MAX_GLUES_PER_REQUEST) {
                throw new BudgetExceededException("Model Glue count "
                        + allGlues.size()
                        + " exceeds limit "
                        + SkinningWeightTransferEngine.MAX_GLUES_PER_REQUEST);
            }

            final ArrayList<MeshGlueRef> meshGlues = new ArrayList<>();
            final HashMap<String, MeshGlueRef> meshGlueById = new HashMap<>();
            int totalBindingsBefore = 0;
            for (final Glue glue : allGlues) {
                final String aId = glue.drawableAId().value();
                final String bId = glue.drawableBId().value();
                if (request.artMeshId().equals(aId) || request.artMeshId().equals(bId)) {
                    final boolean onSideA = request.artMeshId().equals(aId);
                    final List<GlueVertexBinding> initialBindings = List.copyOf(glue.vertexBindings());
                    final MeshGlueRef ref = new MeshGlueRef(glue, onSideA, initialBindings);
                    meshGlues.add(ref);
                    meshGlueById.put(glue.id().value(), ref);
                    totalBindingsBefore += initialBindings.size();
                }
            }

            final Set<String> restrictSet = new LinkedHashSet<>(request.restrictToGlueIds());
            for (final String glueId : restrictSet) {
                if (!meshGlueById.containsKey(glueId)) {
                    throw new IllegalArgumentException(
                            "Glue '" + glueId + "' is not attached to ArtMesh '" + request.artMeshId() + "'");
                }
            }

            final Set<Integer> selectedVertices;
            if (request.vertexIndices().isEmpty()) {
                selectedVertices = null;
            } else {
                selectedVertices = new LinkedHashSet<>();
                for (final int idx : request.vertexIndices()) {
                    if (idx < 0 || idx >= vertexCount) {
                        throw new IllegalArgumentException("Vertex index "
                                + idx
                                + " is out of bounds for ArtMesh (vertexCount="
                                + vertexCount
                                + ")");
                    }
                    if (!selectedVertices.add(idx)) {
                        throw new IllegalArgumentException("Duplicate vertex index in vertexIndices: " + idx);
                    }
                }
            }

            // Gather all bindings per vertex across all Glues attached to this ArtMesh.
            final LinkedHashMap<Integer, List<VertexGlueInfluence>> byVertex = new LinkedHashMap<>();
            final LinkedHashMap<String, List<GlueVertexBinding>> untouchedByGlue = new LinkedHashMap<>();
            for (final MeshGlueRef ref : meshGlues) {
                untouchedByGlue.put(ref.glueId(), new ArrayList<>());
                for (final GlueVertexBinding binding : ref.initialBindings) {
                    final int selfIdx = ref.onSideA ? binding.vertexIndexA() : binding.vertexIndexB();
                    final int partnerIdx = ref.onSideA ? binding.vertexIndexB() : binding.vertexIndexA();
                    final float selfW = ref.onSideA ? binding.weightA() : binding.weightB();
                    final float partnerW = ref.onSideA ? binding.weightB() : binding.weightA();
                    if (selectedVertices != null && !selectedVertices.contains(selfIdx)) {
                        untouchedByGlue.get(ref.glueId()).add(binding);
                    } else {
                        byVertex.computeIfAbsent(selfIdx, unused -> new ArrayList<>())
                                .add(new VertexGlueInfluence(ref.glueId(), ref.onSideA, partnerIdx, selfW, partnerW));
                    }
                }
            }

            final LinkedHashMap<String, List<GlueVertexBinding>> rebuiltByGlue = new LinkedHashMap<>();
            for (final MeshGlueRef ref : meshGlues) {
                rebuiltByGlue.put(ref.glueId(), new ArrayList<>(untouchedByGlue.get(ref.glueId())));
            }

            int processedVertices = 0;
            int modifiedVertices = 0;
            int prunedBindingCount = 0;
            int fallbackVertices = 0;

            for (final Map.Entry<Integer, List<VertexGlueInfluence>> entry : byVertex.entrySet()) {
                final int vertexIdx = entry.getKey();
                final List<VertexGlueInfluence> original = entry.getValue();
                processedVertices++;

                final PrunedVertexOutcome outcome = pruneAndNormalizeVertex(
                        vertexIdx,
                        original,
                        request.maxInfluences(),
                        request.cutoff(),
                        restrictSet,
                        request.emptyVertexPolicy());

                if (outcome.usedFallback) {
                    fallbackVertices++;
                }
                prunedBindingCount += (original.size() - outcome.kept.size());
                if (influencesDiffer(original, outcome.kept)) {
                    modifiedVertices++;
                }

                for (final VertexGlueInfluence kept : outcome.kept) {
                    final GlueVertexBinding binding = kept.onSideA
                            ? new GlueVertexBinding(
                                    vertexIdx, kept.partnerVertexIndex, kept.selfWeight, kept.partnerWeight)
                            : new GlueVertexBinding(
                                    kept.partnerVertexIndex, vertexIdx, kept.partnerWeight, kept.selfWeight);
                    rebuiltByGlue.get(kept.glueId).add(binding);
                }
            }

            final ArrayList<PlannedGlueUpdate> updates = new ArrayList<>();
            final ArrayList<String> affectedGlueIds = new ArrayList<>();
            int totalBindingsAfter = 0;

            for (final MeshGlueRef ref : meshGlues) {
                final List<GlueVertexBinding> next = sortBindings(rebuiltByGlue.get(ref.glueId()));
                totalBindingsAfter += next.size();
                if (countBindingDifferences(ref.initialBindings, next) > 0) {
                    updates.add(new PlannedGlueUpdate(ref.glueId(), next));
                    affectedGlueIds.add(ref.glueId());
                }
            }

            return new CleanupPlan(
                    processedVertices,
                    modifiedVertices,
                    prunedBindingCount,
                    fallbackVertices,
                    List.copyOf(affectedGlueIds),
                    totalBindingsBefore,
                    totalBindingsAfter,
                    List.copyOf(updates));
        }
    }

    static void applyInMemoryCleanupToTransfer(
            final List<GlueRoute> routes,
            final List<LinkedHashMap<Integer, VertexWeightSample>> plannedByRoute,
            final int[] selectedTargetVertices,
            final WeightCleanupOptions options) {
        final Set<String> restrictSet = new LinkedHashSet<>(options.restrictToGlueIds());
        for (final int vertexIdx : selectedTargetVertices) {
            final ArrayList<VertexGlueInfluence> influences = new ArrayList<>();
            final HashMap<String, Integer> routeIndexByKey = new HashMap<>();
            for (int r = 0; r < routes.size(); r++) {
                final VertexWeightSample sample = plannedByRoute.get(r).get(vertexIdx);
                if (sample != null) {
                    final String key = routes.get(r).routeKey();
                    routeIndexByKey.put(key, r);
                    influences.add(new VertexGlueInfluence(
                            key,
                            routes.get(r).targetOnSideA(),
                            sample.partnerVertexIndex(),
                            sample.selfWeight(),
                            sample.partnerWeight()));
                }
            }
            if (influences.isEmpty()) {
                continue;
            }
            final PrunedVertexOutcome outcome = pruneAndNormalizeVertex(
                    vertexIdx,
                    influences,
                    options.maxInfluences(),
                    options.cutoff(),
                    restrictSet,
                    options.emptyVertexPolicy());
            // Clear existing route entries for this vertex and re-insert kept ones.
            for (int r = 0; r < routes.size(); r++) {
                plannedByRoute.get(r).remove(vertexIdx);
            }
            for (final VertexGlueInfluence kept : outcome.kept) {
                final int r = routeIndexByKey.get(kept.glueId);
                plannedByRoute
                        .get(r)
                        .put(
                                vertexIdx,
                                new VertexWeightSample(kept.partnerVertexIndex, kept.selfWeight, kept.partnerWeight));
            }
        }
    }

    static List<GlueVertexBinding> sortBindings(final List<GlueVertexBinding> bindings) {
        final ArrayList<GlueVertexBinding> sorted = new ArrayList<>(bindings);
        sorted.sort(Comparator.comparingInt(GlueVertexBinding::vertexIndexA)
                .thenComparingInt(GlueVertexBinding::vertexIndexB));
        // Deduplicate (vertexIndexA, vertexIndexB) pairs deterministically if any collision occurs.
        final LinkedHashMap<Long, GlueVertexBinding> unique = new LinkedHashMap<>(sorted.size() * 2);
        for (final GlueVertexBinding binding : sorted) {
            final long key = (((long) binding.vertexIndexA()) << 32) | (binding.vertexIndexB() & 0xFFFFFFFFL);
            unique.putIfAbsent(key, binding);
        }
        return List.copyOf(unique.values());
    }

    static int countBindingDifferences(final List<GlueVertexBinding> before, final List<GlueVertexBinding> after) {
        final HashMap<Long, GlueVertexBinding> beforeMap = new HashMap<>(before.size() * 2);
        for (final GlueVertexBinding b : before) {
            beforeMap.put((((long) b.vertexIndexA()) << 32) | (b.vertexIndexB() & 0xFFFFFFFFL), b);
        }
        int diffs = 0;
        final HashSet<Long> seen = new HashSet<>(after.size() * 2);
        for (final GlueVertexBinding a : after) {
            final long key = (((long) a.vertexIndexA()) << 32) | (a.vertexIndexB() & 0xFFFFFFFFL);
            seen.add(key);
            final GlueVertexBinding prev = beforeMap.get(key);
            if (prev == null
                    || Math.abs(prev.weightA() - a.weightA()) > WEIGHT_CHANGE_EPS
                    || Math.abs(prev.weightB() - a.weightB()) > WEIGHT_CHANGE_EPS) {
                diffs++;
            }
        }
        for (final Long key : beforeMap.keySet()) {
            if (!seen.contains(key)) {
                diffs++;
            }
        }
        return diffs;
    }

    static float clamp01(final float value) {
        if (!Float.isFinite(value) || value <= 0.0F) {
            return 0.0F;
        }
        return Math.min(1.0F, value);
    }

    private static PrunedVertexOutcome pruneAndNormalizeVertex(
            final int vertexIdx,
            final List<VertexGlueInfluence> original,
            final int maxInfluences,
            final float cutoff,
            final Set<String> restrictToGlueIds,
            final EmptyVertexPolicy emptyVertexPolicy) {
        final Comparator<VertexGlueInfluence> deterministicOrder = Comparator.comparingDouble(
                        (VertexGlueInfluence v) -> -v.selfWeight)
                .thenComparing(v -> v.glueId)
                .thenComparingInt(v -> v.partnerVertexIndex);

        final ArrayList<VertexGlueInfluence> allowed = new ArrayList<>(original.size());
        for (final VertexGlueInfluence inf : original) {
            if (restrictToGlueIds.isEmpty() || restrictToGlueIds.contains(inf.glueId)) {
                allowed.add(inf);
            }
        }

        final ArrayList<VertexGlueInfluence> kept = new ArrayList<>(allowed.size());
        for (final VertexGlueInfluence inf : allowed) {
            if (inf.selfWeight >= cutoff && inf.selfWeight > 0.0F) {
                kept.add(inf);
            }
        }

        kept.sort(deterministicOrder);
        if (kept.size() > maxInfluences) {
            kept.subList(maxInfluences, kept.size()).clear();
        }

        boolean usedFallback = false;
        if (kept.isEmpty()) {
            if (emptyVertexPolicy == EmptyVertexPolicy.REJECT) {
                throw new EmptyVertexWeightsException(
                        vertexIdx,
                        "Cleanup removed all valid Glue influences on vertex "
                                + vertexIdx
                                + " (cutoff="
                                + cutoff
                                + ", maxInfluences="
                                + maxInfluences
                                + ")");
            }
            // KEEP_DOMINANT: pick highest-weight from allowed (or original if allowed is empty).
            final List<VertexGlueInfluence> pool = allowed.isEmpty() ? original : allowed;
            final ArrayList<VertexGlueInfluence> sortedPool = new ArrayList<>(pool);
            sortedPool.sort(deterministicOrder);
            final VertexGlueInfluence dominant = sortedPool.get(0);
            kept.add(new VertexGlueInfluence(
                    dominant.glueId, dominant.onSideA, dominant.partnerVertexIndex, 1.0F, 0.0F));
            usedFallback = true;
            return new PrunedVertexOutcome(List.copyOf(kept), usedFallback);
        }

        // Deterministic normalization so kept selfWeights sum to 1.0f.
        double sum = 0.0;
        for (final VertexGlueInfluence inf : kept) {
            sum += inf.selfWeight;
        }
        final ArrayList<VertexGlueInfluence> normalized = new ArrayList<>(kept.size());
        if (sum > 0.0) {
            float running = 0.0F;
            for (int i = 0; i < kept.size(); i++) {
                final VertexGlueInfluence inf = kept.get(i);
                final float normSelf;
                if (i == kept.size() - 1) {
                    normSelf = clamp01(1.0F - running);
                } else {
                    normSelf = clamp01((float) (inf.selfWeight / sum));
                    running += normSelf;
                }
                final float normPartner = clamp01(1.0F - normSelf);
                normalized.add(new VertexGlueInfluence(
                        inf.glueId, inf.onSideA, inf.partnerVertexIndex, normSelf, normPartner));
            }
        } else {
            final VertexGlueInfluence dominant = kept.get(0);
            normalized.add(new VertexGlueInfluence(
                    dominant.glueId, dominant.onSideA, dominant.partnerVertexIndex, 1.0F, 0.0F));
            usedFallback = true;
        }
        return new PrunedVertexOutcome(List.copyOf(normalized), usedFallback);
    }

    private static boolean influencesDiffer(
            final List<VertexGlueInfluence> before, final List<VertexGlueInfluence> after) {
        if (before.size() != after.size()) {
            return true;
        }
        final HashMap<String, VertexGlueInfluence> beforeMap = new HashMap<>(before.size() * 2);
        for (final VertexGlueInfluence inf : before) {
            beforeMap.put(inf.glueId + ":" + inf.partnerVertexIndex, inf);
        }
        for (final VertexGlueInfluence inf : after) {
            final VertexGlueInfluence prev = beforeMap.get(inf.glueId + ":" + inf.partnerVertexIndex);
            if (prev == null
                    || Math.abs(prev.selfWeight - inf.selfWeight) > WEIGHT_CHANGE_EPS
                    || Math.abs(prev.partnerWeight - inf.partnerWeight) > WEIGHT_CHANGE_EPS) {
                return true;
            }
        }
        return false;
    }
}
