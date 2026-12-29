package dev.turboism.plugin.virtualbonedeformer.model;

import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.ToIntFunction;

/**
 * Complete immutable sidecar definition of one Virtual Bone Deformer rig owned by a Cubism model.
 *
 * <p>Validates bone hierarchy integrity (unique IDs, existing parents, acyclic DAG) and provides
 * deterministic parent-first topological ordering.</p>
 *
 * @param rigId stable unique rig identifier within the model
 * @param modelGuid owning Cubism model GUID
 * @param displayName human-readable rig label
 * @param parentPartId optional Parts tree parent Part under which synthetic bone nodes render
 * @param bones bone hierarchy definitions
 * @param ikConstraints 1-Bone and 2-Bone IK constraints
 * @param transformConstraints Transform constraints
 * @param physicsConfigs 4-DOF skeletal spring physics configurations
 * @param warpBindings bound native WarpDeformers driven by this rig
 * @param parameterMappings Cubism parameter-to-bone channel mappings
 * @param enabled whether this rig is active
 */
public record VirtualBoneRig(
        String rigId,
        String modelGuid,
        String displayName,
        Optional<PartId> parentPartId,
        List<BoneDefinition> bones,
        List<IkConstraintDefinition> ikConstraints,
        List<TransformConstraintDefinition> transformConstraints,
        List<SkeletalPhysicsConfig> physicsConfigs,
        List<WarpBindingDefinition> warpBindings,
        List<ParameterBoneMapping> parameterMappings,
        boolean enabled) {

    /**
     * Validates identifiers, uniqueness, parent references, and acyclicity of the bone hierarchy.
     *
     * @param rigId unique rig ID
     * @param modelGuid owning model GUID
     * @param displayName rig display name
     * @param parentPartId optional parent Part ID
     * @param bones bone definitions
     * @param ikConstraints IK constraints
     * @param transformConstraints transform constraints
     * @param physicsConfigs 4-DOF skeletal physics configs
     * @param warpBindings bound WarpDeformers
     * @param parameterMappings parameter-to-bone mappings
     * @param enabled enabled flag
     */
    public VirtualBoneRig {
        if (rigId == null || rigId.isBlank()) {
            throw new IllegalArgumentException("rigId must not be null or blank");
        }
        if (modelGuid == null || modelGuid.isBlank()) {
            throw new IllegalArgumentException("modelGuid must not be null or blank");
        }
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("displayName must not be null or blank");
        }
        parentPartId = Objects.requireNonNull(parentPartId, "parentPartId");
        bones = List.copyOf(Objects.requireNonNull(bones, "bones"));
        ikConstraints =
                sortedCopy(Objects.requireNonNull(ikConstraints, "ikConstraints"), IkConstraintDefinition::order);
        transformConstraints = sortedCopy(
                Objects.requireNonNull(transformConstraints, "transformConstraints"),
                TransformConstraintDefinition::order);
        physicsConfigs =
                sortedCopy(Objects.requireNonNull(physicsConfigs, "physicsConfigs"), SkeletalPhysicsConfig::order);
        warpBindings = List.copyOf(Objects.requireNonNull(warpBindings, "warpBindings"));
        parameterMappings = List.copyOf(Objects.requireNonNull(parameterMappings, "parameterMappings"));

        validateBoneHierarchy(bones);
    }

    /**
     * Returns all bones in deterministic parent-first topological order.
     *
     * @return topologically ordered bone definitions
     */
    public List<BoneDefinition> topologicalBones() {
        final Map<String, BoneDefinition> byId = new LinkedHashMap<>();
        final Map<String, List<String>> children = new HashMap<>();
        final Map<String, Integer> inDegree = new HashMap<>();
        for (final BoneDefinition bone : bones) {
            byId.put(bone.boneId(), bone);
            inDegree.put(bone.boneId(), bone.parentBoneId().isPresent() ? 1 : 0);
            children.computeIfAbsent(bone.boneId(), ignored -> new ArrayList<>());
        }
        for (final BoneDefinition bone : bones) {
            bone.parentBoneId()
                    .ifPresent(parentId -> children.computeIfAbsent(parentId, ignored -> new ArrayList<>())
                            .add(bone.boneId()));
        }
        final Deque<String> queue = new ArrayDeque<>();
        for (final BoneDefinition bone : bones) {
            if (inDegree.get(bone.boneId()) == 0) {
                queue.addLast(bone.boneId());
            }
        }
        final List<BoneDefinition> ordered = new ArrayList<>(bones.size());
        while (!queue.isEmpty()) {
            final String id = queue.removeFirst();
            ordered.add(byId.get(id));
            for (final String childId : children.getOrDefault(id, List.of())) {
                final int next = inDegree.get(childId) - 1;
                inDegree.put(childId, next);
                if (next == 0) {
                    queue.addLast(childId);
                }
            }
        }
        return List.copyOf(ordered);
    }

    /**
     * Looks up a bone by ID.
     *
     * @param boneId bone identifier
     * @return optional matching bone
     */
    public Optional<BoneDefinition> findBone(final String boneId) {
        for (final BoneDefinition bone : bones) {
            if (bone.boneId().equals(boneId)) {
                return Optional.of(bone);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns a copy of this rig with an updated bone list.
     *
     * @param updatedBones replacement bone list
     * @return updated rig
     */
    public VirtualBoneRig withBones(final List<BoneDefinition> updatedBones) {
        return new VirtualBoneRig(
                rigId,
                modelGuid,
                displayName,
                parentPartId,
                updatedBones,
                ikConstraints,
                transformConstraints,
                physicsConfigs,
                warpBindings,
                parameterMappings,
                enabled);
    }

    /**
     * Returns a copy of this rig with an updated IK constraint list.
     *
     * @param updatedIk replacement IK constraint list
     * @return updated rig
     */
    public VirtualBoneRig withIkConstraints(final List<IkConstraintDefinition> updatedIk) {
        return new VirtualBoneRig(
                rigId,
                modelGuid,
                displayName,
                parentPartId,
                bones,
                updatedIk,
                transformConstraints,
                physicsConfigs,
                warpBindings,
                parameterMappings,
                enabled);
    }

    /**
     * Returns a copy of this rig with an updated Transform constraint list.
     *
     * @param updatedTransforms replacement Transform constraint list
     * @return updated rig
     */
    public VirtualBoneRig withTransformConstraints(final List<TransformConstraintDefinition> updatedTransforms) {
        return new VirtualBoneRig(
                rigId,
                modelGuid,
                displayName,
                parentPartId,
                bones,
                ikConstraints,
                updatedTransforms,
                physicsConfigs,
                warpBindings,
                parameterMappings,
                enabled);
    }

    /**
     * Returns a copy of this rig with an updated 4-DOF skeletal physics config list.
     *
     * @param updatedPhysics replacement physics config list
     * @return updated rig
     */
    public VirtualBoneRig withPhysicsConfigs(final List<SkeletalPhysicsConfig> updatedPhysics) {
        return new VirtualBoneRig(
                rigId,
                modelGuid,
                displayName,
                parentPartId,
                bones,
                ikConstraints,
                transformConstraints,
                updatedPhysics,
                warpBindings,
                parameterMappings,
                enabled);
    }

    /**
     * Returns a copy of this rig with an updated WarpDeformer binding list.
     *
     * @param updatedBindings replacement WarpDeformer bindings
     * @return updated rig
     */
    public VirtualBoneRig withWarpBindings(final List<WarpBindingDefinition> updatedBindings) {
        return new VirtualBoneRig(
                rigId,
                modelGuid,
                displayName,
                parentPartId,
                bones,
                ikConstraints,
                transformConstraints,
                physicsConfigs,
                updatedBindings,
                parameterMappings,
                enabled);
    }

    /**
     * Returns a copy of this rig with updated enabled state.
     *
     * @param newEnabled new enabled flag
     * @return updated rig
     */
    public VirtualBoneRig withEnabled(final boolean newEnabled) {
        return new VirtualBoneRig(
                rigId,
                modelGuid,
                displayName,
                parentPartId,
                bones,
                ikConstraints,
                transformConstraints,
                physicsConfigs,
                warpBindings,
                parameterMappings,
                newEnabled);
    }

    /**
     * Returns a copy of this rig rebound to a different {@code modelGuid} (for Save As migration).
     *
     * @param newModelGuid target model GUID
     * @return rebound rig
     */
    public VirtualBoneRig withModelGuid(final String newModelGuid) {
        return new VirtualBoneRig(
                rigId,
                newModelGuid,
                displayName,
                parentPartId,
                bones,
                ikConstraints,
                transformConstraints,
                physicsConfigs,
                warpBindings,
                parameterMappings,
                enabled);
    }

    /**
     * Returns a copy of this rig with an updated parent Part ID.
     *
     * @param newParentPartId new parent Part ID
     * @return updated rig
     */
    public VirtualBoneRig withParentPartId(final Optional<PartId> newParentPartId) {
        return new VirtualBoneRig(
                rigId,
                modelGuid,
                displayName,
                newParentPartId,
                bones,
                ikConstraints,
                transformConstraints,
                physicsConfigs,
                warpBindings,
                parameterMappings,
                enabled);
    }

    private static <T> List<T> sortedCopy(final List<T> source, final ToIntFunction<T> orderExtractor) {
        if (source.size() <= 1) {
            return List.copyOf(source);
        }
        boolean alreadySorted = true;
        int prevOrder = orderExtractor.applyAsInt(source.get(0));
        for (int i = 1; i < source.size(); i++) {
            final int currentOrder = orderExtractor.applyAsInt(source.get(i));
            if (currentOrder < prevOrder) {
                alreadySorted = false;
                break;
            }
            prevOrder = currentOrder;
        }
        if (alreadySorted) {
            return List.copyOf(source);
        }
        final List<T> sorted = new ArrayList<>(source);
        sorted.sort(Comparator.comparingInt(orderExtractor));
        return List.copyOf(sorted);
    }

    private static void validateBoneHierarchy(final List<BoneDefinition> bones) {
        final Map<String, BoneDefinition> byId = new HashMap<>();
        for (final BoneDefinition bone : bones) {
            if (byId.put(bone.boneId(), bone) != null) {
                throw new IllegalArgumentException("Duplicate boneId in rig: " + bone.boneId());
            }
        }
        for (final BoneDefinition bone : bones) {
            if (bone.parentBoneId().isPresent()) {
                final String parentId = bone.parentBoneId().get();
                if (!byId.containsKey(parentId)) {
                    throw new IllegalArgumentException(
                            "Bone " + bone.boneId() + " references unknown parent " + parentId);
                }
            }
        }
        // Detect cycles using 3-color DFS (0 = unvisited, 1 = visiting, 2 = visited).
        final Set<String> visiting = new HashSet<>();
        final Set<String> visited = new HashSet<>();
        for (final BoneDefinition bone : bones) {
            String cursor = bone.boneId();
            visiting.clear();
            while (cursor != null && !visited.contains(cursor)) {
                if (!visiting.add(cursor)) {
                    throw new IllegalArgumentException("Cycle detected in bone hierarchy involving: " + cursor);
                }
                cursor = byId.get(cursor).parentBoneId().orElse(null);
            }
            visited.addAll(visiting);
        }
    }
}
