package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Color;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;

/**
 * Package-private stateless helper for stored authoring grid, cell, optional color, morph target,
 * and authorization reads shared across entity-specific read-access adapters.
 */
final class EditorAuthoringGridReader {
    public static final String ALIAS_FLOAT_COLOR_RED = "cubism.editor-model.float-color.red";
    public static final String ALIAS_FLOAT_COLOR_GREEN = "cubism.editor-model.float-color.green";
    public static final String ALIAS_FLOAT_COLOR_BLUE = "cubism.editor-model.float-color.blue";
    public static final String ALIAS_FLOAT_COLOR_ALPHA = "cubism.editor-model.float-color.alpha";
    private static final String MODEL_READ_CAPABILITY = "cubism.editor-model.read";

    public record Messages(String missingIdentity, String invalidCollection, String invalidFloat) {
        static final Messages DEFAULT_AUTHORING = new Messages(
                "missing stored authoring identity",
                "stored authoring collection is not a list",
                "stored authoring value is not a finite float");

        public Messages {
            Objects.requireNonNull(missingIdentity, "missingIdentity");
            Objects.requireNonNull(invalidCollection, "invalidCollection");
            Objects.requireNonNull(invalidFloat, "invalidFloat");
        }
    }

    public enum EmptyGridRowsPolicy {
        RETAIN,
        SKIP
    }

    public record ParsedGrid<A>(Object grid, List<A> axes, IdentityHashMap<Object, A> axisByBinding) {}

    public record FormsAndCells<F, C>(List<F> forms, List<C> cells) {}

    @FunctionalInterface
    public interface AxisFactory<A> {
        A create(
                String parameterGuid,
                ParameterId parameterId,
                float minimum,
                float defaultValue,
                float maximum,
                List<Float> keys);
    }

    @FunctionalInterface
    public interface MorphKeyFactory<M> {
        M create(String parameterGuid, String formGuid, Optional<Float> keyValue);
    }

    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorObjectCallSites callSites;
    private final Messages messages;

    public EditorAuthoringGridReader(final VerifiedMemberResolver resolver) {
        this(resolver, Messages.DEFAULT_AUTHORING);
    }

    public EditorAuthoringGridReader(final VerifiedMemberResolver resolver, final Messages messages) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.callSites = GeneratedEditorObjectCallSites.bind(this.resolver);
        this.messages = Objects.requireNonNull(messages, "messages");
    }

    public static void requireEditorThread(final String message) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException(message);
        }
    }

    public boolean isAuthorized(
            final String sliceId, final Iterable<String> capabilities, final Set<String> requiredAliases) {
        if (!EditorReviewedGeneration.admits(resolver)) {
            return false;
        }
        for (final String capability : capabilities) {
            if (!resolver.authorizesFeature(sliceId, capability, requiredAliases)) {
                return false;
            }
        }
        return true;
    }

    public void requireAuthorized(
            final String sliceId,
            final Iterable<String> capabilities,
            final Set<String> requiredAliases,
            final Supplier<? extends RuntimeException> unavailable) {
        if (!isAuthorized(sliceId, capabilities, requiredAliases)) {
            throw unavailable.get();
        }
    }

    public <A> ParsedGrid<A> readGrid(
            final Object source, final AxisFactory<A> axisFactory, final String duplicateBindingMessage) {
        final Object grid = invoke("cubism.editor-model.parameter-controllable.keyform-grid", source);
        final var axes = new ArrayList<A>();
        final var axisByBinding = new IdentityHashMap<Object, A>();
        for (final Object binding : list(invoke("cubism.editor-model.keyform-grid.bindings", grid))) {
            final Object parameter = invoke("cubism.editor-history.semantic.keyform-binding.parameter", binding);
            final var keys = new ArrayList<Float>();
            for (final Object key : list(invoke("cubism.editor-model.keyform-binding.keys", binding))) {
                keys.add(number(key));
            }
            final A axis = axisFactory.create(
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
                throw new IllegalStateException(duplicateBindingMessage);
            }
        }
        return new ParsedGrid<>(grid, axes, axisByBinding);
    }

    public <A, F, C, K> FormsAndCells<F, C> readFormsAndCells(
            final ParsedGrid<A> parsedGrid,
            final List<?> nativeForms,
            final EmptyGridRowsPolicy emptyGridRowsPolicy,
            final Function<A, String> axisParameterGuid,
            final BiFunction<String, Object, F> formFactory,
            final BiFunction<String, Float, K> coordinateFactory,
            final BiFunction<String, List<K>, C> cellFactory,
            final String foreignBindingMessage) {
        final var forms = new ArrayList<F>();
        final var cells = new ArrayList<C>();
        for (final Object form : nativeForms) {
            final Object nativeGuid = invoke("cubism.editor-history.semantic.form.guid", form);
            final List<?> skippedCheckRows;
            if (emptyGridRowsPolicy == EmptyGridRowsPolicy.SKIP) {
                skippedCheckRows = list(invoke(
                        "cubism.editor-history.semantic.keyform-grid.forms-for-guid", parsedGrid.grid(), nativeGuid));
                if (skippedCheckRows.isEmpty()) {
                    continue;
                }
            } else {
                skippedCheckRows = null;
            }
            final String formGuid = formGuid(nativeGuid);
            forms.add(formFactory.apply(formGuid, form));
            final List<?> gridRows = skippedCheckRows != null
                    ? skippedCheckRows
                    : list(invoke(
                            "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
                            parsedGrid.grid(),
                            nativeGuid));
            for (final Object row : gridRows) {
                final Object accessKey = invoke("cubism.editor-history.semantic.keyform-on-grid.access-key", row);
                final var coordinates = new ArrayList<K>();
                for (final Object coordinate :
                        list(invoke("cubism.editor-history.semantic.keyform-access-key.coordinates", accessKey))) {
                    final Object binding =
                            invoke("cubism.editor-history.semantic.key-on-parameter.binding", coordinate);
                    final A axis = parsedGrid.axisByBinding().get(binding);
                    if (axis == null) {
                        throw new IllegalStateException(foreignBindingMessage);
                    }
                    coordinates.add(coordinateFactory.apply(
                            axisParameterGuid.apply(axis),
                            number(invoke("cubism.editor-history.semantic.key-on-parameter.value", coordinate))));
                }
                cells.add(cellFactory.apply(formGuid, coordinates));
            }
        }
        return new FormsAndCells<>(forms, cells);
    }

    public boolean isOpacityReadable(final String sliceId, final String opacityAlias) {
        return resolver.authorizesFeature(sliceId, MODEL_READ_CAPABILITY, Set.of(opacityAlias));
    }

    public boolean isColorReadable(
            final String sliceId, final String multiplyColorAlias, final String screenColorAlias) {
        return resolver.authorizesFeature(
                sliceId,
                MODEL_READ_CAPABILITY,
                Set.of(
                        multiplyColorAlias,
                        screenColorAlias,
                        ALIAS_FLOAT_COLOR_RED,
                        ALIAS_FLOAT_COLOR_GREEN,
                        ALIAS_FLOAT_COLOR_BLUE,
                        ALIAS_FLOAT_COLOR_ALPHA));
    }

    public Optional<Float> readOptionalOpacity(final boolean readable, final String opacityAlias, final Object form) {
        return readable ? Optional.of(number(invoke(opacityAlias, form))) : Optional.empty();
    }

    public Optional<Color> readOptionalColor(final boolean readable, final String colorAlias, final Object form) {
        if (!readable) {
            return Optional.empty();
        }
        final Object nativeColor =
                EditorObjectCallSiteRouting.method(callSites, colorAlias).invoke(form);
        if (nativeColor == null) {
            return Optional.empty();
        }
        return Optional.of(readColor(nativeColor));
    }

    public Color readColor(final Object nativeColor) {
        return new Color(
                number(invoke(ALIAS_FLOAT_COLOR_RED, nativeColor)),
                number(invoke(ALIAS_FLOAT_COLOR_GREEN, nativeColor)),
                number(invoke(ALIAS_FLOAT_COLOR_BLUE, nativeColor)),
                number(invoke(ALIAS_FLOAT_COLOR_ALPHA, nativeColor)));
    }

    public <M> List<M> readMorphKeys(final Object source, final MorphKeyFactory<M> morphKeyFactory) {
        final var morphKeys = new ArrayList<M>();
        final Object set = invoke("cubism.editor-model.parameter-controllable.morph-target-set", source);
        for (final Object target : list(invoke("cubism.editor-model.morph-target-set.morph-targets", set))) {
            final Object key = invoke("cubism.editor-model.morph-target.key-value", target);
            morphKeys.add(morphKeyFactory.create(
                    guid(invoke("cubism.editor-model.morph-target.parameter-guid", target)),
                    formGuid(invoke("cubism.editor-model.morph-target.keyform-guid", target)),
                    key == null ? Optional.empty() : Optional.of(number(key))));
        }
        return morphKeys;
    }

    public Object invoke(final String alias, final Object target, final Object... arguments) {
        return EditorObjectCallSiteRouting.method(callSites, alias)
                .invoke(Objects.requireNonNull(target, alias), arguments);
    }

    public String guid(final Object value) {
        return text(invoke("cubism.editor-model.guid.value", value));
    }

    public String formGuid(final Object value) {
        return text(invoke("cubism.editor-model.form-guid.value", value));
    }

    public String text(final Object value) {
        return EditorAuthoringCoercions.requireText(value, () -> new IllegalStateException(messages.missingIdentity()));
    }

    public List<?> list(final Object value) {
        return EditorAuthoringCoercions.copyList(value, () -> new IllegalStateException(messages.invalidCollection()));
    }

    public float number(final Object value) {
        return EditorAuthoringCoercions.requireFiniteFloat(
                value, () -> new IllegalStateException(messages.invalidFloat()));
    }
}
