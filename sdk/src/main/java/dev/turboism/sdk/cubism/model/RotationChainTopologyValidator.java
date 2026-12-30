package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ChainValidationResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.IssueCode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ParameterCoordinate;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ValidationIssue;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

/**
 * Package-private topology validator and model-read helper for {@link RotationChainPoseSolver}.
 */
final class RotationChainTopologyValidator {

    private static final float KEY_COORD_EPSILON = 1.0E-4f;
    private static final int MAX_ANCESTOR_WALK = 256;

    private final CubismModel model;
    private final ModelHierarchyQueryService hierarchyQuery;

    RotationChainTopologyValidator(final CubismModel model, final ModelHierarchyQueryService hierarchyQuery) {
        this.model = model;
        this.hierarchyQuery = hierarchyQuery;
    }

    record KeyformBinding(
            RotationAuthoringSnapshot snapshot, RotationAuthoringSnapshot.Cell cell, RotationDeformerForm form) {}

    private record LookupOutcome(Deformer deformer, Map<DeformerId, Deformer> fallbackAll) {}

    Map<DeformerId, Deformer> resolveDeformersOnDemand(
            final List<DeformerId> chainDeformerIds, final Optional<DeformerId> effectorDeformerId) {
        final Map<DeformerId, Deformer> byId = new LinkedHashMap<>();
        final Set<DeformerId> missing = new HashSet<>();
        final Deformers deformers = model.deformers();
        final List<DeformerId> seeds = new ArrayList<>(chainDeformerIds.size() + 1);
        for (final DeformerId id : chainDeformerIds) {
            if (id != null) {
                seeds.add(id);
            }
        }
        effectorDeformerId.ifPresent(seeds::add);

        Map<DeformerId, Deformer> fallbackAll = null;
        for (final DeformerId seedId : seeds) {
            Deformer current = byId.get(seedId);
            if (current == null && !missing.contains(seedId)) {
                final LookupOutcome outcome = lookupDeformer(deformers, seedId, fallbackAll);
                fallbackAll = outcome.fallbackAll();
                if (outcome.deformer() != null) {
                    current = outcome.deformer();
                    byId.put(seedId, current);
                } else {
                    missing.add(seedId);
                }
            }
            if (current == null) {
                continue;
            }
            final Set<DeformerId> walked = new HashSet<>();
            walked.add(current.id());
            int steps = 0;
            while (current != null && steps < MAX_ANCESTOR_WALK) {
                final Optional<DeformerId> parentOpt = readParentDeformerId(current);
                if (parentOpt.isEmpty()) {
                    break;
                }
                final DeformerId parentId = parentOpt.get();
                if (!walked.add(parentId)) {
                    break;
                }
                Deformer parent = byId.get(parentId);
                if (parent == null) {
                    if (missing.contains(parentId)) {
                        break;
                    }
                    final LookupOutcome outcome = lookupDeformer(deformers, parentId, fallbackAll);
                    fallbackAll = outcome.fallbackAll();
                    if (outcome.deformer() == null) {
                        missing.add(parentId);
                        break;
                    }
                    parent = outcome.deformer();
                    byId.put(parentId, parent);
                }
                current = parent;
                steps++;
            }
        }
        return byId;
    }

    ChainValidationResult validateChain(final List<DeformerId> chainDeformerIds, final Map<DeformerId, Deformer> byId) {
        final List<ValidationIssue> issues = new ArrayList<>();
        if (chainDeformerIds.isEmpty()) {
            issues.add(new ValidationIssue(
                    IssueCode.EMPTY_CHAIN,
                    Optional.empty(),
                    Optional.empty(),
                    "Rotation deformer chain must contain at least one deformer"));
            return new ChainValidationResult(false, List.of(), issues);
        }

        final Set<DeformerId> seen = new HashSet<>();
        final List<Deformer> resolved = new ArrayList<>(chainDeformerIds.size());
        for (final DeformerId id : chainDeformerIds) {
            if (id == null) {
                issues.add(new ValidationIssue(
                        IssueCode.NODE_NOT_FOUND,
                        Optional.empty(),
                        Optional.empty(),
                        "Chain contains a null deformer ID"));
                continue;
            }
            if (!seen.add(id)) {
                issues.add(new ValidationIssue(
                        IssueCode.DUPLICATE_NODE,
                        Optional.of(id),
                        Optional.empty(),
                        "Duplicate deformer in rotation chain: " + id.value()));
                continue;
            }
            final Deformer deformer = byId.get(id);
            if (deformer == null) {
                issues.add(new ValidationIssue(
                        IssueCode.NODE_NOT_FOUND,
                        Optional.of(id),
                        Optional.empty(),
                        "Deformer not found in active model: " + id.value()));
                continue;
            }
            if (hierarchyQuery.isAvailable()) {
                try {
                    if (hierarchyQuery.findNode(new ModelObjectId(id.value())).isEmpty()) {
                        issues.add(new ValidationIssue(
                                IssueCode.NODE_NOT_FOUND,
                                Optional.of(id),
                                Optional.empty(),
                                "Deformer is missing from model hierarchy snapshot: " + id.value()));
                        continue;
                    }
                } catch (CubismServiceException ignored) {
                    // Fall back to direct model.deformers() topology when hierarchy query fails.
                }
            }
            if (!(deformer instanceof RotationDeformer)) {
                issues.add(new ValidationIssue(
                        IssueCode.NOT_ROTATION_DEFORMER,
                        Optional.of(id),
                        Optional.empty(),
                        "Deformer is not a RotationDeformer: " + id.value()));
                continue;
            }
            resolved.add(deformer);
        }

        if (!issues.isEmpty()) {
            return new ChainValidationResult(false, List.of(), issues);
        }

        // Check parent-child continuity along the chain.
        for (int i = 1; i < resolved.size(); i++) {
            final Deformer expectedParent = resolved.get(i - 1);
            final Deformer child = resolved.get(i);
            final Optional<DeformerId> actualParent = readParentDeformerId(child);
            if (actualParent.isEmpty() || !actualParent.get().equals(expectedParent.id())) {
                issues.add(new ValidationIssue(
                        IssueCode.BROKEN_PARENT_LINK,
                        Optional.of(child.id()),
                        Optional.of(expectedParent.id()),
                        "Deformer "
                                + child.id().value()
                                + " is not a direct child of "
                                + expectedParent.id().value()));
            }
        }

        // Check ancestor cycle freedom, missing parents, and lock state.
        for (final Deformer deformer : resolved) {
            checkAncestorsAndLocks(deformer, byId, issues);
        }

        if (!issues.isEmpty()) {
            return new ChainValidationResult(false, List.of(), issues);
        }
        return new ChainValidationResult(true, List.copyOf(chainDeformerIds), List.of());
    }

    List<ValidationIssue> validateWritePreconditions(
            final List<RotationDeformer> chain,
            final WriteTargetKind writeTargetKind,
            final List<ParameterCoordinate> keyformCoordinates) {
        final List<ValidationIssue> issues = new ArrayList<>();
        final boolean modelDefaultLocked = readModelDefaultKeyformLocked();

        for (final RotationDeformer node : chain) {
            if (writeTargetKind == WriteTargetKind.CURRENT_POSE) {
                final RotationEvaluationSnapshot eval = readEvaluationSnapshotOrNull(node);
                if (eval != null
                        && eval.currentKeyformIsDefault()
                        && (eval.defaultKeyformLocked() || modelDefaultLocked)) {
                    issues.add(new ValidationIssue(
                            IssueCode.DEFAULT_KEYFORM_LOCKED,
                            Optional.of(node.id()),
                            Optional.empty(),
                            "Default keyform is locked for deformer "
                                    + node.id().value()));
                }
            } else {
                final RotationAuthoringSnapshot snap = node.authoringSnapshot();
                final Optional<RotationAuthoringSnapshot.Cell> cellOpt = findMatchingCell(snap, keyformCoordinates);
                if (cellOpt.isEmpty()) {
                    issues.add(new ValidationIssue(
                            IssueCode.KEYFORM_NOT_FOUND,
                            Optional.of(node.id()),
                            Optional.empty(),
                            "No stored ordinary keyform cell matches requested coordinates for "
                                    + node.id().value()));
                } else if (modelDefaultLocked && isDefaultCell(snap, cellOpt.get())) {
                    issues.add(new ValidationIssue(
                            IssueCode.DEFAULT_KEYFORM_LOCKED,
                            Optional.of(node.id()),
                            Optional.empty(),
                            "Target ordinary keyform is the default keyform while defaultKeyformLocked is enabled: "
                                    + node.id().value()));
                }
            }
        }
        return issues;
    }

    static List<RotationDeformer> resolveRotationChain(
            final List<DeformerId> orderedIds, final Map<DeformerId, Deformer> byId) {
        final List<RotationDeformer> chain = new ArrayList<>(orderedIds.size());
        for (final DeformerId id : orderedIds) {
            chain.add((RotationDeformer) byId.get(id));
        }
        return chain;
    }

    static RotationDeformerForm readLocalForm(final RotationDeformer node) {
        final RotationEvaluationSnapshot eval = readEvaluationSnapshotOrNull(node);
        if (eval != null) {
            return eval.interpolatedForm();
        }
        return node.form();
    }

    static Optional<DeformerId> readParentDeformerId(final Deformer deformer) {
        try {
            return deformer.parentDeformerId();
        } catch (UnsupportedOperationException unavailable) {
            return Optional.empty();
        }
    }

    static Optional<RotationAuthoringSnapshot.Cell> findMatchingCell(
            final RotationAuthoringSnapshot snap, final List<ParameterCoordinate> requested) {
        final Map<String, Float> requestedMap = new HashMap<>();
        for (final ParameterCoordinate coord : requested) {
            requestedMap.put(coord.parameterGuid(), coord.value());
        }
        for (final RotationAuthoringSnapshot.Cell cell : snap.cells()) {
            boolean matches = true;
            for (final RotationAuthoringSnapshot.Coordinate cellCoord : cell.coordinates()) {
                final Float targetValue = requestedMap.get(cellCoord.parameterGuid());
                if (targetValue == null || Math.abs(targetValue - cellCoord.value()) > KEY_COORD_EPSILON) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                return Optional.of(cell);
            }
        }
        return Optional.empty();
    }

    static RotationDeformerForm findFormByGuid(final RotationAuthoringSnapshot snap, final String formGuid) {
        for (final RotationAuthoringSnapshot.Form form : snap.forms()) {
            if (form.formGuid().equals(formGuid)) {
                return form.value();
            }
        }
        throw new IllegalStateException("Stored RotationDeformerForm not found for guid: " + formGuid);
    }

    private LookupOutcome lookupDeformer(
            final Deformers deformers, final DeformerId id, final Map<DeformerId, Deformer> existingFallback) {
        if (existingFallback != null) {
            return new LookupOutcome(existingFallback.get(id), existingFallback);
        }
        try {
            return new LookupOutcome(deformers.find(id), null);
        } catch (NoSuchElementException absent) {
            return new LookupOutcome(null, null);
        } catch (UnsupportedOperationException findUnsupported) {
            final Map<DeformerId, Deformer> allById = indexAllDeformers(deformers);
            return new LookupOutcome(allById.get(id), allById);
        }
    }

    private static Map<DeformerId, Deformer> indexAllDeformers(final Deformers deformers) {
        final List<Deformer> all = deformers.all();
        final Map<DeformerId, Deformer> byId = new LinkedHashMap<>(all.size());
        for (final Deformer deformer : all) {
            byId.put(deformer.id(), deformer);
        }
        return byId;
    }

    private void checkAncestorsAndLocks(
            final Deformer start, final Map<DeformerId, Deformer> byId, final List<ValidationIssue> issues) {
        if (readLocked(start)) {
            issues.add(new ValidationIssue(
                    IssueCode.NODE_LOCKED,
                    Optional.of(start.id()),
                    Optional.empty(),
                    "Rotation deformer is locked: " + start.id().value()));
        } else if (readLockedInHierarchy(start)) {
            issues.add(new ValidationIssue(
                    IssueCode.ANCESTOR_LOCKED,
                    Optional.of(start.id()),
                    readParentDeformerId(start),
                    "Rotation deformer is locked via an ancestor: " + start.id().value()));
        }

        final Set<DeformerId> visited = new HashSet<>();
        visited.add(start.id());
        Deformer current = start;
        int steps = 0;
        while (current != null && steps < MAX_ANCESTOR_WALK) {
            final Optional<DeformerId> parentOpt = readParentDeformerId(current);
            if (parentOpt.isEmpty()) {
                return;
            }
            final DeformerId parentId = parentOpt.get();
            if (!visited.add(parentId)) {
                issues.add(new ValidationIssue(
                        IssueCode.PARENT_CYCLE,
                        Optional.of(start.id()),
                        Optional.of(parentId),
                        "Deformer parent chain contains a cycle involving " + parentId.value()));
                return;
            }
            final Deformer parent = byId.get(parentId);
            if (parent == null) {
                issues.add(new ValidationIssue(
                        IssueCode.MISSING_PARENT,
                        Optional.of(start.id()),
                        Optional.of(parentId),
                        "Deformer references missing parent deformer " + parentId.value()));
                return;
            }
            if (readLocked(parent)
                    && issues.stream()
                            .noneMatch(i -> i.code() == IssueCode.ANCESTOR_LOCKED
                                    && i.deformerId().equals(Optional.of(start.id())))) {
                issues.add(new ValidationIssue(
                        IssueCode.ANCESTOR_LOCKED,
                        Optional.of(start.id()),
                        Optional.of(parentId),
                        "Rotation deformer has locked ancestor " + parentId.value()));
            }
            current = parent;
            steps++;
        }
    }

    private static RotationEvaluationSnapshot readEvaluationSnapshotOrNull(final RotationDeformer node) {
        try {
            return node.evaluationSnapshot();
        } catch (UnsupportedOperationException unavailable) {
            return null;
        }
    }

    private static boolean readLocked(final Deformer deformer) {
        try {
            return deformer.locked();
        } catch (UnsupportedOperationException unavailable) {
            return false;
        }
    }

    private static boolean readLockedInHierarchy(final Deformer deformer) {
        try {
            return deformer.lockedInHierarchy();
        } catch (UnsupportedOperationException unavailable) {
            return false;
        }
    }

    private boolean readModelDefaultKeyformLocked() {
        try {
            return model.defaultKeyformLocked();
        } catch (UnsupportedOperationException unavailable) {
            return false;
        }
    }

    private static boolean isDefaultCell(
            final RotationAuthoringSnapshot snap, final RotationAuthoringSnapshot.Cell cell) {
        final Map<String, Float> defaults = new HashMap<>();
        for (final RotationAuthoringSnapshot.Axis axis : snap.axes()) {
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        for (final RotationAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
            final Float defaultVal = defaults.get(coord.parameterGuid());
            if (defaultVal == null || Math.abs(defaultVal - coord.value()) > KEY_COORD_EPSILON) {
                return false;
            }
        }
        return true;
    }
}
