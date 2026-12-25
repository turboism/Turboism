package dev.turboism.adapter.cubism.editor;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathAuthoringReadSelectorContract;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot.Axis;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot.MorphKey;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import javax.swing.SwingUtilities;

/** Read-only decoder for stored Cubism 5.0+ ArtPath authoring snapshots. Caller must validate on the Editor thread. */
final class EditorArtPathAuthoringReadAccess {
    private static final String ALIAS_RED = "cubism.editor-model.float-color.red";
    private static final String ALIAS_GREEN = "cubism.editor-model.float-color.green";
    private static final String ALIAS_BLUE = "cubism.editor-model.float-color.blue";
    private static final String ALIAS_ALPHA = "cubism.editor-model.float-color.alpha";

    private final VerifiedMemberResolver resolver;

    EditorArtPathAuthoringReadAccess(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    ArtPathAuthoringSnapshot read(final ArtPathId id, final Object source) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("stored authoring reads require the Editor thread");
        }
        requireAuthorized();
        final String sourceGuid = guid(model("cubism.editor-model.art-mesh-source.guid", source));
        final boolean closed = Boolean.TRUE.equals(model("cubism.editor-model.art-path-source.closed", source));
        final Optional<String> brushGuid = optionalGuid(resolver.invoke(
                "cubism.editor-model.art-path-source.brush-guid", Objects.requireNonNull(source, "source")));
        final Optional<String> curveType =
                optionalEnumName(resolver.invoke("cubism.editor-model.art-path-source.line-algorithm", source));

        final Object grid = model("cubism.editor-model.parameter-controllable.keyform-grid", source);
        final var axes = new ArrayList<Axis>();
        final var axisByBinding = new IdentityHashMap<Object, Axis>();
        for (final Object binding : list(model("cubism.editor-model.keyform-grid.bindings", grid))) {
            final Object parameter = semantic("cubism.editor-history.semantic.keyform-binding.parameter", binding);
            final var keys = new ArrayList<Float>();
            for (final Object key : list(model("cubism.editor-model.keyform-binding.keys", binding))) {
                keys.add(number(key));
            }
            final Axis axis = new Axis(
                    guid(model("cubism.editor-model.keyform-binding.parameter-guid", binding)),
                    new ParameterId(text(model(
                            "cubism.editor-model.id.value",
                            model("cubism.editor-model.keyform-binding.parameter-id", binding)))),
                    number(model("cubism.editor-model.parameter-source.minimum", parameter)),
                    number(model("cubism.editor-model.parameter-source.default", parameter)),
                    number(model("cubism.editor-model.parameter-source.maximum", parameter)),
                    keys);
            axes.add(axis);
            if (axisByBinding.put(binding, axis) != null) {
                throw new IllegalStateException("duplicate native grid binding");
            }
        }

        final boolean opacityReadable = resolver.authorizesFeature(
                EditorArtPathAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.read",
                Set.of("cubism.editor-model.drawable-form.opacity"));
        final boolean colorReadable = resolver.authorizesFeature(
                EditorArtPathAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.read",
                Set.of(
                        "cubism.editor-model.drawable-form.multiply-color",
                        "cubism.editor-model.drawable-form.screen-color",
                        ALIAS_RED,
                        ALIAS_GREEN,
                        ALIAS_BLUE,
                        ALIAS_ALPHA));
        final var forms = new ArrayList<Form>();
        final var cells = new ArrayList<Cell>();
        for (final Object form : list(model("cubism.editor-model.art-path-source.keyforms", source))) {
            final Object nativeGuid = semantic("cubism.editor-history.semantic.form.guid", form);
            final String formGuid = formGuid(nativeGuid);
            final Object order = model("cubism.editor-model.drawable-form.draw-order", form);
            if (!(order instanceof Integer drawOrder)) {
                throw new IllegalStateException("stored draw order is not an int");
            }
            final List<ArtPathPoint> controlPoints = controlPoints(form);
            forms.add(new Form(
                    formGuid,
                    controlPoints,
                    drawOrder,
                    opacityReadable
                            ? Optional.of(number(model("cubism.editor-model.drawable-form.opacity", form)))
                            : Optional.empty(),
                    optionalColor(colorReadable, "cubism.editor-model.drawable-form.multiply-color", form),
                    optionalColor(colorReadable, "cubism.editor-model.drawable-form.screen-color", form)));
            for (final Object row :
                    list(semantic("cubism.editor-history.semantic.keyform-grid.forms-for-guid", grid, nativeGuid))) {
                final Object accessKey = semantic("cubism.editor-history.semantic.keyform-on-grid.access-key", row);
                final var coordinates = new ArrayList<Coordinate>();
                for (final Object coordinate :
                        list(semantic("cubism.editor-history.semantic.keyform-access-key.coordinates", accessKey))) {
                    final Object binding =
                            semantic("cubism.editor-history.semantic.key-on-parameter.binding", coordinate);
                    final Axis axis = axisByBinding.get(binding);
                    if (axis == null) {
                        throw new IllegalStateException("cell refers to a foreign grid binding");
                    }
                    coordinates.add(new Coordinate(
                            axis.parameterGuid(),
                            number(semantic("cubism.editor-history.semantic.key-on-parameter.value", coordinate))));
                }
                cells.add(new Cell(formGuid, coordinates));
            }
        }

        final var morphKeys = new ArrayList<MorphKey>();
        final Object set = model("cubism.editor-model.parameter-controllable.morph-target-set", source);
        for (final Object target : list(model("cubism.editor-model.morph-target-set.morph-targets", set))) {
            final Object key = resolver.invoke("cubism.editor-model.morph-target.key-value", target);
            morphKeys.add(new MorphKey(
                    guid(model("cubism.editor-model.morph-target.parameter-guid", target)),
                    formGuid(model("cubism.editor-model.morph-target.keyform-guid", target)),
                    key == null ? Optional.empty() : Optional.of(number(key))));
        }

        return new ArtPathAuthoringSnapshot(
                id, sourceGuid, closed, brushGuid, curveType, axes, cells, forms, morphKeys);
    }

    private List<ArtPathPoint> controlPoints(final Object form) {
        final List<?> rawPoints = list(model("cubism.editor-model.art-path-form.positions", form));
        final var result = new ArrayList<ArtPathPoint>(rawPoints.size());
        for (final Object point : rawPoints) {
            if (!resolver.isInstance("cubism.editor-model.art-path-point.class", point)) {
                throw new IllegalStateException("stored ArtPath control point type is invalid");
            }
            final Object rawPointId = resolver.invoke("cubism.editor-model.art-path-point.id", point);
            final Optional<String> pointId = (rawPointId instanceof String value && !value.isBlank())
                    ? Optional.of(value.trim())
                    : Optional.empty();
            final Object curvePos = model("cubism.editor-model.art-path-point.curve-position", point);
            final Object vec = model("cubism.editor-model.spline-curve-point.point", curvePos);
            final float x = number(model("cubism.editor-model.vector.x", vec));
            final float y = number(model("cubism.editor-model.vector.y", vec));
            final float width = number(model("cubism.editor-model.art-path-point.width", point));
            final float opacity = number(model("cubism.editor-model.art-path-point.opacity", point));
            final Object nativeColor = model("cubism.editor-model.art-path-point.color", point);
            final Color color = new Color(
                    number(model(ALIAS_RED, nativeColor)),
                    number(model(ALIAS_GREEN, nativeColor)),
                    number(model(ALIAS_BLUE, nativeColor)),
                    number(model(ALIAS_ALPHA, nativeColor)));
            final boolean corner = Boolean.TRUE.equals(model("cubism.editor-model.art-path-point.corner", point));
            result.add(new ArtPathPoint(pointId, new Point2(x, y), width, opacity, color, corner));
        }
        return List.copyOf(result);
    }

    private void requireAuthorized() {
        if (!EditorReviewedGeneration.admits(resolver)) {
            throw unavailable();
        }
        for (final String capability : EditorArtPathAuthoringReadSelectorContract.CAPABILITY_IDS) {
            if (!resolver.authorizesFeature(
                    EditorArtPathAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                    capability,
                    EditorArtPathAuthoringReadSelectorContract.REQUIRED_ALIASES)) {
                throw unavailable();
            }
        }
    }

    private static UnsupportedOperationException unavailable() {
        return new UnsupportedOperationException("verified stored ArtPath authoring reads are unavailable");
    }

    private Object model(final String alias, final Object target, final Object... arguments) {
        return resolver.invoke(alias, Objects.requireNonNull(target, alias), arguments);
    }

    private Object semantic(final String alias, final Object target, final Object... arguments) {
        return resolver.invoke(alias, Objects.requireNonNull(target, alias), arguments);
    }

    private String guid(final Object value) {
        return text(model("cubism.editor-model.guid.value", value));
    }

    private Optional<String> optionalGuid(final Object value) {
        if (value == null) {
            return Optional.empty();
        }
        final Object raw = resolver.invoke("cubism.editor-model.guid.value", value);
        if (!(raw instanceof String text) || text.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(text);
    }

    private static Optional<String> optionalEnumName(final Object value) {
        if (value == null) {
            return Optional.empty();
        }
        final String name = value instanceof Enum<?> enumValue ? enumValue.name() : value.toString();
        return name == null || name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    private String formGuid(final Object value) {
        return text(model("cubism.editor-model.form-guid.value", value));
    }

    private static String text(final Object value) {
        return EditorAuthoringCoercions.requireText(
                value, () -> new IllegalStateException("missing stored authoring identity"));
    }

    private static List<?> list(final Object value) {
        return EditorAuthoringCoercions.copyList(
                value, () -> new IllegalStateException("stored authoring collection is not a list"));
    }

    private Optional<Color> optionalColor(final boolean readable, final String colorAlias, final Object form) {
        if (!readable) {
            return Optional.empty();
        }
        final Object nativeColor = resolver.invoke(colorAlias, form);
        if (nativeColor == null) {
            return Optional.empty();
        }
        return Optional.of(new Color(
                number(model(ALIAS_RED, nativeColor)),
                number(model(ALIAS_GREEN, nativeColor)),
                number(model(ALIAS_BLUE, nativeColor)),
                number(model(ALIAS_ALPHA, nativeColor))));
    }

    private static float number(final Object value) {
        return EditorAuthoringCoercions.requireFiniteFloat(
                value, () -> new IllegalStateException("stored authoring value is not a finite float"));
    }
}
