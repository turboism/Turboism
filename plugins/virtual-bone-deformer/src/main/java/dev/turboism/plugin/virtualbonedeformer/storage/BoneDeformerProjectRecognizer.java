package dev.turboism.plugin.virtualbonedeformer.storage;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDeformerIdentity;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Scans a loaded Cubism project for native deformers carrying the deterministic
 * {@value BoneDeformerIdentity#DEFORMER_ID_PREFIX} prefix and reconciles them with external
 * sidecar {@link VirtualBoneRig} metadata.
 *
 * <p>Guarantees:</p>
 * <ul>
 *   <li>Only deformers matching {@link BoneDeformerIdentity#isBoneDeformerId(String)} are
 *       recognized as Virtual Bone Deformers; regular native deformers are completely isolated.</li>
 *   <li>Sidecar rigs re-bind cleanly even if internal GUIDs changed (for example after Save As or
 *       template import) by matching on the deterministic {@code turboism_bone_deformer_<id>}
 *       deformer ID and its suffix.</li>
 *   <li>Native parent/child deformer hierarchy in the {@code .cmo3} is preserved intact.</li>
 *   <li>Zero {@code .cmo3} schema pollution: projects containing {@code turboism_bone_deformer_*}
 *       deformers remain 100% standard Cubism documents.</li>
 * </ul>
 */
public final class BoneDeformerProjectRecognizer {

    private static final double RECOVERED_DEFAULT_BONE_LENGTH = 80.0;

    private BoneDeformerProjectRecognizer() {}

    /**
     * Immutable snapshot of one recognized {@code turboism_bone_deformer_*} deformer discovered in
     * a loaded Cubism project.
     *
     * @param deformerId deterministic Cubism deformer ID starting with
     *     {@value BoneDeformerIdentity#DEFORMER_ID_PREFIX}
     * @param displayName human-readable name from the Cubism project
     * @param parentDeformerId optional native parent deformer ID in the project hierarchy
     * @param parentPartId optional parent Part ID in the Parts tree
     * @param warpDeformer {@code true} when backed by a {@link WarpDeformer}
     * @param visible current deformer visibility flag
     * @param locked current deformer lock flag
     */
    public record RecognizedProjectDeformer(
            String deformerId,
            String displayName,
            Optional<String> parentDeformerId,
            Optional<PartId> parentPartId,
            boolean warpDeformer,
            boolean visible,
            boolean locked) {

        /**
         * Validates that {@code deformerId} carries the bone deformer prefix.
         *
         * @param deformerId prefixed deformer ID
         * @param displayName human-readable deformer name
         * @param parentDeformerId optional native parent deformer ID
         * @param parentPartId optional parent Part ID
         * @param warpDeformer whether backed by a WarpDeformer
         * @param visible visibility state
         * @param locked lock state
         */
        public RecognizedProjectDeformer {
            if (!BoneDeformerIdentity.isBoneDeformerId(deformerId)) {
                throw new IllegalArgumentException("deformerId must start with "
                        + BoneDeformerIdentity.DEFORMER_ID_PREFIX + ", got: " + deformerId);
            }
            displayName = (displayName == null || displayName.isBlank()) ? deformerId : displayName;
            parentDeformerId = Objects.requireNonNull(parentDeformerId, "parentDeformerId");
            parentPartId = Objects.requireNonNull(parentPartId, "parentPartId");
        }
    }

    /**
     * Outcome of reconciling external sidecar rigs against recognized project bone deformers.
     *
     * @param rigs reconciled virtual bone rigs ready for UI, overlay, and export surfaces
     * @param recognizedDeformerIds all {@code turboism_bone_deformer_*} IDs found in the project
     * @param matchedDeformerIds project bone deformer IDs that matched existing sidecar metadata
     * @param recoveredDeformerIds project bone deformer IDs recovered without prior sidecar entries
     */
    public record ReconciliationResult(
            List<VirtualBoneRig> rigs,
            Set<String> recognizedDeformerIds,
            Set<String> matchedDeformerIds,
            Set<String> recoveredDeformerIds) {

        /**
         * Defensively copies result collections.
         *
         * @param rigs reconciled rigs
         * @param recognizedDeformerIds all recognized deformer IDs
         * @param matchedDeformerIds deformer IDs matched to sidecar rigs
         * @param recoveredDeformerIds deformer IDs recovered without sidecar entries
         */
        public ReconciliationResult {
            rigs = List.copyOf(Objects.requireNonNull(rigs, "rigs"));
            recognizedDeformerIds = Set.copyOf(Objects.requireNonNull(recognizedDeformerIds, "recognizedDeformerIds"));
            matchedDeformerIds = Set.copyOf(Objects.requireNonNull(matchedDeformerIds, "matchedDeformerIds"));
            recoveredDeformerIds = Set.copyOf(Objects.requireNonNull(recoveredDeformerIds, "recoveredDeformerIds"));
        }
    }

    /**
     * Scans a loaded {@link CubismModel} and returns every deformer whose ID matches the
     * {@value BoneDeformerIdentity#DEFORMER_ID_PREFIX} prefix. Non-matching regular deformers are
     * ignored.
     *
     * @param model active Cubism model (may be {@code null})
     * @return immutable list of recognized project bone deformers in host order
     */
    public static List<RecognizedProjectDeformer> scanModel(final CubismModel model) {
        if (model == null) {
            return List.of();
        }
        final Deformers deformers;
        try {
            deformers = model.deformers();
        } catch (final RuntimeException unavailable) {
            return List.of();
        }
        if (deformers == null) {
            return List.of();
        }
        final List<Deformer> all;
        try {
            all = deformers.all();
        } catch (final RuntimeException unavailable) {
            return List.of();
        }
        if (all == null || all.isEmpty()) {
            return List.of();
        }
        final List<RecognizedProjectDeformer> recognized = new ArrayList<>();
        for (final Deformer deformer : all) {
            if (!BoneDeformerIdentity.isBoneDeformer(deformer)) {
                continue;
            }
            final String id = deformer.id().value();
            final String name = readNameOrDefault(deformer, id);
            final Optional<String> parentDeformerId = readParentDeformerId(deformer);
            final Optional<PartId> parentPartId = readParentPartId(deformer);
            final boolean visible = readVisibleOrDefault(deformer, true);
            final boolean locked = readLockedOrDefault(deformer, false);
            recognized.add(new RecognizedProjectDeformer(
                    id, name, parentDeformerId, parentPartId, deformer instanceof WarpDeformer, visible, locked));
        }
        return List.copyOf(recognized);
    }

    /**
     * Reconciles external sidecar {@link VirtualBoneRig} definitions against recognized
     * {@code turboism_bone_deformer_*} deformers present in the loaded project.
     *
     * @param modelGuid owning Cubism model GUID
     * @param sidecarRigs rigs loaded from external sidecar storage (may be empty)
     * @param recognizedDeformers project deformers recognized by prefix (may be empty)
     * @return reconciled rigs and recognition summary
     */
    public static ReconciliationResult reconcile(
            final String modelGuid,
            final List<VirtualBoneRig> sidecarRigs,
            final List<RecognizedProjectDeformer> recognizedDeformers) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        final List<VirtualBoneRig> sidecar = sidecarRigs == null ? List.of() : sidecarRigs;
        final List<RecognizedProjectDeformer> recognized =
                recognizedDeformers == null ? List.of() : recognizedDeformers;

        final Map<String, RecognizedProjectDeformer> byId = new LinkedHashMap<>();
        final Map<String, RecognizedProjectDeformer> bySuffix = new LinkedHashMap<>();
        for (final RecognizedProjectDeformer def : recognized) {
            byId.put(def.deformerId(), def);
            BoneDeformerIdentity.extractSuffix(def.deformerId()).ifPresent(suffix -> bySuffix.put(suffix, def));
        }

        final Set<String> matchedIds = new LinkedHashSet<>();
        final List<VirtualBoneRig> reconciledRigs = new ArrayList<>(sidecar.size() + 1);

        for (final VirtualBoneRig rig : sidecar) {
            final VirtualBoneRig updated = reconcileSidecarRig(rig, byId, bySuffix, matchedIds);
            reconciledRigs.add(updated);
        }

        final List<RecognizedProjectDeformer> unmatched = new ArrayList<>();
        final Set<String> recoveredIds = new LinkedHashSet<>();
        for (final RecognizedProjectDeformer def : recognized) {
            if (!matchedIds.contains(def.deformerId())) {
                unmatched.add(def);
                recoveredIds.add(def.deformerId());
            }
        }
        if (!unmatched.isEmpty()) {
            reconciledRigs.addAll(recoverRigsFromProjectDeformers(modelGuid, unmatched, byId));
        }

        return new ReconciliationResult(reconciledRigs, byId.keySet(), matchedIds, recoveredIds);
    }

    private static VirtualBoneRig reconcileSidecarRig(
            final VirtualBoneRig rig,
            final Map<String, RecognizedProjectDeformer> byId,
            final Map<String, RecognizedProjectDeformer> bySuffix,
            final Set<String> matchedIds) {
        boolean changed = false;

        // Reconcile WarpBindingDefinitions by deterministic ID or suffix (surviving GUID changes).
        final List<WarpBindingDefinition> updatedBindings =
                new ArrayList<>(rig.warpBindings().size());
        final Set<String> boundDeformerIds = new LinkedHashSet<>();
        for (final WarpBindingDefinition wb : rig.warpBindings()) {
            final RecognizedProjectDeformer matched = matchDeformer(wb.warpDeformerId(), byId, bySuffix);
            if (matched != null) {
                matchedIds.add(matched.deformerId());
                boundDeformerIds.add(matched.deformerId());
                if (!wb.warpDeformerId().equals(matched.deformerId())
                        || wb.warpDeformerGuid().isBlank()) {
                    changed = true;
                    updatedBindings.add(new WarpBindingDefinition(
                            matched.deformerId(),
                            wb.warpDeformerGuid().isBlank() ? matched.deformerId() : wb.warpDeformerGuid(),
                            wb.skinningMethod(),
                            wb.maxRotationStepDeg(),
                            wb.controlPointWeights(),
                            wb.autoWeightRadius(),
                            wb.autoWeightFalloff()));
                } else {
                    updatedBindings.add(wb);
                }
            } else {
                boundDeformerIds.add(wb.warpDeformerId());
                updatedBindings.add(wb);
            }
        }

        // Check rig-level backing deformer match (turboism_bone_deformer_<rigId>).
        final RecognizedProjectDeformer rigMatch = matchDeformer(rig.rigId(), byId, bySuffix);
        if (rigMatch != null) {
            matchedIds.add(rigMatch.deformerId());
            if (rigMatch.warpDeformer() && boundDeformerIds.add(rigMatch.deformerId())) {
                updatedBindings.add(WarpBindingDefinition.defaults(rigMatch.deformerId(), rigMatch.deformerId()));
                changed = true;
            }
        }

        // Reconcile individual BoneDefinitions against project bone deformers.
        final List<BoneDefinition> updatedBones = new ArrayList<>(rig.bones().size());
        for (final BoneDefinition bone : rig.bones()) {
            RecognizedProjectDeformer boneMatch = null;
            if (bone.backingDeformerId().isPresent()) {
                boneMatch = matchDeformer(bone.backingDeformerId().get(), byId, bySuffix);
            }
            if (boneMatch == null) {
                boneMatch = matchDeformer(bone.boneId(), byId, bySuffix);
            }
            if (boneMatch == null) {
                boneMatch = byId.get(BoneDeformerIdentity.forRigBone(rig.rigId(), bone.boneId()));
            }
            if (boneMatch == null && bone.parentBoneId().isEmpty() && rigMatch != null) {
                boneMatch = rigMatch;
            }

            BoneDefinition current = bone;
            if (boneMatch != null) {
                matchedIds.add(boneMatch.deformerId());
                if (!Optional.of(boneMatch.deformerId()).equals(current.backingDeformerId())) {
                    current = current.withBackingDeformerId(Optional.of(boneMatch.deformerId()));
                    changed = true;
                }
                if (!current.linkedTargetGuids().contains(boneMatch.deformerId())) {
                    final List<String> targets = new ArrayList<>(current.linkedTargetGuids());
                    targets.add(boneMatch.deformerId());
                    current = current.withLinkedTargetGuids(targets);
                    changed = true;
                }
                // Preserve native parent deformer link if bone has no bone parent and native parent is a regular
                // deformer.
                if (current.parentBoneId().isEmpty()
                        && current.parentNativeDeformerGuid().isEmpty()
                        && boneMatch.parentDeformerId().isPresent()
                        && !BoneDeformerIdentity.isBoneDeformerId(
                                boneMatch.parentDeformerId().get())) {
                    current = current.withParentNativeDeformerGuid(boneMatch.parentDeformerId());
                    changed = true;
                }
                if (boneMatch.warpDeformer() && boundDeformerIds.add(boneMatch.deformerId())) {
                    updatedBindings.add(WarpBindingDefinition.defaults(boneMatch.deformerId(), boneMatch.deformerId()));
                    changed = true;
                }
            }
            updatedBones.add(current);
        }

        if (!changed) {
            return rig;
        }
        return new VirtualBoneRig(
                rig.rigId(),
                rig.modelGuid(),
                rig.displayName(),
                rig.parentPartId(),
                updatedBones,
                rig.ikConstraints(),
                rig.transformConstraints(),
                rig.physicsConfigs(),
                updatedBindings,
                rig.parameterMappings(),
                rig.enabled());
    }

    private static List<VirtualBoneRig> recoverRigsFromProjectDeformers(
            final String modelGuid,
            final List<RecognizedProjectDeformer> unmatched,
            final Map<String, RecognizedProjectDeformer> allById) {
        final Map<String, String> deformerIdToBoneId = new LinkedHashMap<>();
        for (final RecognizedProjectDeformer def : unmatched) {
            final String suffix =
                    BoneDeformerIdentity.extractSuffix(def.deformerId()).orElse(def.deformerId());
            deformerIdToBoneId.put(def.deformerId(), suffix);
        }

        final List<BoneDefinition> bones = new ArrayList<>(unmatched.size());
        final List<WarpBindingDefinition> bindings = new ArrayList<>();
        Optional<PartId> firstPartId = Optional.empty();

        for (final RecognizedProjectDeformer def : unmatched) {
            final String boneId = deformerIdToBoneId.get(def.deformerId());
            if (firstPartId.isEmpty() && def.parentPartId().isPresent()) {
                firstPartId = def.parentPartId();
            }

            Optional<String> parentBoneId = Optional.empty();
            Optional<String> parentNativeDeformerGuid = Optional.empty();
            if (def.parentDeformerId().isPresent()) {
                final String rawParentId = def.parentDeformerId().get();
                if (deformerIdToBoneId.containsKey(rawParentId) && !rawParentId.equals(def.deformerId())) {
                    parentBoneId = Optional.of(deformerIdToBoneId.get(rawParentId));
                } else if (!allById.containsKey(rawParentId)) {
                    // Regular native deformer parent: preserve native hierarchy intact.
                    parentNativeDeformerGuid = Optional.of(rawParentId);
                }
            }

            bones.add(new BoneDefinition(
                    boneId,
                    def.displayName(),
                    parentBoneId,
                    RECOVERED_DEFAULT_BONE_LENGTH,
                    BoneTransform.IDENTITY,
                    BoneTransform.IDENTITY,
                    BoneInheritMode.NORMAL,
                    def.visible(),
                    def.locked(),
                    List.of(def.deformerId()),
                    parentNativeDeformerGuid,
                    List.of(),
                    Optional.of(def.deformerId())));

            if (def.warpDeformer()) {
                bindings.add(WarpBindingDefinition.defaults(def.deformerId(), def.deformerId()));
            }
        }

        final RecognizedProjectDeformer primary = unmatched.get(0);
        final String rigSuffix =
                BoneDeformerIdentity.extractSuffix(primary.deformerId()).orElse("recovered");
        final VirtualBoneRig recoveredRig = new VirtualBoneRig(
                "rig_" + rigSuffix,
                modelGuid,
                primary.displayName(),
                firstPartId,
                bones,
                List.of(),
                List.of(),
                List.of(),
                bindings,
                List.of(),
                true);
        return List.of(recoveredRig);
    }

    private static RecognizedProjectDeformer matchDeformer(
            final String candidateIdOrSuffix,
            final Map<String, RecognizedProjectDeformer> byId,
            final Map<String, RecognizedProjectDeformer> bySuffix) {
        if (candidateIdOrSuffix == null || candidateIdOrSuffix.isBlank()) {
            return null;
        }
        final RecognizedProjectDeformer direct = byId.get(candidateIdOrSuffix);
        if (direct != null) {
            return direct;
        }
        final RecognizedProjectDeformer bySuf = bySuffix.get(candidateIdOrSuffix);
        if (bySuf != null) {
            return bySuf;
        }
        if (BoneDeformerIdentity.isBoneDeformerId(candidateIdOrSuffix)) {
            final Optional<String> suffix = BoneDeformerIdentity.extractSuffix(candidateIdOrSuffix);
            if (suffix.isPresent()) {
                return bySuffix.get(suffix.get());
            }
        }
        try {
            return byId.get(BoneDeformerIdentity.createDeformerId(candidateIdOrSuffix));
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    private static String readNameOrDefault(final Deformer deformer, final String fallback) {
        try {
            final String name = deformer.name();
            return (name == null || name.isBlank()) ? fallback : name;
        } catch (final RuntimeException unavailable) {
            return fallback;
        }
    }

    private static Optional<String> readParentDeformerId(final Deformer deformer) {
        try {
            final Optional<DeformerId> parent = deformer.parentDeformerId();
            if (parent == null || parent.isEmpty()) {
                return Optional.empty();
            }
            final String value = parent.get().value();
            return (value == null || value.isBlank()) ? Optional.empty() : Optional.of(value);
        } catch (final RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static Optional<PartId> readParentPartId(final Deformer deformer) {
        try {
            final Optional<PartId> parent = deformer.parentPartId();
            return parent == null ? Optional.empty() : parent;
        } catch (final RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static boolean readVisibleOrDefault(final Deformer deformer, final boolean fallback) {
        try {
            return deformer.visible();
        } catch (final RuntimeException unavailable) {
            return fallback;
        }
    }

    private static boolean readLockedOrDefault(final Deformer deformer, final boolean fallback) {
        try {
            return deformer.locked();
        } catch (final RuntimeException unavailable) {
            return fallback;
        }
    }
}
