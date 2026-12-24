package dev.turboism.adapter.cubism.editor;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorPartKeyformSelectorContract;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Axis;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.MorphKey;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.swing.SwingUtilities;

/** Read-only decoder for stored Cubism 5.3+ offscreen Part authoring snapshots. */
final class EditorPartAuthoringReadAccess {

    private final VerifiedMemberResolver resolver;

    EditorPartAuthoringReadAccess(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    PartAuthoringSnapshot read(final PartId id, final Object source) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("stored authoring reads require the Editor thread");
        }
        requireAuthorized();
        final String sourceGuid = guid(invoke("cubism.editor-model.art-mesh-source.guid", source));
        final boolean useOffscreen = resolver.hasAlias("cubism.editor-model.part-source.use-offscreen")
                && Boolean.TRUE.equals(resolver.invoke("cubism.editor-model.part-source.use-offscreen", source));

        final Object grid = invoke("cubism.editor-model.parameter-controllable.keyform-grid", source);
        final var axes = new ArrayList<Axis>();
        final var axisByBinding = new IdentityHashMap<Object, Axis>();
        for (final Object binding : list(invoke("cubism.editor-model.keyform-grid.bindings", grid))) {
            final Object parameter = invoke("cubism.editor-history.semantic.keyform-binding.parameter", binding);
            final var keys = new ArrayList<Float>();
            for (final Object key : list(invoke("cubism.editor-model.keyform-binding.keys", binding))) {
                keys.add(number(key));
            }
            final Axis axis = new Axis(
                    guid(invoke("cubism.editor-model.keyform-binding.parameter-guid", binding)),
                    new ParameterId(text(invoke(
                            "cubism.editor-model.id.value",
                            invoke("cubism.editor-model.keyform-binding.parameter-id", binding)))),
                    number(invoke("cubism.editor-model.parameter-source.minimum", parameter)),
                    number(invoke("cubism.editor-model.parameter-source.default", parameter)),
                    number(invoke("cubism.editor-model.parameter-source.maximum", parameter)),
                    keys);
            axes.add(axis);
            if (axisByBinding.put(binding, axis) != null) {
                throw new IllegalStateException("duplicate native grid binding");
            }
        }

        final var forms = new ArrayList<Form>();
        final var cells = new ArrayList<Cell>();
        for (final Object form : list(invoke("cubism.editor-model.part-source.keyforms", source))) {
            final Object nativeGuid = invoke("cubism.editor-history.semantic.form.guid", form);
            final String formGuid = formGuid(nativeGuid);
            final float opacity = number(invoke("cubism.editor-model.part-form.opacity", form));
            final Object orderObj = resolver.invoke("cubism.editor-model.part-form.draw-order", form);
            final Optional<Integer> drawOrder =
                    orderObj instanceof Integer value ? Optional.of(value) : Optional.empty();
            final Optional<Color> multiplyColor =
                    optionalColor(resolver.invoke("cubism.editor-model.part-form.multiply-color", form));
            final Optional<Color> screenColor =
                    optionalColor(resolver.invoke("cubism.editor-model.part-form.screen-color", form));
            forms.add(new Form(formGuid, opacity, drawOrder, multiplyColor, screenColor));

            for (final Object row :
                    list(invoke("cubism.editor-history.semantic.keyform-grid.forms-for-guid", grid, nativeGuid))) {
                final Object accessKey = invoke("cubism.editor-history.semantic.keyform-on-grid.access-key", row);
                final var coordinates = new ArrayList<Coordinate>();
                for (final Object coordinate :
                        list(invoke("cubism.editor-history.semantic.keyform-access-key.coordinates", accessKey))) {
                    final Object binding =
                            invoke("cubism.editor-history.semantic.key-on-parameter.binding", coordinate);
                    final Axis axis = axisByBinding.get(binding);
                    if (axis == null) {
                        throw new IllegalStateException("cell refers to a foreign grid binding");
                    }
                    coordinates.add(new Coordinate(
                            axis.parameterGuid(),
                            number(invoke("cubism.editor-history.semantic.key-on-parameter.value", coordinate))));
                }
                cells.add(new Cell(formGuid, coordinates));
            }
        }

        final var morphKeys = new ArrayList<MorphKey>();
        final Object set = invoke("cubism.editor-model.parameter-controllable.morph-target-set", source);
        for (final Object target : list(invoke("cubism.editor-model.morph-target-set.morph-targets", set))) {
            final Object key = resolver.invoke("cubism.editor-model.morph-target.key-value", target);
            morphKeys.add(new MorphKey(
                    guid(invoke("cubism.editor-model.morph-target.parameter-guid", target)),
                    formGuid(invoke("cubism.editor-model.morph-target.keyform-guid", target)),
                    key == null ? Optional.empty() : Optional.of(number(key))));
        }

        return new PartAuthoringSnapshot(id, sourceGuid, useOffscreen, axes, cells, forms, morphKeys);
    }

    private Optional<Color> optionalColor(final Object nativeColor) {
        if (nativeColor == null) {
            return Optional.empty();
        }
        return Optional.of(new Color(
                number(invoke("cubism.editor-model.float-color.red", nativeColor)),
                number(invoke("cubism.editor-model.float-color.green", nativeColor)),
                number(invoke("cubism.editor-model.float-color.blue", nativeColor)),
                number(invoke("cubism.editor-model.float-color.alpha", nativeColor))));
    }

    private void requireAuthorized() {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorPartKeyformSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartKeyformSelectorContract.CAPABILITY_ID,
                        EditorPartKeyformSelectorContract.READ_ALIASES)) {
            throw new UnsupportedOperationException(
                    "verified stored Part authoring reads are unavailable on this Cubism host");
        }
    }

    private Object invoke(final String alias, final Object target, final Object... arguments) {
        return resolver.invoke(alias, Objects.requireNonNull(target, alias), arguments);
    }

    private String guid(final Object value) {
        return text(invoke("cubism.editor-model.guid.value", value));
    }

    private String formGuid(final Object value) {
        return text(invoke("cubism.editor-model.form-guid.value", value));
    }

    private static String text(final Object value) {
        return EditorAuthoringCoercions.requireText(
                value, () -> new IllegalStateException("missing stored authoring identity"));
    }

    private static List<?> list(final Object value) {
        return EditorAuthoringCoercions.copyList(
                value, () -> new IllegalStateException("stored authoring collection is not a list"));
    }

    private static float number(final Object value) {
        return EditorAuthoringCoercions.requireFiniteFloat(
                value, () -> new IllegalStateException("stored authoring value is not a finite float"));
    }
}
