package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.modeling.AliasLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ArtPathLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.GlueLifecycleEvent;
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

    /** Callback sink for post-hoc ArtPath lifecycle observations. */
    @FunctionalInterface
    public interface ArtPathPostHocPublisher {
        /**
         * Publishes post-hoc ArtPath {@code On} and {@code After} observations.
         *
         * @param operation     decoded ArtPath operation
         * @param artPathId     target ArtPath identifier when available
         * @param brushGuid     target brush preset GUID when available
         * @param resultSummary optional summary text
         */
        void publish(
                ArtPathLifecycleEvent.Operation operation,
                Optional<ArtPathId> artPathId,
                Optional<String> brushGuid,
                Optional<String> resultSummary);
    }

    /** Callback sink for post-hoc Alias lifecycle observations. */
    @FunctionalInterface
    public interface AliasPostHocPublisher {
        /**
         * Publishes post-hoc Alias {@code On} and {@code After} observations.
         *
         * @param operation     decoded Alias operation
         * @param aliasId       target Alias identifier when available
         * @param resultSummary optional summary text
         */
        void publish(
                AliasLifecycleEvent.Operation operation, Optional<AliasId> aliasId, Optional<String> resultSummary);
    }

    /** Callback sink for post-hoc Glue lifecycle observations. */
    @FunctionalInterface
    public interface GluePostHocPublisher {
        /**
         * Publishes post-hoc Glue {@code On} and {@code After} observations.
         *
         * @param operation     decoded Glue operation
         * @param glueId        target Glue identifier when available
         * @param resultSummary optional summary text
         */
        void publish(GlueLifecycleEvent.Operation operation, Optional<GlueId> glueId, Optional<String> resultSummary);
    }

    private static final int MAX_GROUP_DEPTH = 8;
    private static final String BOOL_TRUE_TOKEN = HistoryVocabulary.encodeBoolean(true);
    private static final String BOOL_FALSE_TOKEN = HistoryVocabulary.encodeBoolean(false);

    private final DrawableLifecycleCoordinator drawables;
    private final DeformerLifecycleCoordinator deformers;
    private final PartLifecycleCoordinator parts;
    private final ArtPathPostHocPublisher artPathEvents;
    private final AliasPostHocPublisher aliasEvents;
    private final GluePostHocPublisher glueEvents;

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
        this(drawables, deformers, parts, null, null, null);
    }

    /**
     * Creates a publisher targeting the session's drawable, deformer, part, ArtPath, Alias, and Glue
     * lifecycle coordinators.
     *
     * @param drawables the drawable lifecycle coordinator
     * @param deformers the deformer lifecycle coordinator
     * @param parts the part lifecycle coordinator
     * @param artPathEvents optional post-hoc ArtPath lifecycle event sink
     * @param aliasEvents optional post-hoc Alias lifecycle event sink
     * @param glueEvents optional post-hoc Glue lifecycle event sink
     */
    public NativeHistoryObjectStatePublisher(
            final DrawableLifecycleCoordinator drawables,
            final DeformerLifecycleCoordinator deformers,
            final PartLifecycleCoordinator parts,
            final ArtPathPostHocPublisher artPathEvents,
            final AliasPostHocPublisher aliasEvents,
            final GluePostHocPublisher glueEvents) {
        this.drawables = Objects.requireNonNull(drawables, "drawables");
        this.deformers = Objects.requireNonNull(deformers, "deformers");
        this.parts = Objects.requireNonNull(parts, "parts");
        this.artPathEvents = artPathEvents;
        this.aliasEvents = aliasEvents;
        this.glueEvents = glueEvents;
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
            switch (target.type()) {
                case "ART_PATH_BRUSH" -> {
                    publishArtPathBrush(targetId, change);
                    continue;
                }
                case "ART_PATH_BINDING" -> {
                    publishArtPathBinding(targetId, change);
                    continue;
                }
                default -> {}
            }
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
                case "ART_PATH" -> publishArtPath(targetId, property);
                case "ALIAS" -> publishAlias(targetId, property);
                case "GLUE" -> publishGlue(targetId, property);
                default -> {}
            }
        }
    }

    private void publishArtPath(final String id, final String property) {
        if (artPathEvents == null) {
            return;
        }
        final ArtPathLifecycleEvent.Operation operation =
                switch (property) {
                    case "visible" -> ArtPathLifecycleEvent.Operation.SET_VISIBLE;
                    case "locked" -> ArtPathLifecycleEvent.Operation.SET_LOCKED;
                    case "opacity" -> ArtPathLifecycleEvent.Operation.SET_OPACITY;
                    case "drawOrder" -> ArtPathLifecycleEvent.Operation.SET_DRAW_ORDER;
                    case "controlPointPositions",
                            "controlPointWidths",
                            "controlPointOpacities",
                            "controlPointColors",
                            "controlPointCorners",
                            "translation" -> ArtPathLifecycleEvent.Operation.SET_CONTROL_POINTS;
                    case "brushGuid" -> ArtPathLifecycleEvent.Operation.SET_BRUSH_GUID;
                    case "curveType" -> ArtPathLifecycleEvent.Operation.SET_CURVE_TYPE;
                    case "closed" -> ArtPathLifecycleEvent.Operation.SET_CLOSED;
                    case "lineAlignment" -> ArtPathLifecycleEvent.Operation.SET_LINE_ALIGNMENT;
                    case "divNum" -> ArtPathLifecycleEvent.Operation.SET_DIV_NUM;
                    case "clippingMasks" -> ArtPathLifecycleEvent.Operation.SET_CLIPPING_MASK_IDS;
                    case "invertClippingMask" -> ArtPathLifecycleEvent.Operation.SET_INVERT_CLIPPING_MASK;
                    case "colorComposition" -> ArtPathLifecycleEvent.Operation.SET_COLOR_COMPOSITION;
                    case "multiplyColor" -> ArtPathLifecycleEvent.Operation.SET_MULTIPLY_COLOR;
                    case "screenColor" -> ArtPathLifecycleEvent.Operation.SET_SCREEN_COLOR;
                    case "userData" -> ArtPathLifecycleEvent.Operation.SET_USER_DATA;
                    case "keyforms", "keyformBindings" -> ArtPathLifecycleEvent.Operation.SET_ORDINARY_KEYFORM_VALUES;
                    default -> null;
                };
        if (operation != null) {
            artPathEvents.publish(operation, Optional.of(new ArtPathId(id)), Optional.empty(), Optional.empty());
        }
    }

    private void publishArtPathBrush(final String brushGuid, final HistoryChange change) {
        if (artPathEvents == null) {
            return;
        }
        final ArtPathLifecycleEvent.Operation operation =
                switch (change.operation()) {
                    case ADD -> ArtPathLifecycleEvent.Operation.CREATE_BRUSH;
                    case REMOVE -> ArtPathLifecycleEvent.Operation.REMOVE_BRUSH;
                    case SET -> ArtPathLifecycleEvent.Operation.UPDATE_BRUSH;
                    default -> null;
                };
        if (operation != null) {
            artPathEvents.publish(operation, Optional.empty(), Optional.of(brushGuid), Optional.empty());
        }
    }

    private void publishArtPathBinding(final String id, final HistoryChange change) {
        if (artPathEvents == null) {
            return;
        }
        final ArtPathLifecycleEvent.Operation operation =
                switch (change.operation()) {
                    case ADD, SET -> ArtPathLifecycleEvent.Operation.BIND_POINT_TO_ART_MESH;
                    case REMOVE -> ArtPathLifecycleEvent.Operation.UNBIND_POINT;
                    default -> null;
                };
        if (operation != null) {
            artPathEvents.publish(operation, Optional.of(new ArtPathId(id)), Optional.empty(), Optional.empty());
        }
    }

    private void publishAlias(final String id, final String property) {
        if (aliasEvents == null) {
            return;
        }
        final AliasLifecycleEvent.Operation operation =
                switch (property) {
                    case "referenceObjectGuid" -> AliasLifecycleEvent.Operation.SET_REFERENCE_OBJECT;
                    case "visible" -> AliasLifecycleEvent.Operation.SET_VISIBLE;
                    case "locked" -> AliasLifecycleEvent.Operation.SET_LOCKED;
                    case "opacity" -> AliasLifecycleEvent.Operation.SET_OPACITY;
                    case "drawOrder" -> AliasLifecycleEvent.Operation.SET_DRAW_ORDER;
                    case "useOffscreen" -> AliasLifecycleEvent.Operation.SET_USE_OFFSCREEN;
                    case "invertClippingMask" -> AliasLifecycleEvent.Operation.SET_INVERT_CLIPPING_MASK;
                    case "clippingMasks" -> AliasLifecycleEvent.Operation.SET_MASK_IDS;
                    case "colorComposition" -> AliasLifecycleEvent.Operation.SET_COLOR_COMPOSITION;
                    case "alphaComposition" -> AliasLifecycleEvent.Operation.SET_ALPHA_COMPOSITION;
                    case "multiplyColor" -> AliasLifecycleEvent.Operation.SET_MULTIPLY_COLOR;
                    case "screenColor" -> AliasLifecycleEvent.Operation.SET_SCREEN_COLOR;
                    default -> null;
                };
        if (operation != null) {
            aliasEvents.publish(operation, Optional.of(new AliasId(id)), Optional.empty());
        }
    }

    private void publishGlue(final String id, final String property) {
        if (glueEvents == null) {
            return;
        }
        final GlueLifecycleEvent.Operation operation =
                switch (property) {
                    case "intensity" -> GlueLifecycleEvent.Operation.SET_INTENSITY;
                    case "drawableA" -> GlueLifecycleEvent.Operation.SET_DRAWABLE_A;
                    case "drawableB" -> GlueLifecycleEvent.Operation.SET_DRAWABLE_B;
                    case "bindVertexUids", "weights" -> GlueLifecycleEvent.Operation.SET_VERTEX_BINDINGS;
                    case "keyforms", "keyformBindings" -> GlueLifecycleEvent.Operation.SET_ORDINARY_KEYFORM_VALUES;
                    default -> null;
                };
        if (operation != null) {
            glueEvents.publish(operation, Optional.of(new GlueId(id)), Optional.empty());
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
