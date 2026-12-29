package dev.turboism.plugin.rotationchainikfk.chain;

import dev.turboism.plugin.rotationchainikfk.compat.VirtualBoneCompatPolicy;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationChainPoseService;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ChainValidationResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.IssueCode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ParameterCoordinate;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ValidationIssue;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pure event-driven discovery and validation helper that derives an active 1-bone/2-bone IK chain
 * and arbitrary-length parent-first FK chain from the selected {@link RotationDeformer}.
 */
public final class RotationChainDiscovery {

    /** Default local effector offset length in canvas pixels when a terminal bone has no child deformer. */
    public static final float DEFAULT_EFFECTOR_OFFSET_PX = 80.0f;

    private static final int MAX_CHAIN_WALK = 256;

    private RotationChainDiscovery() {}

    /**
     * Discovers and validates the active rotation chain for {@code selectedDeformerIds}.
     *
     * @param model active Cubism model
     * @param poseService SDK rotation chain pose service
     * @param selectedDeformerIds currently selected deformer IDs
     * @param writeTargetKind active write target plane (checked for {@code defaultKeyformLocked})
     * @return immutable discovered chain state
     */
    public static DiscoveredChainState discover(
            final CubismModel model,
            final RotationChainPoseService poseService,
            final List<DeformerId> selectedDeformerIds,
            final WriteTargetKind writeTargetKind) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(poseService, "poseService");
        Objects.requireNonNull(selectedDeformerIds, "selectedDeformerIds");
        Objects.requireNonNull(writeTargetKind, "writeTargetKind");

        if (selectedDeformerIds.isEmpty()) {
            return DiscoveredChainState.none();
        }

        // 1. Explicit compatibility yield to virtual-bone-deformer.
        final Optional<DeformerId> yieldingBone = VirtualBoneCompatPolicy.findYieldingBoneDeformer(selectedDeformerIds);
        if (yieldingBone.isPresent()) {
            return DiscoveredChainState.yieldedToVirtualBone(yieldingBone.get());
        }

        final Map<DeformerId, Deformer> byId = indexDeformers(model);
        final Map<DeformerId, List<Deformer>> childrenByParent = indexChildren(byId);

        RotationDeformer selectedRotation = null;
        for (final DeformerId id : selectedDeformerIds) {
            final Deformer candidate = byId.get(id);
            if (candidate instanceof RotationDeformer rot && !VirtualBoneCompatPolicy.isBoneDeformer(rot)) {
                selectedRotation = rot;
                break;
            }
        }
        if (selectedRotation == null) {
            return DiscoveredChainState.none();
        }

        final Optional<DeformerId> virtualBoneAncestor =
                VirtualBoneCompatPolicy.findNearestVirtualBoneAncestor(selectedRotation, byId);

        // 2. Walk up to root of contiguous native RotationDeformer chain (stopping at non-rotation or virtual bone).
        final List<RotationDeformer> ancestors = new ArrayList<>();
        final Set<DeformerId> visitedUp = new HashSet<>();
        visitedUp.add(selectedRotation.id());
        Optional<DeformerId> parentId = safeParentDeformerId(selectedRotation);
        int steps = 0;
        while (parentId.isPresent() && steps < MAX_CHAIN_WALK) {
            final DeformerId pid = parentId.get();
            if (!visitedUp.add(pid)) {
                break;
            }
            if (VirtualBoneCompatPolicy.isBoneDeformerId(pid)) {
                break;
            }
            final Deformer parent = byId.get(pid);
            if (!(parent instanceof RotationDeformer parentRot)) {
                break;
            }
            ancestors.add(parentRot);
            parentId = safeParentDeformerId(parentRot);
            steps++;
        }
        Collections.reverse(ancestors);

        // 3. Walk down through contiguous native RotationDeformer children.
        final List<RotationDeformer> descendants = new ArrayList<>();
        final Set<DeformerId> visitedDown = new HashSet<>(visitedUp);
        RotationDeformer cursor = selectedRotation;
        steps = 0;
        while (steps < MAX_CHAIN_WALK) {
            final Optional<RotationDeformer> nextChild = findFirstNativeRotationChild(cursor.id(), childrenByParent);
            if (nextChild.isEmpty() || !visitedDown.add(nextChild.get().id())) {
                break;
            }
            descendants.add(nextChild.get());
            cursor = nextChild.get();
            steps++;
        }

        final List<RotationDeformer> fkChain = new ArrayList<>(ancestors.size() + 1 + descendants.size());
        fkChain.addAll(ancestors);
        fkChain.add(selectedRotation);
        fkChain.addAll(descendants);

        final List<DeformerId> fkIds = fkChain.stream().map(Deformer::id).toList();

        // 4. Derive optimal 1-bone or 2-bone IK chain from selection.
        final List<DeformerId> ikIds;
        final RotationDeformer ikEndBone;
        if (!ancestors.isEmpty()) {
            final RotationDeformer directParent = ancestors.get(ancestors.size() - 1);
            ikIds = List.of(directParent.id(), selectedRotation.id());
            ikEndBone = selectedRotation;
        } else if (!descendants.isEmpty()) {
            final RotationDeformer directChild = descendants.get(0);
            ikIds = List.of(selectedRotation.id(), directChild.id());
            ikEndBone = directChild;
        } else {
            ikIds = List.of(selectedRotation.id());
            ikEndBone = selectedRotation;
        }

        final Optional<DeformerId> effectorDeformerId =
                findFirstChildDeformer(ikEndBone.id(), childrenByParent).map(Deformer::id);
        final Optional<Point2> fallbackOffset = effectorDeformerId.isPresent()
                ? Optional.empty()
                : Optional.of(new Point2(DEFAULT_EFFECTOR_OFFSET_PX, 0.0f));

        // 5. Validate via SDK RotationChainPoseService and check defaultKeyformLocked.
        final ChainValidationResult fkValidation = poseService.validateChain(fkIds);
        final ChainValidationResult ikValidation = poseService.validateChain(ikIds);
        final boolean modelDefaultLocked = isModelDefaultKeyformLocked(model);
        final List<ValidationIssue> extraIssues =
                inspectDefaultKeyformLocks(modelDefaultLocked, fkChain, writeTargetKind);

        // 6. Build parent-first node snapshots with world-space pivots & orientations.
        final List<DiscoveredChainState.ChainNodeSnapshot> nodeSnapshots = new ArrayList<>(fkChain.size());
        for (final RotationDeformer node : fkChain) {
            nodeSnapshots.add(snapshotNode(modelDefaultLocked, node));
        }

        return new DiscoveredChainState(
                DiscoveredChainState.Mode.ACTIVE_CHAIN,
                Optional.empty(),
                virtualBoneAncestor,
                Optional.of(selectedRotation.id()),
                nodeSnapshots,
                ikIds,
                effectorDeformerId,
                fallbackOffset,
                fkValidation,
                ikValidation,
                extraIssues);
    }

    /**
     * Refreshes pose snapshots and default-keyform lock diagnostics for an already-discovered
     * active rotation chain without enumerating {@code model.deformers().all()} or re-validating
     * chain topology.
     *
     * <p>Returns {@link Optional#empty()} if any previously discovered chain node can no longer be
     * resolved in {@code model}, signaling callers to fall back to a full {@link #discover} pass.</p>
     *
     * @param model active Cubism model
     * @param currentState previously discovered chain state
     * @param writeTargetKind active write target plane (checked for {@code defaultKeyformLocked})
     * @return refreshed chain state preserving discovered topology, or empty if topology is stale
     */
    public static Optional<DiscoveredChainState> refreshPoseSnapshots(
            final CubismModel model, final DiscoveredChainState currentState, final WriteTargetKind writeTargetKind) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(currentState, "currentState");
        Objects.requireNonNull(writeTargetKind, "writeTargetKind");

        if (currentState.mode() != DiscoveredChainState.Mode.ACTIVE_CHAIN
                || currentState.fkNodes().isEmpty()) {
            return Optional.of(currentState);
        }

        final List<RotationDeformer> fkChain =
                new ArrayList<>(currentState.fkNodes().size());
        for (final DiscoveredChainState.ChainNodeSnapshot existing : currentState.fkNodes()) {
            final Optional<RotationDeformer> resolved = findRotationDeformer(model, existing.deformerId());
            if (resolved.isEmpty()) {
                return Optional.empty();
            }
            fkChain.add(resolved.get());
        }

        final boolean modelDefaultLocked = isModelDefaultKeyformLocked(model);
        final List<ValidationIssue> extraIssues =
                inspectDefaultKeyformLocks(modelDefaultLocked, fkChain, writeTargetKind);
        final List<DiscoveredChainState.ChainNodeSnapshot> nodeSnapshots = new ArrayList<>(fkChain.size());
        for (final RotationDeformer node : fkChain) {
            nodeSnapshots.add(snapshotNode(modelDefaultLocked, node));
        }

        return Optional.of(new DiscoveredChainState(
                currentState.mode(),
                currentState.yieldedBoneDeformerId(),
                currentState.virtualBoneAncestorId(),
                currentState.selectedDeformerId(),
                nodeSnapshots,
                currentState.ikChainIds(),
                currentState.effectorDeformerId(),
                currentState.fallbackEffectorLocalOffset(),
                currentState.fkValidation(),
                currentState.ikValidation(),
                extraIssues));
    }

    /**
     * Collects current parameter coordinates from the active model for {@code ORDINARY_KEYFORM}
     * writes.
     *
     * @param model active Cubism model
     * @return immutable list of current parameter coordinates
     */
    public static List<ParameterCoordinate> currentParameterCoordinates(final CubismModel model) {
        Objects.requireNonNull(model, "model");
        final List<ParameterCoordinate> coords = new ArrayList<>();
        try {
            for (final Parameter parameter : model.parameters().all()) {
                coords.add(new ParameterCoordinate(parameter.id().value(), parameter.getValue()));
            }
        } catch (final RuntimeException unavailable) {
            return List.of();
        }
        return List.copyOf(coords);
    }

    private static Optional<RotationDeformer> findRotationDeformer(final CubismModel model, final DeformerId id) {
        try {
            return Optional.of(model.rotationDeformers().find(id));
        } catch (final RuntimeException missing) {
            return Optional.empty();
        }
    }

    private static DiscoveredChainState.ChainNodeSnapshot snapshotNode(
            final boolean modelDefaultLocked, final RotationDeformer node) {
        final RotationDeformerForm form = safeForm(node);
        final float baseAngle = safeBaseAngle(node);
        final float localAngle = form.angle();
        final float parentAngle = baseAngle + localAngle;
        final Point2 worldPivot = safeTransformLocalToCanvas(node, new Point2(0.0f, 0.0f), form.origin());
        final Point2 worldUnitX = safeTransformLocalToCanvas(
                node,
                new Point2(1.0f, 0.0f),
                new Point2(
                        worldPivot.x() + (float) Math.cos(Math.toRadians(parentAngle)),
                        worldPivot.y() + (float) Math.sin(Math.toRadians(parentAngle))));
        final float worldAngle =
                (float) Math.toDegrees(Math.atan2(worldUnitX.y() - worldPivot.y(), worldUnitX.x() - worldPivot.x()));
        final boolean locked = safeLockedInHierarchy(node);
        final boolean defaultLocked = isDefaultKeyformLocked(modelDefaultLocked, node, WriteTargetKind.CURRENT_POSE);
        return new DiscoveredChainState.ChainNodeSnapshot(
                node.id(),
                safeName(node),
                baseAngle,
                localAngle,
                parentAngle,
                worldAngle,
                form.scale(),
                worldPivot,
                locked,
                defaultLocked);
    }

    private static List<ValidationIssue> inspectDefaultKeyformLocks(
            final boolean modelDefaultLocked,
            final List<RotationDeformer> chain,
            final WriteTargetKind writeTargetKind) {
        final List<ValidationIssue> issues = new ArrayList<>();
        for (final RotationDeformer node : chain) {
            if (isDefaultKeyformLocked(modelDefaultLocked, node, writeTargetKind)) {
                issues.add(new ValidationIssue(
                        IssueCode.DEFAULT_KEYFORM_LOCKED,
                        Optional.of(node.id()),
                        Optional.empty(),
                        "Default keyform is locked on RotationDeformer "
                                + node.id().value()));
            }
        }
        return List.copyOf(issues);
    }

    private static boolean isModelDefaultKeyformLocked(final CubismModel model) {
        try {
            return model != null && model.defaultKeyformLocked();
        } catch (final RuntimeException ignored) {
            return false;
        }
    }

    private static boolean isDefaultKeyformLocked(
            final boolean modelDefaultLocked, final RotationDeformer node, final WriteTargetKind writeTargetKind) {
        try {
            final var eval = node.evaluationSnapshot();
            if (eval != null && eval.currentKeyformIsDefault()) {
                return eval.defaultKeyformLocked() || modelDefaultLocked;
            }
        } catch (final RuntimeException ignored) {
            // Fall back to model-level lock flag when evaluation snapshot is unavailable.
        }
        return writeTargetKind == WriteTargetKind.ORDINARY_KEYFORM && modelDefaultLocked;
    }

    private static Map<DeformerId, Deformer> indexDeformers(final CubismModel model) {
        final List<Deformer> all = model.deformers().all();
        final Map<DeformerId, Deformer> map = new LinkedHashMap<>(all.size());
        for (final Deformer d : all) {
            map.put(d.id(), d);
        }
        return map;
    }

    private static Map<DeformerId, List<Deformer>> indexChildren(final Map<DeformerId, Deformer> byId) {
        final Map<DeformerId, List<Deformer>> children = new LinkedHashMap<>();
        for (final Deformer deformer : byId.values()) {
            safeParentDeformerId(deformer)
                    .ifPresent(pid -> children.computeIfAbsent(pid, ignored -> new ArrayList<>())
                            .add(deformer));
        }
        return children;
    }

    private static Optional<RotationDeformer> findFirstNativeRotationChild(
            final DeformerId parentId, final Map<DeformerId, List<Deformer>> childrenByParent) {
        final List<Deformer> children = childrenByParent.get(parentId);
        if (children == null) {
            return Optional.empty();
        }
        for (final Deformer child : children) {
            if (child instanceof RotationDeformer rot && !VirtualBoneCompatPolicy.isBoneDeformer(rot)) {
                return Optional.of(rot);
            }
        }
        return Optional.empty();
    }

    private static Optional<Deformer> findFirstChildDeformer(
            final DeformerId parentId, final Map<DeformerId, List<Deformer>> childrenByParent) {
        final List<Deformer> children = childrenByParent.get(parentId);
        if (children == null || children.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(children.get(0));
    }

    private static Optional<DeformerId> safeParentDeformerId(final Deformer deformer) {
        try {
            return deformer.parentDeformerId();
        } catch (final RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static RotationDeformerForm safeForm(final RotationDeformer node) {
        try {
            return node.form();
        } catch (final RuntimeException unavailable) {
            return new RotationDeformerForm(0.0f, 0.0f, 0.0f, 1.0f, false, false);
        }
    }

    private static float safeBaseAngle(final RotationDeformer node) {
        try {
            return node.baseAngle();
        } catch (final RuntimeException unavailable) {
            return 0.0f;
        }
    }

    private static String safeName(final Deformer node) {
        try {
            final String name = node.name();
            return (name == null || name.isBlank()) ? node.id().value() : name;
        } catch (final RuntimeException unavailable) {
            return node.id().value();
        }
    }

    private static boolean safeLockedInHierarchy(final Deformer node) {
        try {
            return node.lockedInHierarchy();
        } catch (final RuntimeException unavailable) {
            try {
                return node.locked();
            } catch (final RuntimeException ignored) {
                return false;
            }
        }
    }

    private static Point2 safeTransformLocalToCanvas(
            final Deformer deformer, final Point2 localPoint, final Point2 fallback) {
        try {
            return deformer.transformLocalToCanvas(localPoint);
        } catch (final RuntimeException unavailable) {
            return fallback;
        }
    }
}
