package dev.turboism.plugin.parameterbatchtransfer.service;

import dev.turboism.plugin.parameterbatchtransfer.domain.BatchTransferOutcome;
import dev.turboism.plugin.parameterbatchtransfer.domain.BatchTransferRow;
import dev.turboism.plugin.parameterbatchtransfer.domain.BoundParameterSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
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

    private final PluginLogger logger;

    /** Creates the service without diagnostic logging (headless tests). */
    public ParameterBatchTransferService() {
        this(null);
    }

    /** Creates the service with an optional diagnostic logger (nullable). */
    public ParameterBatchTransferService(final PluginLogger logger) {
        this.logger = logger;
    }

    /** Bound parameter snapshots of one owner plus the model-wide candidate list. */
    public record Session(List<BoundParameterSnapshot> bound, List<BoundParameterSnapshot> candidates) {
        public Session {
            bound = List.copyOf(Objects.requireNonNull(bound, "bound"));
            candidates = List.copyOf(Objects.requireNonNull(candidates, "candidates"));
        }
    }

    /** One inferred similar target change for another bound row. */
    public record SimilarChange(int rowIndex, BoundParameterSnapshot source, BoundParameterSnapshot target) {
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
     */
    public Session sessionFor(final CubismModel model, final ParameterBindingTarget owner) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(owner, "owner");
        final List<BoundParameterSnapshot> bound = bindingsFor(model, owner).stream()
                .map(binding -> BoundParameterSnapshot.of(parameterFor(model, binding.parameterId()), binding))
                .toList();
        final List<BoundParameterSnapshot> candidates = model.parameters().all().stream()
                .map(parameter -> BoundParameterSnapshot.of(parameter, null))
                .toList();
        return new Session(bound, candidates);
    }

    /**
     * Per-row target candidates: a morph source is offered only morph targets; a
     * non-morph source (normal or combined) is offered every non-morph parameter,
     * excluding parameters already bound to the owner (other than the source
     * itself), sorted by lowercase label.
     */
    public List<BoundParameterSnapshot> targetCandidates(final Session session, final BoundParameterSnapshot source) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(source, "source");
        final Set<ParameterId> boundElsewhere = session.bound().stream()
                .map(BoundParameterSnapshot::parameterId)
                .filter(id -> !id.equals(source.parameterId()))
                .collect(Collectors.toSet());
        return session.candidates().stream()
                .filter(candidate -> source.morph() == candidate.morph())
                .filter(candidate -> !boundElsewhere.contains(candidate.parameterId()))
                .sorted(Comparator.comparing(candidate -> candidate.label().toLowerCase(Locale.ROOT)))
                .toList();
    }

    /**
     * Infers similar target changes for untouched rows after one row changes to a new target.
     * Derives the minimal prefix/suffix string diff from the edited row's parameter name and ID,
     * then matches unreserved candidates for other rows still pointing to themselves.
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
        if (nameDiff == null && idDiff == null) {
            return List.of();
        }

        final Set<ParameterId> reserved = new java.util.HashSet<>();
        for (int index = 0; index < rowCount; index++) {
            final ParameterId targetId = currentTargets.get(index);
            if (targetId != null && !targetId.equals(session.bound().get(index).parameterId())) {
                reserved.add(targetId);
            }
        }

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
            final BoundParameterSnapshot matched = matchSimilarCandidate(session, source, nameDiff, idDiff, reserved);
            if (matched != null) {
                suggestions.add(new SimilarChange(index, source, matched));
                reserved.add(matched.parameterId());
            }
        }
        return List.copyOf(suggestions);
    }

    private BoundParameterSnapshot matchSimilarCandidate(
            final Session session,
            final BoundParameterSnapshot source,
            final StringDiff nameDiff,
            final StringDiff idDiff,
            final Set<ParameterId> reserved) {
        final Set<ParameterId> boundElsewhere = session.bound().stream()
                .map(BoundParameterSnapshot::parameterId)
                .filter(id -> !id.equals(source.parameterId()))
                .collect(Collectors.toSet());
        // Preserve model parameter order instead of alphabetical label order for deterministic pairing.
        final List<BoundParameterSnapshot> available = session.candidates().stream()
                .filter(candidate -> source.morph() == candidate.morph())
                .filter(candidate -> !boundElsewhere.contains(candidate.parameterId()))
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
            final long totalSameName = session.candidates().stream()
                    .filter(candidate -> source.morph() == candidate.morph())
                    .filter(candidate -> expectedName.equals(candidate.name()))
                    .count();
            if (totalSameName > 1
                    && hasMismatchedTrailingIndex(source.parameterId().value(), expectedId)) {
                return null;
            }
            for (final BoundParameterSnapshot candidate : available) {
                if (expectedName.equals(candidate.name())) {
                    return candidate;
                }
            }
        }
        return null;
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
     * Applies each non-no-op row as one atomic transfer on the owner. Rows whose target equals the
     * source are skipped unless inversion is requested; inverted self-target rows reverse only that
     * binding in place. BLEND_SHAPE rows
     * transfer every source Morph Target point in one whole-binding operation, while KEYFORM_GRID
     * rows run the existing keyform batch transfer with the requested inversion. Duplicate
     * non-no-op destinations fail closed before any row is edited. A failing row increments
     * {@code failed} and execution continues.
     */
    public BatchTransferOutcome apply(
            final CubismModel model, final ParameterBindingTarget owner, final List<BatchTransferRow> rows) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(rows, "rows");
        final List<BatchTransferRow> activeRows = activeRows(rows);
        if (!hasUniqueDestinations(activeRows)) {
            final IllegalStateException failure =
                    new IllegalStateException("Non-no-op destination parameters must be unique.");
            activeRows.forEach(row -> logApplyFailed(row, failure));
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

    /** Returns only rows that change target parameter or request inversion. */
    public List<BatchTransferRow> activeRows(final List<BatchTransferRow> rows) {
        Objects.requireNonNull(rows, "rows");
        return rows.stream()
                .filter(row -> row.invert() || !row.snapshot().parameterId().equals(row.target()))
                .toList();
    }

    /** Returns true when every active row targets a distinct destination parameter. */
    public boolean hasUniqueDestinations(final List<BatchTransferRow> activeRows) {
        Objects.requireNonNull(activeRows, "activeRows");
        final Set<ParameterId> destinations = new java.util.HashSet<>();
        return activeRows.stream().map(BatchTransferRow::target).allMatch(destinations::add);
    }

    /** Applies one active row and logs failures without throwing. */
    public boolean applyRow(final CubismModel model, final ParameterBindingTarget owner, final BatchTransferRow row) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(row, "row");
        try {
            if (row.snapshot().family() == ParameterBindingFamily.BLEND_SHAPE) {
                morphTransfer(model, owner, row);
            } else {
                transferKeyform(model, owner, row);
            }
            return true;
        } catch (RuntimeException failure) {
            logApplyFailed(row, failure);
            return false;
        }
    }

    /** Logs a fail-closed duplicate-destination rejection for every active row. */
    public void logDuplicateDestinations(final List<BatchTransferRow> activeRows) {
        final IllegalStateException failure =
                new IllegalStateException("Non-no-op destination parameters must be unique.");
        activeRows.forEach(row -> logApplyFailed(row, failure));
    }

    /**
     * Transfers one KEYFORM_GRID row through the runtime's atomic clamped operation.
     * Diagnostic logging reuses the cached binding points to avoid rescanning the model.
     */
    private void transferKeyform(
            final CubismModel model, final ParameterBindingTarget owner, final BatchTransferRow row) {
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
            logApply(row, minimum, maximum, before, after, clampedFrom);
        }
        model.parameterBindingBatch()
                .transferClamped(new ParameterBindingTransferPlan(from, to, List.of(owner), row.invert()));
    }

    private void logApply(
            final BatchTransferRow row,
            final float minimum,
            final float maximum,
            final List<Float> before,
            final List<Float> after,
            final List<Float> clampedFrom) {
        if (logger == null) return;
        logger.info("PBT_APPLY from=" + row.snapshot().parameterId().value()
                + " to=" + row.target().value()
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
            final CubismModel model, final ParameterBindingTarget owner, final BatchTransferRow row) {
        model.parameterBindingBatch()
                .transferMorphClamped(new ParameterBindingTransferPlan(
                        row.snapshot().parameterId(), row.target(), List.of(owner), row.invert()));
    }

    private static float clamp(final float value, final float minimum, final float maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static List<ParameterBinding> bindingsFor(final CubismModel model, final ParameterBindingTarget owner) {
        try {
            return switch (owner.type()) {
                case ART_MESH ->
                    model.drawables().find(new ArtMeshId(owner.id())).getParameterBindings();
                case WARP_DEFORMER, ROTATION_DEFORMER -> {
                    final Deformer deformer = model.deformers().all().stream()
                            .filter(value -> value.id().equals(new DeformerId(owner.id())))
                            .findFirst()
                            .orElse(null);
                    yield deformer == null ? List.of() : deformer.getParameterBindings();
                }
                default -> List.of();
            };
        } catch (RuntimeException unavailable) {
            // Object vanished or the backend lacks the projection: treat as unbound.
            return List.of();
        }
    }

    private static Parameter parameterFor(final CubismModel model, final ParameterId parameterId) {
        return model.parameters().all().stream()
                .filter(parameter -> parameter.id().equals(parameterId))
                .findFirst()
                .orElse(null);
    }
}
