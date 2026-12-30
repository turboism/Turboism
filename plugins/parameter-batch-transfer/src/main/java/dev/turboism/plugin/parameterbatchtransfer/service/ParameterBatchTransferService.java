package dev.turboism.plugin.parameterbatchtransfer.service;

import dev.turboism.plugin.parameterbatchtransfer.domain.BatchTransferOutcome;
import dev.turboism.plugin.parameterbatchtransfer.domain.BatchTransferRow;
import dev.turboism.plugin.parameterbatchtransfer.domain.BoundParameterSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTargetType;
import dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroupChild;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Pure batch-transfer logic over the SDK model API.
 *
 * <p>No Swing types: the dialog renders a {@link Session} and collects
 * {@link BatchTransferRow}s, {@link #apply} executes them one row at a time.
 * Each non-no-op row is one native Editor edit/Undo unit.</p>
 */
public final class ParameterBatchTransferService {

    private static final String DUPLICATE_DESTINATION_MESSAGE = "Non-no-op destination parameters must be unique.";
    private static final String MISSING_OWNERS_MESSAGE = "No selected owner is bound to the source parameter.";

    private final PluginLogger logger;

    /** Creates the service without diagnostic logging (headless tests). */
    public ParameterBatchTransferService() {
        this(null);
    }

    /**
     * Creates the service with an optional diagnostic logger (nullable).
     *
     * @param logger the logger
     */
    public ParameterBatchTransferService(final PluginLogger logger) {
        this.logger = logger;
    }

    /**
     * Bound parameter snapshots across selected owners plus the model-wide candidate list.
     *
     * @param bound the bound
     * @param candidates the candidates
     * @param owners the owners
     * @param ownersByParameter the owners by parameter
     * @param ownerLabels the owner labels
     */
    public record Session(
            List<BoundParameterSnapshot> bound,
            List<BoundParameterSnapshot> candidates,
            List<ParameterBindingTarget> owners,
            Map<ParameterId, List<ParameterBindingTarget>> ownersByParameter,
            Map<ParameterBindingTarget, String> ownerLabels) {
        /**
         * Creates a new {@code Session} instance.
         *
         * @param bound the bound
         * @param candidates the candidates
         * @param owners the owners
         * @param ownersByParameter the owners by parameter
         * @param ownerLabels the owner labels
         */
        public Session {
            bound = List.copyOf(Objects.requireNonNull(bound, "bound"));
            candidates = List.copyOf(Objects.requireNonNull(candidates, "candidates"));
            owners = List.copyOf(Objects.requireNonNull(owners, "owners"));
            Objects.requireNonNull(ownersByParameter, "ownersByParameter");
            final Map<ParameterId, List<ParameterBindingTarget>> copy = new LinkedHashMap<>();
            ownersByParameter.forEach((parameterId, targets) -> copy.put(
                    Objects.requireNonNull(parameterId, "parameterId"),
                    List.copyOf(Objects.requireNonNull(targets, "targets"))));
            ownersByParameter = Collections.unmodifiableMap(copy);
            Objects.requireNonNull(ownerLabels, "ownerLabels");
            final Map<ParameterBindingTarget, String> labelCopy = new LinkedHashMap<>();
            ownerLabels.forEach((owner, label) ->
                    labelCopy.put(Objects.requireNonNull(owner, "owner"), Objects.requireNonNull(label, "label")));
            ownerLabels = Collections.unmodifiableMap(labelCopy);
        }

        /**
         * Creates a session with implicit single-owner semantics.
         *
         * @param bound the bound
         * @param candidates the candidates
         */
        public Session(final List<BoundParameterSnapshot> bound, final List<BoundParameterSnapshot> candidates) {
            this(bound, candidates, List.of(), Map.of(), Map.of());
        }

        /**
         * Creates a multi-owner session with default ID-based owner labels.
         *
         * @param bound the bound
         * @param candidates the candidates
         * @param owners the owners
         * @param ownersByParameter the owners by parameter
         */
        public Session(
                final List<BoundParameterSnapshot> bound,
                final List<BoundParameterSnapshot> candidates,
                final List<ParameterBindingTarget> owners,
                final Map<ParameterId, List<ParameterBindingTarget>> ownersByParameter) {
            this(bound, candidates, owners, ownersByParameter, defaultOwnerLabels(owners));
        }

        /**
         * Returns the selected owners bound to the parameter, or an empty list for implicit single-owner sessions.
         *
         * @param parameterId the parameter id
         * @return the owners for
         */
        public List<ParameterBindingTarget> ownersFor(final ParameterId parameterId) {
            Objects.requireNonNull(parameterId, "parameterId");
            return ownersByParameter.getOrDefault(parameterId, List.of());
        }

        /**
         * Returns the display label for a selected owner, falling back to its ID.
         *
         * @param owner the owner
         * @return the label for
         */
        public String labelFor(final ParameterBindingTarget owner) {
            Objects.requireNonNull(owner, "owner");
            return ownerLabels.getOrDefault(owner, owner.id());
        }

        /**
         * Returns a derived session scoped to a single selected owner.
         *
         * @param owner the owner
         * @return the for owner
         */
        public Session forOwner(final ParameterBindingTarget owner) {
            Objects.requireNonNull(owner, "owner");
            final List<BoundParameterSnapshot> scopedBound = bound.stream()
                    .filter(snapshot -> ownersFor(snapshot.parameterId()).contains(owner))
                    .toList();
            final Map<ParameterId, List<ParameterBindingTarget>> scopedOwnersByParameter = new LinkedHashMap<>();
            for (final BoundParameterSnapshot snapshot : scopedBound) {
                scopedOwnersByParameter.put(snapshot.parameterId(), List.of(owner));
            }
            final Map<ParameterBindingTarget, String> scopedLabels = new LinkedHashMap<>();
            scopedLabels.put(owner, labelFor(owner));
            return new Session(scopedBound, candidates, List.of(owner), scopedOwnersByParameter, scopedLabels);
        }

        private static Map<ParameterBindingTarget, String> defaultOwnerLabels(
                final List<ParameterBindingTarget> owners) {
            final Map<ParameterBindingTarget, String> labels = new LinkedHashMap<>();
            for (final ParameterBindingTarget owner : Objects.requireNonNull(owners, "owners")) {
                labels.put(owner, owner.id());
            }
            return labels;
        }
    }

    /**
     * One inferred similar target change for another bound row.
     *
     * @param rowIndex the row index
     * @param source the source
     * @param target the target
     */
    public record SimilarChange(int rowIndex, BoundParameterSnapshot source, BoundParameterSnapshot target) {
        /**
         * Creates a new {@code SimilarChange} instance.
         *
         * @param rowIndex the row index
         * @param source the source
         * @param target the target
         */
        public SimilarChange {
            if (rowIndex < 0) {
                throw new IllegalArgumentException("rowIndex must not be negative");
            }
            source = Objects.requireNonNull(source, "source");
            target = Objects.requireNonNull(target, "target");
        }
    }

    /**
     * Builds the transfer session for one owner object: its current bindings and
     * the model-wide parameter candidate list.
     *
     * @param model the model
     * @param owner the owner
     * @return the session for
     */
    public Session sessionFor(final CubismModel model, final ParameterBindingTarget owner) {
        Objects.requireNonNull(owner, "owner");
        return sessionFor(model, List.of(owner));
    }

    /**
     * Builds the transfer session for one or more selected owner objects, unioning
     * their bound parameters while tracking which owners hold each binding.
     *
     * <p>Bound rows follow stable model parameter order so the dialog matches the
     * parameter palette; parameters missing from the model list keep binding order
     * at the end.</p>
     *
     * @param model the model
     * @param owners the owners
     * @return the session for
     */
    public Session sessionFor(final CubismModel model, final List<ParameterBindingTarget> owners) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(owners, "owners");
        final List<ParameterBindingTarget> uniqueOwners = List.copyOf(new LinkedHashSet<>(owners));
        final List<Parameter> allParameters = orderedParameters(model);
        final Map<ParameterId, Parameter> parametersById = new HashMap<>(allParameters.size());
        final Map<ParameterId, Integer> modelOrder = new HashMap<>(allParameters.size());
        for (int index = 0; index < allParameters.size(); index++) {
            final Parameter parameter = allParameters.get(index);
            parametersById.putIfAbsent(parameter.id(), parameter);
            modelOrder.putIfAbsent(parameter.id(), index);
        }
        final Map<ArtMeshId, Drawable> drawablesById = indexDrawablesIfNeeded(model, uniqueOwners);
        final Map<DeformerId, Deformer> deformersById = indexDeformersIfNeeded(model, uniqueOwners);

        final Map<ParameterId, BoundParameterSnapshot> boundById = new LinkedHashMap<>();
        final Map<ParameterId, Set<ParameterBindingTarget>> ownersByParameter = new LinkedHashMap<>();
        final Map<ParameterBindingTarget, String> ownerLabels = new LinkedHashMap<>();
        for (final ParameterBindingTarget owner : uniqueOwners) {
            Objects.requireNonNull(owner, "owner");
            ownerLabels.put(owner, ownerLabelFor(owner, drawablesById, deformersById));
            for (final ParameterBinding binding : bindingsFor(owner, drawablesById, deformersById)) {
                final ParameterId parameterId = binding.parameterId();
                boundById.computeIfAbsent(
                        parameterId, id -> BoundParameterSnapshot.of(parametersById.get(id), binding));
                ownersByParameter
                        .computeIfAbsent(parameterId, ignored -> new LinkedHashSet<>())
                        .add(owner);
            }
        }
        final Map<ParameterId, List<ParameterBindingTarget>> immutableOwnersByParameter = new LinkedHashMap<>();
        ownersByParameter.forEach(
                (parameterId, targets) -> immutableOwnersByParameter.put(parameterId, List.copyOf(targets)));
        final List<BoundParameterSnapshot> bound = boundById.values().stream()
                .sorted(Comparator.comparingInt(
                        snapshot -> modelOrder.getOrDefault(snapshot.parameterId(), Integer.MAX_VALUE)))
                .toList();
        final List<BoundParameterSnapshot> candidates = allParameters.stream()
                .map(parameter -> BoundParameterSnapshot.of(parameter, null))
                .toList();
        return new Session(bound, candidates, uniqueOwners, immutableOwnersByParameter, ownerLabels);
    }

    /**
     * Orders model parameters by the Parameter palette tree when available.
     * Falls back to raw {@code model.parameters().all()} order when group hierarchy is unavailable.
     */
    private static List<Parameter> orderedParameters(final CubismModel model) {
        final List<Parameter> rawParameters = model.parameters().all();
        if (rawParameters.size() <= 1) {
            return rawParameters;
        }
        final List<ParameterId> paletteOrder = readPaletteParameterOrder(model);
        if (paletteOrder.isEmpty()) {
            return rawParameters;
        }
        final Map<ParameterId, Integer> paletteIndex = new HashMap<>(paletteOrder.size());
        for (int index = 0; index < paletteOrder.size(); index++) {
            paletteIndex.putIfAbsent(paletteOrder.get(index), index);
        }
        final List<Parameter> ordered = new ArrayList<>(rawParameters);
        ordered.sort(
                Comparator.comparingInt(parameter -> paletteIndex.getOrDefault(parameter.id(), Integer.MAX_VALUE)));
        return List.copyOf(ordered);
    }

    private static List<ParameterId> readPaletteParameterOrder(final CubismModel model) {
        try {
            final ParameterGroups groups = model.parameterGroups();
            if (groups == null) {
                return List.of();
            }
            final ParameterGroup root = groups.root();
            if (root == null) {
                return List.of();
            }
            final List<ParameterGroup> allGroups = groups.all();
            final Map<ParameterGroupId, ParameterGroup> groupsById = new HashMap<>(allGroups.size());
            for (final ParameterGroup group : allGroups) {
                if (group != null) {
                    groupsById.putIfAbsent(group.id(), group);
                }
            }
            groupsById.putIfAbsent(root.id(), root);
            final List<ParameterId> order = new ArrayList<>();
            collectPaletteOrder(root, groupsById, new HashSet<>(), order);
            return order;
        } catch (final UnsupportedOperationException | IllegalStateException unavailable) {
            return List.of();
        }
    }

    private static void collectPaletteOrder(
            final ParameterGroup group,
            final Map<ParameterGroupId, ParameterGroup> groupsById,
            final Set<ParameterGroupId> visited,
            final List<ParameterId> order) {
        if (group == null || !visited.add(group.id())) {
            return;
        }
        for (final ParameterGroupChild child : group.orderedChildren()) {
            if (child.kind() == ParameterGroupChild.Kind.PARAMETER) {
                order.add(new ParameterId(child.id()));
            } else if (child.kind() == ParameterGroupChild.Kind.GROUP) {
                collectPaletteOrder(groupsById.get(new ParameterGroupId(child.id())), groupsById, visited, order);
            }
        }
    }

    /**
     * Per-row target candidates: a morph source is offered only morph targets; a
     * non-morph source (normal or combined) is offered every non-morph parameter,
     * excluding parameters already bound to any owner of the source (other than the
     * source itself), in stable model order so the list follows the parameter palette.
     *
     * @param session the session
     * @param source the source
     * @return the target candidates
     */
    public List<BoundParameterSnapshot> targetCandidates(final Session session, final BoundParameterSnapshot source) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(source, "source");
        return compatibleCandidates(session, source);
    }

    /** Candidates sharing the source's morph parity and not bound on any owner of the source. */
    private static List<BoundParameterSnapshot> compatibleCandidates(
            final Session session, final BoundParameterSnapshot source) {
        final Set<ParameterId> boundElsewhere = boundElsewhereFor(session, source);
        return session.candidates().stream()
                .filter(candidate -> source.morph() == candidate.morph())
                .filter(candidate -> !boundElsewhere.contains(candidate.parameterId()))
                .toList();
    }

    /**
     * Infers similar target changes for untouched rows after one row changes to a new target.
     * Derives the minimal prefix/suffix string diff from the edited row's parameter name and ID,
     * then matches unreserved candidates for other rows still pointing to themselves.
     *
     * @param session the session
     * @param currentTargets the current targets
     * @param editedRowIndex the edited row index
     * @return the similar changes
     */
    public List<SimilarChange> findSimilarChanges(
            final Session session, final List<ParameterId> currentTargets, final int editedRowIndex) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(currentTargets, "currentTargets");
        final int rowCount = session.bound().size();
        if (currentTargets.size() != rowCount) {
            throw new IllegalArgumentException("currentTargets size must match bound rows");
        }
        if (editedRowIndex < 0 || editedRowIndex >= rowCount) {
            throw new IllegalArgumentException("editedRowIndex out of range");
        }

        final BoundParameterSnapshot editedSource = session.bound().get(editedRowIndex);
        final ParameterId editedTargetId = currentTargets.get(editedRowIndex);
        if (editedTargetId == null || editedTargetId.equals(editedSource.parameterId())) {
            return List.of();
        }
        final BoundParameterSnapshot editedTarget = session.candidates().stream()
                .filter(candidate -> candidate.parameterId().equals(editedTargetId))
                .findFirst()
                .orElse(null);
        if (editedTarget == null) {
            return List.of();
        }

        final StringDiff nameDiff = StringDiff.infer(editedSource.name(), editedTarget.name());
        final StringDiff idDiff = StringDiff.infer(
                editedSource.parameterId().value(), editedTarget.parameterId().value());
        final ParameterSymmetryMatcher.Direction symmetryDirection = ParameterSymmetryMatcher.inferDirection(
                        editedSource, editedTarget)
                .orElse(null);
        if (nameDiff == null && idDiff == null && symmetryDirection == null) {
            return List.of();
        }

        final Set<ParameterId> reserved = new java.util.HashSet<>();
        for (int index = 0; index < rowCount; index++) {
            final ParameterId targetId = currentTargets.get(index);
            if (targetId != null && !targetId.equals(session.bound().get(index).parameterId())) {
                reserved.add(targetId);
            }
        }

        final boolean preserveTrailingDigits = trailingDigits(
                        editedSource.parameterId().value())
                .equals(trailingDigits(editedTarget.parameterId().value()));
        final List<SimilarChange> suggestions = new ArrayList<>();
        for (int index = 0; index < rowCount; index++) {
            if (index == editedRowIndex) {
                continue;
            }
            final BoundParameterSnapshot source = session.bound().get(index);
            final ParameterId current = currentTargets.get(index);
            if (current != null && !current.equals(source.parameterId())) {
                continue;
            }
            BoundParameterSnapshot matched = null;
            if (belongsToSameSeries(editedSource, source)) {
                matched = matchSimilarCandidate(session, source, nameDiff, idDiff, preserveTrailingDigits, reserved);
            }
            if (matched == null && symmetryDirection != null) {
                final List<BoundParameterSnapshot> available = unreservedCandidates(session, source, reserved);
                matched = ParameterSymmetryMatcher.findUniqueMirrorCandidate(source, available, symmetryDirection)
                        .orElse(null);
            }
            if (matched != null) {
                suggestions.add(new SimilarChange(index, source, matched));
                reserved.add(matched.parameterId());
            }
        }
        return List.copyOf(suggestions);
    }

    /**
     * Infers symmetrical L/R target replacements for untouched bound rows with a unique mirror candidate.
     *
     * @param session the session
     * @param currentTargets the current target selection per bound row
     * @return the inferred mirror changes in row order
     */
    public List<SimilarChange> findMirrorChanges(final Session session, final List<ParameterId> currentTargets) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(currentTargets, "currentTargets");
        return ParameterSymmetryMatcher.findMirrorChanges(
                session, currentTargets, (source, reserved) -> unreservedCandidates(session, source, reserved));
    }

    private static List<BoundParameterSnapshot> unreservedCandidates(
            final Session session, final BoundParameterSnapshot source, final Set<ParameterId> reserved) {
        return compatibleCandidates(session, source).stream()
                .filter(candidate -> !candidate.parameterId().equals(source.parameterId()))
                .filter(candidate -> !reserved.contains(candidate.parameterId()))
                .toList();
    }

    private BoundParameterSnapshot matchSimilarCandidate(
            final Session session,
            final BoundParameterSnapshot source,
            final StringDiff nameDiff,
            final StringDiff idDiff,
            final boolean preserveTrailingDigits,
            final Set<ParameterId> reserved) {
        // Preserve model parameter order for deterministic pairing.
        final List<BoundParameterSnapshot> available = compatibleCandidates(session, source).stream()
                .filter(candidate -> !candidate.parameterId().equals(source.parameterId()))
                .filter(candidate -> !reserved.contains(candidate.parameterId()))
                .toList();
        if (available.isEmpty()) {
            return null;
        }

        final String expectedName = nameDiff == null ? null : nameDiff.apply(source.name());
        final String expectedId =
                idDiff == null ? null : idDiff.apply(source.parameterId().value());
        if (expectedName == null && expectedId == null) {
            return null;
        }

        if (expectedName != null && expectedId != null) {
            for (final BoundParameterSnapshot candidate : available) {
                if (expectedName.equals(candidate.name())
                        && expectedId.equals(candidate.parameterId().value())) {
                    return candidate;
                }
            }
        }
        if (expectedId != null) {
            for (final BoundParameterSnapshot candidate : available) {
                if (expectedId.equals(candidate.parameterId().value())) {
                    return candidate;
                }
            }
        }
        if (expectedName != null) {
            final String sourceTrailingDigits =
                    trailingDigits(source.parameterId().value());
            if (hasMismatchedTrailingIndex(source.parameterId().value(), expectedId)) {
                return null;
            }
            for (final BoundParameterSnapshot candidate : available) {
                if (!expectedName.equals(candidate.name())) {
                    continue;
                }
                if (preserveTrailingDigits
                        && !sourceTrailingDigits.equals(
                                trailingDigits(candidate.parameterId().value()))) {
                    continue;
                }
                return candidate;
            }
        }
        return null;
    }

    /** Returns true when two bound parameters share the same digit-stripped name or ID series. */
    private static boolean belongsToSameSeries(
            final BoundParameterSnapshot editedSource, final BoundParameterSnapshot candidateSource) {
        final String editedNameStem = stripDigits(editedSource.name());
        final String candidateNameStem = stripDigits(candidateSource.name());
        if (!editedNameStem.isEmpty() && editedNameStem.equals(candidateNameStem)) {
            return true;
        }
        final String editedIdStem = stripDigits(editedSource.parameterId().value());
        final String candidateIdStem = stripDigits(candidateSource.parameterId().value());
        return !editedIdStem.isEmpty() && editedIdStem.equals(candidateIdStem);
    }

    private static String stripDigits(final String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        final StringBuilder builder = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            final char current = value.charAt(index);
            if (!Character.isDigit(current)) {
                builder.append(current);
            }
        }
        return builder.toString().trim();
    }

    private static boolean hasMismatchedTrailingIndex(final String sourceId, final String expectedId) {
        if (expectedId == null) {
            return false;
        }
        return !trailingDigits(sourceId).equals(trailingDigits(expectedId));
    }

    private static String trailingDigits(final String value) {
        int index = value.length();
        while (index > 0 && Character.isDigit(value.charAt(index - 1))) {
            index--;
        }
        return value.substring(index);
    }

    /** Minimal common-prefix/suffix replacement rule inferred from one source/target string pair. */
    private record StringDiff(String from, String to, int prefixLength, int suffixLength) {
        static StringDiff infer(final String source, final String target) {
            if (source == null || target == null || source.isEmpty() || target.isEmpty() || source.equals(target)) {
                return null;
            }
            final int minLength = Math.min(source.length(), target.length());
            int prefix = 0;
            while (prefix < minLength && source.charAt(prefix) == target.charAt(prefix)) {
                prefix++;
            }
            int suffix = 0;
            while (suffix < minLength - prefix
                    && source.charAt(source.length() - 1 - suffix) == target.charAt(target.length() - 1 - suffix)) {
                suffix++;
            }
            final String from = source.substring(prefix, source.length() - suffix);
            final String to = target.substring(prefix, target.length() - suffix);
            if (from.isEmpty() && prefix > 0 && suffix > 0) {
                return null;
            }
            return new StringDiff(from, to, prefix, suffix);
        }

        String apply(final String input) {
            if (input == null || input.isEmpty()) {
                return null;
            }
            if (!from.isEmpty()) {
                if (!input.contains(from)) {
                    return null;
                }
                final String replaced = input.replace(from, to);
                return replaced.equals(input) ? null : replaced;
            }
            if (prefixLength == 0 && suffixLength > 0) {
                return to + input;
            }
            if (suffixLength == 0 && prefixLength > 0) {
                return input + to;
            }
            return null;
        }
    }

    /**
     * Returns parameters already bound on any owner that also owns {@code source},
     * excluding {@code source} itself. Falls back to all other bound parameters when
     * the session has no explicit owner map.
     */
    private static Set<ParameterId> boundElsewhereFor(final Session session, final BoundParameterSnapshot source) {
        if (session.ownersByParameter().isEmpty()) {
            return session.bound().stream()
                    .map(BoundParameterSnapshot::parameterId)
                    .filter(id -> !id.equals(source.parameterId()))
                    .collect(Collectors.toSet());
        }
        final Set<ParameterBindingTarget> sourceOwners = Set.copyOf(session.ownersFor(source.parameterId()));
        final Set<ParameterId> boundElsewhere = new HashSet<>();
        session.ownersByParameter().forEach((parameterId, targets) -> {
            if (!parameterId.equals(source.parameterId()) && !Collections.disjoint(sourceOwners, targets)) {
                boundElsewhere.add(parameterId);
            }
        });
        return boundElsewhere;
    }

    /**
     * Applies each non-no-op row as one atomic transfer on the owner. Rows whose target equals the
     * source are skipped unless inversion is requested; inverted self-target rows reverse only that
     * binding in place. BLEND_SHAPE rows
     * transfer every source Morph Target point in one whole-binding operation, while KEYFORM_GRID
     * rows run the existing keyform batch transfer with the requested inversion. Duplicate
     * non-no-op destinations fail closed before any row is edited. A failing row increments
     * {@code failed} and execution continues.
     *
     * @param model the model
     * @param owner the owner
     * @param rows the rows
     * @return the apply
     */
    public BatchTransferOutcome apply(
            final CubismModel model, final ParameterBindingTarget owner, final List<BatchTransferRow> rows) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(rows, "rows");
        final List<BatchTransferRow> activeRows = activeRows(rows);
        if (!hasUniqueDestinations(activeRows)) {
            logDuplicateDestinations(activeRows);
            return BatchTransferOutcome.of(0, activeRows.size());
        }

        int applied = 0;
        int failed = 0;
        for (final BatchTransferRow row : activeRows) {
            if (applyRow(model, owner, row)) {
                applied++;
            } else {
                failed++;
            }
        }
        return BatchTransferOutcome.of(applied, failed);
    }

    /**
     * Applies each non-no-op row to the subset of selected owners that hold that row's source
     * binding. Duplicate destinations on any shared owner fail closed before any row is edited.
     *
     * @param model the model
     * @param session the session
     * @param rows the rows
     * @return the apply
     */
    public BatchTransferOutcome apply(
            final CubismModel model, final Session session, final List<BatchTransferRow> rows) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(rows, "rows");
        final List<BatchTransferRow> activeRows = activeRows(rows);
        if (!hasUniqueDestinations(session, activeRows)) {
            logDuplicateDestinations(activeRows);
            return BatchTransferOutcome.of(0, activeRows.size());
        }

        int applied = 0;
        int failed = 0;
        for (final BatchTransferRow row : activeRows) {
            final List<ParameterBindingTarget> rowOwners =
                    session.ownersFor(row.snapshot().parameterId());
            if (rowOwners.isEmpty()) {
                logApplyFailed(row, new IllegalStateException(MISSING_OWNERS_MESSAGE));
                failed++;
            } else if (applyRow(model, rowOwners, row)) {
                applied++;
            } else {
                failed++;
            }
        }
        return BatchTransferOutcome.of(applied, failed);
    }

    /**
     * Returns only rows that change target parameter or request inversion.
     *
     * @param rows the rows
     * @return the active rows
     */
    public List<BatchTransferRow> activeRows(final List<BatchTransferRow> rows) {
        Objects.requireNonNull(rows, "rows");
        return rows.stream()
                .filter(row -> row.invert() || !row.snapshot().parameterId().equals(row.target()))
                .toList();
    }

    /**
     * Returns true when every active row targets a distinct destination parameter.
     *
     * @param activeRows the active rows
     * @return {@code true} if has unique destinations
     */
    public boolean hasUniqueDestinations(final List<BatchTransferRow> activeRows) {
        Objects.requireNonNull(activeRows, "activeRows");
        final Set<ParameterId> destinations = new HashSet<>();
        return activeRows.stream().map(BatchTransferRow::target).allMatch(destinations::add);
    }

    /**
     * Returns true when no single owner receives two active rows targeting the same destination
     * parameter. Falls back to global destination uniqueness for implicit single-owner sessions.
     *
     * @param session the session
     * @param activeRows the active rows
     * @return {@code true} if has unique destinations
     */
    public boolean hasUniqueDestinations(final Session session, final List<BatchTransferRow> activeRows) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(activeRows, "activeRows");
        if (session.ownersByParameter().isEmpty()) {
            return hasUniqueDestinations(activeRows);
        }
        final Map<ParameterBindingTarget, Set<ParameterId>> destinationsByOwner = new HashMap<>();
        for (final BatchTransferRow row : activeRows) {
            final List<ParameterBindingTarget> rowOwners =
                    session.ownersFor(row.snapshot().parameterId());
            for (final ParameterBindingTarget owner : rowOwners) {
                if (!destinationsByOwner
                        .computeIfAbsent(owner, ignored -> new HashSet<>())
                        .add(row.target())) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Applies one active row to a single owner and logs failures without throwing.
     *
     * @param model the model
     * @param owner the owner
     * @param row the row
     * @return {@code true} if apply row succeeds
     */
    public boolean applyRow(final CubismModel model, final ParameterBindingTarget owner, final BatchTransferRow row) {
        Objects.requireNonNull(owner, "owner");
        return applyRow(model, List.of(owner), row);
    }

    /**
     * Applies one active row to all specified owners and logs failures without throwing.
     *
     * @param model the model
     * @param owners the owners
     * @param row the row
     * @return {@code true} if apply row succeeds
     */
    public boolean applyRow(
            final CubismModel model, final List<ParameterBindingTarget> owners, final BatchTransferRow row) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(owners, "owners");
        Objects.requireNonNull(row, "row");
        if (owners.isEmpty()) {
            logApplyFailed(row, new IllegalStateException(MISSING_OWNERS_MESSAGE));
            return false;
        }
        try {
            if (row.snapshot().family() == ParameterBindingFamily.BLEND_SHAPE) {
                morphTransfer(model, owners, row);
            } else {
                transferKeyform(model, owners, row);
            }
            return true;
        } catch (RuntimeException failure) {
            logApplyFailed(row, failure);
            return false;
        }
    }

    /**
     * Logs a fail-closed duplicate-destination rejection for every active row.
     *
     * @param activeRows the active rows
     */
    public void logDuplicateDestinations(final List<BatchTransferRow> activeRows) {
        final IllegalStateException failure = new IllegalStateException(DUPLICATE_DESTINATION_MESSAGE);
        activeRows.forEach(row -> logApplyFailed(row, failure));
    }

    /**
     * Transfers one KEYFORM_GRID row through the runtime's atomic clamped operation.
     * Diagnostic logging reuses the cached binding points to avoid rescanning the model.
     */
    private void transferKeyform(
            final CubismModel model, final List<ParameterBindingTarget> owners, final BatchTransferRow row) {
        final ParameterId from = row.snapshot().parameterId();
        final ParameterId to = row.target();
        final Parameter targetParameter = model.parameters().find(to);
        if (logger != null) {
            final float minimum = targetParameter.getMinimumValue();
            final float maximum = targetParameter.getMaximumValue();
            final ParameterBinding cachedBinding = row.snapshot().binding();
            final List<ParameterBindingPoint> points = cachedBinding != null ? cachedBinding.points() : List.of();
            final ArrayList<Float> before = new ArrayList<>(points.size());
            final ArrayList<Float> after = new ArrayList<>(points.size());
            final ArrayList<Float> clampedFrom = new ArrayList<>();
            for (ParameterBindingPoint point : points) {
                // + 0.0F normalizes -0.0F back to +0.0F (negating 0 stays 0).
                final boolean selfInversion = from.equals(to);
                final float requested = selfInversion
                        ? minimum + maximum - point.value() + 0.0F
                        : row.invert() ? -point.value() + 0.0F : point.value();
                final float mapped = selfInversion ? requested : clamp(requested, minimum, maximum);
                before.add(point.value());
                after.add(mapped);
                if (Float.compare(mapped, requested) != 0) clampedFrom.add(requested);
            }
            logApply(row, owners.size(), minimum, maximum, before, after, clampedFrom);
        }
        model.parameterBindingBatch()
                .transferClamped(new ParameterBindingTransferPlan(from, to, List.copyOf(owners), row.invert()));
    }

    private void logApply(
            final BatchTransferRow row,
            final int ownerCount,
            final float minimum,
            final float maximum,
            final List<Float> before,
            final List<Float> after,
            final List<Float> clampedFrom) {
        if (logger == null) return;
        logger.info("PBT_APPLY from=" + row.snapshot().parameterId().value()
                + " to=" + row.target().value()
                + " owners=" + ownerCount
                + " range=[" + minimum + "," + maximum + "]"
                + " inverted=" + row.invert()
                + " before=" + before
                + " after=" + after
                + " clampedFrom=" + clampedFrom);
    }

    private void logApplyFailed(final BatchTransferRow row, final RuntimeException failure) {
        if (logger == null) return;
        logger.error(
                "PBT_APPLY_FAILED from=" + row.snapshot().parameterId().value()
                        + " to=" + row.target().value()
                        + " family=" + row.snapshot().family()
                        + " inverted=" + row.invert(),
                failure);
    }

    /**
     * Transfers one BLEND_SHAPE row through the runtime's whole-binding atomic operation.
     * The runtime preflights every Morph Target point, maps it independently, and commits the
     * row in one Editor edit/Undo unit. Deformers have no Morph Targets and fail closed.
     */
    private static void morphTransfer(
            final CubismModel model, final List<ParameterBindingTarget> owners, final BatchTransferRow row) {
        model.parameterBindingBatch()
                .transferMorphClamped(new ParameterBindingTransferPlan(
                        row.snapshot().parameterId(), row.target(), List.copyOf(owners), row.invert()));
    }

    private static float clamp(final float value, final float minimum, final float maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static Map<ArtMeshId, Drawable> indexDrawablesIfNeeded(
            final CubismModel model, final List<ParameterBindingTarget> owners) {
        final boolean hasArtMesh =
                owners.stream().anyMatch(owner -> owner.type() == ParameterBindingTargetType.ART_MESH);
        if (!hasArtMesh) {
            return Map.of();
        }
        try {
            final List<Drawable> drawables = model.drawables().all();
            final Map<ArtMeshId, Drawable> index = new HashMap<>(drawables.size());
            for (final Drawable drawable : drawables) {
                index.putIfAbsent(drawable.id(), drawable);
            }
            return index;
        } catch (RuntimeException unavailable) {
            return Map.of();
        }
    }

    private static Map<DeformerId, Deformer> indexDeformersIfNeeded(
            final CubismModel model, final List<ParameterBindingTarget> owners) {
        final boolean hasDeformer = owners.stream()
                .anyMatch(owner -> owner.type() == ParameterBindingTargetType.WARP_DEFORMER
                        || owner.type() == ParameterBindingTargetType.ROTATION_DEFORMER);
        if (!hasDeformer) {
            return Map.of();
        }
        try {
            final List<Deformer> deformers = model.deformers().all();
            final Map<DeformerId, Deformer> index = new HashMap<>(deformers.size());
            for (final Deformer deformer : deformers) {
                index.putIfAbsent(deformer.id(), deformer);
            }
            return index;
        } catch (RuntimeException unavailable) {
            return Map.of();
        }
    }

    private static String ownerLabelFor(
            final ParameterBindingTarget owner,
            final Map<ArtMeshId, Drawable> drawablesById,
            final Map<DeformerId, Deformer> deformersById) {
        try {
            final String name =
                    switch (owner.type()) {
                        case ART_MESH -> {
                            final Drawable drawable = drawablesById.get(new ArtMeshId(owner.id()));
                            yield drawable == null ? null : drawable.name();
                        }
                        case WARP_DEFORMER, ROTATION_DEFORMER -> {
                            final Deformer deformer = deformersById.get(new DeformerId(owner.id()));
                            yield deformer == null ? null : deformer.name();
                        }
                        default -> null;
                    };
            if (name != null && !name.isBlank() && !name.equals(owner.id())) {
                return name + "(" + owner.id() + ")";
            }
        } catch (RuntimeException unavailable) {
            // Name projection unavailable on this backend: fall back to owner ID.
        }
        return owner.id();
    }

    private static List<ParameterBinding> bindingsFor(
            final ParameterBindingTarget owner,
            final Map<ArtMeshId, Drawable> drawablesById,
            final Map<DeformerId, Deformer> deformersById) {
        try {
            return switch (owner.type()) {
                case ART_MESH -> {
                    final Drawable drawable = drawablesById.get(new ArtMeshId(owner.id()));
                    yield drawable == null ? List.of() : drawable.getParameterBindings();
                }
                case WARP_DEFORMER, ROTATION_DEFORMER -> {
                    final Deformer deformer = deformersById.get(new DeformerId(owner.id()));
                    yield deformer == null ? List.of() : deformer.getParameterBindings();
                }
                default -> List.of();
            };
        } catch (RuntimeException unavailable) {
            // Object vanished or the backend lacks the projection: treat as unbound.
            return List.of();
        }
    }
}
