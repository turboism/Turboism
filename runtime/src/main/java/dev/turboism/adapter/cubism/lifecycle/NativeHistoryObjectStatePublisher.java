package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes post-commit {@code On} and {@code After} object-state observation events derived from
 * decoded native history entries.
 *
 * <p>Synchronous {@code Before} transforms remain strictly scoped to SDK write calls; native UI
 * edits only produce post-commit {@code On} (when before and after differ) and {@code After}
 * notifications using detached, read-only object snapshots.</p>
 */
public final class NativeHistoryObjectStatePublisher {

    private static final int MAX_GROUP_DEPTH = 8;
    private static final String BOOL_TRUE_TOKEN = HistoryVocabulary.encodeBoolean(true);
    private static final String BOOL_FALSE_TOKEN = HistoryVocabulary.encodeBoolean(false);

    private final DrawableLifecycleCoordinator drawables;
    private final DeformerLifecycleCoordinator deformers;
    private final PartLifecycleCoordinator parts;

    /**
     * Creates a publisher targeting the session's drawable, deformer, and part coordinators.
     *
     * @param drawables the drawable lifecycle coordinator
     * @param deformers the deformer lifecycle coordinator
     * @param parts     the part lifecycle coordinator
     */
    public NativeHistoryObjectStatePublisher(
            final DrawableLifecycleCoordinator drawables,
            final DeformerLifecycleCoordinator deformers,
            final PartLifecycleCoordinator parts) {
        this.drawables = Objects.requireNonNull(drawables, "drawables");
        this.deformers = Objects.requireNonNull(deformers, "deformers");
        this.parts = Objects.requireNonNull(parts, "parts");
    }

    /**
     * Publishes any supported post-commit object-state events proven by one decoded history detail.
     *
     * @param detail the decoded native history detail, ignored when {@code null}
     */
    public void publish(final HistoryEntryDetail detail) {
        if (detail == null) return;
        publishRecursive(detail, 0);
    }

    private void publishRecursive(final HistoryEntryDetail detail, final int depth) {
        if (depth > MAX_GROUP_DEPTH) return;
        if (detail.group().isPresent()) {
            final HistoryGroup group = detail.group().orElseThrow();
            for (final HistoryEntryDetail child : group.children()) {
                publishRecursive(child, depth + 1);
            }
            return;
        }
        if (detail.targets().size() != 1 || detail.changes().isEmpty()) {
            return;
        }
        final HistoryTarget target = detail.targets().get(0);
        final Optional<String> idOpt = target.id();
        if (idOpt.isEmpty() || idOpt.orElseThrow().isBlank()) {
            return;
        }
        final String targetId = idOpt.orElseThrow();
        final String displayName = target.displayName().orElse(targetId);
        for (final HistoryChange change : detail.changes()) {
            if (change.operation() != HistoryChange.Operation.SET
                    || change.relation().isPresent()
                    || change.property().isEmpty()) {
                continue;
            }
            final String property = change.property().orElseThrow();
            switch (target.type()) {
                case "ART_MESH" -> publishDrawable(targetId, property, change);
                case "WARP_DEFORMER" -> publishDeformer(targetId, property, change, false);
                case "ROTATION_DEFORMER" -> publishDeformer(targetId, property, change, true);
                case "PART" -> publishPart(targetId, displayName, property, change);
                default -> {}
            }
        }
    }

    private void publishDrawable(final String id, final String property, final HistoryChange change) {
        switch (property) {
            case "opacity" -> {
                final Float before = parseFiniteFloat(change.before());
                final Float after = parseFiniteFloat(change.after());
                if (before != null && after != null) {
                    drawables.publishObservedOpacity(
                            DetachedDrawable.observed(new ArtMeshId(id), after), before, after);
                }
            }
            case "visible" -> {
                final Boolean before = parseBoolean(change.before());
                final Boolean after = parseBoolean(change.after());
                if (before != null && after != null) {
                    drawables.publishObservedVisible(
                            DetachedDrawable.observed(new ArtMeshId(id), Float.NaN), before, after);
                }
            }
            case "locked" -> {
                final Boolean before = parseBoolean(change.before());
                final Boolean after = parseBoolean(change.after());
                if (before != null && after != null) {
                    drawables.publishObservedLocked(
                            DetachedDrawable.observed(new ArtMeshId(id), Float.NaN), before, after);
                }
            }
            default -> {}
        }
    }

    private void publishDeformer(
            final String id, final String property, final HistoryChange change, final boolean rotation) {
        switch (property) {
            case "opacity" -> {
                final Float before = parseFiniteFloat(change.before());
                final Float after = parseFiniteFloat(change.after());
                if (before != null && after != null) {
                    deformers.publishObservedOpacity(
                            DetachedDeformer.observed(new DeformerId(id), after), before, after);
                }
            }
            case "visible" -> {
                final Boolean before = parseBoolean(change.before());
                final Boolean after = parseBoolean(change.after());
                if (before != null && after != null) {
                    deformers.publishObservedVisible(
                            DetachedDeformer.observed(new DeformerId(id), Float.NaN), before, after);
                }
            }
            case "locked" -> {
                final Boolean before = parseBoolean(change.before());
                final Boolean after = parseBoolean(change.after());
                if (before != null && after != null) {
                    deformers.publishObservedLocked(
                            DetachedDeformer.observed(new DeformerId(id), Float.NaN), before, after);
                }
            }
            case "angle" -> {
                if (!rotation) return;
                final Float before = parseFiniteFloat(change.before());
                final Float after = parseFiniteFloat(change.after());
                if (before != null && after != null) {
                    deformers.publishObservedBaseAngle(
                            DetachedRotationDeformer.observed(new DeformerId(id), after), before, after);
                }
            }
            default -> {}
        }
    }

    private void publishPart(
            final String id, final String displayName, final String property, final HistoryChange change) {
        switch (property) {
            case "opacity" -> {
                final Float before = parseFiniteFloat(change.before());
                final Float after = parseFiniteFloat(change.after());
                if (before != null && after != null) {
                    parts.publishObservedOpacity(
                            DetachedPart.observed(new PartId(id), displayName, after), before, after);
                }
            }
            case "name" -> {
                if (change.before().isPresent() && change.after().isPresent()) {
                    final String before = change.before().orElseThrow();
                    final String after = change.after().orElseThrow();
                    if (!after.isBlank()) {
                        parts.publishObservedName(
                                DetachedPart.observed(new PartId(id), after, Float.NaN), before, after);
                    }
                }
            }
            case "visible" -> {
                final Boolean before = parseBoolean(change.before());
                final Boolean after = parseBoolean(change.after());
                if (before != null && after != null) {
                    parts.publishObservedVisible(
                            DetachedPart.observedVisible(new PartId(id), displayName, after), before, after);
                }
            }
            case "locked" -> {
                final Boolean before = parseBoolean(change.before());
                final Boolean after = parseBoolean(change.after());
                if (before != null && after != null) {
                    parts.publishObservedLocked(
                            DetachedPart.observedLocked(new PartId(id), displayName, after), before, after);
                }
            }
            default -> {}
        }
    }

    private static Float parseFiniteFloat(final Optional<String> value) {
        if (value.isEmpty()) return null;
        try {
            final float parsed = Float.parseFloat(value.orElseThrow().strip());
            return Float.isFinite(parsed) ? parsed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static Boolean parseBoolean(final Optional<String> value) {
        if (value.isEmpty()) return null;
        final String text = value.orElseThrow().strip();
        if (BOOL_TRUE_TOKEN.equals(text) || "true".equalsIgnoreCase(text)) return Boolean.TRUE;
        if (BOOL_FALSE_TOKEN.equals(text) || "false".equalsIgnoreCase(text)) return Boolean.FALSE;
        return null;
    }
}
